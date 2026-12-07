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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.openscience.cdk.exception.Intractable;
import org.openscience.cdk.graph.Cycles;
import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;

/**
 * Recognises bridgeheads of small bridged ring systems (norbornane, bicyclo[2.1.1]hexane,
 * adamantane and the like). Chemists draw such cages in perspective, with wedges that show depth,
 * not configuration, so a wedge at their bridgeheads is no evidence of a stereocentre.
 */
final class SmallCage {

  /** Largest ring, in atoms, that still counts as part of a small cage. */
  private static final int MAX_RING = 8;

  private SmallCage() {}

  /**
   * Returns the simple cycles of at most {@value #MAX_RING} atoms, each as atom indices without the
   * repeated closing atom, or {@code null} when there are too many to enumerate.
   *
   * @param container the structure
   * @return the cycles, or {@code null}
   */
  static int[][] cycles(IAtomContainer container) {
    try {
      int[][] paths = Cycles.all(MAX_RING).find(container).paths();
      int[][] cycles = new int[paths.length][];
      for (int i = 0; i < paths.length; i++) {
        cycles[i] = Arrays.copyOf(paths[i], paths[i].length - 1);
      }
      return cycles;
    } catch (Intractable e) {
      return null;
    }
  }

  /**
   * Whether {@code atom} is a bridgehead of a bicycle whose three rings have at most {@value
   * #MAX_RING} atoms: two of the given cycles contain it and share a path of bonds that ends at it,
   * and each of the three bridges between the bridgeheads holds at least one atom. A fused
   * junction, where one bridge is a bare bond, is not a bridgehead.
   *
   * @param container the structure
   * @param atom the atom to test
   * @param cycles the result of {@link #cycles}; {@code null} (intractable) counts as a cage
   * @return whether the atom is a bridgehead of a small cage
   */
  static boolean isBridgehead(IAtomContainer container, IAtom atom, int[][] cycles) {
    if (cycles == null) {
      return true;
    }
    int index = container.indexOf(atom);
    List<int[]> through = new ArrayList<>();
    for (int[] cycle : cycles) {
      if (Arrays.stream(cycle).anyMatch(member -> member == index)) {
        through.add(cycle);
      }
    }
    for (int i = 0; i < through.size(); i++) {
      Set<Long> edgesOfI = edges(through.get(i));
      for (int j = i + 1; j < through.size(); j++) {
        Set<Long> shared = new HashSet<>(edgesOfI);
        shared.retainAll(edges(through.get(j)));
        int s = shared.size();
        int r1 = through.get(i).length;
        int r2 = through.get(j).length;
        boolean everyBridgeHasAnAtom = s >= 2 && r1 - s >= 2 && r2 - s >= 2;
        // the rings meet only along the shared path (s + 1 atoms), so their other bridges and the
        // shared one form a third ring
        boolean meetOnlyOnThePath = commonAtoms(through.get(i), through.get(j)) == s + 1;
        if (everyBridgeHasAnAtom
            && meetOnlyOnThePath
            && isPathEndingAt(shared, index)
            && r1 + r2 - 2 * s <= MAX_RING) {
          return true;
        }
      }
    }
    return false;
  }

  /** The shared bonds form one path (exactly two ends) and {@code index} is one of its ends. */
  private static boolean isPathEndingAt(Set<Long> edges, int index) {
    Map<Integer, Integer> degree = new HashMap<>();
    for (long edge : edges) {
      degree.merge((int) (edge >> 20), 1, Integer::sum);
      degree.merge((int) (edge & 0xFFFFF), 1, Integer::sum);
    }
    long ends = degree.values().stream().filter(d -> d == 1).count();
    return ends == 2 && degree.getOrDefault(index, 0) == 1;
  }

  private static long commonAtoms(int[] a, int[] b) {
    return Arrays.stream(a).filter(x -> Arrays.stream(b).anyMatch(y -> y == x)).count();
  }

  private static Set<Long> edges(int[] cycle) {
    Set<Long> edges = new HashSet<>();
    for (int i = 0; i < cycle.length; i++) {
      int u = cycle[i];
      int v = cycle[(i + 1) % cycle.length];
      edges.add(((long) Math.min(u, v) << 20) | Math.max(u, v));
    }
    return edges;
  }
}
