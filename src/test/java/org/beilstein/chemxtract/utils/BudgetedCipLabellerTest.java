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
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import com.simolecule.centres.CdkLabeller;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openscience.cdk.CDKConstants;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IChemObject;
import org.openscience.cdk.silent.SilentChemObjectBuilder;
import org.openscience.cdk.smiles.SmilesParser;

class BudgetedCipLabellerTest {

  private static final SmilesParser SMILES =
      new SmilesParser(SilentChemObjectBuilder.getInstance());

  /**
   * A cycloparaphenylene precursor (BJNANO m5445236-i10) the unbudgeted labeller needs ~2 min for.
   */
  private static final String MACROCYCLE =
      "C=12C3(C=C[C@@](C=C3)(C4=CC=C(C=C4)C5=CC=C(C=C5)C6(C=C([C@](C=C6)(OC)C7=CC=C(C8=CC=C(C9(C=C[C@](C=C9)(OC)C(=CC1)C=C2)OC)C=C8)C=C7)Br)OC)OC)OC";

  private static List<String> labels(IAtomContainer mol) {
    List<String> labels = new ArrayList<>();
    for (IChemObject o : mol.atoms()) {
      labels.add(String.valueOf((Object) o.getProperty(CDKConstants.CIP_DESCRIPTOR)));
    }
    for (IChemObject o : mol.bonds()) {
      labels.add(String.valueOf((Object) o.getProperty(CDKConstants.CIP_DESCRIPTOR)));
    }
    return labels;
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "C[C@H](N)C(=O)O", // R/S
        "C[C@@H]1CC[C@H](C)CC1", // para ring centres, s/s
        "O[C@H]1[C@H](O)[C@@H](O)[C@H](O)[C@@H](O)[C@@H]1O", // inositol, r/s
        "C[C@H](O)[C@@H](O)[C@H](C)O", // chiral pentane-2,3,4-triol: middle centre has no label
        "C[C@@H](O)[C@H](O)[C@H](C)O", // meso: pseudo-asymmetric middle centre (r)
        "C/C=C/[C@H](Cl)/C=C\\C", // pseudo-asymmetric, E/Z partners
        "OC[C@H]1O[C@@H](O)[C@H](O)[C@@H](O)[C@@H]1O" // glucose
      })
  void givesTheLibrarysLabels(String smiles) throws Exception {
    IAtomContainer budgeted = SMILES.parseSmiles(smiles);
    IAtomContainer reference = SMILES.parseSmiles(smiles);

    BudgetedCipLabeller.label(budgeted);
    CdkLabeller.label(reference);

    assertThat(labels(budgeted)).as("descriptors of %s", smiles).isEqualTo(labels(reference));
  }

  @Test
  void stopsOnATiedMacrocycle() throws Exception {
    IAtomContainer mol = SMILES.parseSmiles(MACROCYCLE);

    assertTimeoutPreemptively(Duration.ofSeconds(30), () -> BudgetedCipLabeller.label(mol));
    assertThat(labels(mol).get(22)).as("the C(OMe) centre next to the bromoarene").isEqualTo("R");
    assertThat(labels(mol))
        .as("the tied ring centres stay unlabelled, as with the unbudgeted library (~2 min)")
        .filteredOn(label -> !"null".equals(label))
        .hasSize(1);
  }

  @Test
  void anExhaustedBudgetLeavesTheCentreUnlabelled() throws Exception {
    IAtomContainer mol = SMILES.parseSmiles("C[C@H](N)C(=O)O");

    BudgetedCipLabeller.label(mol, 1);

    assertThat(labels(mol)).as("no descriptor after one ranking step").containsOnly("null");
  }
}
