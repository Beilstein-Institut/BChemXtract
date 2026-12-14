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

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.beilstein.chemxtract.cdx.CDAtom;
import org.beilstein.chemxtract.cdx.CDBond;
import org.beilstein.chemxtract.cdx.CDDocument;
import org.beilstein.chemxtract.cdx.CDDocumentUtils;
import org.beilstein.chemxtract.cdx.CDFragment;
import org.beilstein.chemxtract.cdx.datatypes.CDAtomGeometry;
import org.beilstein.chemxtract.cdx.reader.CDXMLReader;
import org.beilstein.chemxtract.cdx.reader.CDXReader;
import org.beilstein.chemxtract.converter.AtomConverter;
import org.beilstein.chemxtract.converter.BondConverter;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IBond;
import org.openscience.cdk.interfaces.IStereoElement;
import org.openscience.cdk.interfaces.ITetrahedralChirality;
import org.openscience.cdk.silent.SilentChemObjectBuilder;
import org.openscience.cdk.stereo.StereoElementFactory;
import org.openscience.cdk.tools.CDKHydrogenAdder;
import org.openscience.cdk.tools.manipulator.AtomContainerManipulator;

/**
 * ChemDraw's convention for the stored bond ordering, checked on a real ChemDraw file: at every
 * wedged centre, the ordering read as {@link StereoHandler#storedConfiguration} gives the same
 * configuration as the wedges. The wedges are read after {@link StereoHandler#setStereo} has
 * flattened bold bonds and projection rings, as the pipeline reads them; centres drawn only that
 * way are not compared.
 */
class StoredBondOrderingConventionTest {

  @ParameterizedTest
  @ValueSource(strings = {"test_fixture.cdx", "test_fixture.cdxml"})
  void storedOrderingAgreesWithTheWedges(String name) throws Exception {
    InputStream in = getClass().getResourceAsStream("/cdx/reader/" + name);
    assertThat(in).as("fixture must be on the classpath").isNotNull();
    CDDocument document =
        name.endsWith("ml") ? CDXMLReader.readDocument(in) : CDXReader.readDocument(in);
    assertThat(document).as("document must parse").isNotNull();

    List<String> disagreeing = new ArrayList<>();
    int compared = 0;
    for (CDFragment fragment : CDDocumentUtils.getListOfFragments(document)) {
      AtomConverter atoms = new AtomConverter(SilentChemObjectBuilder.getInstance());
      IAtomContainer molecule = SilentChemObjectBuilder.getInstance().newAtomContainer();
      for (CDAtom atom : fragment.getAtoms()) {
        molecule.addAtom(atoms.convert(atom));
      }
      Map<CDAtom, IAtom> atomMap = new HashMap<>();
      atoms
          .getAtomMap()
          .forEach((cd, atom) -> atomMap.put(cd, molecule.getAtom(molecule.indexOf(atom))));
      BondConverter bonds = new BondConverter(SilentChemObjectBuilder.getInstance(), atomMap);
      for (CDBond bond : fragment.getBonds()) {
        IBond converted = bonds.convert(bond);
        if (converted != null) {
          molecule.addBond(converted);
        }
      }
      AtomContainerManipulator.percieveAtomTypesAndConfigureAtoms(molecule);
      CDKHydrogenAdder.getInstance(molecule.getBuilder()).addImplicitHydrogens(molecule);
      // The pipeline flattens bold bonds before it reads wedges; read what it reads.
      StereoHandler.setStereo(molecule, bonds.getBondMap(), atomMap);
      molecule.setStereoElements(new ArrayList<>());
      Map<IAtom, ITetrahedralChirality> wedged = new HashMap<>();
      for (IStereoElement<?, ?> element :
          StereoElementFactory.using2DCoordinates(molecule).createAll()) {
        if (element instanceof ITetrahedralChirality chirality) {
          wedged.put(chirality.getChiralAtom(), chirality);
        }
      }
      for (CDAtom cd : fragment.getAtoms()) {
        IAtom atom = atomMap.get(cd);
        if (atom == null
            || !CDAtomGeometry.Tetrahedral.equals(cd.getAtomGeometry())
            || !wedged.containsKey(atom)) {
          continue;
        }
        ITetrahedralChirality stored =
            StereoHandler.storedConfiguration(molecule, atomMap, cd, atom);
        if (stored == null) {
          continue;
        }
        compared++;
        if (!sameConfiguration(stored, wedged.get(atom))) {
          disagreeing.add(atom.getSymbol() + molecule.indexOf(atom));
        }
      }
    }
    assertThat(compared).as("wedged centres with a stored ordering").isEqualTo(COMPARED);
    assertThat(disagreeing).as("centres where ordering and wedges disagree").isEmpty();
  }

  private static final int COMPARED = 9;

  private static boolean sameConfiguration(ITetrahedralChirality a, ITetrahedralChirality b) {
    List<IAtom> order = Arrays.asList(b.getLigands());
    int[] positions = new int[4];
    for (int i = 0; i < 4; i++) {
      positions[i] = order.indexOf(a.getLigands()[i]);
    }
    int inversions = 0;
    for (int i = 0; i < 4; i++) {
      for (int j = i + 1; j < 4; j++) {
        if (positions[i] > positions[j]) {
          inversions++;
        }
      }
    }
    return (inversions % 2 == 0) == (a.getStereo() == b.getStereo());
  }
}
