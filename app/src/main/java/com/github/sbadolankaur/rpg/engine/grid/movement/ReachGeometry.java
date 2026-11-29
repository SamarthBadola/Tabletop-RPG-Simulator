package com.github.sbadolankaur.rpg.engine.grid.movement;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Metric;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Reach and the steps that leave it (RS-ENV-029, 031 and 032). Reach is measured from footprint to
 * footprint with the campaign metric, never in a straight line, and every step of a path is
 * checked, not only the start and the end.
 */
public final class ReachGeometry {
  /** Centi-units per foot: the metric prices 5 feet at 100. */
  private static final int PER_FOOT = 20;

  private ReachGeometry() {}

  /**
   * The distance between two footprints in the units of {@link Metric}. It is 0 when they overlap.
   * The alternating metric starts with a cheap diagonal, as a fresh move does.
   */
  public static int distance(
      Metric metric, Cell a, CreatureSize sizeA, Cell b, CreatureSize sizeB) {
    int gapX = gap(a.x(), sizeA.footprint(), b.x(), sizeB.footprint());
    int gapY = gap(a.y(), sizeA.footprint(), b.y(), sizeB.footprint());
    int high = Math.max(gapX, gapY);
    int low = Math.min(gapX, gapY);
    int straight = Metric.ORTHOGONAL * (high - low);
    return switch (metric) {
      case EQUAL_COST -> Metric.ORTHOGONAL * high;
      case TRUE_DIAGONAL -> straight + metric.baseCost(true, 0) * low;
      case ALTERNATING -> straight + (low / 2) * 300 + (low % 2) * 100;
    };
  }

  /** Whether a mover standing on {@code at} is inside the reach of the threat. */
  public static boolean within(Metric metric, Cell at, CreatureSize moverSize, Threat threat) {
    return distance(metric, at, moverSize, threat.anchor(), threat.size())
        <= threat.reachFeet() * PER_FOOT;
  }

  /**
   * The creatures whose reach the path leaves, each once, in the order of the first step that
   * leaves it and then in the order of the list. A step provokes when the mover is within the reach
   * at its first cell and not at its second (RS-ENV-031), so a mover that starts outside the reach,
   * or stays inside it, provokes nothing.
   */
  public static List<UUID> leaves(
      Metric metric, CreatureSize moverSize, List<Cell> path, List<Threat> threats) {
    var left = new ArrayList<UUID>();
    for (int i = 1; i < path.size(); i++) {
      for (var threat : threats) {
        if (left.contains(threat.id())) continue;
        if (within(metric, path.get(i - 1), moverSize, threat)
            && !within(metric, path.get(i), moverSize, threat)) {
          left.add(threat.id());
        }
      }
    }
    return List.copyOf(left);
  }

  private static int gap(int a, int sizeA, int b, int sizeB) {
    return Math.max(0, Math.max(a - (b + sizeB - 1), b - (a + sizeA - 1)));
  }
}
