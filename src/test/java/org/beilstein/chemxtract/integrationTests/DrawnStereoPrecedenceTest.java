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

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import org.beilstein.chemxtract.cdx.CDBond;
import org.beilstein.chemxtract.cdx.CDDocument;
import org.beilstein.chemxtract.cdx.CDFragment;
import org.beilstein.chemxtract.cdx.CDPage;
import org.beilstein.chemxtract.cdx.CDVisitor;
import org.beilstein.chemxtract.cdx.datatypes.CDBondDisplay;
import org.beilstein.chemxtract.cdx.reader.CDXMLReader;
import org.beilstein.chemxtract.cdx.reader.CDXReader;
import org.beilstein.chemxtract.model.BCXSubstance;
import org.beilstein.chemxtract.model.BCXSubstanceInfo;
import org.beilstein.chemxtract.xtractor.SubstanceXtractor;
import org.junit.jupiter.api.Test;
import org.openscience.cdk.silent.SilentChemObjectBuilder;

/**
 * The drawn wedges decide a centre, as ChemDraw's own CIP labels do. One centre per structure came
 * out inverted: ChemDraw's stored label, RDKit, ChemScanner and Open Babel agree on the
 * configuration expected here, which is not taken from BChemXtract.
 */
class DrawnStereoPrecedenceTest {

  /**
   * At a ring fusion drawn in perspective, two bold bonds meet a real wedge. A bold bond was read
   * as a second wedge from the fusion carbon and inverted it; next to a real wedge it is now a
   * perspective edge.
   */
  @Test
  void boldPerspectiveBondsDoNotInvertAWedgedCentre() throws Exception {
    List<String> keys = inchiKeys("/cheminf/bugs/m25422595-i8.cdx");

    assertThat(keys)
        .as("each structure has the configuration ChemDraw labels")
        .contains(
            "BWMFRQKICHXLSH-FIRPSQKQSA-N",
            "GMCKLNZBDZBXCT-SJJKWINZSA-N",
            "HXDKFEOELJSYQO-WYIVGMSFSA-N",
            "LDIOLFBUTYGFNW-SJJKWINZSA-N",
            "ONEJFAKXFPBWBF-YNFYBLCGSA-N",
            "SHKUUMLOLTXIJX-YMMGPHOHSA-N",
            "YSUPXSXURADMDO-MOIDVZEBSA-N",
            "ZNXDVCGREHMNKV-XVEOUWLGSA-N");
    assertThat(keys)
        .as("no structure keeps the fusion carbon inverted by a bold bond")
        .doesNotContain(
            "BWMFRQKICHXLSH-SGJBMYIASA-N",
            "GMCKLNZBDZBXCT-NRWYEAIWSA-N",
            "HXDKFEOELJSYQO-GPWZLMPVSA-N",
            "LDIOLFBUTYGFNW-NRWYEAIWSA-N",
            "ONEJFAKXFPBWBF-CPDINLDASA-N",
            "SHKUUMLOLTXIJX-BETSAUPYSA-N",
            "YSUPXSXURADMDO-AUNJKCNLSA-N",
            "ZNXDVCGREHMNKV-GDVRDXLVSA-N");
  }

  /**
   * A chair is read from its shape, and every bond at its ring atoms counts as plain, so neither a
   * bold ring edge nor a wedge at a ring carbon is read as a stereo mark there. The chair of {@code
   * bond_up_SRSSR.cdx} gets a bold edge from C2 to C3 and a hashed wedge from C2 to its oxygen,
   * which on its own would invert C2.
   */
  @Test
  void boldBondAndWedgeAtAChairCarbonKeepTheChairReading() throws Exception {
    CDDocument document = document("/integrationTests/sugars/bond_up_SRSSR.cdx");
    List<CDFragment> fragments = new ArrayList<>();
    CDVisitor collector =
        new CDVisitor() {
          @Override
          public void visitFragment(CDFragment fragment) {
            fragments.add(fragment);
          }
        };
    for (CDPage page : document.getPages()) {
      page.accept(collector);
    }
    assertThat(fragments).as("one chair").hasSize(1);
    List<CDBond> bonds = fragments.getFirst().getBonds();
    CDBond ringEdge = bonds.get(1);
    CDBond toOxygen = bonds.get(8);
    assertThat(ringEdge.getBegin())
        .as("both bonds start at the same ring carbon")
        .isSameAs(toOxygen.getBegin());
    ringEdge.setBondDisplay(CDBondDisplay.Bold);
    toOxygen.setBondDisplay(CDBondDisplay.WedgedHashBegin);

    assertThat(inchiKeys(document))
        .as("the chair reading of the plain fixture")
        .containsExactly("WQZGKKKJIJFFOK-DVKNGEFBSA-N");
  }

  /**
   * ChemDraw's furanose template draws the front edge of a Haworth ring bold, with the two edges
   * beside it wedged and tapering into C1 and C4. Those wedges are perspective, like the bold edge;
   * kept as wedges, the InChI read a configuration at the anomeric carbon that its wavy bond leaves
   * open, and the InChI disagreed with the SMILES.
   */
  @Test
  void wedgedHaworthRingEdgesAreReadAsPerspective() throws Exception {
    List<BCXSubstance> furanoses =
        substances(document("/cheminf/bugs/m42724826-1.cdx")).stream()
            .filter(substance -> substance.getInchiKey().startsWith("AVVWPBAENSWJCB-"))
            .toList();

    assertThat(furanoses).as("one furanose").hasSize(1);
    assertThat(furanoses.getFirst().getInchi())
        .as("the anomeric carbon with the wavy bond stays undefined, as in the SMILES")
        .isEqualTo(
            "InChI=1S/C6H12O6/c7-1-2(8)5-3(9)4(10)6(11)12-5/h2-11H,1H2/t2-,3-,4-,5+,6?/m1/s1");
  }

  /**
   * The InChI library reads wedges itself. A wavy bond drawn to a wedged centre voids that centre
   * in the SMILES; the InChI must not read it from the wedge either.
   */
  @Test
  void wavyBondEndingAtAWedgedCentreVoidsItInTheInchi() throws Exception {
    InputStream in =
        DrawnStereoPrecedenceTest.class.getResourceAsStream(
            "/cheminf/bugs/wavy-ends-at-wedged-centre.cdxml");
    assertThat(in).as("fixture must be on the classpath").isNotNull();
    CDDocument document = CDXMLReader.readDocument(in);
    assertThat(document).as("document must parse").isNotNull();

    List<BCXSubstance> substances = substances(document);

    assertThat(substances).as("one structure").hasSize(1);
    assertThat(substances.getFirst().getInchi())
        .as("no configuration at the centre, as in the SMILES")
        .isEqualTo("InChI=1S/CHBrClF/c2-1(3)4/h1H");
  }

  /**
   * An adamantyl group drawn in perspective has wedges at its bridgeheads. CDK makes no stereo
   * element there, and the InChI no longer reads a partial configuration from those wedges.
   */
  @Test
  void perspectiveWedgesOnAnAdamantaneGiveNoInchiStereo() throws Exception {
    List<BCXSubstance> adamantyl =
        substances(document("/cheminf/bugs/m23047759-i14.cdx")).stream()
            .filter(s -> s.getInchi().startsWith("InChI=1S/C26H36O5/"))
            .toList();

    assertThat(adamantyl).as("one adamantyl malonate").hasSize(1);
    assertThat(adamantyl.getFirst().getInchi())
        .as("no configuration the drawing does not define")
        .isEqualTo(
            "InChI=1S/C26H36O5/c1-4-30-24(27)23(25(28)31-5-2)22(20-6-8-21(29-3)9-7-20)16-26-13-17-10-18(14-26)12-19(11-17)15-26/h6-9,17-19,22-23H,4-5,10-16H2,1-3H3");
  }

  private List<String> inchiKeys(String resource) throws Exception {
    return inchiKeys(document(resource));
  }

  private CDDocument document(String resource) throws Exception {
    InputStream in = DrawnStereoPrecedenceTest.class.getResourceAsStream(resource);
    assertThat(in).as("fixture must be on the classpath").isNotNull();
    CDDocument document = CDXReader.readDocument(in);
    assertThat(document).as("document must parse").isNotNull();
    return document;
  }

  private List<String> inchiKeys(CDDocument document) {
    return substances(document).stream().map(BCXSubstance::getInchiKey).toList();
  }

  private List<BCXSubstance> substances(CDDocument document) {
    return new SubstanceXtractor(SilentChemObjectBuilder.getInstance())
        .xtractUnique(document, new BCXSubstanceInfo(), false);
  }
}
