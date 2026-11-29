package com.github.sbadolankaur.rpg.engine.monster;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * The ordered handlers between applying damage and the death step (RS-MON-013, E-117). Instant
 * death is checked first and is never replaced. The first handler that applies and stops the
 * outcome ends the chain.
 */
public final class ZeroHitPointHook {
  public enum Kind {
    STAY_UP,
    DELAY_DEATH
  }

  public enum Outcome {
    DIES,
    STAYS_UP,
    DELAYED
  }

  /** The damage that took the creature to 0. Types are those left after resistance. */
  public record Damage(int taken, Set<String> types, boolean critical, boolean instantDeath) {
    public Damage {
      types = Set.copyOf(types);
    }
  }

  /** A save the hook asks the caller to roll, as an ordinary saving throw (RS-MON-014). */
  public record Save(String ability, int dc) {}

  public interface SaveRoller {
    boolean succeeds(Save save);
  }

  public sealed interface Handler permits StayUp, DelayDeath {
    Kind kind();
  }

  /** Undead Fortitude: a save with DC {@code dcBase} plus the damage taken keeps it at 1. */
  public record StayUp(
      String ability, int dcBase, Set<String> exceptTypes, boolean exceptCritical, int hitPoints)
      implements Handler {
    public StayUp {
      exceptTypes = Set.copyOf(exceptTypes);
    }

    @Override
    public Kind kind() {
      return Kind.STAY_UP;
    }

    boolean applies(Damage damage) {
      if (damage.critical() && exceptCritical) return false;
      return damage.types().stream().noneMatch(exceptTypes::contains);
    }
  }

  /** The troll's Regeneration: the creature falls unconscious and may recover at its turn. */
  public record DelayDeath() implements Handler {
    @Override
    public Kind kind() {
      return Kind.DELAY_DEATH;
    }
  }

  public record Result(Outcome outcome, int hitPoints, List<Save> saves) {
    public Result {
      saves = List.copyOf(saves);
    }
  }

  private ZeroHitPointHook() {}

  public static Result resolve(Damage damage, List<Handler> handlers, SaveRoller roller) {
    if (damage.instantDeath()) return new Result(Outcome.DIES, 0, List.of());
    var saves = new java.util.ArrayList<Save>();
    var ordered = handlers.stream().sorted(Comparator.comparing(Handler::kind)).toList();
    for (var handler : ordered) {
      switch (handler) {
        case StayUp stay -> {
          if (!stay.applies(damage)) continue;
          var save = new Save(stay.ability(), Math.addExact(stay.dcBase(), damage.taken()));
          saves.add(save);
          if (roller.succeeds(save)) return new Result(Outcome.STAYS_UP, stay.hitPoints(), saves);
        }
        case DelayDeath ignored -> {
          return new Result(Outcome.DELAYED, 0, saves);
        }
      }
    }
    return new Result(Outcome.DIES, 0, saves);
  }
}
