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

import com.simolecule.centres.CdkLabeller;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openscience.cdk.CDKConstants;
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

  private static Set<Integer> redundant(IAtomContainer mol) {
    List<IStereoElement> elements = new ArrayList<>();
    mol.stereoElements().forEach(elements::add);
    return MirrorSymmetry.superimposableCentres(mol, elements);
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
  void otherStereoElementsDisableTheTest() throws Exception {
    assertThat(redundant(SMILES.parseSmiles("C/C=C/[C@H](C/C=C/C)C"))).isEmpty();
  }

  /** A centre the test calls redundant must be one the CIP labeller leaves without descriptor. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "C[C@H](N)C(=O)O",
        "C[C@@H]1CC[C@H](C)CC1", // cis/trans ring centres: not redundant, CIP gives none
        "O[C@H]1[C@H](O)[C@@H](O)[C@H](O)[C@@H](O)[C@@H]1O", // inositol, r/s
        "C[C@H](O)[C@@H](O)[C@H](C)O", // pseudo-asymmetric centre
        "C[C@H](O)C(O)[C@H](C)O", // the same with the middle undefined
        "C[C@H](C)O",
        "OC[C@H]1O[C@@H](O)[C@H](O)[C@@H](O)[C@@H]1O",
        "[13CH3][C@H](C)O", // isotopes break the symmetry
        "C1CC[C@H]2CCCC[C@@H]2C1", // cis-decalin
        "FC(F)(F)[C@H](C(F)(F)F)c1ccc(cc1)[C@H](C(F)(F)F)C(F)(F)F"
      })
  void redundantCentresHaveNoDescriptor(String smiles) throws Exception {
    IAtomContainer mol = SMILES.parseSmiles(smiles);
    Set<Integer> redundant = redundant(mol);
    CdkLabeller.label(mol);
    for (int idx : redundant) {
      assertThat((Object) mol.getAtom(idx).getProperty(CDKConstants.CIP_DESCRIPTOR))
          .as("atom %d of %s", idx, smiles)
          .isNull();
    }
  }
}
