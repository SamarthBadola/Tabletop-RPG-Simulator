package com.github.sbadolankaur.rpg.engine.hazard;

import java.util.List;

/**
 * One effect of a hazard, in the order of its data (RS-ENV-044, RS-ENV-048). The content layer
 * reads these from the pack. The engine does not know the pack format.
 */
public sealed interface HazardEffect {
  /** Damage rolled once for everyone it reaches. The caller applies resistance and immunity. */
  record Damage(String roll, String damageType) implements HazardEffect {}

  /** Starts a fall of the given distance for each creature it reaches (RS-ENV-042). */
  record StartFall(int distanceFeet) implements HazardEffect {
    public StartFall {
      if (distanceFeet < 0) throw new IllegalArgumentException("A fall cannot be negative");
    }
  }

  record Condition(String condition, String clockAmount, long clockUnitSeconds)
      implements HazardEffect {
    public Condition(String condition) {
      this(condition, null, 0L);
    }
  }

  record Attack(int count, int bonus, List<HazardEffect> onHit) implements HazardEffect {
    public Attack {
      if (count < 1) throw new IllegalArgumentException("An attack needs a positive count");
      onHit = List.copyOf(onHit);
    }
  }

  /** What a successful saving throw does to the effects of a {@link Save}. */
  enum OnSuccess {
    NONE,
    HALF
  }

  /**
   * A saving throw that every creature reached makes for itself. The nested effects apply in full
   * to a creature that fails. On a success they do not apply (NONE), or only damage applies, halved
   * (HALF).
   */
  record Save(String ability, int dc, OnSuccess onSuccess, List<HazardEffect> effects)
      implements HazardEffect {
    public Save {
      if (dc < 1) throw new IllegalArgumentException("A saving throw needs a DC");
      effects = List.copyOf(effects);
    }
  }
}
