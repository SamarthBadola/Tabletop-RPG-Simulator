package com.github.sbadolankaur.rpg.engine.hazard;

import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import java.util.UUID;

/** What an exposure did, in order. The application applies each one and logs it. */
public sealed interface PoisonOutcome {
  record SaveRolled(UUID creature, String ability, int dc, boolean success)
      implements PoisonOutcome {}

  /** Damage before resistance. {@code amount} is already halved when {@code halved} is true. */
  record DamageDealt(UUID creature, String damageType, int rolled, int amount, boolean halved)
      implements PoisonOutcome {}

  /**
   * A condition with its own source tag, the exposure id, and a deadline on the game clock. Two
   * poisons never share a source, so one never removes the condition of the other.
   */
  record ConditionApplied(UUID creature, ConditionInstance instance) implements PoisonOutcome {}

  /** The poison acts later. The timer fires at this second of the game clock. */
  record TimerSet(UUID creature, UUID exposure, long fireAtSeconds) implements PoisonOutcome {}
}
