package com.github.sbadolankaur.rpg.engine.hazard;

/**
 * A check named by the data of a hazard (RS-ENV-050): a skill or an ability, and the DC it must
 * meet. The check itself is an ordinary d20 test of Part A.
 */
public record HazardCheck(String check, int dc) {
  public HazardCheck {
    if (check == null || check.isBlank()) throw new IllegalArgumentException("A check is needed");
    if (dc < 1 || dc > 40) throw new IllegalArgumentException("A DC is from 1 to 40");
  }
}
