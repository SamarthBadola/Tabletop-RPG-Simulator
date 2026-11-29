package com.github.sbadolankaur.rpg.engine.hazard;

import java.util.UUID;

/**
 * What a hazard needs from the dice and the saving throw code. The adapter rolls with the dice
 * engine and records every roll, so a replay gives the same result (E-152).
 */
public interface HazardRolls {
  /** Rolls a damage formula once. */
  int rollDamage(String roll, String damageType);

  /** Whether the creature succeeds on its own saving throw. */
  boolean saveSucceeds(UUID creature, String ability, int dc);
}
