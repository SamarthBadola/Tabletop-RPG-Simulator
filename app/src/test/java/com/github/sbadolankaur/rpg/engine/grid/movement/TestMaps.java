package com.github.sbadolankaur.rpg.engine.grid.movement;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.GridMap;
import java.util.List;
import java.util.UUID;

/** Small maps and creatures for the movement tests. */
final class TestMaps {
  private TestMaps() {}

  static GridMap map(String... rows) {
    return GridMap.of(rows[0].length(), rows.length, List.of(rows), List.of());
  }

  static UUID id(long n) {
    return new UUID(0, n);
  }

  static Occupant occupant(long n, int x, int y, CreatureSize size, boolean hostile) {
    return new Occupant(id(n), new Cell(x, y), size, hostile, false);
  }

  static Mover mover(CreatureSize size) {
    return new Mover(id(100), size, false, false);
  }
}
