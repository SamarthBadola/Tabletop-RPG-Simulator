package com.github.sbadolankaur.rpg.engine.vision;

/**
 * The special senses of a creature, each with a range in feet; 0 means it has none (RS-ENV-010).
 */
public record Senses(int darkvisionFt, int blindsightFt, int tremorsenseFt, int truesightFt) {
  public static final Senses NORMAL = new Senses(0, 0, 0, 0);

  public Senses {
    if (darkvisionFt < 0 || blindsightFt < 0 || tremorsenseFt < 0 || truesightFt < 0) {
      throw new IllegalArgumentException("A sense range is not negative");
    }
  }

  public Senses withDarkvision(int feet) {
    return new Senses(feet, blindsightFt, tremorsenseFt, truesightFt);
  }

  public Senses withBlindsight(int feet) {
    return new Senses(darkvisionFt, feet, tremorsenseFt, truesightFt);
  }

  public Senses withTremorsense(int feet) {
    return new Senses(darkvisionFt, blindsightFt, feet, truesightFt);
  }

  public Senses withTruesight(int feet) {
    return new Senses(darkvisionFt, blindsightFt, tremorsenseFt, feet);
  }
}
