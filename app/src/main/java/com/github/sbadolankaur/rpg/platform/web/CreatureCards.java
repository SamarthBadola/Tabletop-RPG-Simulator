package com.github.sbadolankaur.rpg.platform.web;

/** Presentation states shared by sheets, encounter cards and the map. */
public final class CreatureCards {
  private CreatureCards() {}

  /**
   * Dead only at 0 hit points, whatever death saves remain. Down can outlast healing (unconscious).
   */
  public static String state(int hitPoints, boolean dead, boolean unconscious) {
    if (dead && hitPoints == 0) return "dead";
    return hitPoints == 0 || unconscious ? "down" : null;
  }
}
