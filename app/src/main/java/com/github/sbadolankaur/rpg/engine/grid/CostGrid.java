package com.github.sbadolankaur.rpg.engine.grid;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import java.util.List;

/** A rectangular, row-major anchor grid. Zero blocks entry, and 1 to 9 multiply step cost. */
public record CostGrid(List<String> rows) {
  public static final int MAX_SIDE = 200;

  public CostGrid {
    rows = List.copyOf(rows);
    if (rows.isEmpty() || rows.size() > MAX_SIDE)
      throw new IllegalArgumentException("Grid height must be between 1 and 200");
    int width = rows.getFirst().length();
    if (width < 1 || width > MAX_SIDE)
      throw new IllegalArgumentException("Grid width must be between 1 and 200");
    for (String row : rows) {
      if (row.length() != width || row.chars().anyMatch(c -> c < '0' || c > '9'))
        throw new IllegalArgumentException("Each grid row must have one cost digit per cell");
    }
  }

  public int width() {
    return rows.getFirst().length();
  }

  public int height() {
    return rows.size();
  }

  public boolean contains(Cell cell) {
    return cell.column() >= 0
        && cell.column() < width()
        && cell.row() >= 0
        && cell.row() < height();
  }

  public int multiplier(Cell cell) {
    return multiplier(cell.column(), cell.row());
  }

  int multiplier(int column, int row) {
    return rows.get(row).charAt(column) - '0';
  }
}
