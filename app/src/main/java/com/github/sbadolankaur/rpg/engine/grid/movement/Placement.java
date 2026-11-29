package com.github.sbadolankaur.rpg.engine.grid.movement;

import com.github.sbadolankaur.rpg.engine.dice.RandomSource;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.GridMap;
import java.util.ArrayList;
import java.util.List;

/**
 * Random placement of creatures inside a rectangle (G-18). The squares are drawn without
 * replacement, one creature at a time, and the footprint of each drawn square is removed before the
 * next draw. The draw reads the engine's random source, so a replay with the same values places the
 * same squares.
 */
public final class Placement {
  /** How many other orders are tried when a draw fails although the count suffices. */
  static final int RETRIES = 20;

  private Placement() {}

  /**
   * @param placed whether every creature was placed
   * @param anchors the anchor of each creature, in the order they were given, when placed
   * @param eligibleSquares the squares of the rectangle that are eligible for the smallest creature
   */
  public record Result(boolean placed, List<Cell> anchors, int eligibleSquares) {
    public Result {
      anchors = List.copyOf(anchors);
    }
  }

  public static Result place(
      GridMap terrain,
      List<Occupant> occupants,
      List<CreatureSize> creatures,
      Rectangle area,
      RandomSource random) {
    int smallest = creatures.stream().mapToInt(CreatureSize::footprint).min().orElse(1);
    int count = 0;
    for (var anchor : Eligibility.anchors(terrain, smallestSize(creatures), occupants)) {
      if (area.holds(anchor.x(), anchor.y(), smallest)) count++;
    }
    if (creatures.isEmpty() || count < creatures.size()) {
      return new Result(creatures.isEmpty(), List.of(), count);
    }
    var order = new ArrayList<Integer>();
    for (int i = 0; i < creatures.size(); i++) order.add(i);
    for (int attempt = 0; attempt <= RETRIES; attempt++) {
      if (attempt > 0) shuffle(order, random);
      var drawn = draw(terrain, occupants, creatures, order, area, random);
      if (drawn != null) return new Result(true, drawn, count);
    }
    return new Result(false, List.of(), count);
  }

  private static CreatureSize smallestSize(List<CreatureSize> creatures) {
    var smallest = CreatureSize.GARGANTUAN;
    for (var size : creatures) {
      if (size.footprint() < smallest.footprint()) smallest = size;
    }
    return creatures.isEmpty() ? CreatureSize.MEDIUM : smallest;
  }

  private static void shuffle(List<Integer> order, RandomSource random) {
    for (int i = order.size() - 1; i > 0; i--) {
      int j = random.nextInt(i + 1);
      var held = order.get(i);
      order.set(i, order.get(j));
      order.set(j, held);
    }
  }

  private static List<Cell> draw(
      GridMap terrain,
      List<Occupant> occupants,
      List<CreatureSize> creatures,
      List<Integer> order,
      Rectangle area,
      RandomSource random) {
    var taken = new ArrayList<>(occupants);
    var anchors = new Cell[creatures.size()];
    for (int index : order) {
      var size = creatures.get(index);
      var candidates = new ArrayList<Cell>();
      for (var anchor : Eligibility.anchors(terrain, size, taken)) {
        if (area.holds(anchor.x(), anchor.y(), size.footprint())) candidates.add(anchor);
      }
      if (candidates.isEmpty()) return null;
      var chosen = candidates.get(random.nextInt(candidates.size()));
      anchors[index] = chosen;
      taken.add(new Occupant(new java.util.UUID(0, index), chosen, size, false, false));
    }
    return List.of(anchors);
  }
}
