package com.github.sbadolankaur.rpg.platform.web;

/** Presentation states shared by sheets, encounter cards and the map. */
public final class CreatureCards {
  private CreatureCards() {}

  /**
   * "dead" only at 0 hit points: a creature with hit points is alive, whatever death saves are
   * still recorded. "down" is 0 hit points or the unconscious condition, which can outlast healing.
   */
  public static String state(int hitPoints, boolean dead, boolean unconscious) {
    if (dead && hitPoints == 0) return "dead";
    return hitPoints == 0 || unconscious ? "down" : null;
  }
}
