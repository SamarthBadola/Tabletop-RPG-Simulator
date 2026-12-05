package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.combat.CombatConditions;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class SpellConditions {
  private static final String SLEEP = "srd-5.1:sleep";

  static final String MOCKED = "srd-5.1:mocked";
  static final String FROSTED = "srd-5.1:frosted";
  static final String DISRUPTED = "srd-5.1:reactions-blocked";
  static final String CHILLED = "srd-5.1:healing-blocked";
  private static final String CHILL_UNDEAD = "srd-5.1:chill-touch-undead";
  static final String FAITH_ARMOR = "srd-5.1:faith-armor";
  static final String MAGE_ARMOR = "srd-5.1:mage-armored";
  static final String BLURRED = "srd-5.1:blurred";
  static final String ILLUMINATED = "srd-5.1:glowing";
  static final String BLESSED = "srd-5.1:blessed";
  static final String BANED = "srd-5.1:baned";
  static final String HEROIC = "srd-5.1:heroic";
  static final String SLOWED = "srd-5.1:slowed";
  private static final String WEB = "srd-5.1:web-exposed";
  private static final String HYPNOTIC_PATTERN = "srd-5.1:hypnotic-pattern";
  private static final String BRANDING = "srd-5.1:branding-smite";

  static boolean weaponRider(
      Context context, UUID attacker, UUID target, boolean critical, Map<String, Integer> damage) {
    var active =
        context.creature(attacker).vitals().effects().stream()
            .filter(effect -> effect.key().startsWith("rider:") && effect.spell() != null)
            .collect(
                java.util.stream.Collectors.toMap(
                    effect -> effect.spell().key(),
                    effect -> effect,
                    (first, second) ->
                        second.spell().slotLevel() >= first.spell().slotLevel() ? second : first,
                    java.util.LinkedHashMap::new));
    for (var effect : active.values()) {
      var tag = effect.spell();
      var spell = SpellDefinition.find(context.content, tag.key()).orElseThrow();
      if (!(spell.definition().fields().get("effects") instanceof List<?> definitions)) continue;
      for (var row : definitions) {
        var rider = SpellDefinition.object(row);
        if (!"next_hit_rider".equals(rider.get("type"))) continue;
        int total =
            CombatSpellcasting.formula(
                context,
                spell.name() + " damage",
                attacker,
                SpellDefinition.text(rider, "amount"),
                Map.of("slot_level", (long) tag.slotLevel()),
                critical);
        damage.merge(SpellDefinition.text(rider, "damageType"), total, Math::addExact);
        if (Boolean.TRUE.equals(rider.get("once")))
          CombatEffects.remove(context, context.creature(attacker), effect.key(), effect.source());
        if (BRANDING.equals(spell.key())) {
          CombatEffects.add(
              context,
              context.creature(target),
              new ConditionInstance("srd-5.1:branded", effect.source(), effect.end())
                  .fromSpell(tag));
        }
      }
    }
    return !active.isEmpty();
  }

  private SpellConditions() {}

  static void apply(
      Context context,
      UUID caster,
      UUID target,
      SpellDefinition spell,
      int slot,
      int dc,
      Map<?, ?> effect) {
    String condition = SpellDefinition.text(effect, "condition");
    var creature = context.creature(target);
    if (HYPNOTIC_PATTERN.equals(spell.key()) && creature.immunities().contains("srd-5.1:charmed"))
      return;
    if (creature.immunities().contains(condition)
        || condition.equals("srd-5.1:frightened") && creature.conditions().contains(HEROIC)) return;
    if (spell.key().equals("srd-5.1:hideous-laughter")
        && creature.abilities().get(Ability.INT) <= -3) return;
    if (spell.key().equals("srd-5.1:hold-person")
        && !context.creatureType(creature).equals("humanoid")) return;
    String repeat = SpellDefinition.text(effect, "repeatSave");
    var tag =
        new ConditionInstance.SpellTag(
            spell.key(),
            caster,
            slot,
            dc,
            context.seconds,
            SpellDefinition.text(effect, "endsOn"),
            repeat,
            repeat.isEmpty() ? null : Ability.WIS);
    var duration = spell.section("duration");
    var kind = DurationKind.valueOf(SpellDefinition.text(duration, "kind"));
    UUID boundary = SpellDefinition.text(effect, "creature").equals("target") ? target : caster;
    var end =
        switch (kind) {
          case UNTIL_TURN_START, UNTIL_TURN_END ->
              context.scene
                  ? ConditionInstance.End.clock(Math.addExact(context.seconds, 6))
                  : ConditionInstance.End.turn(kind, nextTurn(context, boundary), boundary);
          case CLOCK ->
              ConditionInstance.End.clock(
                  Math.addExact(
                      context.seconds,
                      Math.multiplyExact(
                          Long.parseLong(SpellDefinition.text(duration, "amount")),
                          SpellDefinition.number(duration, "seconds"))));
          case CONCENTRATION ->
              new ConditionInstance.End(
                  DurationKind.CONCENTRATION,
                  null,
                  Math.addExact(context.seconds, SpellFocus.durationSeconds(spell, slot)),
                  null);
          case UNTIL_DISPELLED -> ConditionInstance.End.untilDispelled();
          default ->
              throw new IllegalStateException("Unsupported spell condition duration: " + kind);
        };
    CombatEffects.add(
        context,
        creature,
        new ConditionInstance(condition, context.spellEffectSource(), end).fromSpell(tag));
    context.dm("SpellConditionApplied", Map.of("targetId", target, "condition", condition));
    if (CHILLED.equals(condition) && "undead".equals(context.creatureType(creature))) {
      var disadvantageEnd =
          context.scene
              ? end
              : ConditionInstance.End.turn(
                  DurationKind.UNTIL_TURN_END, nextTurn(context, caster), caster);
      CombatEffects.add(
          context,
          context.creature(target),
          new ConditionInstance(CHILL_UNDEAD, context.spellEffectSource(), disadvantageEnd)
              .fromSpell(tag));
      context.dm("SpellConditionApplied", Map.of("targetId", target, "condition", CHILL_UNDEAD));
    }
    if (HEROIC.equals(condition))
      CombatEffects.remove(context, context.creature(target), "srd-5.1:frightened", null);
    if (spell.key().equals("srd-5.1:fear")) {
      var worn = new java.util.HashMap<>(context.equipment(creature));
      if (worn.values().removeIf(equipmentSlot -> !"ARMOR".equals(equipmentSlot)))
        context.restoreEquipment(creature, worn);
    }
  }

  static void startTurn(Context context, UUID target) {
    var creature = context.creature(target);
    var web =
        creature.vitals().effects().stream()
            .filter(effect -> WEB.equals(effect.key()) && effect.spell() != null)
            .max(Comparator.comparingInt(SpellConditions::escapeDc))
            .orElse(null);
    if (web != null
        && context.reactions() != null
        && !creature.conditions().contains("srd-5.1:restrained")) {
      var outcomes =
          CombatActions.resolveCheck(
              context,
              new CombatActions.Check(
                  target,
                  List.of(target),
                  Ability.DEX,
                  null,
                  web.spell().saveDc(),
                  true,
                  Map.of(),
                  null,
                  null,
                  false,
                  false,
                  false,
                  null));
      if (!Boolean.TRUE.equals(outcomes.getFirst().get("success")))
        CombatEffects.add(
            context,
            context.creature(target),
            new ConditionInstance("srd-5.1:restrained", web.source(), web.end())
                .fromSpell(web.spell()));
    }
    creature = context.creature(target);
    var heroic =
        creature.vitals().effects().stream()
            .filter(effect -> HEROIC.equals(effect.key()) && effect.spell() != null)
            .max(Comparator.comparingInt(SpellConditions::escapeDc))
            .orElse(null);
    if (heroic == null) return;
    int amount = Math.max(0, heroic.spell().saveDc());
    if (amount <= creature.vitals().health().temporary()) return;
    context.health(creature, creature.vitals().health().temporary(amount));
    var renewed = context.creature(target);
    var effects = new java.util.ArrayList<>(renewed.vitals().effects());
    effects.removeIf(
        effect ->
            effect
                .key()
                .equals(com.github.sbadolankaur.rpg.engine.spell.SpellHealth.HEROISM_TEMP_HP));
    effects.add(
        new ConditionInstance(
            com.github.sbadolankaur.rpg.engine.spell.SpellHealth.HEROISM_TEMP_HP,
            heroic.source(),
            heroic.end(),
            context.nextEffectCreationOrder()));
    context.vitals(renewed, renewed.vitals().effects(effects));
  }

  static com.github.sbadolankaur.rpg.engine.dice.RollResult rollBonus(
      Context context, Creature creature, com.github.sbadolankaur.rpg.engine.dice.RollResult base) {
    var states = creature.conditions();
    if (states.contains(BLESSED)) {
      var bonus =
          com.github.sbadolankaur.rpg.engine.dice.RollPlan.builder()
              .bonusDice(
                  "Bless",
                  "srd-5.1:bless",
                  com.github.sbadolankaur.rpg.engine.dice.DiceExpression.parse("1d4"))
              .build()
              .roll(context.random());
      base = base.withBonus(bonus);
    }
    if (states.contains(BANED)) {
      var penalty =
          com.github.sbadolankaur.rpg.engine.dice.RollPlan.builder()
              .penaltyDice(
                  "Bane",
                  "srd-5.1:bane",
                  com.github.sbadolankaur.rpg.engine.dice.DiceExpression.parse("1d4"))
              .build()
              .roll(context.random());
      base = base.withBonus(penalty);
    }
    return base;
  }

  private static int nextTurn(Context context, UUID subject) {
    return context.creature(subject).entry().tactics().lastTurn() < context.table.round()
        ? context.table.round()
        : context.table.round() + 1;
  }

  static boolean canEscapeWeb(Creature creature) {
    return creature.vitals().effects().stream().anyMatch(SpellConditions::webRestraint);
  }

  /** A restraint with a way out: the Web spell, or a monster's web or Adhesive grapple. */
  private static boolean webRestraint(ConditionInstance effect) {
    return (effect.key().equals("srd-5.1:restrained") || effect.key().equals("srd-5.1:grappled"))
        && (effect.escape() != null
            || effect.spell() != null && effect.spell().key().equals("srd-5.1:web"));
  }

  private static int escapeDc(ConditionInstance web) {
    return web.escape() != null ? web.escape().dc() : web.spell().saveDc();
  }

  /** The DM enters damage dealt to the web that holds a creature; at 0 hit points it is gone. */
  static void strikeWeb(
      Context context, UUID held, String damageType, int amount, boolean underwater) {
    var creature = CombatActions.target(context, held);
    var web =
        creature.vitals().effects().stream()
            .filter(effect -> effect.escape() != null && effect.escape().object() != null)
            .findFirst()
            .orElseThrow(() -> CombatSpellcasting.invalid("targetId", "INCORRECT"));
    if (amount < 0 || amount > 1000 || damageType == null || damageType.length() > 40)
      throw CombatSpellcasting.invalid("amount", "OUT_OF_RANGE");
    boolean resistant =
        "fire".equals(damageType)
            && com.github.sbadolankaur.rpg.engine.hazard.UnderwaterCombat.fireResistance(
                underwater);
    var object = web.escape().object().damaged(damageType, amount, resistant);
    if (object.hitPoints() == 0) {
      CombatEffects.remove(context, creature, web.key(), web.source());
      context.dm("WebDestroyed", Map.of("combatantId", held, "damageType", damageType));
      return;
    }
    CombatEffects.remove(context, creature, web.key(), web.source());
    CombatEffects.add(
        context,
        context.creature(held),
        web.escaping(
            new ConditionInstance.Escape(
                web.escape().ability(), web.escape().dc(), web.escape().disadvantage(), object)));
    context.dm(
        "WebDamaged",
        Map.of("combatantId", held, "hitPoints", object.hitPoints(), "damageType", damageType));
  }

  static boolean canWake(Creature creature) {
    return creature.vitals().effects().stream().anyMatch(SpellConditions::canShake);
  }

  private static boolean canShake(ConditionInstance effect) {
    return effect.spell() != null
        && (SLEEP.equals(effect.spell().key()) || HYPNOTIC_PATTERN.equals(effect.spell().key()));
  }

  static void shake(Context context, UUID helper, UUID target) {
    context.canAct(helper);
    var creature = CombatActions.target(context, target);
    if (helper.equals(target)
        || !canWake(creature)
            && !CombatPoisons.canShake(creature, context.afflictions(target).values()))
      throw CombatSpellcasting.invalid("targetId", "INCORRECT");
    CombatActions.spend(context, com.github.sbadolankaur.rpg.engine.combat.TurnBudget::action);
    if (removeTriggered(context, target, SpellConditions::canShake))
      context.dm("SpellEffectEnded", Map.of("targetId", target, "reason", "SHAKEN"));
    CombatPoisons.shake(context, target);
  }

  static void escapeWeb(Context context, UUID actor) {
    var creature = context.canAct(actor);
    var web =
        creature.vitals().effects().stream()
            .filter(SpellConditions::webRestraint)
            .max(Comparator.comparingInt(SpellConditions::escapeDc))
            .orElseThrow(() -> CombatSpellcasting.invalid("actorId", "INCORRECT"));
    CombatActions.spend(context, com.github.sbadolankaur.rpg.engine.combat.TurnBudget::action);
    context.escapeDisadvantage =
        web.escape() != null && web.escape().disadvantage() ? web.key() : null;
    var outcomes =
        CombatActions.resolveCheck(
            context,
            new CombatActions.Check(
                actor,
                List.of(actor),
                web.escape() != null ? web.escape().ability() : Ability.STR,
                null,
                escapeDc(web),
                false,
                Map.of(),
                null,
                null,
                false,
                false,
                false,
                null));
    context.escapeDisadvantage = null;
    if (Boolean.TRUE.equals(outcomes.getFirst().get("success"))) {
      CombatEffects.remove(context, context.creature(actor), web.key(), web.source());
      context.dm("WebEscaped", Map.of("combatantId", actor));
    }
  }

  static void repeatAtEndOfTurn(Context context, UUID target) {
    repeatSaves(context, target, false);
  }

  private static void repeatSaves(Context context, UUID target, boolean damaged) {
    var trials =
        context.creature(target).vitals().effects().stream()
            .filter(effect -> effect.spell() != null && effect.spell().repeatAbility() != null)
            .filter(effect -> !damaged || "end_turn_or_damage".equals(effect.spell().repeatSave()))
            .filter(
                effect ->
                    !effect.spell().key().equals("srd-5.1:fear")
                        || context.entries.containsKey(effect.spell().caster())
                            && (context.automaticSight()
                                ? !context
                                    .sight()
                                    .lineOfSight(
                                        context.creature(target),
                                        context.creature(effect.spell().caster()))
                                : !MappedEncounters.canSee(
                                    context,
                                    context.creature(target),
                                    context.creature(effect.spell().caster()))))
            .collect(
                java.util.stream.Collectors.toMap(
                    ConditionInstance::source,
                    effect -> effect,
                    (left, right) -> left,
                    java.util.LinkedHashMap::new));
    for (var trial : trials.values()) {
      var test = trial.spell();
      var results =
          CombatActions.resolveCheck(
              context,
              new CombatActions.Check(
                  context.table.acting(),
                  List.of(target),
                  test.repeatAbility(),
                  null,
                  test.saveDc(),
                  true,
                  Map.of(),
                  null,
                  null,
                  false,
                  false,
                  false,
                  null),
              true,
              damaged ? RollMode.ADVANTAGE : RollMode.NORMAL);
      if (Boolean.TRUE.equals(results.getFirst().get("success")))
        CombatEffects.removeAfflictionEffects(context, context.creature(target), trial.source());
    }
  }

  static boolean chilledUndeadAttacksCaster(Creature attacker, Creature defender) {
    return attacker.vitals().effects().stream()
        .anyMatch(
            effect ->
                CHILL_UNDEAD.equals(effect.key())
                    && effect.spell() != null
                    && (effect.spell().caster().equals(defender.entry().id())
                        || effect.spell().caster().equals(defender.entry().character())));
  }

  static void endOnCast(Context context, UUID caster) {
    removeTriggered(
        context,
        caster,
        effect ->
            "attack_or_cast".equals(effect.spell().endsOn())
                && !context.spellEffectSource().equals(effect.source()));
  }

  static void endOnAttackRoll(Context context, UUID attacker) {
    removeTriggered(context, attacker, effect -> "attack_roll".equals(effect.spell().endsOn()));
  }

  private static boolean removeTriggered(
      Context context, UUID id, java.util.function.Predicate<ConditionInstance> ends) {
    var creature = context.creature(id);
    var active = creature.vitals().effects();
    var kept =
        active.stream().filter(effect -> effect.spell() == null || !ends.test(effect)).toList();
    if (kept.equals(active)) return false;
    context.vitals(creature, creature.vitals().effects(kept));
    return true;
  }

  static void hitPointPool(
      Context context,
      UUID caster,
      SpellDefinition spell,
      int slot,
      List<UUID> targets,
      Map<?, ?> effect,
      Map<String, Object> variables) {
    int pool =
        CombatSpellcasting.formula(
            context,
            spell.name() + " hit point pool",
            caster,
            SpellDefinition.text(effect, "amount"),
            variables);
    var eligible =
        targets.stream()
            .map(context::creature)
            .filter(
                target ->
                    !target.conditions().contains(CombatConditions.UNCONSCIOUS)
                        && !target.immunities().contains("srd-5.1:charmed")
                        && !context.creatureType(target).equals("undead"))
            .sorted(
                Comparator.comparingInt((Creature target) -> target.vitals().health().current())
                    .thenComparing(Creature::entry, Encounters.ORDER))
            .toList();
    var end = ConditionInstance.End.clock(Math.addExact(context.seconds, 60));
    var tag = new ConditionInstance.SpellTag(spell.key(), caster, slot, null, context.seconds);
    for (var creature : eligible) {
      int hp = creature.vitals().health().current();
      if (hp > pool) break;
      String condition = SpellDefinition.text(effect, "condition");
      CombatEffects.add(
          context,
          creature,
          new ConditionInstance(condition, context.spellEffectSource(), end).fromSpell(tag));
      pool -= hp;
      context.dm(
          "SpellConditionApplied",
          Map.of("targetId", creature.entry().id(), "condition", condition, "poolRemaining", pool));
    }
  }

  static void afterDamage(Context context, UUID id, int amount) {
    if (amount <= 0) return;
    CombatAfflictions.afterDamage(context, id, amount);
    CombatPoisons.afterDamage(context, id);
    if (context.creature(id).vitals().health().state()
        == com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State.DEAD) return;
    if (removeTriggered(
        context,
        id,
        effect -> effect.spell().key().equals(SLEEP) || "damage".equals(effect.spell().endsOn())))
      context.dm("SpellEffectEnded", Map.of("targetId", id, "reason", "DAMAGE"));
    repeatSaves(context, id, true);
  }
}
