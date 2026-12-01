package com.github.sbadolankaur.rpg.engine.hazard;

import java.util.UUID;

/**
 * What a hazard needs from the dice and the saving throw code. The adapter rolls with the dice
 * engine and records every roll, so a replay gives the same result (E-152).
 */
public interface HazardRolls {
  /** Rolls a damage formula once. */
  int rollDamage(String roll, String damageType);

  default int rollDamage(String roll, String damageType, boolean critical) {
    return rollDamage(roll, damageType);
  }

  default UUID chooseTarget(java.util.List<UUID> creatures) {
    throw new UnsupportedOperationException("This hazard has no attack");
  }

  default AttackResult attack(UUID target, int bonus) {
    throw new UnsupportedOperationException("This hazard has no attack");
  }

  record AttackResult(boolean hit, boolean critical) {}

  /** A previous effect can remove a creature before a later effect asks for its save. */
  default boolean canSave(UUID creature) {
    return true;
  }

  /** Whether the creature succeeds on its own saving throw. */
  boolean saveSucceeds(UUID creature, String ability, int dc);
}
