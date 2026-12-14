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
package org.beilstein.chemxtract.integrationTests;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.beilstein.chemxtract.cdx.CDDocument;
import org.beilstein.chemxtract.cdx.CDDocumentUtils;
import org.beilstein.chemxtract.cdx.reader.CDXMLReader;
import org.beilstein.chemxtract.converter.FragmentConverter;
import org.junit.jupiter.api.Test;
import org.openscience.cdk.inchi.InChIGeneratorFactory;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.silent.SilentChemObjectBuilder;
import org.openscience.cdk.smiles.SmilesParser;

/**
 * A centre that carries only a ChemDraw R/S label takes the configuration ChemDraw stored as the
 * centre's bond ordering: seen from the first bond, the others run clockwise, and object 0 stands
 * for the implicit hydrogen. The fragment is 1-aminoethanol, drawn with plain bonds.
 */
class StoredBondOrderingStereoTest {

  private static String key(String ordering, String label) throws Exception {
    return key(ordering, label, "");
  }

  private static String key(String ordering, String label, String extra) throws Exception {
    String cdxml =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?><CDXML><page id=\"1\"><fragment id=\"2\">"
            + "<n id=\"10\" p=\"100 100\" Geometry=\"Tetrahedral\" AS=\""
            + label
            + "\" BondOrdering=\""
            + ordering
            + "\"/>"
            + "<n id=\"11\" p=\"120 100\"/>"
            + "<n id=\"12\" p=\"90 115\" Element=\"7\"/>"
            + "<n id=\"13\" p=\"90 85\" Element=\"8\"/>"
            + "<b id=\"21\" B=\"10\" E=\"11\"/><b id=\"22\" B=\"10\" E=\"12\"/>"
            + "<b id=\"23\" B=\"10\" E=\"13\"/>"
            + extra
            + "</fragment></page></CDXML>";
    CDDocument document =
        CDXMLReader.readDocument(new ByteArrayInputStream(cdxml.getBytes(StandardCharsets.UTF_8)));
    assertThat(document).as("document must parse").isNotNull();
    IAtomContainer molecule =
        new FragmentConverter(SilentChemObjectBuilder.getInstance())
            .convert(CDDocumentUtils.getListOfFragments(document).get(0));
    return InChIGeneratorFactory.getInstance().getInChIGenerator(molecule).getInchiKey();
  }

  private static String key(String smiles) throws Exception {
    return InChIGeneratorFactory.getInstance()
        .getInChIGenerator(
            new SmilesParser(SilentChemObjectBuilder.getInstance()).parseSmiles(smiles))
        .getInchiKey();
  }

  @Test
  void storedOrderingGivesTheConfiguration() throws Exception {
    // From the methyl: N, H, O clockwise. With H moved next to the methyl that is one swap: '@'.
    assertThat(key("21 22 0 23", "R"))
        .as("methyl, amine, implicit H, hydroxyl, clockwise")
        .isEqualTo(key("C[C@H](N)O"));
  }

  @Test
  void swappingTwoEntriesGivesTheMirrorImage() throws Exception {
    assertThat(key("22 21 0 23", "R")).as("two bonds swapped").isEqualTo(key("C[C@@H](N)O"));
    assertThat(key("21 0 22 23", "R"))
        .as("the implicit place moved by one")
        .isEqualTo(key("C[C@@H](N)O"));
  }

  @Test
  void implicitPlaceLastIsReadTheSameWay() throws Exception {
    // N, H, O clockwise from C equals N, O, H anticlockwise: "21 22 23 0" is the mirror image.
    assertThat(key("21 22 23 0", "R"))
        .as("methyl, amine, hydroxyl, implicit H, clockwise")
        .isEqualTo(key("C[C@@H](N)O"));
  }

  @Test
  void drawnHydrogenTakesItsBondsPlace() throws Exception {
    String hydrogen = "<n id=\"14\" p=\"110 110\" Element=\"1\"/><b id=\"24\" B=\"10\" E=\"14\"/>";
    assertThat(key("21 22 24 23", "S", hydrogen))
        .as(
            "four drawn bonds, the H where the implicit place was; the label S would give the mirror")
        .isEqualTo(key("C[C@H](N)O"));
  }

  @Test
  void orderingWinsOverTheLabel() throws Exception {
    // The label only says the centre is defined; the ordering does not depend on CIP ranks, which
    // change when a substituent is attached elsewhere in the fragment after ChemDraw wrote it.
    assertThat(key("21 22 0 23", "S"))
        .as("same ordering, other label")
        .isEqualTo(key("C[C@H](N)O"));
  }

  @Test
  void unlabelledCentreStaysUndefined() throws Exception {
    assertThat(key("21 22 0 23", "N"))
        .as("ChemDraw's 'None' label: the stored ordering alone defines nothing")
        .isEqualTo(key("CC(N)O"));
  }
}
