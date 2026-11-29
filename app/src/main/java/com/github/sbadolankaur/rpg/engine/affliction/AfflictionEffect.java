package com.github.sbadolankaur.rpg.engine.affliction;

import com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources;
import java.util.List;

/**
 * The four kinds of effect of an affliction definition (RS-MAD-008). A CONDITION applies a
 * condition while the instance is active. A MODIFIER gives disadvantage with a scope. A TRIGGER
 * runs a step when something happens. A FLAG is text for the DM and the player, for what only a
 * person can play (RS-MAD-013).
 */
public sealed interface AfflictionEffect {
  record Condition(String condition) implements AfflictionEffect {
    public Condition {
      if (condition == null || condition.isBlank()) {
        throw new IllegalArgumentException("A condition needs a key");
      }
    }
  }

  /**
   * Disadvantage on the rolls its sources describe. A source with a required condition applies only
   * while the DM has set that condition, such as an anchor more than 30 feet away in version 1.
   */
  record Modifier(List<AdvantageSources.Source> sources) implements AfflictionEffect {
    public Modifier {
      sources = List.copyOf(sources);
    }
  }

  record Trigger(TriggerPoint point, TriggerAction action) implements AfflictionEffect {
    public Trigger {
      if (point == null || action == null) {
        throw new IllegalArgumentException("A trigger needs a point and an action");
      }
    }
  }

  record Flag(String text) implements AfflictionEffect {
    public Flag {
      if (text == null || text.isBlank()) throw new IllegalArgumentException("A flag needs text");
    }
  }

  /** When a trigger runs. */
  enum TriggerPoint {
    AFTER_DAMAGE_TAKEN
  }

  /** What a trigger does. */
  sealed interface TriggerAction {
    /** The instance ends, as paralysis does when the creature takes damage (RS-MAD-009). */
    record EndInstance() implements TriggerAction {}

    /**
     * A saving throw, and an effect for a time on a failure, such as the confusion of long-term
     * madness. The application makes the save and applies the effect named by {@code effect}.
     */
    record SaveOrEffect(String ability, int dc, String effect, long seconds)
        implements TriggerAction {
      public SaveOrEffect {
        if (dc < 1 || dc > 40) throw new IllegalArgumentException("A DC is from 1 to 40");
        if (seconds < 0) throw new IllegalArgumentException("A time is not negative");
      }
    }
  }
}
