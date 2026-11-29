package com.github.sbadolankaur.rpg.engine.hazard;

/**
 * The states of a hazard instance (13.9). HIDDEN and DETECTED hazards can fire. A hazard that has
 * fired is TRIGGERED when its data says it resets and SPENT when it does not. DISABLED hazards do
 * not fire.
 */
public enum HazardState {
  HIDDEN,
  DETECTED,
  DISABLED,
  TRIGGERED,
  SPENT;

  public boolean canFire() {
    return this == HIDDEN || this == DETECTED;
  }
}
