package com.github.sbadolankaur.rpg.engine.combat;

import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import com.github.sbadolankaur.rpg.engine.kernel.GameClock;
import java.util.Objects;
import java.util.UUID;

/** One source of a condition. Its end is an absolute deadline or an event. */
public record ConditionInstance(
    String key, UUID source, End end, Long creationOrder, SpellTag spell, Escape escape) {
  public ConditionInstance {
    Objects.requireNonNull(key);
    if (end == null) end = End.untilDispelled();
    if (creationOrder == null) creationOrder = 0L;
  }

  public ConditionInstance(String key, UUID source, End end, Long creationOrder, SpellTag spell) {
    this(key, source, end, creationOrder, spell, null);
  }

  public ConditionInstance(String key, UUID source, End end) {
    this(key, source, end, 0L, null, null);
  }

  public ConditionInstance(String key, UUID source, End end, Long creationOrder) {
    this(key, source, end, creationOrder, null, null);
  }

  public ConditionInstance created(long order) {
    return new ConditionInstance(key, source, end, order, spell, escape);
  }

  public ConditionInstance fromSpell(SpellTag tag) {
    return new ConditionInstance(key, source, end, creationOrder, tag, escape);
  }

  /** The way out of a restraint a monster causes (RS-MON-025, RS-MON-027). */
  public ConditionInstance escaping(Escape way) {
    return new ConditionInstance(key, source, end, creationOrder, spell, way);
  }

  /**
   * An ability check against a difficulty class that frees the creature, with disadvantage for
   * Adhesive, and optionally an object (a web) that frees it when its hit points are gone.
   */
  public record Escape(
      com.github.sbadolankaur.rpg.engine.kernel.Ability ability,
      int dc,
      boolean disadvantage,
      WebObject object) {
    public Escape {
      Objects.requireNonNull(ability);
      if (dc < 1 || dc > 40) throw new IllegalArgumentException("Escape DC out of range");
    }
  }

  /** The object that holds a creature: armor class, hit points, vulnerabilities and immunities. */
  public record WebObject(
      String name,
      int armorClass,
      int hitPoints,
      java.util.List<String> vulnerable,
      java.util.List<String> immune) {
    public WebObject {
      vulnerable = vulnerable == null ? java.util.List.of() : java.util.List.copyOf(vulnerable);
      immune = immune == null ? java.util.List.of() : java.util.List.copyOf(immune);
      if (hitPoints < 0) throw new IllegalArgumentException("Negative object hit points");
    }

    /** Hit points left after damage of one type: vulnerability doubles it, immunity removes it. */
    public WebObject damaged(String damageType, int amount) {
      return damaged(damageType, amount, false);
    }

    public WebObject damaged(String damageType, int amount, boolean resistant) {
      int taken =
          CombatHealth.damageAmount(
              amount,
              0,
              false,
              resistant,
              vulnerable.contains(damageType),
              immune.contains(damageType));
      return new WebObject(
          name, armorClass, Math.max(0, hitPoints - Math.max(0, taken)), vulnerable, immune);
    }
  }

  public static final String AFFLICTION_SUPPRESSION_PREFIX = "affliction-suppressed:";

  public boolean internal() {
    return concentrationRecord()
        || key.startsWith(AFFLICTION_SUPPRESSION_PREFIX)
        || key.equals(com.github.sbadolankaur.rpg.engine.spell.SpellHealth.HEROISM_TEMP_HP);
  }

  public boolean concentrationRecord() {
    return key.startsWith("concentration:");
  }

  public record SpellTag(
      String key,
      UUID caster,
      int slotLevel,
      Integer saveDc,
      long startedAt,
      String endsOn,
      String repeatSave,
      com.github.sbadolankaur.rpg.engine.kernel.Ability repeatAbility) {
    public SpellTag(String key, UUID caster, int slotLevel, Integer saveDc, long startedAt) {
      this(key, caster, slotLevel, saveDc, startedAt, null, null, null);
    }
  }

  public ConditionInstance until(End next) {
    return new ConditionInstance(key, source, next, creationOrder, spell, escape);
  }

  public ConditionInstance(String key, UUID source) {
    this(key, source, End.untilDispelled());
  }

  public boolean sameSource(ConditionInstance other) {
    return key.equals(other.key) && Objects.equals(source, other.source);
  }

  public enum Boundary {
    CLOCK,
    START,
    END
  }

  public record End(DurationKind kind, Long round, Long seconds, UUID creature) {
    public End {
      Objects.requireNonNull(kind);
      boolean turn =
          kind == DurationKind.ROUNDS
              || kind == DurationKind.UNTIL_TURN_START
              || kind == DurationKind.UNTIL_TURN_END;
      boolean clock = kind == DurationKind.CLOCK || kind == DurationKind.CONCENTRATION;
      if (kind == DurationKind.INSTANT
          || turn != (round != null)
          || turn != (creature != null)
          || clock != (seconds != null)
          || (round != null && round < 0)
          || (seconds != null && seconds < 0)) {
        throw new IllegalArgumentException("An active condition requires a valid end");
      }
    }

    public static End untilDispelled() {
      return new End(DurationKind.UNTIL_DISPELLED, null, null, null);
    }

    public static End clock(long seconds) {
      return new End(DurationKind.CLOCK, null, seconds, null);
    }

    public static End turn(DurationKind kind, long round, UUID creature) {
      return new End(kind, round, null, creature);
    }

    public boolean expired(long elapsed, int currentRound, UUID acting, Boundary boundary) {
      if (seconds != null) return elapsed >= seconds;
      if (round == null || !creature.equals(acting) || currentRound < round) return false;
      return kind == DurationKind.UNTIL_TURN_END
          ? boundary == Boundary.END
          : boundary == Boundary.START;
    }

    public End afterEncounter(long elapsed, int currentRound) {
      return switch (kind) {
        case ROUNDS ->
            clock(
                Math.addExact(
                    elapsed, GameClock.secondsForRounds(Math.max(0, round - currentRound))));
        case UNTIL_TURN_START, UNTIL_TURN_END -> clock(elapsed);
        default -> this;
      };
    }
  }
}
