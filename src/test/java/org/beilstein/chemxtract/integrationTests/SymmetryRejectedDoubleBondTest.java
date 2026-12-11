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
 * The exocyclic C=C of this 9-benzylidene-10-benzyl-9,10-dihydroanthracene is stereogenic only
 * because C10 is a stereocentre: the two benzo rings at C9 are otherwise equal. CDK's symmetry
 * check rejects the double bond, so the SMILES had no configuration for it, while the InChI read
 * /b30-19- from the drawing. The SMILES now carries the bond, and the InChIKey stays the same.
 */
class SymmetryRejectedDoubleBondTest {

  @Test
  void smilesKeepsTheDrawnDoubleBondTheInchiReads() throws Exception {
    InputStream in =
        SymmetryRejectedDoubleBondTest.class.getResourceAsStream("/cheminf/bugs/m43775879-i4.cdx");
    assertThat(in).as("fixture must be on the classpath").isNotNull();
    CDDocument document = CDXReader.readDocument(in);
    assertThat(document).as("document must parse").isNotNull();
    List<BCXSubstance> substances =
        new SubstanceXtractor(SilentChemObjectBuilder.getInstance())
            .xtractUnique(document, new BCXSubstanceInfo(), false);

    BCXSubstance alkene =
        substances.stream()
            .filter(substance -> substance.getInchiKey().startsWith("FIKFPDYQSPPESD-"))
            .findFirst()
            .orElseThrow();
    assertThat(alkene.getInchiKey())
        .as("the InChI keeps the Z double bond and the centre")
        .isEqualTo("FIKFPDYQSPPESD-OYBLHVSXSA-N");
    assertThat(alkene.getSmiles())
        .as("the SMILES carries the double bond the InChI reads")
        .isEqualTo(
            "CC(C)(C)C1=CC=C(C=C1)/C(/[H])=C\\2/C3=C(C=CC=C3)[C@]([H])"
                + "(C([H])([H])C4=CC(=C(C(=C4)OC)OC)OC)C5=C2C=CC=C5");
  }
}
