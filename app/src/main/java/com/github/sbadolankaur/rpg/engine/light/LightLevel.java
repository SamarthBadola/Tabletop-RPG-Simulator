package com.github.sbadolankaur.rpg.engine.light;

/** The three light levels of the SRD, in the order used to pick the best one (RS-ENV-001). */
public enum LightLevel {
  DARKNESS,
  DIM,
  BRIGHT;

  /** The better of two levels. */
  public LightLevel best(LightLevel other) {
    return compareTo(other) >= 0 ? this : other;
  }
}
