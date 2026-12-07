package com.github.sbadolankaur.rpg.engine.hazard;

public sealed interface PoisonEffect {
  /** Damage rolled when the poison takes hold. The caller applies resistance and immunity. */
  record Damage(String roll, String damageType) implements PoisonEffect {}

  record Condition(String condition) implements PoisonEffect {
    public Condition {
      if (condition == null || condition.isBlank()) {
        throw new IllegalArgumentException("A condition needs a key");
      }
    }
  }
}
