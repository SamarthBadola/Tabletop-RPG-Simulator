package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.dice.DiceExpression;
import com.github.sbadolankaur.rpg.engine.dice.RollPlan;
import com.github.sbadolankaur.rpg.engine.monster.EncounterXp;
import com.github.sbadolankaur.rpg.engine.monster.HookedDamage;
import com.github.sbadolankaur.rpg.engine.monster.LegendaryResistance;
import com.github.sbadolankaur.rpg.engine.monster.Recharge;
import com.github.sbadolankaur.rpg.engine.monster.Regeneration;
import com.github.sbadolankaur.rpg.engine.monster.SpecialTraits;
import com.github.sbadolankaur.rpg.engine.monster.TraitRules;
import com.github.sbadolankaur.rpg.engine.monster.ZeroHitPointHook;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Disclosure;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Option;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Point;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Step;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** The glue between a spawned monster and the zero-hit-point hook (Step 12). */
final class MonsterHooks {
  private MonsterHooks() {}

  /** The names of the traits on a monster definition. */
  static List<String> traitNames(Map<String, ?> definition) {
    var names = new ArrayList<String>();
    if (definition.get("traits") instanceof List<?> traits) {
      for (var trait : traits) {
        if (trait instanceof Map<?, ?> fields && fields.get("name") instanceof String name) {
          names.add(name);
        }
      }
    }
    return names;
  }

  /** The zero-hit-point traits of a creature. Players have none. */
  static ZeroHitPointHook.Defender defender(Context context, Creature creature) {
    String monster = creature.entry().monster();
    if (monster == null) return ZeroHitPointHook.Defender.NONE;
    return context
        .content
        .find("monster", monster)
        .map(definition -> SpecialTraits.defender(traitNames(definition.fields())))
        .orElse(ZeroHitPointHook.Defender.NONE);
  }

  /** Stores the Regeneration marks after the creature's hit points were written. */
  static void writeMarks(Context context, UUID combatant, HookedDamage.Resolution resolution) {
    var marks = resolution.marks();
    if (marks == null) return;
    var entry = context.entries.get(combatant);
    if (entry.dyingByTrait() != marks.dyingByTrait()
        || entry.regenSuppressed() != marks.suppressed()) {
      context.update(entry.marks(marks.dyingByTrait(), marks.suppressed()));
    }
  }

  /**
   * The start-of-turn step of Regeneration (RS-MON-036). A creature without the trait is left
   * alone. The step runs before the death-save check, so a monster held at 0 by the trait never
   * makes a death save.
   */
  static void startOfTurn(Context context, Creature creature) {
    rechargeTurn(context, creature);
    if (!defender(context, creature).regeneration()) return;
    var entry = creature.entry();
    var before = creature.vitals().health();
    var turn =
        Regeneration.turnStart(
            before, new Regeneration.State(entry.dyingByTrait(), entry.regenSuppressed()));
    var id = entry.id();
    if (!turn.health().equals(before)) {
      context.health(creature, turn.health());
      if (turn.health().state()
          == com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State.DEAD) {
        context.dm("RegenerationFailed", Map.of("combatantId", id));
      } else {
        context.dm("Regenerated", Map.of("combatantId", id, "regained", turn.regained()));
      }
    }
    var current = context.entries.get(id);
    if (current.dyingByTrait() != turn.state().dyingByTrait()
        || current.regenSuppressed() != turn.state().suppressed()) {
      context.update(current.marks(turn.state().dyingByTrait(), turn.state().suppressed()));
    }
  }

  /**
   * How many attacks the Attack action gives a monster: the attacks its Multiattack lists, or one.
   * The listed attacks are counted, and the player or DM still picks which one each swing uses.
   */
  static int attacksPerAction(JsonNode monster) {
    int most = 1;
    for (var action : monster.path("actions")) {
      most = Math.max(most, action.path("attacks").size());
    }
    return most;
  }

  /** The legendary action points a monster definition grants, or 0 (RS-MON-028). */
  static int legendaryUses(Context context, String monster) {
    if (monster == null) return 0;
    return context
        .content
        .find("monster", monster)
        .map(definition -> legendaryUses(definition.fields()))
        .orElse(0);
  }

  static int legendaryUses(Map<String, ?> definition) {
    return definition.get("legendaryActions") instanceof Map<?, ?> block
            && block.get("uses") instanceof Number uses
        ? uses.intValue()
        : 0;
  }

  /** A legendary creature regains all its points at the start of its turn (RS-MON-028). */
  static void refillLegendary(Context context, Entry entry) {
    int uses = legendaryUses(context, entry.monster());
    if (uses > 0 && entry.legendaryPoints() != uses) context.update(entry.legendary(uses));
  }

  /** The experience points a monster definition is worth, read from its challenge block. */
  static int xp(Map<String, ?> definition) {
    return definition.get("challenge") instanceof Map<?, ?> challenge
            && challenge.get("xp") instanceof Number xp
        ? xp.intValue()
        : 0;
  }

  /**
   * The encounter's XP total for the DM to read (RS-MON-044 to RS-MON-046). Nothing is awarded to a
   * character. Created creatures are left out once the combatant records them.
   */
  static long encounterXp(List<Entry> entries, ContentSet content) {
    var members = new java.util.ArrayList<EncounterXp.Member>();
    for (var entry : entries) {
      if (entry.monster() == null) continue;
      int xp = content.find("monster", entry.monster()).map(found -> xp(found.fields())).orElse(0);
      members.add(new EncounterXp.Member(xp, false, false));
    }
    return EncounterXp.total(members);
  }

  static final String PACK_TACTICS = "Pack Tactics";
  static final String MARTIAL_ADVANTAGE = "Martial Advantage";
  static final String SURPRISE_ATTACK = "Surprise Attack";

  /** The trait names of a creature. Players have none. */
  static List<String> traits(Context context, Creature creature) {
    String monster = creature.entry().monster();
    if (monster == null) return List.of();
    return context
        .content
        .find("monster", monster)
        .map(definition -> traitNames(definition.fields()))
        .orElse(List.of());
  }

  /** Whether the creature has a trait that reads whether an ally is next to the target. */
  static boolean readsAllyNextToTarget(Context context, Creature creature) {
    var names = traits(context, creature);
    return names.contains(PACK_TACTICS) || names.contains(MARTIAL_ADVANTAGE);
  }

  /**
   * Pack Tactics (RS-MON-019). Without a grid the DM says whether an ally is next to the target, so
   * an answer that was not given counts as no.
   */
  static boolean packTactics(Context context, Creature attacker, Boolean allyNextToTarget) {
    return traits(context, attacker).contains(PACK_TACTICS)
        && TraitRules.packTacticsAdvantage(Boolean.TRUE.equals(allyNextToTarget));
  }

  /**
   * The extra dice of Martial Advantage (RS-MON-020) or Surprise Attack (RS-MON-021) for a hit, or
   * null. Martial Advantage is spent once per turn. The dice double on a critical hit when rolled.
   */
  static RollPlan extraDamage(
      Context context, Creature attacker, Creature target, boolean hit, Boolean allyNextToTarget) {
    var names = traits(context, attacker);
    var id = attacker.entry().id();
    if (names.contains(MARTIAL_ADVANTAGE)
        && TraitRules.martialAdvantageApplies(
            hit,
            Boolean.TRUE.equals(allyNextToTarget),
            context.table.budget().sneakAttackUsed().contains(id))) {
      CombatActions.spend(context, budget -> budget.sneakAttack(id));
      return extra(MARTIAL_ADVANTAGE);
    }
    if (names.contains(SURPRISE_ATTACK)
        && TraitRules.surpriseAttackApplies(
            hit, context.table.round(), target.entry().tactics().surprised())) {
      return extra(SURPRISE_ATTACK);
    }
    return null;
  }

  private static RollPlan extra(String name) {
    return RollPlan.builder().dice(name, name, DiceExpression.parse("2d6"), true).build();
  }

  /** The recharge abilities of a monster definition, in stat-block order (RS-MON-009). */
  static List<Recharge.Ability> rechargeAbilities(Map<String, ?> definition) {
    var abilities = new ArrayList<Recharge.Ability>();
    if (definition.get("actions") instanceof List<?> actions) {
      for (var action : actions) {
        if (action instanceof Map<?, ?> fields
            && fields.get("name") instanceof String name
            && fields.get("recharge") instanceof Map<?, ?> recharge
            && recharge.get("threshold") instanceof Number threshold) {
          abilities.add(new Recharge.Ability(name, threshold.intValue()));
        }
      }
    }
    return abilities;
  }

  /** The START_OF_OWN_TURN step: one d6 for each spent ability (RS-MON-009, RS-MON-R15). */
  static void rechargeTurn(Context context, Creature creature) {
    var entry = creature.entry();
    if (entry.monster() == null || entry.rechargeSpent().isEmpty()) return;
    var abilities =
        context
            .content
            .find("monster", entry.monster())
            .map(definition -> rechargeAbilities(definition.fields()))
            .orElse(List.of());
    var turn = Recharge.startOfTurn(abilities, entry.rechargeSpent(), context.random());
    for (var roll : turn.rolls()) {
      context.dm(
          "RechargeRolled",
          Map.of(
              "combatantId",
              entry.id(),
              "ability",
              roll.id(),
              "die",
              roll.die(),
              "recharged",
              roll.recharged()));
    }
    if (!turn.spent().equals(entry.rechargeSpent())) context.update(entry.recharge(turn.spent()));
  }

  /** Marks a recharge ability as used. A spent ability cannot be used until it recharges. */
  static void spendRecharge(Context context, UUID combatant, String ability) {
    var entry = context.entries.get(combatant);
    context.update(entry.recharge(Recharge.spend(entry.rechargeSpent(), ability)));
  }

  static final String LEGENDARY_RESISTANCE = "Legendary Resistance";

  /** The uses a day of Legendary Resistance in a monster definition, or 0 (RS-MON-032). */
  static int resistanceUses(Map<String, ?> definition) {
    if (definition.get("traits") instanceof List<?> traits) {
      for (var trait : traits) {
        if (trait instanceof Map<?, ?> fields
            && LEGENDARY_RESISTANCE.equals(fields.get("name"))
            && fields.get("limit") instanceof Map<?, ?> limit
            && limit.get("uses") != null) {
          try {
            return Integer.parseInt(String.valueOf(limit.get("uses")));
          } catch (NumberFormatException notANumber) {
            return 0;
          }
        }
      }
    }
    return 0;
  }

  static boolean hasLegendaryResistance(Context context, Creature creature) {
    String monster = creature.entry().monster();
    return monster != null
        && context
            .content
            .find("monster", monster)
            .map(definition -> resistanceUses(definition.fields()) > 0)
            .orElse(false);
  }

  /**
   * Offers the DM Legendary Resistance after a failed saving throw (RS-MON-032, RS-MON-033). The
   * answer is true when a use was spent and the save counts as a success. An automatic failure is
   * offered only when the setting legendaryResistanceOverridesAutoFail is on, so the caller must
   * have listed that setting in its preflight.
   */
  static boolean legendaryResistance(Context context, Creature subject, boolean automatic) {
    String monster = subject.entry().monster();
    if (monster == null) return false;
    int maximum =
        context
            .content
            .find("monster", monster)
            .map(definition -> resistanceUses(definition.fields()))
            .orElse(0);
    if (maximum < 1) return false;
    var entry = context.entries.get(subject.entry().id());
    int remaining = maximum - entry.resistanceUsed();
    if (remaining < 1) return false;
    boolean overrides =
        automatic && context.setting("legendaryResistanceOverridesAutoFail", Boolean.class);
    var uses = new LegendaryResistance.Uses(maximum, remaining);
    var failure =
        automatic ? LegendaryResistance.Failure.AUTOMATIC : LegendaryResistance.Failure.ROLLED;
    if (!LegendaryResistance.isOffered(uses, failure, overrides)) return false;
    String option =
        context
            .reactions()
            .choose(
                Point.AFTER_SAVE_FAIL,
                Step.DEFENDING_RESULT,
                entry.id(),
                List.of(
                    new Option(
                        "legendary-resistance",
                        LEGENDARY_RESISTANCE + " (" + remaining + " left)",
                        false,
                        null,
                        0)),
                new Disclosure(null, null, null));
    if (option == null) return false;
    var spent = LegendaryResistance.choose(uses, true);
    context.update(entry.resistance(maximum - spent.remaining()));
    context.dm(
        "LegendaryResistanceUsed",
        Map.of("combatantId", entry.id(), "remaining", spent.remaining()));
    return true;
  }
}
