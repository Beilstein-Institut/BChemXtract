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
 * Centres whose configuration comes from ChemDraw's stored R/S read it from the stored bond
 * ordering, not from a CIP ranking of the centre on its own.
 */
class StoredBondOrderingStereoTest {

  /**
   * A cyclic hexasaccharide (BJOC Nokami, m29726331-i1) whose repeating units differ only through
   * the neighbouring centres. Ranked on its own, a centre can get the opposite priority order from
   * the one ChemDraw used with all centres present, which inverted it. Where these centres carry a
   * wedge that CDK's symmetry check rejects, the wedge agrees with the stored bond ordering.
   */
  @Test
  void cyclicOligosaccharideTakesTheStoredConfiguration() throws Exception {
    InputStream in =
        StoredBondOrderingStereoTest.class.getResourceAsStream("/cheminf/bugs/m29726331-i1.cdx");
    assertThat(in).as("fixture must be on the classpath").isNotNull();
    CDDocument document = CDXReader.readDocument(in);
    assertThat(document).as("document must parse").isNotNull();
    List<BCXSubstance> substances =
        new SubstanceXtractor(SilentChemObjectBuilder.getInstance())
            .xtractUnique(document, new BCXSubstanceInfo(), false);

    assertThat(substances)
        .extracting(BCXSubstance::getInchiKey)
        .as(
            "the hexasaccharide with every centre as ChemDraw stored it, and the second structure in the file")
        .containsExactlyInAnyOrder("DQCWMXFWTUGTBJ-CLPVNTSXSA-N", "HOBGMQJDWZBQQV-XCFTYXHVSA-N");
  }
}
