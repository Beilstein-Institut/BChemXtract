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

import com.simolecule.centres.BaseMol;
import com.simolecule.centres.CdkLabeller;
import com.simolecule.centres.CdkMol;
import com.simolecule.centres.Descriptor;
import com.simolecule.centres.Digraph;
import com.simolecule.centres.Edge;
import com.simolecule.centres.Node;
import com.simolecule.centres.config.Configuration;
import com.simolecule.centres.config.Tetrahedral;
import com.simolecule.centres.rules.Priority;
import com.simolecule.centres.rules.Rule1a;
import com.simolecule.centres.rules.Rule1b;
import com.simolecule.centres.rules.Rule2;
import com.simolecule.centres.rules.Rule3;
import com.simolecule.centres.rules.Rule4a;
import com.simolecule.centres.rules.Rule4b;
import com.simolecule.centres.rules.Rule4c;
import com.simolecule.centres.rules.Rule5New;
import com.simolecule.centres.rules.Rule6;
import com.simolecule.centres.rules.Rules;
import com.simolecule.centres.rules.SequenceRule;
import com.simolecule.centres.rules.Sort;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.openscience.cdk.CDKConstants;
import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IBond;
import org.openscience.cdk.sgroup.Sgroup;
import org.openscience.cdk.sgroup.SgroupType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/*
 * The labelling loop in this class is adapted from com.simolecule.centres.Labeller (centres 1.5):
 *
 * Copyright (c) 2020 John Mayfield
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice,
 *    this list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 *    this list of conditions and the following disclaimer in the documentation
 *    and/or other materials provided with the distribution.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 */

/**
 * Assigns CIP descriptors like {@link CdkLabeller#label(IAtomContainer)}, with a work budget per
 * stereo element.
 *
 * <p>The centres library ranks tied branches by sorting them again at every level, without caching.
 * Around macrocycles whose rings offer two equivalent paths (cycloparaphenylene precursors) one
 * centre takes minutes and still ends without a descriptor, while the digraph stays below the
 * library's own node limit. Here every ranking step ({@link Sort#prioritise}) is counted, and an
 * element that needs more than {@value #BUDGET} steps is left without a descriptor. The count does
 * not depend on the machine, so the result is deterministic.
 *
 * <p>The labelling loop below follows {@code com.simolecule.centres.Labeller} from centres 1.5,
 * used under the BSD 2-Clause License; its notice is reproduced in the comment above this class.
 */
final class BudgetedCipLabeller {

  private static final Logger LOGGER = LoggerFactory.getLogger(BudgetedCipLabeller.class);

  /**
   * Ranking steps one stereo element may take. In the BJOC corpus no element that received R, S, r
   * or s took more than 2.2 million.
   */
  static final long BUDGET = 25_000_000L;

  private static final Method CREATE_CONFIGS = createConfigsMethod();

  private BudgetedCipLabeller() {}

  /**
   * Sets {@link CDKConstants#CIP_DESCRIPTOR} on the atoms and bonds of the stereo elements of
   * {@code mol}. Structure repeat units are left to {@link CdkLabeller}, which labels them on an
   * expanded copy.
   *
   * @param mol the structure with its stereo elements
   */
  static void label(IAtomContainer mol) {
    label(mol, BUDGET);
  }

  /**
   * As {@link #label(IAtomContainer)}, with the given number of ranking steps per stereo element.
   *
   * @param mol the structure with its stereo elements
   * @param budget ranking steps one stereo element may take
   */
  static void label(IAtomContainer mol, long budget) {
    label(mol, budget, Set.of());
  }

  /**
   * As {@link #label(IAtomContainer, long)}, leaving the tetrahedral centres at {@code skip}
   * unlabelled. They stay in the structure, so other centres are still ranked against them.
   *
   * @param mol the structure with its stereo elements
   * @param budget ranking steps one stereo element may take
   * @param skip atom indices of tetrahedral centres known to have no descriptor
   */
  static void label(IAtomContainer mol, long budget, Set<Integer> skip) {
    List<Sgroup> sgroups = mol.getProperty(CDKConstants.CTAB_SGROUPS);
    if (sgroups != null
        && sgroups.stream().anyMatch(s -> s.getType() == SgroupType.CtabStructureRepeatUnit)) {
      CdkLabeller.label(mol);
      return;
    }
    label(new CdkMol(mol), createConfigs(mol), budget, skip);
  }

  private static <A, B> void label(
      BaseMol<A, B> mol, List<Configuration<A, B>> configs, long budget, Set<Integer> skip) {
    Budget spent = new Budget(budget);
    Rules<A, B> begRules = rules(spent, new Rule1a<>(mol), new Rule1b<>(mol), new Rule2<>(mol));
    Rules<A, B> allRules =
        rules(
            spent,
            new Rule1a<>(mol),
            new Rule1b<>(mol),
            new Rule2<>(mol),
            new Rule3<>(mol),
            new Rule4a<>(mol),
            new Rule4b<>(mol),
            new Rule4c<>(mol),
            new Rule5New<>(mol),
            new Rule6<>(mol));
    for (Configuration<A, B> conf : configs) {
      if (conf instanceof Tetrahedral && skip.contains(mol.getAtomIdx(conf.getFocus()))) {
        continue;
      }
      conf.setDigraph(new Digraph<>(mol));
      spent.reset();
      try {
        Descriptor desc = conf.label(begRules);
        if (desc == null || desc == Descriptor.Unknown) {
          labelAux(configs, allRules, conf);
          desc = conf.label(allRules);
        }
        if (desc != null && desc != Descriptor.Unknown) {
          conf.setPrimaryLabel(mol, desc);
        }
      } catch (RuntimeException e) {
        // as in the library: an element the labeller cannot rank keeps no descriptor
        LOGGER.debug("No CIP descriptor for a stereo element: {}", e.getMessage());
      }
    }
  }

  /** Labels the other stereo elements met in {@code center}'s digraph, deepest first. */
  private static <A, B> void labelAux(
      List<Configuration<A, B>> configs, Rules<A, B> rules, Configuration<A, B> center) {
    List<Map.Entry<Node<A, B>, Configuration<A, B>>> aux = new ArrayList<>();
    Digraph<A, B> digraph = center.getDigraph();
    for (Configuration<A, B> config : configs) {
      if (config.equals(center)) {
        continue;
      }
      A[] foci = config.getFoci();
      for (Node<A, B> node : digraph.getNodes(foci[0])) {
        if (node.isDuplicate()) {
          continue;
        }
        Node<A, B> low = node;
        if (foci.length == 2) {
          for (Edge<A, B> edge : node.getEdges(foci[1])) {
            if (edge.getOther(node).getDistance() < node.getDistance()) {
              low = edge.getOther(node);
            }
          }
        }
        if (!low.isDuplicate()) {
          aux.add(Map.entry(low, config));
        }
      }
    }
    aux.sort(
        Comparator.comparingInt(
                (Map.Entry<Node<A, B>, Configuration<A, B>> e) -> e.getKey().getDistance())
            .reversed());
    Map<Node<A, B>, Descriptor> queue = new HashMap<>();
    int prev = Integer.MAX_VALUE;
    for (Map.Entry<Node<A, B>, Configuration<A, B>> e : aux) {
      Node<A, B> node = e.getKey();
      if (node.getDistance() < prev) {
        queue.forEach(Node::setAux);
        queue.clear();
        prev = node.getDistance();
      }
      queue.put(node, e.getValue().label(node, digraph, rules));
    }
    queue.forEach(Node::setAux);
  }

  @SafeVarargs
  private static <A, B> Rules<A, B> rules(Budget budget, SequenceRule<A, B>... rules) {
    // rules are added after construction: Rules' constructor would build sorters before the
    // budget is set
    CountingRules<A, B> result = new CountingRules<>(budget);
    for (SequenceRule<A, B> rule : rules) {
      result.add(rule);
    }
    return result;
  }

  @SuppressWarnings("unchecked")
  private static List<Configuration<IAtom, IBond>> createConfigs(IAtomContainer mol) {
    try {
      return (List<Configuration<IAtom, IBond>>) CREATE_CONFIGS.invoke(null, mol);
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("Could not read the stereo elements for CIP labelling", e);
    }
  }

  /** {@code CdkLabeller.createConfigs} is package-private; it is called, not copied (LGPL). */
  private static Method createConfigsMethod() {
    try {
      Method method = CdkLabeller.class.getDeclaredMethod("createConfigs", IAtomContainer.class);
      method.setAccessible(true);
      return method;
    } catch (NoSuchMethodException e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  /** Ranking steps left for the current stereo element. */
  private static final class Budget {
    private final long limit;
    private long left;

    Budget(long limit) {
      this.limit = limit;
      this.left = limit;
    }

    void reset() {
      left = limit;
    }

    void spend() {
      if (--left < 0) {
        throw new IllegalStateException("CIP ranking exceeded " + limit + " steps");
      }
    }
  }

  private static final class CountingRules<A, B> extends Rules<A, B> {
    private final Budget budget;

    @SuppressWarnings("unchecked")
    CountingRules(Budget budget) {
      super();
      this.budget = budget;
    }

    @Override
    public Sort<A, B> createSorter(List<SequenceRule<A, B>> rules) {
      return new CountingSort<>(super.createSorter(rules).getRules(), budget);
    }

    @Override
    public Sort<A, B> getSorter() {
      return new CountingSort<>(super.getSorter().getRules(), budget);
    }
  }

  private static final class CountingSort<A, B> extends Sort<A, B> {
    private final Budget budget;

    CountingSort(List<SequenceRule<A, B>> rules, Budget budget) {
      super(rules);
      this.budget = budget;
    }

    @Override
    public Priority prioritise(Node<A, B> node, List<Edge<A, B>> edges, boolean deep) {
      budget.spend();
      return super.prioritise(node, edges, deep);
    }
  }
}
