package com.github.sbadolankaur.rpg.engine.grid;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * "Within 5 feet of an ally" (RS-MON-018, E-122). Adjacency always uses the eight neighbours,
 * whatever the distance metric, and a creature larger than Medium is reached from any square it
 * fills. The pure engine computes it, so it works without the pathfinder service.
 */
public final class Adjacency {
  public record Cell(int column, int row) {}

  public record Creature(Object id, Cell anchor, int sizeInSquares, boolean incapacitated) {
    public Creature {
      if (sizeInSquares < 1) throw new IllegalArgumentException("A creature fills a square");
    }

    public Set<Cell> footprint() {
      var cells = new java.util.HashSet<Cell>();
      for (int dx = 0; dx < sizeInSquares; dx++)
        for (int dy = 0; dy < sizeInSquares; dy++)
          cells.add(new Cell(anchor.column() + dx, anchor.row() + dy));
      return cells;
    }
  }

  private Adjacency() {}

  /**
   * The footprints touch or overlap when no square of one is more than one square from the other.
   */
  public static boolean touching(Creature first, Creature second) {
    for (var a : first.footprint())
      for (var b : second.footprint())
        if (Math.max(Math.abs(a.column() - b.column()), Math.abs(a.row() - b.row())) <= 1)
          return true;
    return false;
  }

  /**
   * True when some ally of the attacker, other than the attacker, is next to the target and able to
   * act. An unconscious or otherwise incapacitated ally does not count.
   */
  public static boolean allyNextToTarget(
      Creature attacker, Collection<Creature> allies, Creature target) {
    return allies.stream()
        .filter(ally -> !ally.id().equals(attacker.id()) && !ally.id().equals(target.id()))
        .filter(ally -> !ally.incapacitated())
        .anyMatch(ally -> touching(ally, target));
  }

  public static List<Creature> nextTo(Creature subject, Collection<Creature> others) {
    return others.stream().filter(other -> touching(subject, other)).toList();
  }
}
