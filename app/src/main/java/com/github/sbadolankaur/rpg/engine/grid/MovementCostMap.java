package com.github.sbadolankaur.rpg.engine.grid;

import com.github.sbadolankaur.rpg.engine.equipment.CreatureSize;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Builds anchor-cell costs for the mover, keeping solid terrain separate from occupied cells. */
public record MovementCostMap(CostGrid costs, CostGrid cornerTerrain, Set<Cell> noStop) {
  public MovementCostMap {
    noStop = Set.copyOf(noStop);
  }

  public record Occupant(GridSpace space, CreatureSize size, boolean hostile, boolean swarm) {
    public Occupant {
      Objects.requireNonNull(space);
      Objects.requireNonNull(size);
    }
  }

  public static MovementCostMap build(
      CostGrid terrain,
      CreatureSize size,
      boolean swarm,
      boolean crawling,
      boolean squeezing,
      List<Occupant> others) {
    int width = terrain.width();
    int height = terrain.height();
    int span = GridSpace.spanOf(size);
    if (squeezing && span > 1) span--;
    int extra = (crawling ? 1 : 0) + (squeezing ? 1 : 0);
    var occupied = new boolean[height][width];
    var stops = new boolean[height][width];
    var hostile = new boolean[height][width];
    for (var other : others) {
      boolean sharesSpace = swarm || other.swarm();
      boolean blocks =
          !sharesSpace && other.hostile() && Math.abs(size.ordinal() - other.size().ordinal()) < 2;
      for (var cell : other.space().cells()) {
        if (!terrain.contains(cell))
          throw new IllegalArgumentException("A creature's footprint extends outside the grid");
        occupied[cell.row()][cell.column()] = true;
        stops[cell.row()][cell.column()] |= !sharesSpace;
        hostile[cell.row()][cell.column()] |= blocks;
      }
    }

    var rows = new ArrayList<String>(height);
    var walls = new ArrayList<String>(height);
    var noStop = new HashSet<Cell>();
    for (int row = 0; row < height; row++) {
      var costs = new StringBuilder(width);
      var solid = new StringBuilder(width);
      for (int column = 0; column < width; column++) {
        boolean wall = column + span > width || row + span > height;
        boolean occupiedByHostile = false;
        boolean cannotStop = false;
        boolean difficult = false;
        if (!wall) {
          for (int y = row; y < row + span; y++) {
            for (int x = column; x < column + span; x++) {
              int tile = terrain.multiplier(x, y);
              wall |= tile == 0;
              occupiedByHostile |= hostile[y][x];
              cannotStop |= stops[y][x];
              difficult |= tile > 1 || occupied[y][x];
            }
          }
        }
        solid.append(wall ? '0' : '1');
        int cost = wall || occupiedByHostile ? 0 : 1 + extra + (difficult ? 1 : 0);
        costs.append((char) ('0' + cost));
        if (cost > 0 && cannotStop) noStop.add(new Cell(column, row));
      }
      rows.add(costs.toString());
      walls.add(solid.toString());
    }
    return new MovementCostMap(new CostGrid(rows), new CostGrid(walls), noStop);
  }

  public JavaPathfinder.Query query(
      Cell start, DistanceMetric metric, boolean allowCorners, int parity, int budget) {
    return new JavaPathfinder.Query(
        costs, start, metric, allowCorners, parity, budget, noStop, cornerTerrain);
  }
}
