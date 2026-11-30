package com.github.sbadolankaur.rpg.engine.monster;

import java.util.Set;

/** The troll's Regeneration (RS-MON-015): its recovery, its suppression and its delayed death. */
public record Regeneration(int amount, Set<String> suppressedBy) {
  public Regeneration {
    suppressedBy = Set.copyOf(suppressedBy);
  }

  public enum Turn {
    REGAINS,
    SUPPRESSED,
    DIES
  }

  /** Damage that gets through resistance and immunity with at least 1 point suppresses it. */
  public boolean suppressedBy(String damageType, int amountAfterDefenses) {
    return amountAfterDefenses >= 1 && suppressedBy.contains(damageType);
  }

  /**
   * At the start of the creature's turn. A creature that fell by the trait dies when the trait is
   * suppressed. The suppression clears at this start of turn either way.
   */
  public static Turn atStartOfTurn(boolean dyingByTrait, boolean suppressed) {
    if (!suppressed) return Turn.REGAINS;
    return dyingByTrait ? Turn.DIES : Turn.SUPPRESSED;
  }
}
