package com.github.sbadolankaur.rpg.engine.grid.geometry;

/**
 * How a step is priced (spec 4.1). Costs are integers, 100 for 5 feet, so budgets are exact and no
 * floating point is used.
 */
public enum Metric {
  EQUAL_COST("equal_cost"),
  TRUE_DIAGONAL("true_diagonal"),
  ALTERNATING("alternating");

  public static final int ORTHOGONAL = 100;

  private final String key;

  Metric(String key) {
    this.key = key;
  }

  public String key() {
    return key;
  }

  /** The base cost of one step. The parity is the number of diagonals already taken, modulo 2. */
  public int baseCost(boolean diagonal, int parity) {
    if (!diagonal) return ORTHOGONAL;
    return switch (this) {
      case EQUAL_COST -> 100;
      case TRUE_DIAGONAL -> 141;
      case ALTERNATING -> parity == 0 ? 100 : 200;
    };
  }

  /** The parity after a step. Only the alternating metric keeps one. */
  public int nextParity(boolean diagonal, int parity) {
    if (this != ALTERNATING) return 0;
    return diagonal ? 1 - parity : parity;
  }

  /** The metric of a request key, or null when the key is not one of the three. */
  public static Metric ofKey(String key) {
    for (var metric : values()) {
      if (metric.key.equals(key)) return metric;
    }
    return null;
  }
}
