package com.github.sbadolankaur.rpg.engine.hazard;

import java.util.UUID;

/**
 * What a poison needs from the dice and the saving throw code. The adapter records every roll, so a
 * replay gives the same result (E-152).
 */
public interface PoisonRolls {
  int rollDamage(String roll, String damageType);

  boolean saveSucceeds(UUID creature, String ability, int dc);
}
