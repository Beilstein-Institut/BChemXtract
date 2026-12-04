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

import javax.vecmath.Point2d;
import javax.vecmath.Point3d;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openscience.cdk.aromaticity.Kekulization;
import org.openscience.cdk.inchi.InChIGeneratorFactory;
import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IBond;
import org.openscience.cdk.layout.StructureDiagramGenerator;
import org.openscience.cdk.silent.SilentChemObjectBuilder;
import org.openscience.cdk.smiles.SmilesParser;

class ChemicalUtilsTest {

  private static IAtomContainer twoCarbons() {
    IAtomContainer container =
        SilentChemObjectBuilder.getInstance().newInstance(IAtomContainer.class);
    container.addAtom(SilentChemObjectBuilder.getInstance().newInstance(IAtom.class, "C"));
    container.addAtom(SilentChemObjectBuilder.getInstance().newInstance(IAtom.class, "C"));
    return container;
  }

  /**
   * A wavy substituent bond at a double bond is ChemDraw's mark for "either E or Z". The SMILES
   * already leaves such a bond unspecified; the InChI read the configuration from the drawn
   * geometry instead.
   */
  @Test
  void wavyBondAtADoubleBondLeavesItsConfigurationOutOfTheInchi() throws Exception {
    String drawn = ChemicalUtils.getInChI(transButene(IBond.Display.Solid)).getInchi();
    String wavy = ChemicalUtils.getInChI(transButene(IBond.Display.Wavy)).getInchi();

    assertThat(drawn).as("the drawn trans-2-butene has a double-bond configuration").contains("/b");
    assertThat(wavy)
        .as("a wavy substituent bond leaves the configuration open")
        .doesNotContain("/b");
  }

  /**
   * Around a large conjugated macrocycle the InChI library finds an alternating path and reads a
   * cis/trans configuration for the single bonds joining one ring to the next. The configuration
   * comes from how the ring happens to be drawn, so the same cycloparaphenylene got different keys.
   */
  @Test
  void biarylBondsOfALargeMacrocycleCarryNoConfiguration() throws Exception {
    IAtomContainer cpp = laidOut(CYCLOPARAPHENYLENE_10);

    assertThat(libraryInchi(cpp))
        .as("precondition: the InChI library reads E/Z for the biaryl bonds of the drawing")
        .contains("/b");
    assertThat(ChemicalUtils.getInChI(cpp).getInchi())
        .as("the biaryl bonds of [10]cycloparaphenylene carry no configuration")
        .doesNotContain("/b");
    assertThat(ChemicalUtils.getInChI(cpp).getInchiKey())
        .as("the key is the key of the same structure without any double-bond stereo")
        .isEqualTo(
            InChIGeneratorFactory.getInstance()
                .getInChIGenerator(
                    new SmilesParser(SilentChemObjectBuilder.getInstance())
                        .parseSmiles(CYCLOPARAPHENYLENE_10),
                    INCHI_OPTIONS)
                .getInchiKey());
  }

  /**
   * Porphyrins, corroles and rings of up to 16 atoms hold their bonds in one geometry, so the
   * configuration the InChI library reads is the same for every drawing and stays in the InChI.
   */
  @ParameterizedTest(name = "{0}")
  @CsvSource({
    "porphine (meso bonds), c1cc2cc3ccc(cc4ccc(cc5ccc(cc1n2)[nH]5)n4)[nH]3",
    "tris(pentafluorophenyl)corrole (15-ring), " + CORROLE,
    "dimethyltetraphenylene (8-ring), CC1=CC=CC2=C1C3=C(C=CC=C3C)C4=C(C=CC=C4)C5=C2C=CC=C5"
  })
  void configurationsFixedBySmallerRingsStay(String name, String smiles) throws Exception {
    IAtomContainer molecule = laidOut(smiles);
    String drawn = libraryInchi(molecule);

    assertThat(drawn).as("precondition: the InChI library reads E/Z for %s", name).contains("/b");
    assertThat(ChemicalUtils.getInChI(molecule).getInchi())
        .as("%s keeps the configuration read from the drawing", name)
        .isEqualTo(drawn);
  }

  private static final String INCHI_OPTIONS = " Polymers NPZz";

  private static final String CYCLOPARAPHENYLENE_10 =
      "c1cc2ccc1-c1ccc(cc1)-c1ccc(cc1)-c1ccc(cc1)-c1ccc(cc1)-c1ccc(cc1)-c1ccc(cc1)-c1ccc(cc1)"
          + "-c1ccc(cc1)-c1ccc2cc1";

  private static final String CORROLE =
      "C1=C2C3=CC=C(C(=C4C=CC(=N4)C(=C5C=CC(=C(C(=C1)N2)C6=C(C(=C(C(=C6F)F)F)F)F)N5)"
          + "C7=C(C(=C(C(=C7F)F)F)F)F)C8=C(C(=C(C(=C8F)F)F)F)F)N3";

  /** The molecule as a Kekulé structure laid out in 2D by CDK. */
  private static IAtomContainer laidOut(String smiles) throws Exception {
    IAtomContainer molecule =
        new SmilesParser(SilentChemObjectBuilder.getInstance()).parseSmiles(smiles);
    Kekulization.kekulize(molecule);
    for (IAtom atom : molecule.atoms()) {
      atom.setIsAromatic(false);
    }
    for (IBond bond : molecule.bonds()) {
      bond.setIsAromatic(false);
    }
    new StructureDiagramGenerator().generateCoordinates(molecule);
    return molecule;
  }

  /** The InChI the library itself writes for the drawing, with the extractor's options. */
  private static String libraryInchi(IAtomContainer molecule) throws Exception {
    return InChIGeneratorFactory.getInstance()
        .getInChIGenerator(molecule, INCHI_OPTIONS)
        .getInchi();
  }

  /** Trans-2-butene in 2D, with the given display on the bond from C1 to C2. */
  private static IAtomContainer transButene(IBond.Display firstBond) {
    IAtomContainer container =
        SilentChemObjectBuilder.getInstance().newInstance(IAtomContainer.class);
    double[][] xy = {{0, 0}, {0.87, 0.5}, {1.73, 0}, {2.6, 0.5}};
    for (double[] p : xy) {
      IAtom carbon = SilentChemObjectBuilder.getInstance().newInstance(IAtom.class, "C");
      carbon.setPoint2d(new Point2d(p[0], p[1]));
      carbon.setImplicitHydrogenCount(0);
      container.addAtom(carbon);
    }
    container.addBond(0, 1, IBond.Order.SINGLE);
    container.addBond(1, 2, IBond.Order.DOUBLE);
    container.addBond(2, 3, IBond.Order.SINGLE);
    container.getAtom(0).setImplicitHydrogenCount(3);
    container.getAtom(1).setImplicitHydrogenCount(1);
    container.getAtom(2).setImplicitHydrogenCount(1);
    container.getAtom(3).setImplicitHydrogenCount(3);
    container.getBond(0).setDisplay(firstBond);
    return container;
  }

  @Test
  void atomsWithinSixDecimalsAreDuplicates() {
    IAtomContainer container = twoCarbons();
    container.getAtom(0).setPoint2d(new Point2d(1.0, 2.0));
    container.getAtom(1).setPoint2d(new Point2d(1.0000001, 2.0000001));

    assertThat(ChemicalUtils.hasDuplicateCoordinates(container))
        .as("atoms closer than 1e-6 coincide")
        .isTrue();
  }

  @Test
  void atomsApartAtSixDecimalsAreDistinct() {
    IAtomContainer container = twoCarbons();
    container.getAtom(0).setPoint2d(new Point2d(1.0, 2.0));
    container.getAtom(1).setPoint2d(new Point2d(1.00001, 2.0));

    assertThat(ChemicalUtils.hasDuplicateCoordinates(container))
        .as("atoms 1e-5 apart are distinct")
        .isFalse();
  }

  @Test
  void threeDimensionalCoordinatesTakePrecedence() {
    IAtomContainer container = twoCarbons();
    container.getAtom(0).setPoint2d(new Point2d(1.0, 2.0));
    container.getAtom(1).setPoint2d(new Point2d(1.0, 2.0));
    container.getAtom(0).setPoint3d(new Point3d(1.0, 2.0, 0.0));
    container.getAtom(1).setPoint3d(new Point3d(1.0, 2.0, 1.0));

    assertThat(ChemicalUtils.hasDuplicateCoordinates(container))
        .as("atoms apart in 3D are distinct even where their 2D points coincide")
        .isFalse();
  }

  @Test
  void atomsWithoutCoordinatesAreIgnored() {
    assertThat(ChemicalUtils.hasDuplicateCoordinates(twoCarbons()))
        .as("atoms without coordinates cannot coincide")
        .isFalse();
  }
}
