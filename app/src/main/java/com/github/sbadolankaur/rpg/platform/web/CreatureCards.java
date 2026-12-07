package com.github.sbadolankaur.rpg.platform.web;

/** Presentation states shared by sheets, encounter cards and the map. */
public final class CreatureCards {
  private CreatureCards() {}

  public static String state(int hitPoints, boolean dead, boolean unconscious) {
    if (dead) return "dead";
    return hitPoints == 0 || unconscious ? "down" : null;
  }
}
