package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.combat.CombatConditions;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.dice.DiceExpression;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Offer;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Option;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Point;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Step;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import com.github.sbadolankaur.rpg.engine.spell.SpellTurn;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class SpellReactions {
  static final String MAGIC_MISSILE = "srd-5.1:magic-missile";
  private static final String COUNTERSPELL = "srd-5.1:counterspell";
  private static final String SHIELD = "srd-5.1:shield";
  private static final String SHIELDED = "srd-5.1:spell-shield";

  private SpellReactions() {}

  static boolean canCounter(Context context, Creature caster) {
    return !counterOffers(context, caster.entry().id()).isEmpty();
  }

  static boolean canShield(Context context, List<UUID> targets) {
    return targets.stream()
        .map(context::creature)
        .anyMatch(
            target -> !shielded(target) && !reactionSlots(context, target, SHIELD, 10).isEmpty());
  }

  static boolean onCast(
      Context context, UUID caster, SpellDefinition spell, int slot, List<UUID> targets) {
    if (context.reactions() == null) return false;
    var initial = counterOffers(context, caster);
    if (!initial.isEmpty()) {
      String info = context.setting("counterspellInfo", String.class);
      if (!info.equals("SILENT")) {
        var told = new HashSet<UUID>();
        for (var offer : initial) {
          var owner = context.creature(offer.decider()).owner();
          if (owner != null && told.add(owner))
            context.tell(
                "CounterspellAlert",
                owner,
                info.equals("REVEAL")
                    ? spell.name() + " is being cast at level " + slot + "."
                    : "A spell is being cast.");
        }
      }
    }
    boolean[] cancelled = {false};
    context
        .reactions()
        .window(
            Point.ON_CAST,
            () -> {
              if (cancelled[0]) return List.of();
              var choices = new ArrayList<>(counterOffers(context, caster));
              if (spell.key().equals(MAGIC_MISSILE))
                targets.stream()
                    .distinct()
                    .map(context::creature)
                    .filter(target -> !shielded(target))
                    .flatMap(target -> reactionSlots(context, target, SHIELD, 10).stream())
                    .forEach(choices::add);
              return choices;
            },
            null,
            (decider, key) -> {
              String[] option = key.split("/");
              int level = Integer.parseInt(option[1]);
              if (option[0].equals(COUNTERSPELL)) {
                var reaction = castReaction(context, decider, COUNTERSPELL, level);
                if (reaction == null) return;
                boolean success = slot <= level;
                if (!success) {
                  var casterSpell =
                      SpellDefinition.profile(context.content, reaction.caster().classKey())
                          .orElseThrow();
                  var results =
                      CombatActions.resolveCheck(
                          context,
                          new CombatActions.Check(
                              context.table.acting(),
                              List.of(decider),
                              casterSpell.ability(),
                              null,
                              10 + slot,
                              false,
                              Map.of(),
                              null,
                              null,
                              false,
                              false,
                              false,
                              null));
                  success = Boolean.TRUE.equals(results.getFirst().get("success"));
                }
                if (success) {
                  cancelled[0] = true;
                  context.dm(
                      "SpellCountered",
                      Map.of("actorId", caster, "spellKey", spell.key(), "counteredBy", decider));
                }
              } else shield(context, decider, level);
            });
    return cancelled[0];
  }

  static boolean defendHit(
      Context context, UUID target, CombatRolls.Attack attack, UUID attacker, int criticalOn) {
    if (context.reactions() == null) return true;
    var defender = context.creature(target);
    int before = armor(defender);
    context
        .reactions()
        .window(
            Point.AFTER_HIT,
            () ->
                shielded(context.creature(target))
                    ? List.of()
                    : reactionSlots(context, context.creature(target), SHIELD, 10),
            null,
            (decider, option) -> shield(context, decider, Integer.parseInt(option.split("/")[1])));
    boolean hit =
        CombatRolls.attackOutcome(
                attack.roll(),
                attack.target() + armor(context.creature(target)) - before,
                criticalOn,
                attack.critical())
            .hit();
    if (!hit) context.dm("ShieldBlockedAttack", Map.of("actorId", attacker, "targetId", target));
    return hit;
  }

  private static void shield(Context context, UUID decider, int level) {
    var reaction = castReaction(context, decider, SHIELD, level);
    if (reaction == null) return;
    var reactor = context.creature(decider);
    int nextTurn =
        reactor.entry().tactics().lastTurn() < context.table.round()
            ? context.table.round()
            : context.table.round() + 1;
    CombatEffects.add(
        context,
        reactor,
        new ConditionInstance(
                SHIELDED,
                reaction.instance(),
                context.scene
                    ? ConditionInstance.End.clock(Math.addExact(context.seconds, 6))
                    : ConditionInstance.End.turn(DurationKind.UNTIL_TURN_START, nextTurn, decider))
            .fromSpell(
                new ConditionInstance.SpellTag(SHIELD, decider, level, null, context.seconds)));
  }

  private record ReactionCast(CombatSpellcasting.Caster caster, UUID instance) {}

  private static ReactionCast castReaction(Context context, UUID decider, String key, int level) {
    var spell = SpellDefinition.find(context.content, key).orElseThrow();
    var reactor = context.creature(decider);
    var casting = CombatSpellcasting.known(context, reactor, spell);
    UUID instance =
        CombatSpellcasting.commit(
            context,
            reactor,
            spell,
            level,
            casting,
            SpellTurn.CastingTime.REACTION,
            List.of(),
            SpellMaterials.select(context.content, context.inventory(reactor), spell, null));
    boolean countered =
        context.reactions().nested(key, () -> onCast(context, decider, spell, level, List.of()));
    SpellConditions.endOnCast(context, decider);
    return countered ? null : new ReactionCast(casting, instance);
  }

  private static List<Offer> counterOffers(Context context, UUID caster) {
    var source = context.creature(caster);
    return context.entries.values().stream()
        .filter(Encounters::present)
        .filter(entry -> !entry.id().equals(caster) && entry.initiative() != null)
        .map(entry -> context.creature(entry.id()))
        .filter(
            reactor ->
                CombatConditions.canSee(
                    reactor.conditions(),
                    source.conditions(),
                    source.entry().tactics().hiddenFrom(reactor.entry().id())))
        .flatMap(reactor -> reactionSlots(context, reactor, COUNTERSPELL, 0).stream())
        .toList();
  }

  private static List<Offer> reactionSlots(
      Context context, Creature reactor, String key, int priority) {
    if (!CombatActions.canReact(reactor) || context.alwaysPass(reactor, key)) return List.of();
    var spell = SpellDefinition.find(context.content, key).orElse(null);
    if (spell == null) return List.of();
    var casting = CombatSpellcasting.known(context, reactor, spell);
    if (casting == null
        || !CombatSpellcasting.permits(context, reactor, spell, SpellTurn.CastingTime.REACTION)
        || !context.proficientArmor(reactor)
        || !CombatSpellcasting.componentsAvailable(
            context, reactor, spell, casting.classKey(), null)) return List.of();
    return casting.slots().availableFrom(spell.level()).stream()
        .map(
            level ->
                new Offer(
                    Step.DEFENDING_RESULT,
                    reactor.entry().id(),
                    reactor.entry().initiative(),
                    priority,
                    new Option(
                        spell.key() + "/" + level,
                        spell.name() + " (level " + level + ")",
                        true,
                        "spell_slot_" + level,
                        1)))
        .toList();
  }

  static int armor(Creature creature) {
    var conditions = creature.conditions();
    int base =
        conditions.contains(SpellConditions.MAGE_ARMOR)
            ? Math.max(
                creature.armor(),
                13
                    + creature
                        .abilities()
                        .get(com.github.sbadolankaur.rpg.engine.kernel.Ability.DEX))
            : creature.armor();
    return base
        + (shielded(creature) ? 5 : 0)
        + (conditions.contains(SpellFocus.HASTED) ? 2 : 0)
        + (conditions.contains(SpellConditions.FAITH_ARMOR) ? 2 : 0)
        - (conditions.contains(SpellConditions.SLOWED) ? 2 : 0);
  }

  private static boolean shielded(Creature creature) {
    return creature.conditions().contains(SHIELDED);
  }

  static void missiles(Context context, UUID caster, List<UUID> targetIds, int slot) {
    int darts = com.github.sbadolankaur.rpg.engine.spell.SpellScaling.missileDarts(slot);
    boolean oneRoll = context.setting("missileRoll", String.class).equals("ONE_ROLL");
    boolean oneSource = context.setting("missileDamageSources", String.class).equals("SINGLE");
    var pool = new LinkedHashMap<UUID, Integer>();
    Integer shared = null;
    for (int i = 0; i < darts; i++) {
      var target = targetIds.size() == 1 ? targetIds.getFirst() : targetIds.get(i);
      if (shielded(context.creature(target))) continue;
      if (shared == null || !oneRoll) {
        var roll = DiceExpression.parse("1d4+1").roll(context.random());
        context.dice("Magic Missile", caster, roll);
        shared = CuttingWords.lowerDamage(context, caster, roll.total());
      }
      if (oneSource) pool.merge(target, shared, Math::addExact);
      else CombatSpellcasting.damage(context, target, "force", shared);
    }
    pool.forEach((target, value) -> CombatSpellcasting.damage(context, target, "force", value));
  }
}
