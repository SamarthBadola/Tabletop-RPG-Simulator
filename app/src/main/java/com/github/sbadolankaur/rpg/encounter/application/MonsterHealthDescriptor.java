package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;

enum MonsterHealthDescriptor {
  STEADY("Steady", null),
  WOUNDED("Wounded", null),
  UNCONSCIOUS("Unconscious", "down"),
  DEAD("Dead", "dead");

  final String label;
  final String portraitState;

  MonsterHealthDescriptor(String label, String portraitState) {
    this.label = label;
    this.portraitState = portraitState;
  }

  static MonsterHealthDescriptor visible(
      CombatHealth health, boolean unconscious, boolean permitted) {
    if (!permitted) return null;
    if (health.state() == State.DEAD) return DEAD;
    if (health.current() == 0 || unconscious) return UNCONSCIOUS;
    return 2L * health.current() <= health.maximum() ? WOUNDED : STEADY;
  }
}
