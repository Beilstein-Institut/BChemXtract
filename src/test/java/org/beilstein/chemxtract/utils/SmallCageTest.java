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

import org.junit.jupiter.api.Test;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.silent.SilentChemObjectBuilder;
import org.openscience.cdk.smiles.SmilesParser;

class SmallCageTest {

  private static final SmilesParser SMILES =
      new SmilesParser(SilentChemObjectBuilder.getInstance());

  private static boolean bridgehead(String smiles, int atom) throws Exception {
    IAtomContainer container = SMILES.parseSmiles(smiles);
    return SmallCage.isBridgehead(container, container.getAtom(atom), SmallCage.cycles(container));
  }

  @Test
  void norbornaneBridgeheadsAreCageAtoms() throws Exception {
    assertThat(bridgehead("C12CCC(C1)CC2", 0)).as("C1 of norbornane").isTrue();
    assertThat(bridgehead("C12CCC(C1)CC2", 3)).as("C4 of norbornane").isTrue();
    assertThat(bridgehead("C12CCC(C1)CC2", 1)).as("a bridge CH2").isFalse();
  }

  @Test
  void adamantaneIsACageButBicyclobutaneIsFused() throws Exception {
    assertThat(bridgehead("C1C2CC3CC1CC(C2)C3", 1)).as("adamantane CH").isTrue();
    assertThat(bridgehead("C12CC1C2", 0)).as("bicyclo[1.1.0]butane").isFalse();
  }

  @Test
  void fusedRingJunctionsAreNotCageAtoms() throws Exception {
    assertThat(bridgehead("C1CCC2CCCCC2C1", 3)).as("decalin junction").isFalse();
    assertThat(bridgehead("C1CC2CCCCC2C1", 2)).as("hydrindane junction").isFalse();
  }

  @Test
  void fusedSmallRingsAreNotCages() throws Exception {
    assertThat(bridgehead("C1CC2CCCC2C1", 2)).as("bicyclo[3.3.0]octane junction").isFalse();
    assertThat(bridgehead("C1CC2CCCC2C1", 6)).as("other bicyclo[3.3.0]octane junction").isFalse();
    assertThat(bridgehead("C1CCC2OC2C1", 3)).as("cyclohexene oxide junction").isFalse();
  }

  @Test
  void angularTricycleJunctionsAreNotCageAtoms() throws Exception {
    assertThat(bridgehead("C1CC2CCC3CC123", 2)).as("junction next to the cyclobutane").isFalse();
    assertThat(bridgehead("C1CC2CCC3CC123", 5)).as("other junction").isFalse();
    assertThat(bridgehead("C1CCC2CCC3CC123", 3)).as("junction of the larger tricycle").isFalse();
  }

  @Test
  void largeBridgedRingsAreNotSmallCages() throws Exception {
    assertThat(bridgehead("C12CCCC(CCC1)CCC2", 0)).as("[3.3.3]: three 8-rings").isTrue();
    assertThat(bridgehead("C12CCCCC(CCC1)C2", 0)).as("[4.3.1]: one 9-ring").isFalse();
    assertThat(bridgehead("C12CCCCC(C1)CCCC2", 0)).as("[4.4.1] bridgehead").isFalse();
  }
}
