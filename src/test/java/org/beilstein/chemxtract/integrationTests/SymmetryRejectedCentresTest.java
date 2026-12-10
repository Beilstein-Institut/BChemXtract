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
import org.openscience.cdk.inchi.InChIGeneratorFactory;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.silent.SilentChemObjectBuilder;
import org.openscience.cdk.smiles.SmilesParser;

/**
 * CDK's stereo factory drops wedged centres it ranks only as potentially stereogenic, such as the
 * ring-fusion carbons of a decalin. They are recovered when the CIP labeller ranks them or the
 * InChI depends on them, unless they sit at the bridgehead of a small cage drawn in perspective.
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
   * The cis-fused glycolurils of a cucurbituril-type host get no CIP descriptor. The InChI depends
   * on them, so they are recovered for the SMILES and the InChI alike.
   */
  @Test
  void unrankedGlycolurilFusionsKeepTheirStereo() throws Exception {
    List<BCXSubstance> substances = substances("/cheminf/bugs/m35953830-i1.cdx");

    assertThat(
            smilesOf(
                substances,
                "InChI=1S/C30H36N16O10/c1-27-29(3)43-11-55-12-44(29)24(52)40(27)8-36-17-15-31(19(47)35(17)7-39(27)23(43)51)5-33-16-18-37(21(33)49)9-41-25(53)45-13-56-14-46-26(54)42(28(41,2)30(45,46)4)10-38(18)22(50)34(16)6-32(15)20(36)48/h15-18H,5-14H2,1-4H3/t15-,16+,17+,18-,27-,28+,29+,30-"))
        .as("the glycoluril methines and quaternary carbons carry the drawn configuration")
        .isEqualTo(
            "C[C@]12[C@]3(C)N4COCN3C(=O)N2CN5[C@]6([H])[C@@]7([H])N(CN8[C@@]9([H])[C@@]%10([H])N(CN%11C(=O)N%12COCN%13C(=O)N(CN%10C(=O)N9CN7C5=O)[C@]%11(C)[C@@]%12%13C)C8=O)C(=O)N6CN1C4=O");
    assertSmilesGivesTheInchi(
        substances,
        "InChI=1S/C30H36N16O10/c1-27-29(3)43-11-55-12-44(29)24(52)40(27)8-36-17-15-31(19(47)35(17)7-39(27)23(43)51)5-33-16-18-37(21(33)49)9-41-25(53)45-13-56-14-46-26(54)42(28(41,2)30(45,46)4)10-38(18)22(50)34(16)6-32(15)20(36)48/h15-18H,5-14H2,1-4H3/t15-,16+,17+,18-,27-,28+,29+,30-");
  }

  /**
   * In a cycloparaphenylene precursor the CIP labeller runs out of its work budget on the
   * cyclohexadiene carbons. The InChI depends on three of them, so they are kept.
   */
  @Test
  void centresBeyondTheLabellersBudgetKeepTheirStereo() throws Exception {
    List<BCXSubstance> substances = substances("/cheminf/bugs/m5445236-i10.cdx");
    String inchi =
        "InChI=1S/C54H49BrO6/c1-56-49-27-31-51(58-3,32-28-49)44-23-25-45(26-24-44)52(59-4)33-29-50(57-2,30-34-52)43-17-9-39(10-18-43)41-13-21-47(22-14-41)54(61-6)36-35-53(60-5,37-48(54)55)46-19-11-40(12-20-46)38-7-15-42(49)16-8-38/h7-37H,1-6H3/t49-,50?,51?,52-,53?,54-/m1/s1";

    assertThat(smilesOf(substances, inchi))
        .as("the three cyclohexadiene carbons the InChI defines carry their configuration")
        .isEqualTo(
            "CO[C@]12C=CC(C=C1)(C3=CC=C(C=C3)[C@]4(C=CC(C=C4)(C5=CC=C(C=C5)C6=CC=C(C=C6)[C@@]7(C=CC(C=C7Br)(C8=CC=C(C=C8)C9=CC=C2C=C9)OC)OC)OC)OC)OC");
    assertSmilesGivesTheInchi(substances, inchi);
  }

  /** A wedged centre with two identical ring branches is no stereocentre for the InChI either. */
  @Test
  void wedgedCyclohexylMethineStaysWithoutStereo() throws Exception {
    List<BCXSubstance> substances = substances("/integrationTests/reaction.cdx");

    assertThat(
            smilesOf(
                substances,
                "InChI=1S/C17H23NO/c1-17(12-13-8-4-3-5-9-13)14-10-6-7-11-15(14)18(2)16(17)19/h6-7,10-11,13H,3-5,8-9,12H2,1-2H3"))
        .as("the cyclohexyl carbon gains no configuration")
        .isEqualTo("CC1(CC2CCCCC2)C3=C(C=CC=C3)N(C)C1=O");
  }

  /** The SMILES and the InChI carry the same stereo: the SMILES read back gives the InChI. */
  private static void assertSmilesGivesTheInchi(List<BCXSubstance> substances, String inchi)
      throws Exception {
    IAtomContainer parsed =
        new SmilesParser(SilentChemObjectBuilder.getInstance())
            .parseSmiles(smilesOf(substances, inchi));
    assertThat(
            InChIGeneratorFactory.getInstance()
                .getInChIGenerator(parsed, " Polymers NPZz")
                .getInchi())
        .as("the InChI of the SMILES")
        .isEqualTo(inchi);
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
