package com.github.sbadolankaur.rpg.engine.fall;

/** The damage rules of a fall (RS-ENV-037 to RS-ENV-039). */
public final class FallRules {
  public static final int FEET_PER_DIE = 10;
  public static final int MAXIMUM_DICE = 20;

  private FallRules() {}

  /** The distance rounded down to a multiple of 10 feet. Rounding happens once, here. */
  public static int roundedDistance(FallDistanceProvider provider, FallRequest request) {
    return roundDown(provider.distanceFeet(request));
  }

  static int roundDown(int feet) {
    if (feet < 0) throw new IllegalArgumentException("A fall cannot be negative");
    return feet / FEET_PER_DIE * FEET_PER_DIE;
  }

  /** One d6 for every full 10 feet, to a maximum of 20 dice. */
  public static int dice(int roundedFeet) {
    return Math.min(MAXIMUM_DICE, roundedFeet / FEET_PER_DIE);
  }

  /** What happens when a creature lands. */
  public record Landing(int dice, boolean avoidsDamage, boolean prone) {
    /** The dice expression to roll, or null when no damage is taken. */
    public String damage() {
      return avoidsDamage || dice == 0 ? null : dice + "d6";
    }
  }

  /**
   * The landing of a fall. A creature avoids damage when the distance is under 10 feet, when the DM
   * override is none, when an effect says it takes no fall damage, or when it is immune to the
   * damage. Resistance does not avoid damage. It lands prone unless it avoids damage, after the
   * damage is applied.
   *
   * @param overrideDice the DM's number of dice, or null for the rule (0 is none)
   */
  public static Landing landing(
      int roundedFeet, Integer overrideDice, boolean noFallDamageEffect, boolean immune) {
    int dice = overrideDice == null ? dice(roundedFeet) : Math.min(MAXIMUM_DICE, overrideDice);
    if (dice < 0) throw new IllegalArgumentException("A number of dice cannot be negative");
    boolean avoids =
        roundedFeet < FEET_PER_DIE
            || overrideDice != null && overrideDice == 0
            || noFallDamageEffect
            || immune;
    return new Landing(dice, avoids, !avoids);
  }
}
