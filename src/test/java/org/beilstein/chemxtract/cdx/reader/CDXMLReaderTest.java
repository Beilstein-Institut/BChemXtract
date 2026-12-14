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
package org.beilstein.chemxtract.cdx.reader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.beilstein.chemxtract.cdx.CDAtom;
import org.beilstein.chemxtract.cdx.CDBond;
import org.beilstein.chemxtract.cdx.CDBracket;
import org.beilstein.chemxtract.cdx.CDChemicalProperty;
import org.beilstein.chemxtract.cdx.CDDocument;
import org.beilstein.chemxtract.cdx.CDDocumentUtils;
import org.beilstein.chemxtract.cdx.CDFragment;
import org.beilstein.chemxtract.cdx.CDReactionStep;
import org.beilstein.chemxtract.cdx.CDText;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

public class CDXMLReaderTest {

  @BeforeEach
  public void setUp() throws Exception {}

  @AfterEach
  public void tearDown() throws Exception {}

  @Test
  public void testReadCDXML() throws IOException {
    String fileName = "test_fixture.cdxml";
    InputStream in = CDXMLReaderTest.class.getResourceAsStream("/cdx/reader/" + fileName);
    assertNotNull(in);

    CDDocument document = CDXMLReader.readDocument(in);
    assertNotNull(document);

    List<CDFragment> fragments = CDDocumentUtils.getListOfFragments(document);
    assertThat(fragments.size()).isEqualTo(14);

    List<CDReactionStep> steps = CDDocumentUtils.getListOfReactionSteps(document);
    assertThat(steps.size()).isEqualTo(4);

    Map<String, String> residues = CDDocumentUtils.getResidues(document);
    assertThat(residues.size()).isEqualTo(0);

    List<CDText> texts = CDDocumentUtils.getTexts(document);
    assertThat(texts.size()).isEqualTo(8);

    List<CDBracket> brackets = CDDocumentUtils.getBrackets(document);
    assertThat(brackets.size()).isEqualTo(3);
  }

  @Test
  public void readsAndWritesChemicalPropertyWithSeveralTypes() throws Exception {
    // ChemDraw writes a space-separated list when one property box shows several values.
    String cdxml =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?><CDXML><page id=\"1\">"
            + "<chemicalproperty id=\"2\" ChemicalPropertyType=\"2 3 6\"/>"
            + "</page></CDXML>";

    CDDocument document =
        CDXMLReader.readDocument(new ByteArrayInputStream(cdxml.getBytes(StandardCharsets.UTF_8)));
    assertNotNull(document);
    assertThat(singleChemicalProperty(document).getTypes()).containsExactly(2, 3, 6);

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CDXMLWriter.writeDocument(document, out);
    CDDocument reread = CDXMLReader.readDocument(new ByteArrayInputStream(out.toByteArray()));
    assertThat(singleChemicalProperty(reread).getTypes())
        .as("types survive a CDXML round trip")
        .containsExactly(2, 3, 6);
  }

  private static CDChemicalProperty singleChemicalProperty(CDDocument document) {
    List<CDChemicalProperty> properties = document.getPages().get(0).getChemicalProperties();
    assertThat(properties).hasSize(1);
    return properties.get(0);
  }

  /**
   * ChemDraw stores a stereocentre's bond ordering with object 0 in the place of the implicit
   * hydrogen or lone pair; that place carries the configuration, so the reader keeps it as null.
   */
  @Test
  public void bondOrderingKeepsTheImplicitPosition() throws Exception {
    InputStream in = CDXMLReaderTest.class.getResourceAsStream("/cdx/reader/test_fixture.cdxml");
    assertNotNull(in);
    CDDocument document = CDXMLReader.readDocument(in);
    assertNotNull(document);

    Map<String, Integer> patterns = new TreeMap<>();
    for (CDFragment fragment : CDDocumentUtils.getListOfFragments(document)) {
      for (CDAtom atom : fragment.getAtoms()) {
        List<CDBond> ordering = atom.getBondOrdering();
        if (ordering != null) {
          StringBuilder pattern = new StringBuilder();
          ordering.forEach(bond -> pattern.append(bond == null ? '0' : 'B'));
          patterns.merge(pattern.toString(), 1, Integer::sum);
        }
      }
    }
    assertThat(patterns)
        .as("bond orderings by shape; 0 marks the implicit hydrogen or lone pair")
        .containsExactlyInAnyOrderEntriesOf(Map.of("BB0B", 17, "BBB0", 14, "BBBB", 7));
  }

  private static String centreWithOrdering(String ordering) {
    return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><CDXML><page id=\"1\"><fragment id=\"2\">"
        + "<n id=\"10\" p=\"100 100\" Geometry=\"Tetrahedral\" AS=\"R\" BondOrdering=\""
        + ordering
        + "\"/>"
        + "<n id=\"11\" p=\"120 100\"/><n id=\"12\" p=\"90 115\"/>"
        + "<n id=\"13\" p=\"90 85\" Element=\"8\"/>"
        + "<b id=\"21\" B=\"10\" E=\"11\"/><b id=\"22\" B=\"10\" E=\"12\"/>"
        + "<b id=\"23\" B=\"10\" E=\"13\"/>"
        + "</fragment></page></CDXML>";
  }

  private static CDAtom centre(CDDocument document) {
    return CDDocumentUtils.getListOfFragments(document).get(0).getAtoms().get(0);
  }

  @Test
  public void bondOrderingKeepsItsImplicitPlaceAcrossARoundTrip() throws Exception {
    CDDocument document =
        CDXMLReader.readDocument(
            new ByteArrayInputStream(
                centreWithOrdering("21 22 0 23").getBytes(StandardCharsets.UTF_8)));
    assertNotNull(document);
    assertThat(centre(document).getBondOrdering()).hasSize(4).element(2).isNull();

    ByteArrayOutputStream out = new ByteArrayOutputStream();
    CDXMLWriter.writeDocument(document, out);
    CDDocument reread = CDXMLReader.readDocument(new ByteArrayInputStream(out.toByteArray()));
    List<CDBond> ordering = centre(reread).getBondOrdering();
    assertThat(ordering).as("the 0 survives a CDXML round trip in its place").hasSize(4);
    assertThat(ordering.get(2)).isNull();
    assertThat(ordering.get(3).getEnd().getElementNumber())
        .as("the bond after the implicit place still leads to the oxygen")
        .isEqualTo(8);
  }

  @Test
  public void bondOrderingWithAnUnknownReferenceIsDropped() throws Exception {
    // Read as null, the unknown bond would pass for the implicit hydrogen and give a configuration.
    CDDocument document =
        CDXMLReader.readDocument(
            new ByteArrayInputStream(
                centreWithOrdering("21 22 99 23").getBytes(StandardCharsets.UTF_8)));
    assertNotNull(document);
    assertThat(centre(document).getBondOrdering())
        .as("no ordering instead of a false one")
        .isNull();
  }
}
