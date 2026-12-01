package com.github.sbadolankaur.rpg.engine.hazard;

import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Exposing a creature to a poison (RS-ENV-052, T-92). The DM exposes the creature. The engine runs
 * the saving throw and the effects in the order of the data, or sets a timer on the game clock when
 * the poison has a delay. The exposure id is the source tag of the poison's condition, so two
 * poisons never cancel each other.
 */
public final class Poisons {
  private Poisons() {}

  /**
   * @param exposure the id of this exposure, supplied by the application, and the source tag
   * @param nowSeconds the game clock now, in seconds
   */
  public static List<PoisonOutcome> expose(
      PoisonDefinition poison, UUID creature, UUID exposure, long nowSeconds, PoisonRolls rolls) {
    if (poison.delaySeconds() > 0) {
      long fireAt = Math.addExact(nowSeconds, poison.delaySeconds());
      return List.of(new PoisonOutcome.TimerSet(creature, exposure, fireAt));
    }
    return takeHold(poison, creature, exposure, nowSeconds, rolls);
  }

  /** The timer of a delayed poison fires. The save and the effects happen now. */
  public static List<PoisonOutcome> timerFires(
      PoisonDefinition poison, UUID creature, UUID exposure, long nowSeconds, PoisonRolls rolls) {
    return takeHold(poison, creature, exposure, nowSeconds, rolls);
  }

  private static List<PoisonOutcome> takeHold(
      PoisonDefinition poison, UUID creature, UUID exposure, long now, PoisonRolls rolls) {
    var outcomes = new ArrayList<PoisonOutcome>();
    boolean success = rolls.saveSucceeds(creature, poison.saveAbility(), poison.dc());
    outcomes.add(
        new PoisonOutcome.SaveRolled(creature, poison.saveAbility(), poison.dc(), success));
    if (success && poison.onSuccess() == HazardEffect.OnSuccess.NONE) return List.copyOf(outcomes);
    for (var effect : poison.effects()) {
      switch (effect) {
        case PoisonEffect.Damage damage -> {
          int rolled = rolls.rollDamage(damage.roll(), damage.damageType());
          int amount = success ? rolled / 2 : rolled;
          outcomes.add(
              new PoisonOutcome.DamageDealt(
                  creature, damage.damageType(), rolled, amount, success));
        }
        case PoisonEffect.Condition condition -> {
          if (!success) {
            var end =
                poison.durationSeconds() == null
                    ? ConditionInstance.End.untilDispelled()
                    : ConditionInstance.End.clock(Math.addExact(now, poison.durationSeconds()));
            var instance = new ConditionInstance(condition.condition(), exposure, end);
            outcomes.add(new PoisonOutcome.ConditionApplied(creature, instance));
          }
        }
      }
    }
    return List.copyOf(outcomes);
  }
}
