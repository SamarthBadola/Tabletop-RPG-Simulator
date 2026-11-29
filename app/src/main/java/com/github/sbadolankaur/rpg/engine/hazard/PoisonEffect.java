package com.github.sbadolankaur.rpg.engine.hazard;

/** An effect of a poison, in the order of its data. */
public sealed interface PoisonEffect {
  /** Damage rolled when the poison takes hold. The caller applies resistance and immunity. */
  record Damage(String roll, String damageType) implements PoisonEffect {}

  /** A condition that lasts for the duration of the poison, such as the poisoned condition. */
  record Condition(String condition) implements PoisonEffect {
    public Condition {
      if (condition == null || condition.isBlank()) {
        throw new IllegalArgumentException("A condition needs a key");
      }
    }
  }
}
