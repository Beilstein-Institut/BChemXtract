/*
 * Copyright (c) 2025-2030 Beilstein-Institut
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to
 * deal in the Software without restriction, including without limitation the
 * rights to use, copy, modify, merge, publish, distribute, sublicense, and/or
 * sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */
package org.beilstein.chemxtract.utils;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openscience.cdk.CDKConstants;
import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IStereoElement;
import org.openscience.cdk.silent.SilentChemObjectBuilder;
import org.openscience.cdk.smiles.SmilesParser;

class MirrorSymmetryTest {

  private static final SmilesParser SMILES =
      new SmilesParser(SilentChemObjectBuilder.getInstance());

  /** BJNANO m5445236-i10: in each ring only one of the two 1,4-centres is defined. */
  private static final String PARTIAL_MACROCYCLE =
      "C=12C3(C=C[C@@](C=C3)(C4=CC=C(C=C4)C5=CC=C(C=C5)C6(C=C([C@](C=C6)(OC)C7=CC=C(C8=CC=C(C9(C=C[C@](C=C9)(OC)C(=CC1)C=C2)OC)C=C8)C=C7)Br)OC)OC)OC";

  /** The same structure with all six ring centres defined. */
  private static final String FULL_MACROCYCLE =
      "C=12[C@]3(C=C[C@@](C=C3)(C4=CC=C(C=C4)C5=CC=C(C=C5)[C@]6(C=C([C@](C=C6)(OC)C7=CC=C(C8=CC=C([C@]9(C=C[C@](C=C9)(OC)C(=CC1)C=C2)OC)C=C8)C=C7)Br)OC)OC)OC";

  private static List<IStereoElement> elements(IAtomContainer mol) {
    List<IStereoElement> elements = new ArrayList<>();
    mol.stereoElements().forEach(elements::add);
    return elements;
  }

  private static Set<Integer> redundant(IAtomContainer mol) {
    return MirrorSymmetry.superimposableCentres(mol, elements(mol));
  }

  /** Descriptors the budgeted labeller assigns, by atom index, leaving the centres at skip out. */
  private static Map<Integer, String> labels(IAtomContainer mol, Set<Integer> skip) {
    for (IAtom atom : mol.atoms()) {
      atom.removeProperty(CDKConstants.CIP_DESCRIPTOR);
    }
    BudgetedCipLabeller.label(mol, BudgetedCipLabeller.BUDGET, skip);
    Map<Integer, String> labels = new TreeMap<>();
    for (IAtom atom : mol.atoms()) {
      Object descriptor = atom.getProperty(CDKConstants.CIP_DESCRIPTOR);
      if (descriptor != null) {
        labels.put(atom.getIndex(), descriptor.toString());
      }
    }
    return labels;
  }

  @Test
  void ringCentresWithUndefinedPartnersAreRedundant() throws Exception {
    assertThat(redundant(SMILES.parseSmiles(PARTIAL_MACROCYCLE)))
        .as("atoms 4 and 38 tie by CIP; atom 22 (next to C(Br)=C) is a real centre")
        .containsExactlyInAnyOrder(4, 38);
  }

  @Test
  void fullyDefinedRingCentresAreNotRedundant() throws Exception {
    assertThat(redundant(SMILES.parseSmiles(FULL_MACROCYCLE))).isEmpty();
  }

  @Test
  void twoEqualLigandsMakeACentreRedundant() throws Exception {
    assertThat(redundant(SMILES.parseSmiles("C[C@H](C)O"))).containsExactly(1);
  }

  @Test
  void arylsWithDifferentKekuleStructuresAreEqualLigands() throws Exception {
    // the two o-tolyl rings are written with opposite Kekulé phases
    assertThat(redundant(SMILES.parseSmiles("C[C@](O)(C1=CC=CC=C1C)C1=C(C)C=CC=C1")))
        .containsExactly(1);
  }

  @Test
  void otherStereoElementsDisableTheTest() throws Exception {
    assertThat(redundant(SMILES.parseSmiles("C/C=C/[C@H](C/C=C/C)C"))).isEmpty();
  }

  @Test
  void anExhaustedSearchFlagsNothing() throws Exception {
    IAtomContainer mol = SMILES.parseSmiles(PARTIAL_MACROCYCLE);
    assertThat(MirrorSymmetry.superimposableCentres(mol, elements(mol), 0))
        .as("no automorphism examined, so no centre may be called redundant")
        .isEmpty();
  }

  @Test
  void skippedCentresAreNotLabelled() throws Exception {
    IAtomContainer mol = SMILES.parseSmiles("C[C@H](N)C(=O)O");
    assertThat(labels(mol, Set.of())).containsEntry(1, "S");
    assertThat(labels(mol, Set.of(1))).as("alanine with its centre skipped").isEmpty();
  }

  /**
   * A centre the test flags must be one the labeller leaves without descriptor, and leaving it out
   * of the ranking must not change any other centre's descriptor.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "C[C@H](C)O",
        "C[C@](O)(C1=CC=CC=C1C)C1=C(C)C=CC=C1", // Kekulé phases differ
        "C[C@](O)(C1=NC2=CC=CC=C2C=C1)C1=NC2=C(C=CC=C2)C=C1",
        "C[C@]1(O)C2=CC=CC=C2C2=C1C=CC=C2", // focus in a ring between two benzo rings
        "C[C@]1(O)C=CC(=O)C=C1",
        "[2H][C@]([2H])(C)O",
        "C[S@](C)=O",
        "C[C@H](O)[C@@H](O)[C@H](C)O", // chiral triol: middle flagged, ends S,S
        "C[C@H](O)[C@H](O)[C@H](C)O",
        "FC(F)(F)[C@H](C(F)(F)F)c1ccc(cc1)[C@H](C(F)(F)F)C(F)(F)F",
        PARTIAL_MACROCYCLE
      })
  void flaggedCentresHaveNoDescriptorAndOthersKeepTheirs(String smiles) throws Exception {
    IAtomContainer mol = SMILES.parseSmiles(smiles);
    Set<Integer> redundant = redundant(mol);
    assertThat(redundant).as("flagged centres of %s", smiles).isNotEmpty();

    Map<Integer, String> ranked = labels(mol, Set.of());
    Map<Integer, String> skipped = labels(mol, redundant);
    assertThat(ranked.keySet())
        .as("descriptors of flagged centres in %s", smiles)
        .doesNotContainAnyElementsOf(redundant);
    assertThat(skipped)
        .as("descriptors of %s with flagged centres skipped", smiles)
        .isEqualTo(ranked);
  }

  /** Centres with a descriptor, or distinguished only by isotopes or charges, are not flagged. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "C[C@H](N)C(=O)O",
        "C[C@@H](O)[C@H](O)[C@H](C)O", // meso triol: pseudo-asymmetric middle centre (r)
        "O[C@H]1[C@H](O)[C@@H](O)[C@H](O)[C@@H](O)[C@@H]1O", // inositol, r/s
        "OC[C@H]1O[C@@H](O)[C@H](O)[C@@H](O)[C@@H]1O",
        "C1CC[C@H]2CCCC[C@@H]2C1", // cis-decalin
        "C[C@@H]1CC[C@H](C)CC1", // 1,4-ring centres: flipping one gives the other isomer
        "[13CH3][C@H](C)O",
        "[2H][C@H](C)O",
        "C[C@H]([CH2-])O",
        FULL_MACROCYCLE
      })
  void realCentresAreNotFlagged(String smiles) throws Exception {
    assertThat(redundant(SMILES.parseSmiles(smiles))).as("flagged centres of %s", smiles).isEmpty();
  }
}
