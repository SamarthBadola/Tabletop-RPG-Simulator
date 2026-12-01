package com.github.sbadolankaur.rpg.engine.vision;

/** How well a cell hides what stands in it (RS-ENV-009). */
public enum Obscurement {
  NONE,
  LIGHT,
  HEAVY;

  /** The worse of two values. */
  public Obscurement worse(Obscurement other) {
    return compareTo(other) >= 0 ? this : other;
  }
}
