package com.github.sbadolankaur.rpg.engine.vision;

public enum SightState {
  SEEN,
  SEEN_OBSCURED,
  NOT_SEEN;

  /** The can-see predicate of E-21 and RS-ENV-016 (a): true unless the target is not seen. */
  public boolean canSee() {
    return this != NOT_SEEN;
  }
}
