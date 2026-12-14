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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.openscience.cdk.aromaticity.Aromaticity;
import org.openscience.cdk.aromaticity.ElectronDonation;
import org.openscience.cdk.exception.CDKException;
import org.openscience.cdk.graph.Cycles;
import org.openscience.cdk.graph.GraphUtil;
import org.openscience.cdk.graph.invariant.Canon;
import org.openscience.cdk.graph.invariant.CanonOpts;
import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IStereoElement;
import org.openscience.cdk.interfaces.ITetrahedralChirality;
import org.openscience.cdk.isomorphism.AtomMatcher;
import org.openscience.cdk.isomorphism.BondMatcher;
import org.openscience.cdk.isomorphism.VentoFoggia;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Finds tetrahedral centres whose mirror image is the same molecule, so that no CIP descriptor can
 * exist for them.
 *
 * <p>A centre is redundant when some automorphism of the structure, keeping every other stereo
 * element as it is, maps the molecule with this one centre inverted onto the original (the
 * flip-and-test method suggested by the centres author in SiMolecule/centres#19). The CIP labeller
 * reaches the same answer by proving a tie through every sequence rule, which on symmetric
 * macrocycles takes minutes per centre. Here it costs one automorphism search.
 *
 * <p>The test only answers "redundant" when it found such an automorphism. Containers with other
 * kinds of stereo elements, searches that run past {@value #MAX_AUTOMORPHISMS} automorphisms and
 * structures the canonical labelling cannot handle give no answer, and the caller ranks those
 * centres as before.
 */
final class MirrorSymmetry {

  private static final Logger LOGGER = LoggerFactory.getLogger(MirrorSymmetry.class);

  /** Automorphisms examined before the search gives up on the remaining centres. */
  static final int MAX_AUTOMORPHISMS = 10_000;

  private MirrorSymmetry() {}

  /**
   * Returns the indices of the foci of {@code elements} whose inversion gives back the same
   * molecule, with all other elements kept.
   *
   * @param mol the structure; it is not changed
   * @param elements the stereo elements of the structure, all tetrahedral; otherwise nothing is
   *     returned
   * @return atom indices of the redundant centres, possibly empty
   */
  static Set<Integer> superimposableCentres(
      IAtomContainer mol, List<? extends IStereoElement> elements) {
    return superimposableCentres(mol, elements, MAX_AUTOMORPHISMS);
  }

  /**
   * As {@link #superimposableCentres(IAtomContainer, List)}, examining at most {@code
   * maxAutomorphisms} automorphisms.
   */
  static Set<Integer> superimposableCentres(
      IAtomContainer mol, List<? extends IStereoElement> elements, int maxAutomorphisms) {
    Set<Integer> redundant = new HashSet<>();
    if (elements.isEmpty()
        || !elements.stream().allMatch(ITetrahedralChirality.class::isInstance)) {
      return redundant;
    }
    try {
      long[] symmetry = Canon.symmetry(mol, GraphUtil.toAdjList(mol), CanonOpts.AtomicMass);
      Map<Integer, Centre> centres = new HashMap<>();
      Set<Integer> candidates = new HashSet<>();
      for (IStereoElement<?, ?> element : elements) {
        Centre centre = Centre.of(mol, (ITetrahedralChirality) element);
        centres.put(centre.focus, centre);
        if (centre.hasEquivalentLigands(symmetry)) {
          candidates.add(centre.focus);
        }
      }
      if (candidates.isEmpty()) {
        return redundant; // no two ligands alike: no automorphism can swap them
      }

      IAtomContainer copy = mol.clone();
      copy.setStereoElements(new ArrayList<>()); // the search below checks stereo itself
      try {
        new Aromaticity(ElectronDonation.daylight(), Cycles.or(Cycles.all(), Cycles.all(6)))
            .apply(copy);
      } catch (CDKException e) {
        // Kekulé bonds only: fewer automorphisms, so fewer centres found, never a wrong one
        LOGGER.debug("Mirror test without aromaticity: {}", e.getMessage());
      }

      AtomMatcher sameClass =
          new AtomMatcher() {
            @Override
            public boolean matches(IAtom a, IAtom b) {
              return symmetry[a.getIndex()] == symmetry[b.getIndex()];
            }
          };
      int seen = 0;
      for (int[] map :
          VentoFoggia.findIdentical(copy, sameClass, BondMatcher.forOrder()).matchAll(copy)) {
        if (++seen > maxAutomorphisms) {
          LOGGER.debug("Mirror test stopped after {} automorphisms", maxAutomorphisms);
          break;
        }
        for (Integer focus : candidates) {
          if (!redundant.contains(focus) && map[focus] == focus && preserves(map, centres, focus)) {
            redundant.add(focus);
          }
        }
        if (redundant.size() == candidates.size()) {
          break;
        }
      }
    } catch (CloneNotSupportedException | RuntimeException e) {
      LOGGER.debug("Mirror test skipped: {}", e.getMessage());
    }
    return redundant;
  }

  /**
   * Whether {@code map} carries the structure with the centre at {@code flipped} inverted onto the
   * structure as given: every centre must land on a centre whose configuration agrees.
   */
  private static boolean preserves(int[] map, Map<Integer, Centre> centres, int flipped) {
    for (Centre centre : centres.values()) {
      Centre image = centres.get(map[centre.focus]);
      if (image == null) {
        return false;
      }
      int[] mapped = new int[4];
      for (int i = 0; i < 4; i++) {
        mapped[i] = map[centre.ligands[i]];
      }
      int parity = image.parityOf(mapped);
      if (parity < 0) {
        return false;
      }
      boolean clockwise = centre.clockwise ^ centre.focus == flipped;
      boolean sameSense = clockwise == image.clockwise;
      if (sameSense != (parity == 0)) {
        return false;
      }
    }
    return true;
  }

  /** A tetrahedral centre by atom index; an implicit ligand is the focus itself. */
  private record Centre(int focus, int[] ligands, boolean clockwise) {

    static Centre of(IAtomContainer mol, ITetrahedralChirality element) {
      IAtom[] atoms = element.getLigands();
      int[] ligands = new int[4];
      for (int i = 0; i < 4; i++) {
        ligands[i] = mol.indexOf(atoms[i]);
        if (ligands[i] < 0) {
          throw new IllegalArgumentException("ligand outside the container");
        }
      }
      int focus = mol.indexOf(element.getChiralAtom());
      if (focus < 0) {
        throw new IllegalArgumentException("centre outside the container");
      }
      return new Centre(
          focus, ligands, element.getStereo() == ITetrahedralChirality.Stereo.CLOCKWISE);
    }

    boolean hasEquivalentLigands(long[] symmetry) {
      for (int i = 0; i < 4; i++) {
        for (int j = i + 1; j < 4; j++) {
          if (ligands[i] != focus
              && ligands[j] != focus
              && symmetry[ligands[i]] == symmetry[ligands[j]]) {
            return true;
          }
        }
      }
      return false;
    }

    /**
     * Parity of {@code order} against this centre's ligands: 0 even, 1 odd, -1 if they differ as
     * sets.
     */
    int parityOf(int[] order) {
      int[] perm = new int[4];
      for (int i = 0; i < 4; i++) {
        perm[i] = -1;
        for (int j = 0; j < 4; j++) {
          if (ligands[j] == order[i]) {
            perm[i] = j;
          }
        }
        if (perm[i] < 0) {
          return -1;
        }
      }
      int inversions = 0;
      for (int i = 0; i < 4; i++) {
        for (int j = i + 1; j < 4; j++) {
          if (perm[i] > perm[j]) {
            inversions++;
          }
        }
      }
      return inversions % 2;
    }
  }
}
