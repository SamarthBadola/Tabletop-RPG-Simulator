package com.github.sbadolankaur.rpg.engine.hazard;

import com.github.sbadolankaur.rpg.engine.fall.Fall;
import java.util.UUID;

/** What a firing did, in order. The application applies each one and logs it (RS-ENV-048). */
public sealed interface HazardOutcome {
  record SaveRolled(UUID creature, String ability, int dc, boolean success)
      implements HazardOutcome {}

  /** Damage before resistance. {@code amount} is already halved when {@code halved} is true. */
  record DamageDealt(UUID creature, String damageType, int rolled, int amount, boolean halved)
      implements HazardOutcome {}

  record AttackAttempt(UUID creature, boolean hit, boolean critical) implements HazardOutcome {}

  record ConditionApplied(
      UUID creature, String condition, String clockAmount, long clockUnitSeconds)
      implements HazardOutcome {
    public ConditionApplied(UUID creature, String condition) {
      this(creature, condition, null, 0L);
    }
  }

  /** A fall began (RS-ENV-042). Its damage is rolled and shown separately at the landing. */
  record FallBegan(Fall fall) implements HazardOutcome {}
}
