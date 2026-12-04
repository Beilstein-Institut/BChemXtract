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

import io.github.dan2097.jnainchi.InchiKeyOutput;
import io.github.dan2097.jnainchi.InchiKeyStatus;
import io.github.dan2097.jnainchi.JnaInchi;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.openscience.cdk.exception.CDKException;
import org.openscience.cdk.graph.Cycles;
import org.openscience.cdk.inchi.InChIGenerator;
import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IBond;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Removes the double-bond configurations the InChI library reads for the biaryl bonds of large
 * conjugated macrocycles.
 *
 * <p>Around a fully conjugated macrocycle, such as a cycloparaphenylene, the InChI library finds an
 * alternating path and treats the single bonds that join one ring to the next as possible double
 * bonds. It then reads cis or trans for each of them from the 2D drawing. The configuration does
 * not exist in the molecule and depends on how the macrocycle was drawn: a flat ring, a perspective
 * tube and a stock layout give different InChIKeys for the same compound. The SMILES, written from
 * CDK's stereo elements, has none of these configurations.
 *
 * <p>An entry of the InChI {@code /b} layer is removed when its bond
 *
 * <ul>
 *   <li>is a single bond in the structure,
 *   <li>is not in a ring of up to {@value #SMALL_RING} atoms, while both its atoms are, and
 *   <li>has a smallest ring of at least {@value #MIN_MACROCYCLE} atoms through it.
 * </ul>
 *
 * <p>Smaller rings fix the geometry of such a bond, so the configuration read there is the same for
 * every drawing and stays: the direct pyrrole bond of a corrole (15-ring), porphyrinoid bonds
 * (16-ring), triazole macrocycles (12-ring) and biaryl bonds in 8-membered rings such as
 * tetraphenylene. The meso bonds of a porphyrin do not qualify, because the meso carbon is in no
 * small ring.
 */
final class MacrocycleBondStereo {

  private static final Logger LOGGER = LoggerFactory.getLogger(MacrocycleBondStereo.class);

  /** Rings up to this size count as the rings a biaryl bond joins. */
  static final int SMALL_RING = 7;

  /** Smallest ring through a bond for its configuration to depend on the drawing. */
  static final int MIN_MACROCYCLE = 17;

  private static final Pattern DOUBLE_BOND_LAYER = Pattern.compile("/b([^/]*)");
  private static final Pattern ENTRY = Pattern.compile("(\\d+)-(\\d+)[-+?u]");
  private static final Pattern NUMBERING = Pattern.compile("/N:([^/]*)");

  private MacrocycleBondStereo() {}

  /**
   * Returns the InChI without the {@code /b} entries for biaryl bonds of large macrocycles, or the
   * InChI unchanged when it has none.
   *
   * @param atomContainer the structure the InChI was generated from
   * @param inchi the InChI the library generated
   * @param auxInfo its AuxInfo, which maps InChI atom numbers back to the structure
   * @return the InChI without those entries
   */
  static String withoutMacrocycleBondStereo(
      IAtomContainer atomContainer, String inchi, String auxInfo) {
    if (inchi == null || auxInfo == null) {
      return inchi;
    }
    Matcher layer = DOUBLE_BOND_LAYER.matcher(inchi);
    if (!layer.find()) {
      return inchi;
    }
    List<int[]> numbering = numbering(auxInfo);
    String[] components = layer.group(1).split(";", -1);
    Set<IAtom> smallRingAtoms = new HashSet<>();
    Set<IBond> smallRingBonds = new HashSet<>();
    try {
      for (IAtomContainer ring :
          Cycles.all(SMALL_RING).find(atomContainer).toRingSet().atomContainers()) {
        ring.atoms().forEach(smallRingAtoms::add);
        ring.bonds().forEach(smallRingBonds::add);
      }
    } catch (CDKException e) {
      LOGGER.debug("Small rings not found, InChI double-bond layer kept", e);
      return inchi;
    }
    boolean removed = false;
    for (int c = 0; c < components.length && c < numbering.size(); c++) {
      if (components[c].isEmpty()) {
        continue;
      }
      List<String> kept = new ArrayList<>();
      for (String entry : components[c].split(",")) {
        IBond bond = bondOf(atomContainer, numbering.get(c), entry);
        if (bond != null
            && bond.getOrder() == IBond.Order.SINGLE
            && !smallRingBonds.contains(bond)
            && smallRingAtoms.contains(bond.getBegin())
            && smallRingAtoms.contains(bond.getEnd())
            && smallestRingThrough(atomContainer, bond) >= MIN_MACROCYCLE) {
          removed = true;
        } else {
          kept.add(entry);
        }
      }
      components[c] = String.join(",", kept);
    }
    if (!removed) {
      return inchi;
    }
    String entries = String.join(";", components);
    String replacement = entries.replace(";", "").isEmpty() ? "" : "/b" + entries;
    return inchi.substring(0, layer.start()) + replacement + inchi.substring(layer.end());
  }

  /** The bond an entry such as {@code 43-41-} names, or {@code null}. */
  private static IBond bondOf(IAtomContainer atomContainer, int[] numbering, String entry) {
    Matcher m = ENTRY.matcher(entry);
    if (!m.matches()) {
      return null;
    }
    int first;
    int second;
    try {
      first = Integer.parseInt(m.group(1));
      second = Integer.parseInt(m.group(2));
    } catch (NumberFormatException e) {
      return null;
    }
    if (first >= numbering.length || second >= numbering.length) {
      return null;
    }
    return atomContainer.getBond(
        atomContainer.getAtom(numbering[first]), atomContainer.getAtom(numbering[second]));
  }

  /**
   * Per component, the structure's atom index for each InChI atom number, read from the AuxInfo
   * {@code /N} layer. Index 0 is unused.
   */
  private static List<int[]> numbering(String auxInfo) {
    List<int[]> components = new ArrayList<>();
    Matcher m = NUMBERING.matcher(auxInfo);
    if (!m.find()) {
      return components;
    }
    try {
      for (String component : m.group(1).split(";")) {
        String[] numbers = component.split(",");
        int[] indices = new int[numbers.length + 1];
        for (int i = 0; i < numbers.length; i++) {
          indices[i + 1] = Integer.parseInt(numbers[i]) - 1;
        }
        components.add(indices);
      }
    } catch (NumberFormatException e) {
      // Malformed AuxInfo: keep the InChI as generated.
      return new ArrayList<>();
    }
    return components;
  }

  /** Atom count of the smallest ring through the bond, or 0 when it is in no ring. */
  private static int smallestRingThrough(IAtomContainer atomContainer, IBond bond) {
    IAtom start = bond.getBegin();
    IAtom end = bond.getEnd();
    Map<IAtom, Integer> distance = new HashMap<>();
    Deque<IAtom> queue = new ArrayDeque<>();
    distance.put(start, 0);
    queue.add(start);
    while (!queue.isEmpty()) {
      IAtom atom = queue.poll();
      for (IBond next : atomContainer.getConnectedBondsList(atom)) {
        IAtom neighbour = next.getOther(atom);
        if (next == bond || distance.containsKey(neighbour)) {
          continue;
        }
        distance.put(neighbour, distance.get(atom) + 1);
        if (neighbour.equals(end)) {
          return distance.get(neighbour) + 1;
        }
        queue.add(neighbour);
      }
    }
    return 0;
  }

  /** An {@link InChIGenerator} whose InChI and InChIKey leave out those configurations. */
  static final class Generator extends InChIGenerator {

    private final String inchi;
    private String inchiKey;

    Generator(IAtomContainer atomContainer, String options, boolean ignoreAromaticBonds)
        throws CDKException {
      super(atomContainer, options, ignoreAromaticBonds);
      inchi = withoutMacrocycleBondStereo(atomContainer, super.getInchi(), super.getAuxInfo());
    }

    @Override
    public String getInchi() {
      return inchi;
    }

    @Override
    public String getInchiKey() throws CDKException {
      if (inchi == null || inchi.equals(super.getInchi())) {
        return super.getInchiKey();
      }
      if (inchiKey == null) {
        InchiKeyOutput key = JnaInchi.inchiToInchiKey(inchi);
        if (key.getStatus() != InchiKeyStatus.OK) {
          throw new CDKException("InChIKey generation failed: " + key.getStatus());
        }
        inchiKey = key.getInchiKey();
      }
      return inchiKey;
    }
  }
}
