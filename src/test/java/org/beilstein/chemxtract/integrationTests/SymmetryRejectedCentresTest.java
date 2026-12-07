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
import java.util.List;
import org.beilstein.chemxtract.cdx.CDDocument;
import org.beilstein.chemxtract.cdx.reader.CDXReader;
import org.beilstein.chemxtract.model.BCXSubstance;
import org.beilstein.chemxtract.model.BCXSubstanceInfo;
import org.beilstein.chemxtract.xtractor.SubstanceXtractor;
import org.junit.jupiter.api.Test;
import org.openscience.cdk.silent.SilentChemObjectBuilder;

/**
 * CDK's stereo factory drops wedged centres it ranks only as potentially stereogenic, such as the
 * ring-fusion carbons of a decalin. They are recovered when the CIP labeller ranks them, unless
 * they sit at the bridgehead of a small cage drawn in perspective.
 */
class SymmetryRejectedCentresTest {

  @Test
  void wedgedDecalinJunctionsReachTheSmiles() throws Exception {
    List<BCXSubstance> substances = substances("/cheminf/bugs/m29143079-i32.cdx");

    assertThat(
            smilesOf(
                substances, "InChI=1S/C10H17Cl/c11-10-7-3-1-5-9(10)6-2-4-8-10/h9H,1-8H2/t9-,10+"))
        .as("both ring-fusion carbons of the first decalin carry the drawn configuration")
        .isEqualTo("C1CC[C@]2(CCCC[C@]2([H])C1)Cl");
    assertThat(
            smilesOf(
                substances, "InChI=1S/C10H17Cl/c11-10-7-3-1-5-9(10)6-2-4-8-10/h9H,1-8H2/t9-,10-"))
        .as("both ring-fusion carbons of the second decalin carry the drawn configuration")
        .isEqualTo("C1CC[C@@]2(CCCC[C@]2([H])C1)Cl");
  }

  @Test
  void perspectiveWedgesAtACageBridgeheadStayWithoutStereo() throws Exception {
    List<BCXSubstance> substances = substances("/cheminf/bugs/m19747083-6.cdx");

    assertThat(smilesOf(substances, "InChI=1S/C6H9NO2/c8-5(9)6-1-4(2-6)3-7-6/h4,7H,1-3H2,(H,8,9)"))
        .as("the bicyclo[2.1.1]hexane bridgeheads gain no configuration")
        .isEqualTo("C1C2CC1(C(=O)[O-])[NH2+]C2");
  }

  @Test
  void wedgedSpiroCentreReachesTheSmiles() throws Exception {
    List<BCXSubstance> substances = substances("/cheminf/bugs/m36660022-i5.cdx");

    assertThat(
            smilesOf(
                substances,
                "InChI=1S/C47H60NO2P/c1-43(2,3)33-23-31(24-34(27-33)44(4,5)6)37-17-15-29-19-21-47-22-20-30-16-18-38(32-25-35(45(7,8)9)28-36(26-32)46(10,11)12)42(40(30)47)50-51(48(13)14)49-41(37)39(29)47/h15-18,23-28H,19-22H2,1-14H3/t47-/m1/s1"))
        .as("the spiro carbon carries the drawn configuration")
        .isEqualTo(
            "CC(C)(C)C1=CC(=CC(=C1)C2=CC=C3CC[C@]45CCC6=CC=C(C7=CC(=CC(=C7)C(C)(C)C)C(C)(C)C)C(=C64)OP(N(C)C)OC2=C35)C(C)(C)C");
  }

  /**
   * The cis-fused glycolurils of a cucurbituril-type host get no CIP descriptor, so they are not
   * recovered for the SMILES. The InChI still reads their wedges.
   */
  @Test
  void unrankedGlycolurilFusionsKeepTheirInchiStereo() throws Exception {
    List<BCXSubstance> substances = substances("/cheminf/bugs/m35953830-i1.cdx");

    assertThat(substances)
        .extracting(BCXSubstance::getInchi)
        .as("the glycoluril methines keep their configuration in the InChI")
        .contains(
            "InChI=1S/C30H36N16O10/c1-27-29(3)43-11-55-12-44(29)24(52)40(27)8-36-17-15-31(19(47)35(17)7-39(27)23(43)51)5-33-16-18-37(21(33)49)9-41-25(53)45-13-56-14-46-26(54)42(28(41,2)30(45,46)4)10-38(18)22(50)34(16)6-32(15)20(36)48/h15-18H,5-14H2,1-4H3/t15-,16+,17+,18-,27-,28+,29+,30-");
  }

  private static String smilesOf(List<BCXSubstance> substances, String inchi) {
    List<BCXSubstance> matches =
        substances.stream().filter(s -> inchi.equals(s.getInchi())).toList();
    assertThat(matches).as("one substance with InChI %s", inchi).hasSize(1);
    return matches.getFirst().getSmiles();
  }

  private static List<BCXSubstance> substances(String resource) throws Exception {
    InputStream in = SymmetryRejectedCentresTest.class.getResourceAsStream(resource);
    assertThat(in).as("fixture must be on the classpath").isNotNull();
    CDDocument document = CDXReader.readDocument(in);
    assertThat(document).as("document must parse").isNotNull();
    return new SubstanceXtractor(SilentChemObjectBuilder.getInstance())
        .xtractUnique(document, new BCXSubstanceInfo(), false);
  }
}
