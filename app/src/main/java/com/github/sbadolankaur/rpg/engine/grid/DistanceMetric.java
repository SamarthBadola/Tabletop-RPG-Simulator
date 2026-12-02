package com.github.sbadolankaur.rpg.engine.grid;

/** Movement costs in hundredths of one 5-foot square. */
public enum DistanceMetric {
  EQUAL_COST(100),
  TRUE_DIAGONAL(141),
  ALTERNATING(100);

  public static final int COST_PER_SQUARE = 100;
  public static final int FEET_PER_SQUARE = 5;
  public static final int COST_PER_FOOT = COST_PER_SQUARE / FEET_PER_SQUARE;
  private final int firstDiagonalCost;

  DistanceMetric(int firstDiagonalCost) {
    this.firstDiagonalCost = firstDiagonalCost;
  }

  public int stepCost(boolean diagonal, int parity) {
    if (!diagonal) return COST_PER_SQUARE;
    return this == ALTERNATING && parity == 1 ? 200 : firstDiagonalCost;
  }

  public int distance(int columns, int rows) {
    int diagonals = Math.min(columns, rows);
    int straight = Math.max(columns, rows) - diagonals;
    return straight * COST_PER_SQUARE
        + diagonals * firstDiagonalCost
        + (this == ALTERNATING ? diagonals / 2 * COST_PER_SQUARE : 0);
  }

  public int nextParity(boolean diagonal, int parity) {
    return this == ALTERNATING && diagonal ? parity ^ 1 : parity;
  }
}
