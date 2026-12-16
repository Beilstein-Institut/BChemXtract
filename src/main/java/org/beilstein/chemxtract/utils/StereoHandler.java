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
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import javax.vecmath.Point2d;
import org.beilstein.chemxtract.cdx.CDAtom;
import org.beilstein.chemxtract.cdx.CDBond;
import org.beilstein.chemxtract.cdx.datatypes.CDAtomCIPType;
import org.beilstein.chemxtract.cdx.datatypes.CDAtomGeometry;
import org.beilstein.chemxtract.cdx.datatypes.CDBondDisplay;
import org.beilstein.chemxtract.cdx.datatypes.CDColor;
import org.beilstein.chemxtract.cheminf.SugarProjectionDetector;
import org.openscience.cdk.CDKConstants;
import org.openscience.cdk.geometry.GeometryUtil;
import org.openscience.cdk.graph.Cycles;
import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IBond;
import org.openscience.cdk.interfaces.IDoubleBondStereochemistry;
import org.openscience.cdk.interfaces.IDoubleBondStereochemistry.Conformation;
import org.openscience.cdk.interfaces.IStereoElement;
import org.openscience.cdk.interfaces.ITetrahedralChirality;
import org.openscience.cdk.stereo.DoubleBondStereochemistry;
import org.openscience.cdk.stereo.Projection;
import org.openscience.cdk.stereo.StereoElementFactory;
import org.openscience.cdk.stereo.TetrahedralChirality;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Utility class for setting stereochemistry in CDK {@link IAtomContainer} objects.
 *
 * <p>This class provides methods to extract, interpret, and set stereochemical elements, including
 * tetrahedral chirality and bond stereochemistry, based on 2D or 3D coordinates. It handles special
 * cases for sugar projections and adjusts stereochemistry for atoms with duplicate coordinates.
 */
public class StereoHandler {

  private static final Logger LOGGER = LoggerFactory.getLogger(StereoHandler.class);

  /** Spread of z, in ChemDraw points, below which 3D coordinates count as flat. */
  private static final double FLAT_Z_TOLERANCE = 0.01;

  /** CIP descriptors of a tetrahedral stereocentre, including pseudo-asymmetric ones. */
  private static final Set<String> RANKED = Set.of("R", "S", "r", "s");

  private StereoHandler() {
    // utility class, prevent instantiation
  }

  /**
   * Sets stereochemistry elements on the given {@link IAtomContainer} based on the provided mapping
   * between {@link CDAtom}/{@link CDBond} objects and CDK {@link IAtom}/{@link IBond} objects.
   *
   * <p>Stereo is perceived from wedges, from chair, Haworth and Fischer projections, and, where the
   * drawing leaves an atom undefined, from the configuration ChemDraw stored on it. An atom with a
   * wavy bond gets no tetrahedral stereo. A wedged centre that CDK's symmetry check rejects is kept
   * when the CIP labeller ranks it, except at the bridgehead of a small cage. A drawn double bond
   * that the check rejects is kept when the InChI counts it as stereo (see {@link
   * #recoverSymmetryRejectedDoubleBonds}).
   *
   * @param atomContainer the {@link IAtomContainer} to set stereochemistry on
   * @param bondMap mapping of {@link CDBond} to {@link IBond} used to read the drawn bond styles
   * @param atomMap mapping of {@link CDAtom} to {@link IAtom} used for tetrahedral stereochemistry
   */
  public static void setStereo(
      IAtomContainer atomContainer, Map<CDBond, IBond> bondMap, Map<CDAtom, IAtom> atomMap) {
    flattenBoldBondsAtWedgedCentres(bondMap);
    Set<CDAtom> highlightedCentres = flattenHighlightedBoldBonds(bondMap);
    Set<Projection> projections = flattenProjectionRings(atomContainer, bondMap);
    discardIgnoredThreeDimensionalCoordinates(atomContainer, bondMap);
    List<IStereoElement> elements =
        selectFactory(atomContainer)
            .interpretProjections(projections.toArray(Projection[]::new))
            .createAll();
    // Centre by centre: a centre the drawing settled keeps the drawing's reading, and one it left
    // undefined takes ChemDraw's label, whatever was perceived elsewhere in the fragment.
    Set<Object> perceived =
        elements.stream().map(IStereoElement::getFocus).collect(Collectors.toSet());
    // ChemDraw reads a bold bond as a wedge too, so a centre whose only stereo was a highlight
    // carries a label from it.
    Set<IAtom> highlighted =
        highlightedCentres.stream()
            .map(atomMap::get)
            .filter(atom -> atom != null)
            .collect(Collectors.toSet());
    getTetrahedralStereoByCDAtomCIPType(atomContainer, atomMap).stream()
        .filter(element -> !perceived.contains(element.getFocus()))
        .filter(element -> !highlighted.contains(element.getFocus()))
        .forEach(elements::add);
    filterWavyBonds(elements, bondMap);
    Set<IAtom> skip = new HashSet<>(highlighted);
    skip.addAll(atomsAtWavyBonds(bondMap));
    recoverSymmetryRejectedCentres(atomContainer, elements, projections, skip);
    recoverSymmetryRejectedDoubleBonds(atomContainer, elements);
    elements.forEach(atomContainer::addStereoElement);
  }

  /**
   * Adds the wedged centres CDK's symmetry check rejected. With projections to interpret, the
   * factory always checks symmetry, and it drops centres it ranks only as potentially stereogenic:
   * ring-fusion carbons of a decalin, pseudo-asymmetric centres. Such a centre is kept when the CIP
   * labeller, ranking all centres together, gives it R, S, r or s, and it is not a bridgehead of a
   * small cage, where wedges show perspective.
   *
   * <p>A centre the labeller cannot rank is kept when the InChI depends on it (see {@link
   * #inchiStereocentres}): the labeller gives no descriptor to some ring stereo the InChI encodes,
   * such as the cis-fused glycolurils of a cucurbituril-type host, nor to a centre whose ranking
   * runs out of its work budget.
   *
   * @param atomContainer the {@link IAtomContainer} being perceived
   * @param elements the stereo elements found so far; recovered centres are added to it
   * @param projections the projections the factory interprets
   * @param skip atoms that must not become centres here (highlights, atoms at wavy bonds)
   */
  private static void recoverSymmetryRejectedCentres(
      IAtomContainer atomContainer,
      List<IStereoElement> elements,
      Set<Projection> projections,
      Set<IAtom> skip) {
    if (!GeometryUtil.has2DCoordinates(atomContainer)
        || GeometryUtil.has3DCoordinates(atomContainer)) {
      return;
    }
    Set<Object> settled =
        elements.stream().map(IStereoElement::getFocus).collect(Collectors.toSet());
    Set<IAtom> candidates = new HashSet<>();
    for (IBond bond : atomContainer.bonds()) {
      IAtom narrow = narrowEnd(bond);
      if (narrow != null && !settled.contains(narrow) && !skip.contains(narrow)) {
        candidates.add(narrow);
      }
    }
    if (candidates.isEmpty()) {
      return;
    }
    int[][] cycles = SmallCage.cycles(atomContainer);
    List<ITetrahedralChirality> recovered = new ArrayList<>();
    for (IStereoElement<?, ?> element :
        StereoElementFactory.using2DCoordinates(atomContainer)
            .interpretProjections(projections.toArray(Projection[]::new))
            .checkSymmetry(false)
            .createAll()) {
      if (element instanceof ITetrahedralChirality chirality
          && candidates.contains(chirality.getChiralAtom())
          && !SmallCage.isBridgehead(atomContainer, chirality.getChiralAtom(), cycles)) {
        recovered.add(chirality);
      }
    }
    if (recovered.isEmpty()) {
      return;
    }
    List<IStereoElement> all = new ArrayList<>(elements);
    all.addAll(recovered);
    Map<IAtom, String> labels = cipLabels(atomContainer, all);
    List<ITetrahedralChirality> unranked = new ArrayList<>();
    for (ITetrahedralChirality chirality : recovered) {
      if (RANKED.contains(labels.getOrDefault(chirality.getChiralAtom(), ""))) {
        elements.add(chirality);
      } else {
        unranked.add(chirality);
      }
    }
    elements.addAll(inchiStereocentres(atomContainer, elements, unranked));
  }

  /**
   * Returns the centres among {@code unranked} the InChI depends on: leaving one of them out
   * changes the InChI, which then marks the centre undefined or drops a configuration that rests on
   * it. A centre with two identical substituents, such as a gem-dimethyl carbon, leaves it
   * unchanged. The centres left out are those the InChI ignores, so dropping them together leaves
   * it unchanged as well, and the SMILES and the InChI carry the same centres.
   *
   * <p>No centre is kept when the InChI cannot be generated, for example while the fragment still
   * holds R groups, or when the fragment exceeds {@link Definitions#MAX_ATOM_COUNT} atoms and is
   * dropped later anyway. The container's own stereo elements are restored afterwards.
   *
   * @param atomContainer the {@link IAtomContainer} holding the centres
   * @param elements the stereo elements kept so far
   * @param unranked the centres the CIP labeller gave no descriptor
   * @return the centres to keep
   */
  private static List<ITetrahedralChirality> inchiStereocentres(
      IAtomContainer atomContainer,
      List<IStereoElement> elements,
      List<ITetrahedralChirality> unranked) {
    if (unranked.isEmpty() || atomContainer.getAtomCount() > Definitions.MAX_ATOM_COUNT) {
      return List.of();
    }
    List<IStereoElement> saved = new ArrayList<>();
    atomContainer.stereoElements().forEach(saved::add);
    try {
      String reference = inchiWith(atomContainer, elements, unranked, null);
      if (reference == null) {
        LOGGER.debug("No InChI for the fragment, {} unranked centres dropped", unranked.size());
        return List.of();
      }
      List<ITetrahedralChirality> kept = new ArrayList<>();
      for (ITetrahedralChirality chirality : unranked) {
        String without = inchiWith(atomContainer, elements, unranked, chirality);
        if (without != null && !without.equals(reference)) {
          kept.add(chirality);
        }
      }
      return kept;
    } finally {
      atomContainer.setStereoElements(saved);
    }
  }

  /**
   * The InChI with {@code elements} and {@code unranked} as stereo elements, except {@code left}.
   */
  private static String inchiWith(
      IAtomContainer atomContainer,
      List<IStereoElement> elements,
      List<ITetrahedralChirality> unranked,
      ITetrahedralChirality left) {
    List<IStereoElement> all = new ArrayList<>(elements);
    unranked.stream().filter(chirality -> chirality != left).forEach(all::add);
    atomContainer.setStereoElements(all);
    return ChemicalUtils.inchiOrNull(atomContainer);
  }

  /**
   * Adds the drawn double bonds CDK's symmetry check rejected. The factory checks symmetry for
   * every double bond, also when told not to, and rejects one whose end carries two
   * constitutionally equal arms that differ only through a stereo element elsewhere: the exocyclic
   * C=C of a 9-alkylidene-10-aryl-9,10-dihydroanthracene, or an oxime C=N on a ring with a
   * stereocentre opposite. The InChI library reads such a bond from the 2D coordinates and gives it
   * a /b entry, and without the element the SMILES has no configuration for it.
   *
   * <p>A candidate is a double bond that has no stereo element, lies in no ring of up to seven
   * atoms, carries one or two substituents at each end, none of them wavy, and has both reference
   * substituents off the bond's axis. Its configuration comes from the drawing. It is kept when two
   * InChIs agree: the InChI from the coordinates must stay the same with it, so the bond changes
   * the SMILES only, and the InChI without coordinates, which reads stereo from the elements alone,
   * must change without it, so the InChI counts the bond as stereo.
   *
   * @param atomContainer the {@link IAtomContainer} being perceived
   * @param elements the stereo elements found so far; recovered double bonds are added to it
   */
  private static void recoverSymmetryRejectedDoubleBonds(
      IAtomContainer atomContainer, List<IStereoElement> elements) {
    if (!GeometryUtil.has2DCoordinates(atomContainer)
        || GeometryUtil.has3DCoordinates(atomContainer)
        || atomContainer.getAtomCount() > Definitions.MAX_ATOM_COUNT) {
      return;
    }
    Set<Object> settled =
        elements.stream().map(IStereoElement::getFocus).collect(Collectors.toSet());
    List<IDoubleBondStereochemistry> candidates = new ArrayList<>();
    for (IBond bond : atomContainer.bonds()) {
      if (bond.getOrder() == IBond.Order.DOUBLE && !settled.contains(bond)) {
        IDoubleBondStereochemistry drawn = drawnDoubleBond(atomContainer, bond);
        if (drawn != null) {
          candidates.add(drawn);
        }
      }
    }
    if (candidates.isEmpty()) {
      return;
    }
    List<IStereoElement> saved = new ArrayList<>();
    atomContainer.stereoElements().forEach(saved::add);
    try {
      List<IDoubleBondStereochemistry> neutral = inchiNeutral(atomContainer, elements, candidates);
      elements.addAll(inchiDoubleBonds(atomContainer, elements, neutral));
    } finally {
      atomContainer.setStereoElements(saved);
    }
  }

  /**
   * The configuration the drawing gives {@code bond}, or {@code null} when the bond is no candidate
   * (see {@link #recoverSymmetryRejectedDoubleBonds}).
   */
  private static IDoubleBondStereochemistry drawnDoubleBond(
      IAtomContainer atomContainer, IBond bond) {
    if (bond.getStereo() == IBond.Stereo.E_OR_Z
        || bond.getDisplay() == IBond.Display.Crossed
        || Cycles.smallRingSize(bond, 7) != 0) {
      return null;
    }
    IAtom begin = bond.getBegin();
    IAtom end = bond.getEnd();
    IBond beginSubstituent = referenceSubstituent(atomContainer, begin, bond);
    IBond endSubstituent = referenceSubstituent(atomContainer, end, bond);
    if (beginSubstituent == null || endSubstituent == null) {
      return null;
    }
    int beginSide = side(begin, end, beginSubstituent.getOther(begin));
    int endSide = side(begin, end, endSubstituent.getOther(end));
    if (beginSide == 0 || endSide == 0) {
      return null;
    }
    return new DoubleBondStereochemistry(
        bond,
        new IBond[] {beginSubstituent, endSubstituent},
        beginSide == endSide ? Conformation.TOGETHER : Conformation.OPPOSITE);
  }

  /**
   * The first bond at {@code atom} other than {@code doubleBond}, or {@code null} when the atom has
   * no substituent or more than two, another double bond, or a wavy bond.
   */
  private static IBond referenceSubstituent(
      IAtomContainer atomContainer, IAtom atom, IBond doubleBond) {
    List<IBond> bonds = atomContainer.getConnectedBondsList(atom);
    if (bonds.size() < 2 || bonds.size() > 3) {
      return null;
    }
    IBond reference = null;
    for (IBond bond : bonds) {
      if (bond.getDisplay() == IBond.Display.Wavy) {
        return null;
      }
      if (bond != doubleBond) {
        if (bond.getOrder() != IBond.Order.SINGLE) {
          return null;
        }
        if (reference == null) {
          reference = bond;
        }
      }
    }
    return reference;
  }

  /** The side of the line from {@code from} to {@code to} that {@code atom} lies on: 1, -1 or 0. */
  private static int side(IAtom from, IAtom to, IAtom atom) {
    Point2d a = from.getPoint2d();
    Point2d b = to.getPoint2d();
    Point2d p = atom.getPoint2d();
    double cross = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x);
    return Math.abs(cross) < 1e-6 ? 0 : (int) Math.signum(cross);
  }

  /**
   * The candidates that leave the InChI from the coordinates unchanged, alone and together, or none
   * when that InChI cannot be generated.
   */
  private static List<IDoubleBondStereochemistry> inchiNeutral(
      IAtomContainer atomContainer,
      List<IStereoElement> elements,
      List<IDoubleBondStereochemistry> candidates) {
    atomContainer.setStereoElements(new ArrayList<>(elements));
    String reference = ChemicalUtils.inchiOrNull(atomContainer);
    if (reference == null) {
      return List.of();
    }
    List<IDoubleBondStereochemistry> neutral = new ArrayList<>();
    for (IDoubleBondStereochemistry candidate : candidates) {
      List<IStereoElement> with = new ArrayList<>(elements);
      with.add(candidate);
      atomContainer.setStereoElements(with);
      if (reference.equals(ChemicalUtils.inchiOrNull(atomContainer))) {
        neutral.add(candidate);
      }
    }
    if (neutral.size() > 1) {
      List<IStereoElement> with = new ArrayList<>(elements);
      with.addAll(neutral);
      atomContainer.setStereoElements(with);
      if (!reference.equals(ChemicalUtils.inchiOrNull(atomContainer))) {
        return List.of();
      }
    }
    return neutral;
  }

  /**
   * The candidates the InChI without coordinates depends on: leaving one out changes it. The 2D
   * positions are removed while it is generated and restored afterwards.
   */
  private static List<IDoubleBondStereochemistry> inchiDoubleBonds(
      IAtomContainer atomContainer,
      List<IStereoElement> elements,
      List<IDoubleBondStereochemistry> candidates) {
    if (candidates.isEmpty()) {
      return List.of();
    }
    Map<IAtom, Point2d> positions = new HashMap<>();
    for (IAtom atom : atomContainer.atoms()) {
      positions.put(atom, atom.getPoint2d());
      atom.setPoint2d(null);
    }
    try {
      List<IStereoElement> all = new ArrayList<>(elements);
      all.addAll(candidates);
      atomContainer.setStereoElements(all);
      String reference = ChemicalUtils.inchiOrNull(atomContainer);
      if (reference == null) {
        return List.of();
      }
      List<IDoubleBondStereochemistry> kept = new ArrayList<>();
      for (IDoubleBondStereochemistry candidate : candidates) {
        List<IStereoElement> without = new ArrayList<>(all);
        without.remove(candidate);
        atomContainer.setStereoElements(without);
        String inchi = ChemicalUtils.inchiOrNull(atomContainer);
        if (inchi != null && !inchi.equals(reference)) {
          kept.add(candidate);
        }
      }
      return kept;
    } finally {
      positions.forEach(IAtom::setPoint2d);
    }
  }

  /**
   * The atom at the narrow end of a wedged or hashed-wedged bond, or {@code null} for any other
   * bond.
   */
  private static IAtom narrowEnd(IBond bond) {
    return switch (bond.getDisplay()) {
      case WedgeBegin, WedgedHashBegin -> bond.getBegin();
      case WedgeEnd, WedgedHashEnd -> bond.getEnd();
      default -> null;
    };
  }

  /** The atoms at either end of a bond drawn wavy. */
  private static Set<IAtom> atomsAtWavyBonds(Map<CDBond, IBond> bondMap) {
    Set<IAtom> atoms = new HashSet<>();
    bondMap.forEach(
        (cdBond, bond) -> {
          if (cdBond.getBondDisplay() == CDBondDisplay.Wavy) {
            atoms.add(bond.getBegin());
            atoms.add(bond.getEnd());
          }
        });
    return atoms;
  }

  /**
   * Draws a bold bond as a plain bond when its first atom already has a wedge or hashed wedge
   * pointing from it. A bold bond is read as a wedge from its first atom, but next to a real wedge
   * it is a perspective edge (ChemDraw ignores it), and a second wedge at the centre can invert it.
   *
   * @param bondMap mapping of {@link CDBond} to {@link IBond} giving each bond's drawn style
   */
  private static void flattenBoldBondsAtWedgedCentres(Map<CDBond, IBond> bondMap) {
    Set<CDAtom> wedgedCentres = new HashSet<>();
    for (CDBond bond : bondMap.keySet()) {
      switch (bond.getBondDisplay()) {
        case WedgeBegin, WedgedHashBegin -> wedgedCentres.add(bond.getBegin());
        case WedgeEnd, WedgedHashEnd -> wedgedCentres.add(bond.getEnd());
        default -> {}
      }
    }
    bondMap.forEach(
        (cdBond, bond) -> {
          if (cdBond.getBondDisplay() == CDBondDisplay.Bold
              && wedgedCentres.contains(cdBond.getBegin())) {
            bond.setDisplay(IBond.Display.Solid);
          }
        });
  }

  /**
   * Draws a bold bond as a plain bond when it is coloured apart from the plain bonds next to it.
   * Schemes mark the bond a reaction forms, or the bonds a mechanism step changes, with a red or
   * blue bold bond among black ones; that is a highlight, not a wedge. A bold bond in the colour of
   * a neighbour, as in a fragment drawn all in one colour, or with no plain neighbour, keeps its
   * reading. An uncoloured bond counts as black.
   *
   * <p>Known limitation: a stereo bond coloured for emphasis looks the same and loses its stereo,
   * such as the new stereocentre of an enantioselective step drawn as a blue bold methyl. On the
   * BJOC corpus (2026-11) this happens in about 15 of the 199 files whose InChIKeys the rule
   * changes; the drawing gives nothing that separates the two, and flattening less would give
   * racemic C–H functionalisation products a made-up configuration far more often.
   *
   * @param bondMap mapping of {@link CDBond} to {@link IBond} giving each bond's drawn style
   * @return the atoms of the bonds drawn plain, which may carry a label ChemDraw derived from them
   */
  private static Set<CDAtom> flattenHighlightedBoldBonds(Map<CDBond, IBond> bondMap) {
    Set<CDAtom> centres = new HashSet<>();
    bondMap.forEach(
        (cdBond, bond) -> {
          if (cdBond.getBondDisplay() != CDBondDisplay.Bold) {
            return;
          }
          CDColor colour = colourOf(cdBond);
          if (colour.equals(CDColor.BLACK)) {
            return;
          }
          List<CDBond> plainNeighbours =
              bondMap.keySet().stream()
                  .filter(other -> other != cdBond && other.getBondDisplay() != CDBondDisplay.Bold)
                  .filter(other -> sharesAtom(cdBond, other))
                  .toList();
          if (!plainNeighbours.isEmpty()
              && plainNeighbours.stream().noneMatch(other -> colourOf(other).equals(colour))) {
            bond.setDisplay(IBond.Display.Solid);
            centres.add(cdBond.getBegin());
            centres.add(cdBond.getEnd());
          }
        });
    return centres;
  }

  private static CDColor colourOf(CDBond bond) {
    return bond.getColor() != null ? bond.getColor() : CDColor.BLACK;
  }

  private static boolean sharesAtom(CDBond bond, CDBond other) {
    return other.getBegin() == bond.getBegin()
        || other.getEnd() == bond.getBegin()
        || other.getBegin() == bond.getEnd()
        || other.getEnd() == bond.getEnd();
  }

  /**
   * Finds chair and Haworth rings and draws the bonds at their atoms as plain bonds, returning the
   * projections to interpret. Their edges and substituents are drawn bold or wedged for
   * perspective, and CDK reads a projection only if every bond at its centres is plain; a single
   * wavy bond voids the whole ring, so wavy bonds are flattened too and their centres dropped by
   * {@link #filterWavyBonds}.
   *
   * <p>Every bond at a chair is reset, and a chair also enables Haworth and Fischer as before. A
   * Haworth-shaped outline alone is common in ordinary drawings, where a vertical substituent would
   * be misread as up or down, so a ring counts as Haworth only when an edge is drawn bold or
   * hashed. It loses its bold, hashed and wavy bonds and any wedge drawn along a ring edge, as
   * ChemDraw's furanose template tapers the edges beside the front edge into C1 and C4; a wedge to
   * a substituent is a real wedge and is kept.
   *
   * @param atomContainer the {@link IAtomContainer} to analyze
   * @param bondMap mapping of {@link CDBond} to {@link IBond} giving each bond's drawn style
   * @return the projections found
   */
  private static Set<Projection> flattenProjectionRings(
      IAtomContainer atomContainer, Map<CDBond, IBond> bondMap) {
    Set<IBond> perspective = bondsDrawn(bondMap, CDBondDisplay.Bold, CDBondDisplay.Hash);
    Set<IBond> wavy = bondsDrawn(bondMap, CDBondDisplay.Wavy);
    Set<IBond> wedged =
        bondsDrawn(
            bondMap,
            CDBondDisplay.WedgeBegin,
            CDBondDisplay.WedgeEnd,
            CDBondDisplay.WedgedHashBegin,
            CDBondDisplay.WedgedHashEnd);
    Set<Projection> projections = EnumSet.noneOf(Projection.class);
    SugarProjectionDetector detector = new SugarProjectionDetector(atomContainer);
    for (int[] ring : detector.findChairProjections()) {
      ringAtomBonds(atomContainer, ring).forEach(bond -> bond.setDisplay(IBond.Display.Solid));
      Collections.addAll(projections, Projection.Chair, Projection.Haworth, Projection.Fischer);
    }
    for (int[] ring : detector.findHaworthProjections()) {
      Set<IBond> bonds = ringAtomBonds(atomContainer, ring);
      Set<IAtom> atoms = new HashSet<>();
      for (int atom : ring) {
        atoms.add(atomContainer.getAtom(atom));
      }
      boolean frontEdge =
          bonds.stream()
              .anyMatch(
                  bond ->
                      perspective.contains(bond)
                          && atoms.contains(bond.getBegin())
                          && atoms.contains(bond.getEnd()));
      if (!frontEdge) {
        continue;
      }
      bonds.stream()
          .filter(
              bond ->
                  perspective.contains(bond)
                      || wavy.contains(bond)
                      || (wedged.contains(bond)
                          && atoms.contains(bond.getBegin())
                          && atoms.contains(bond.getEnd())))
          .forEach(bond -> bond.setDisplay(IBond.Display.Solid));
      projections.add(Projection.Haworth);
    }
    return projections;
  }

  /** The CDK bonds whose ChemDraw bond was drawn in one of the given styles. */
  private static Set<IBond> bondsDrawn(Map<CDBond, IBond> bondMap, CDBondDisplay... displays) {
    Set<CDBondDisplay> styles = Set.of(displays);
    return bondMap.entrySet().stream()
        .filter(entry -> styles.contains(entry.getKey().getBondDisplay()))
        .map(Map.Entry::getValue)
        .collect(Collectors.toSet());
  }

  /** The bonds at the atoms of a ring, ring bonds and substituent bonds alike. */
  private static Set<IBond> ringAtomBonds(IAtomContainer atomContainer, int[] ring) {
    Set<IBond> bonds = new HashSet<>();
    for (int atom : ring) {
      atomContainer.getConnectedBondsList(atomContainer.getAtom(atom)).forEach(bonds::add);
    }
    return bonds;
  }

  /**
   * Selects an appropriate {@link StereoElementFactory} based on whether the atom container has 3D
   * or 2D coordinates.
   *
   * <p>The 3D factory is only usable when <em>every</em> atom carries 3D coordinates; ChemDraw
   * documents can mix atoms with and without a Z position, and the 3D factory dereferences the
   * missing points. Every atom placed by {@code AtomConverter} has a 2D position, so the 2D factory
   * is the safe choice for such mixed fragments.
   *
   * @param atomContainer the {@link IAtomContainer} to analyze
   * @return a {@link StereoElementFactory} instance for 2D or 3D
   */
  private static StereoElementFactory selectFactory(IAtomContainer atomContainer) {
    return GeometryUtil.has3DCoordinates(atomContainer)
        ? StereoElementFactory.using3DCoordinates(atomContainer)
        : StereoElementFactory.using2DCoordinates(atomContainer);
  }

  /**
   * Removes 3D positions that must not decide the configuration, so the stereo factory and the
   * InChI library, which reads coordinates on its own, both fall back to the 2D drawing.
   *
   * <p>ChemDraw stores flat 3D positions, one z for every atom, next to a wedged drawing; they
   * carry no configuration, and the 3D factory would ignore the wedges and read noise instead. 3D
   * positions next to wedges can also be partial or stale: in m43214419-1 only one ring carries a
   * z, and it contradicts the wedges. A wedge is the author's explicit statement of a
   * configuration, so a fragment with a wedge or hashed wedge is read from its wedges, and 3D
   * positions decide only in fragments drawn without them. Bold and plain hashed bonds draw
   * perspective, not configuration, and do not count, although the bond converter gives them a
   * wedge display. {@code AtomConverter} gives every atom a 2D position as well, so nothing else is
   * lost.
   *
   * @param atomContainer the {@link IAtomContainer} to clean
   * @param bondMap mapping of {@link CDBond} to {@link IBond} giving each bond's drawn style
   */
  private static void discardIgnoredThreeDimensionalCoordinates(
      IAtomContainer atomContainer, Map<CDBond, IBond> bondMap) {
    if (!GeometryUtil.has3DCoordinates(atomContainer)) {
      return;
    }
    boolean wedged =
        !bondsDrawn(
                bondMap,
                CDBondDisplay.WedgeBegin,
                CDBondDisplay.WedgeEnd,
                CDBondDisplay.WedgedHashBegin,
                CDBondDisplay.WedgedHashEnd)
            .isEmpty();
    if (wedged || isFlat(atomContainer)) {
      atomContainer.atoms().forEach(atom -> atom.setPoint3d(null));
    }
  }

  /** Whether all atoms share one z coordinate, within {@link #FLAT_Z_TOLERANCE}. */
  private static boolean isFlat(IAtomContainer atomContainer) {
    double min = Double.POSITIVE_INFINITY;
    double max = Double.NEGATIVE_INFINITY;
    for (IAtom atom : atomContainer.atoms()) {
      min = Math.min(min, atom.getPoint3d().z);
      max = Math.max(max, atom.getPoint3d().z);
    }
    return max - min < FLAT_Z_TOLERANCE;
  }

  /**
   * Removes stereochemical elements associated with wavy bonds from the provided list.
   *
   * @param stereoElements list of stereochemical elements to filter
   * @param bondMap mapping of {@link CDBond} to {@link IBond} used to identify wavy bonds
   */
  private static void filterWavyBonds(
      List<IStereoElement> stereoElements, Map<CDBond, IBond> bondMap) {
    Set<IAtom> wavyAtoms = atomsAtWavyBonds(bondMap);
    stereoElements.removeIf(
        element -> element.getFocus() instanceof IAtom atom && wavyAtoms.contains(atom));
  }

  /**
   * Generates tetrahedral chirality stereochemical elements for atoms with defined CIP type.
   *
   * <p>ChemDraw stores the configuration of such a centre as its bond ordering, which is read
   * directly ({@link #storedConfiguration}). A stored centre that is its own mirror image when
   * taken alone, ignoring the other centres (two constitutionally equal arms), is left out, as the
   * CIP route below leaves it out too. Some of these are real centres that only the other centres
   * make stereogenic (cis-decalin, inositol). Taking them was tried on the corpus: most are
   * bridgeheads of small cages and adamantanes, whose configuration the rings already fix, and of
   * the ring fusions that could be classified about a third came out impossible (trans-fused three-
   * and four-membered rings). Leaving them out keeps the behaviour of the CIP route. Where the
   * ordering does not map onto the container (a neighbour that is a nickname or fragment node), R/S
   * is turned into a parity instead: the element is labelled with {@link BudgetedCipLabeller} and
   * inverted when that label disagrees with ChemDraw's. A centre the labeller cannot rank, such as
   * one inside a large polycyclic cage, is then left without stereo.
   *
   * @param atomContainer the {@link IAtomContainer} containing the atoms
   * @param atomMap mapping of {@link CDAtom} to {@link IAtom}
   * @return list of tetrahedral chirality stereo elements
   */
  private static List<IStereoElement> getTetrahedralStereoByCDAtomCIPType(
      IAtomContainer atomContainer, Map<CDAtom, IAtom> atomMap) {
    List<IStereoElement> stereoElements = new ArrayList<>();
    for (Map.Entry<CDAtom, IAtom> entry : atomMap.entrySet()) {
      CDAtom cdAtom = entry.getKey();
      IAtom atom = entry.getValue();

      if (!CDAtomGeometry.Tetrahedral.equals(cdAtom.getAtomGeometry())) {
        continue;
      }
      CDAtomCIPType cipType = cdAtom.getStereochemistry();
      if (cipType != CDAtomCIPType.R && cipType != CDAtomCIPType.S) {
        continue;
      }
      TetrahedralChirality stored = storedConfiguration(atomContainer, atomMap, cdAtom, atom);
      if (stored != null) {
        if (MirrorSymmetry.superimposableCentres(atomContainer, List.of(stored)).isEmpty()) {
          stereoElements.add(stored);
        }
        continue;
      }
      List<IAtom> ligands = new ArrayList<>(atomContainer.getConnectedAtomsList(atom));
      if (ligands.size() == 3) {
        ligands.add(atom); // implicit neighbour (H or lone pair)
      }
      if (ligands.size() != 4) {
        continue;
      }
      TetrahedralChirality chirality =
          new TetrahedralChirality(
              atom, ligands.toArray(IAtom[]::new), ITetrahedralChirality.Stereo.CLOCKWISE);
      String label = cipLabel(atomContainer, chirality);
      if (!"R".equals(label) && !"S".equals(label)) {
        continue; // not a stereocentre by CIP (e.g. two hydrogens), or too costly to rank
      }
      if (!label.equals(cipType.name())) {
        chirality.setStereo(ITetrahedralChirality.Stereo.ANTI_CLOCKWISE);
      }
      stereoElements.add(chirality);
    }
    return stereoElements;
  }

  /**
   * Returns the configuration ChemDraw stored for a tetrahedral centre as its bond ordering, or
   * {@code null} if the ordering does not map onto the centre's neighbours in the container.
   *
   * <p>Seen from the first bond, the other three run clockwise in CDK's sense. This was checked
   * against wedge-perceived stereo on centres that also carry a wedge (BJOC sample: 97% to 99.5%
   * agreement depending on where the implicit ligand sits); on unwedged centres it is ChemDraw's
   * configuration, with nothing in the drawing to confirm it. A {@code null} entry is the implicit
   * hydrogen or lone pair; its position carries the configuration like any bond's. Unlike the
   * ChemDraw label, the ordering stays valid when a substituent is later attached elsewhere in the
   * fragment (position variation), as it does not depend on CIP priorities.
   *
   * @param atomContainer the container holding the centre
   * @param atomMap mapping of {@link CDAtom} to {@link IAtom}
   * @param cdAtom the ChemDraw atom
   * @param atom the centre in the container
   * @return the stored configuration, or {@code null}
   */
  static TetrahedralChirality storedConfiguration(
      IAtomContainer atomContainer, Map<CDAtom, IAtom> atomMap, CDAtom cdAtom, IAtom atom) {
    List<CDBond> ordering = cdAtom.getBondOrdering();
    if (ordering == null || ordering.size() != 4) {
      return null;
    }
    List<IAtom> neighbours = atomContainer.getConnectedAtomsList(atom);
    IAtom[] ligands = new IAtom[4];
    int implicit = 0;
    for (int i = 0; i < 4; i++) {
      CDBond bond = ordering.get(i);
      if (bond == null) {
        implicit++;
        ligands[i] = atom;
        continue;
      }
      CDAtom other =
          bond.getBegin() == cdAtom
              ? bond.getEnd()
              : bond.getEnd() == cdAtom ? bond.getBegin() : null;
      ligands[i] = other == null ? null : atomMap.get(other);
      if (ligands[i] == null || !neighbours.contains(ligands[i])) {
        return null;
      }
    }
    if (implicit + neighbours.size() != 4 || new HashSet<>(Arrays.asList(ligands)).size() != 4) {
      return null;
    }
    return new TetrahedralChirality(atom, ligands, ITetrahedralChirality.Stereo.CLOCKWISE);
  }

  /**
   * Returns the CIP descriptor of a single tetrahedral centre, ranked as if it were the only stereo
   * element in the container, so its label does not depend on the other centres' guesses.
   *
   * <p>Legacy {@code CIPTool} walks every path through the ligands without a bound and never
   * returns on cages with dozens of rings; {@link BudgetedCipLabeller} stops after a fixed work
   * budget and leaves the centre unlabelled.
   *
   * @param atomContainer the {@link IAtomContainer} holding the centre; its stereo elements and CIP
   *     properties are restored afterwards
   * @param chirality the centre to label
   * @return the descriptor ({@code "R"}, {@code "S"}, ...), or {@code null} if none was assigned
   */
  private static String cipLabel(IAtomContainer atomContainer, ITetrahedralChirality chirality) {
    return cipLabels(atomContainer, List.of(chirality)).get(chirality.getChiralAtom());
  }

  /**
   * Returns the CIP descriptors the labeller assigns to the foci of {@code elements}, ranked
   * together as the only stereo elements in the container; r and s need their partner centres
   * present. The container's own stereo elements and CIP properties are restored afterwards.
   *
   * <p>Centres whose mirror image is the same molecule ({@link MirrorSymmetry}) cannot have a
   * descriptor and are not ranked: proving that tie by the sequence rules can take minutes on
   * symmetric macrocycles.
   *
   * @param atomContainer the {@link IAtomContainer} holding the centres
   * @param elements the stereo elements to rank
   * @return the descriptor of each labelled atom
   */
  private static Map<IAtom, String> cipLabels(
      IAtomContainer atomContainer, List<? extends IStereoElement> elements) {
    List<IStereoElement> saved = new ArrayList<>();
    atomContainer.stereoElements().forEach(saved::add);
    atomContainer.setStereoElements(new ArrayList<>(elements));
    try {
      BudgetedCipLabeller.label(
          atomContainer,
          BudgetedCipLabeller.BUDGET,
          MirrorSymmetry.superimposableCentres(atomContainer, elements));
      Map<IAtom, String> labels = new HashMap<>();
      for (IAtom atom : atomContainer.atoms()) {
        Object descriptor = atom.getProperty(CDKConstants.CIP_DESCRIPTOR);
        if (descriptor != null) {
          labels.put(atom, descriptor.toString());
        }
      }
      return labels;
    } finally {
      atomContainer.atoms().forEach(a -> a.removeProperty(CDKConstants.CIP_DESCRIPTOR));
      atomContainer.bonds().forEach(b -> b.removeProperty(CDKConstants.CIP_DESCRIPTOR));
      atomContainer.setStereoElements(saved);
    }
  }
}
