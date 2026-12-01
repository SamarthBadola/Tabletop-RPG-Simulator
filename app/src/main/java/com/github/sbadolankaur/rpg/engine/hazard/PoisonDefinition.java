package com.github.sbadolankaur.rpg.engine.hazard;

import java.util.List;

/**
 * A poison as the engine sees it (RS-ENV-052): a delivery, a saving throw, effects and a duration
 * on the game clock. A delay turns the poison into a timer, such as a poison that acts at midnight.
 *
 * @param durationSeconds how long a condition lasts in game seconds, or null when it lasts until
 *     cured
 * @param delaySeconds how long after the exposure the poison takes hold, or 0 for at once
 */
public record PoisonDefinition(
    String key,
    PoisonDelivery delivery,
    String saveAbility,
    int dc,
    HazardEffect.OnSuccess onSuccess,
    List<PoisonEffect> effects,
    Long durationSeconds,
    long delaySeconds) {
  public PoisonDefinition(
      String key,
      PoisonDelivery delivery,
      String saveAbility,
      int dc,
      HazardEffect.OnSuccess onSuccess,
      List<PoisonEffect> effects,
      long durationSeconds,
      long delaySeconds) {
    this(
        key,
        delivery,
        saveAbility,
        dc,
        onSuccess,
        effects,
        Long.valueOf(durationSeconds),
        delaySeconds);
  }

  public PoisonDefinition {
    if (key == null || key.isBlank()) throw new IllegalArgumentException("A poison needs a key");
    if (delivery == null || saveAbility == null || onSuccess == null) {
      throw new IllegalArgumentException("A poison needs a delivery, a save and an outcome");
    }
    if (dc < 1 || dc > 40) throw new IllegalArgumentException("A DC is from 1 to 40");
    if (effects == null || effects.isEmpty()) {
      throw new IllegalArgumentException("A poison needs effects");
    }
    if (durationSeconds != null && durationSeconds < 0 || delaySeconds < 0) {
      throw new IllegalArgumentException("A time is not negative");
    }
    effects = List.copyOf(effects);
    boolean hasCondition = effects.stream().anyMatch(e -> e instanceof PoisonEffect.Condition);
    if (hasCondition && durationSeconds != null && durationSeconds == 0) {
      throw new IllegalArgumentException("A condition of a poison needs a duration");
    }
  }
}
