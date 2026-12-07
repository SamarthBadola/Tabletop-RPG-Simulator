package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.invalid;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Condition;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Tactics;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Vitals;
import com.github.sbadolankaur.rpg.engine.combat.CombatConditions;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.combat.Exhaustion;
import com.github.sbadolankaur.rpg.engine.combat.TurnBudget;
import com.github.sbadolankaur.rpg.engine.dice.CriticalDiceMode;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.grid.geometry.CoverCalculator.Assessment;
import com.github.sbadolankaur.rpg.engine.grid.geometry.CoverCalculator.Source;
import com.github.sbadolankaur.rpg.engine.hazard.UnderwaterCombat;
import com.github.sbadolankaur.rpg.engine.hazard.UnderwaterCombat.Effect;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources;
import com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources.RollKind;
import com.github.sbadolankaur.rpg.engine.kernel.CheckRules;
import com.github.sbadolankaur.rpg.engine.kernel.D20Test;
import com.github.sbadolankaur.rpg.engine.kernel.ProficiencyBonus;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Offer;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Option;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Point;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Step;
import com.github.sbadolankaur.rpg.engine.vision.SightPerception;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.UnaryOperator;
import org.springframework.stereotype.Service;

@Service
public class CombatActions {
  private static final List<String> SIZES =
      List.of("tiny", "small", "medium", "large", "huge", "gargantuan");
  private final EncounterCommands commands;

  CombatActions(EncounterCommands commands) {
    this.commands = commands;
  }

  public Reply attack(UUID campaign, UUID id, UUID actor, Envelope envelope, Attack request) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "attacks",
        request,
        true,
        context -> resolveAttack(context, request));
  }

  static void resolveAttack(Context context, Attack request) {
    var attacker = context.canAct(request.actor());
    var weapon =
        attacker.attacks().stream()
            .filter(option -> option.key().equals(request.key()))
            .findFirst()
            .orElseThrow(EncounterCommands::invalid);
    resolveAttack(context, request, attacker, weapon, false, null);
  }

  static boolean resolveItemThrow(
      Context context,
      Attack request,
      Creature attacker,
      CombatRoster.AttackOption weapon,
      com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item consumable) {
    return resolveAttack(context, request, attacker, weapon, false, consumable);
  }

  static boolean resolveMonsterAttack(
      Context context, Attack request, Creature source, CombatRoster.AttackOption attack) {
    return resolveAttack(context, request, source, attack, true, null);
  }

  private static boolean resolveAttack(
      Context context,
      Attack request,
      Creature attacker,
      CombatRoster.AttackOption weapon,
      boolean opportunity,
      com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item consumable) {
    var cover =
        new Assessment(
            request.cover(), request.coverOverridden() ? Source.DM_OVERRIDE : Source.NONE);
    if (context.geometry == EncounterGeometry.MAPPED) {
      var defender = target(context, request.target());
      int distance = MappedEncounters.distance(context, attacker, defender);
      if (!request.coverOverridden())
        cover = MappedEncounters.assessCover(context, attacker, defender);
      request = request.geometry(distance, cover.degree());
    }
    return resolveAttackAtDistance(
        context, request, attacker, weapon, opportunity, consumable, cover);
  }

  private static boolean resolveAttackAtDistance(
      Context context,
      Attack request,
      Creature attacker,
      CombatRoster.AttackOption weapon,
      boolean opportunity,
      com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item consumable,
      Assessment cover) {
    var target = target(context, request.target());
    context.geometry.validateEnemyNearTarget(
        request.enemyNearTarget(), attacker.features().contains(RogueFeatures.SNEAK_ATTACK));
    if (request.actor().equals(request.target())) throw new CampaignException(Code.INVALID_TARGET);
    if (request.distance() < 0 || request.distance() > weapon.longRange())
      throw new CampaignException(Code.TARGET_OUT_OF_RANGE);
    if (request.cover() == Cover.TOTAL) throw new CampaignException(Code.TOTAL_COVER);
    if (request.knockOut() && weapon.ranged()) throw invalid();
    if (sourced(attacker, "srd-5.1:charmed", target.entry().id()))
      throw new CampaignException(Code.INVALID_TARGET);
    if (!Encounters.ties(context).isEmpty()) throw invalid();
    var equipment = weapon.equipment();
    var underwater =
        weapon.spellAttack()
            ? Effect.NONE
            : UnderwaterCombat.attack(
                attacker.entry().underwater(),
                attacker.swimSpeed() > 0,
                weapon.ranged()
                    ? UnderwaterCombat.Weapon.ranged(
                        equipment.underwaterExempt(), Math.max(1, weapon.normalRange()))
                    : UnderwaterCombat.Weapon.melee(equipment.underwaterExempt()),
                request.distance());
    boolean automaticMiss = underwater == Effect.AUTO_MISS;
    if (equipment.lance() && !attacker.conditions().contains("srd-5.1:mounted")) {
      var worn = context.equipment(attacker);
      if (worn.containsValue("MAIN_HAND") && worn.containsValue("OFF_HAND")) throw invalid();
    }
    if (equipment.ammunition() != null) ammunition(context, attacker, equipment.ammunition());
    if (consumable != null) {
      spend(context, TurnBudget::action);
    } else if (Boolean.TRUE.equals(request.hasteAction())) {
      if (weapon.offHand() || opportunity) throw invalidHasteAction();
      spendHasteAction(context, attacker, "attack_one_weapon", weapon.light());
    } else if (!opportunity) {
      spend(
          context,
          budget ->
              weapon.offHand()
                  ? budget.offHand()
                  : budget.attack(
                      equipment.limited() || attacker.conditions().contains(SpellConditions.SLOWED)
                          ? 1
                          : attacker.attacksPerAction(),
                      weapon.light()));
    }

    if (consumable == null
        && !opportunity
        && context.setting("objectInteraction", String.class).equals("PER_ATTACK"))
      spend(context, TurnBudget::refreshInteraction);

    boolean seeTarget =
        !request.targetObscured() && MappedEncounters.canSee(context, attacker, target);
    boolean seenByTarget =
        !request.attackerObscured() && MappedEncounters.canSee(context, target, attacker);
    boolean threatened =
        weapon.ranged()
            && (context.geometry == EncounterGeometry.MAPPED
                ? MappedEncounters.threatened(context, attacker)
                : request.nearbyHostile()
                    || request.distance() <= 5 && seenByTarget && !target.incapacitated());
    var helper =
        context.entries.values().stream()
            .filter(Encounters::present)
            .filter(
                entry ->
                    attacker.entry().id().equals(entry.tactics().helping())
                        && target.entry().id().equals(entry.tactics().helpedTarget()))
            .findFirst()
            .orElse(null);
    var sources =
        CombatConditions.attack(
            MappedSight.attackConditions(context, attacker),
            MappedSight.attackConditions(context, target),
            request.distance(),
            seeTarget,
            seenByTarget,
            threatened,
            target.entry().tactics().dodging() && target.speed() > 0 && !target.incapacitated(),
            helper != null,
            MappedSight.fearSourceInLine(context, attacker, request.fearSourceVisible()),
            request.mode());
    var opponentSources =
        CombatEffects.rollSources(
            context, target, "attack", "against_holder", request.distance(), seenByTarget);
    var ownSources =
        CombatEffects.rollSources(
            context, attacker, "attack", "holder", request.distance(), seeTarget);
    var advantages = new ArrayList<>(sources.advantages());
    if (!weapon.ranged() && seeTarget && MappedEncounters.flanks(context, attacker, target))
      advantages.add("Flanking");
    advantages.addAll(opponentSources.advantages());
    advantages.addAll(ownSources.advantages());
    var penalties = new ArrayList<>(sources.disadvantages());
    penalties.addAll(opponentSources.disadvantages());
    penalties.addAll(ownSources.disadvantages());
    penalties.addAll(
        CombatAfflictions.penalties(context, request.actor(), RollKind.ATTACK, weapon.ability()));
    if (MappedSight.sunlightSensitivity(context, attacker)) penalties.add("Sunlight Sensitivity");
    if (SpellConditions.chilledUndeadAttacksCaster(attacker, target)) penalties.add("Chill Touch");
    if (underwater == Effect.DISADVANTAGE) penalties.add(UnderwaterCombat.SOURCE_LABEL);
    if (weapon.ranged() && request.distance() > weapon.normalRange()) penalties.add("Long range");
    if (equipment.heavy() && (attacker.size().equals("small") || attacker.size().equals("tiny")))
      penalties.add("Heavy weapon");
    if (equipment.lance() && request.distance() <= 5) penalties.add("Lance at close range");
    if (attacker.heavilyEncumbered()) penalties.add("Encumbrance");
    if (!context.proficientArmor(attacker)) penalties.add("Armor proficiency");
    if (Exhaustion.disadvantagesAttacksAndSaves(attacker.vitals().exhaustion()))
      penalties.add("Exhaustion");
    if (attacker.conditions().contains(SpellConditions.MOCKED)) penalties.add("Vicious Mockery");
    if (target.conditions().contains(SpellConditions.BLURRED)) penalties.add("Blur");
    if (target.conditions().contains(SpellConditions.ILLUMINATED) && seeTarget)
      advantages.add("Faerie Fire");
    var preflight = new ArrayList<String>();
    if (!automaticMiss && hasDamageDice(weapon)) preflight.add("criticalDiceMode");
    if (!automaticMiss
        && (attacker.vitals().inspiration() != null
            || !CuttingWords.offers(context, request.actor(), Step.DEFENDING_RESULT).isEmpty()))
      preflight.add("rollDecisionInfo");
    var slots = DivineSmite.available(context, attacker);
    if (!automaticMiss && !slots.isEmpty() || request.smiteSlotLevel() != null)
      preflight.add(DivineSmite.SETTING);
    if (!automaticMiss
        && target.vitals().health().current() == 0
        && target.vitals().health().temporary() > 0)
      preflight.add("temporaryHpAbsorbsDeathSaveFailure");
    context.preflight(preflight);
    String smiteTiming =
        !automaticMiss || request.smiteSlotLevel() != null
            ? DivineSmite.validate(context, weapon, request.smiteSlotLevel(), slots)
            : null;
    String criticalMode = automaticMiss ? null : context.setting("criticalDiceMode", String.class);
    boolean absorb =
        !automaticMiss
            && target.vitals().health().current() == 0
            && target.vitals().health().temporary() > 0
            && context.setting("temporaryHpAbsorbsDeathSaveFailure", Boolean.class);
    if (!automaticMiss) protection(context, request, target, penalties);
    RollMode mode = new AdvantageSources(advantages, penalties).mode();
    boolean sacred =
        !"unarmed".equals(weapon.key())
            && !weapon.offHand()
            && OathFeatures.sacredActive(context, attacker);
    boolean magicalWeapon = weapon.magical() || sacred;
    var shot =
        equipment.ammunition() != null
            ? spendAmmunition(context, attacker, equipment.ammunition())
            : null;
    UUID thrownGround = null;
    com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item thrownItem = null;
    if (equipment.thrown()) {
      var item = attackItem(context, attacker, equipment.item());
      UUID groundId = context.groundItem(attacker, item, target.entry().position());
      thrownGround = groundId;
      thrownItem = item;
      context.dm(
          "WeaponThrown",
          Map.of(
              "actorId",
              request.actor(),
              "itemId",
              item.id(),
              "itemKey",
              item.key(),
              "groundItemId",
              groundId,
              "targetId",
              request.target()));
    }
    if (consumable != null) {
      context.consumeMaterial(attacker, consumable);
      context.dm(
          "ItemConsumed",
          Map.of(
              "combatantId",
              request.actor(),
              "targetId",
              request.target(),
              "itemId",
              consumable.id(),
              "itemKey",
              consumable.key(),
              "units",
              1));
    }
    if (automaticMiss) {
      prepareAttackResult(context, request, false, false, cover.source());
      context.result("missReason", "UNDERWATER_RANGE");
      context.dm(
          "UnderwaterRangeMiss",
          Map.of(
              "combatantId",
              request.actor(),
              "distanceFeet",
              request.distance(),
              "normalRangeFeet",
              weapon.normalRange()));
      recordAttack(context, request, weapon, false, false, cover);
      return false;
    }
    var attack =
        CombatRolls.attack(
            weapon.bonus() + (sacred ? Math.max(1, attacker.abilities().get(Ability.CHA)) : 0),
            SpellReactions.armor(target),
            request.cover(),
            weapon.criticalOn(),
            CombatConditions.automaticCritical(target.conditions(), request.distance()),
            mode,
            context.random());
    attack =
        CombatRolls.attackOutcome(
            SpellConditions.rollBonus(context, attacker, attack.roll()),
            attack.target(),
            weapon.criticalOn(),
            CombatConditions.automaticCritical(target.conditions(), request.distance()));
    context.dice(
        "Attack",
        request.actor(),
        attack.roll(),
        cover,
        MappedSight.attackRulings(
            context, attacker, target, request.targetObscured(), request.attackerObscured()));
    SpellConditions.endOnAttackRoll(context, request.actor());
    if (attacker.vitals().inspiration() != null) {
      boolean criticalOnHit =
          CombatConditions.automaticCritical(target.conditions(), request.distance());
      var inspired =
          CombatFeatures.inspireRoll(
              context,
              attacker,
              attack.roll(),
              Point.AFTER_ATTACK_ROLL,
              !request.targetAbsent() && attack.hit());
      attack =
          CombatRolls.attackOutcome(inspired, attack.target(), weapon.criticalOn(), criticalOnHit);
    }
    int armor = attack.target();
    boolean criticalOnHit =
        CombatConditions.automaticCritical(target.conditions(), request.distance());
    var reducedAttack =
        CuttingWords.lowerRoll(
            context,
            request.actor(),
            Point.AFTER_ATTACK_ROLL,
            attack.roll(),
            roll ->
                !request.targetAbsent()
                    && CombatRolls.attackOutcome(roll, armor, weapon.criticalOn(), criticalOnHit)
                        .hit());
    attack = CombatRolls.attackOutcome(reducedAttack, armor, weapon.criticalOn(), criticalOnHit);
    if (request.targetAbsent())
      attack = new CombatRolls.Attack(attack.roll(), attack.target(), false, false);
    context.result("attack", attack);
    var currentAttacker = context.creature(attacker.entry().id());
    if (helper != null) {
      var flags = helper.tactics();
      context.update(
          helper.tactics(
              flags.flags(flags.dodging(), flags.hidden(), null, null, flags.readied())));
    }
    boolean hit =
        attack.hit()
            && SpellReactions.defendHit(
                context, request.target(), attack, request.actor(), weapon.criticalOn());
    prepareAttackResult(context, request, hit, attack.critical(), cover.source());
    if (hit && equipment.net()) {
      if (!List.of("huge", "gargantuan").contains(target.size())
          && !target.conditions().contains("srd-5.1:formless")) {
        CombatEffects.add(
            context,
            target,
            new com.github.sbadolankaur.rpg.engine.combat.ConditionInstance(
                "srd-5.1:restrained",
                context.rootActionId,
                new com.github.sbadolankaur.rpg.engine.combat.ConditionInstance.End(
                    com.github.sbadolankaur.rpg.engine.kernel.DurationKind.UNTIL_DISPELLED,
                    null,
                    null,
                    null)));
      }
    }
    if (hit && !equipment.net() && (consumable == null || !weapon.damage().isEmpty())) {
      var damage = new LinkedHashMap<String, Integer>();
      var smite =
          DivineSmite.onConfirmedHit(
              context,
              currentAttacker,
              target,
              weapon,
              request.smiteSlotLevel(),
              smiteTiming,
              slots);
      var sneak =
          consumable == null
              ? RogueFeatures.sneakAttack(
                  context,
                  currentAttacker,
                  weapon,
                  mode,
                  context.geometry == EncounterGeometry.MAPPED
                      ? Boolean.valueOf(
                          currentAttacker.features().contains(RogueFeatures.SNEAK_ATTACK)
                              && MappedEncounters.allyNearTarget(
                                  context, currentAttacker, context.creature(request.target())))
                      : request.enemyNearTarget())
              : null;
      boolean halve = RogueFeatures.uncannyDodge(context, target, seenByTarget);
      var defender = context.creature(request.target());
      var parts = new ArrayList<>(weapon.damage());
      if (equipment.item() != null && !equipment.thrown()) {
        var held = attackItem(context, attacker, equipment.item());
        if (held.lit() && attacker.entry().character().equals(held.attunedTo())) {
          var definition = context.content.find("item", held.key()).orElseThrow();
          var activation =
              com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object(
                  definition.fields().get("activation"));
          String extra =
              com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text(
                  activation, "igniteDamage");
          if (!extra.isEmpty()) parts.add(new CombatRoster.DamageDice(extra, "fire"));
        }
      }
      for (var part : parts) {
        var roll =
            CombatRolls.damage(
                CombatRolls.weaponDamage(weapon.label(), weapon.key(), part.notation()),
                attack.critical(),
                CriticalDiceMode.valueOf(criticalMode),
                context.random());
        context.dice("Weapon damage", request.actor(), roll);
        damage.merge(part.type(), roll.total(), Math::addExact);
      }
      if (smite != null) {
        var roll =
            CombatRolls.damage(
                smite, attack.critical(), CriticalDiceMode.valueOf(criticalMode), context.random());
        context.dice("Divine Smite", request.actor(), roll);
        damage.merge("radiant", roll.total(), Math::addExact);
      }
      if (sneak != null) {
        var roll =
            CombatRolls.damage(
                sneak, attack.critical(), CriticalDiceMode.valueOf(criticalMode), context.random());
        context.dice("Sneak Attack", request.actor(), roll);
        damage.merge(weapon.damage().getFirst().type(), roll.total(), Math::addExact);
      }
      boolean spellRider =
          consumable == null
              && SpellConditions.weaponRider(
                  context, request.actor(), request.target(), attack.critical(), damage);
      CuttingWords.lowerDamage(context, request.actor(), damage);
      var applied = new LinkedHashMap<String, Integer>();
      int total = 0;
      for (var value : damage.entrySet()) {
        String type = value.getKey();
        boolean magical = magicalWeapon || (smite != null || spellRider) && "radiant".equals(type);
        boolean resistant =
            defense(target, "resistance", type, magical, equipment.silvered())
                || target.conditions().contains("srd-5.1:petrified");
        int amount =
            CombatHealth.damageAmount(
                value.getValue(),
                0,
                halve,
                resistant,
                defense(target, "vulnerability", type, magical),
                defense(target, "immunity", type, magical));
        applied.put(type, amount);
        total = Math.addExact(total, amount);
      }
      var after =
          target
              .vitals()
              .health()
              .damage(total, attack.critical(), target.deathMode(), request.knockOut(), absorb);
      context.lastDamage = total;
      MonsterTraits.applyDamage(context, defender, after, applied, attack.critical());
      if (total > 0 && defender.conditions().contains("srd-5.1:turned"))
        CombatEffects.remove(context, context.creature(request.target()), "srd-5.1:turned", null);
      context.dm(
          total > 0 ? "DamageTaken" : "DamageBlocked",
          Map.of(
              "targetId",
              request.target(),
              "magical",
              magicalWeapon,
              "damageInstanceId",
              context.nextDamageInstance(),
              "damage",
              applied,
              "absorbed",
              after.absorbed(),
              "critical",
              attack.critical(),
              "hitPointsLost",
              after.hitPointsLost(),
              "state",
              after.health().state()));
      if (after.hitPointsLost() > 0)
        context.dm(
            "HitPointsLost", Map.of("targetId", request.target(), "amount", after.hitPointsLost()));
      SpellConditions.afterDamage(context, request.target(), total);
      SpellFocus.afterDamage(context, request.target(), total);
      context.result("hitPointsAfter", after.health());
      context.result("damage", applied);
      if (target.owner() != null)
        context.tell(
            "OwnHitPointsChanged",
            target.owner(),
            target.name() + " now has " + after.health().current() + " hit points.");
    }
    if (hit
        && thrownItem != null
        && !magicalWeapon
        && !MonsterTraits.effects(context, target.entry(), "rust_metal").isEmpty()) {
      MonsterTraits.corrodeThrown(context, attacker, thrownItem, thrownGround);
    }
    if (hit
        && consumable == null
        && equipment.item() != null
        && !equipment.thrown()
        && equipment.ammunition() == null
        && !magicalWeapon
        && !MonsterTraits.effects(context, target.entry(), "rust_metal").isEmpty()) {
      context.inventory(attacker).stream()
          .filter(item -> item.id().equals(equipment.item()))
          .findFirst()
          .ifPresent(held -> MonsterTraits.corrode(context, attacker, held));
    }
    if (hit
        && shot != null
        && !magicalWeapon
        && !MonsterTraits.effects(context, target.entry(), "rust_metal").isEmpty()
        && MonsterTraits.corrodible(context, shot.key())) {
      // Metal ammunition that hits a rust monster is destroyed after its damage, so the search
      // for ammunition after the fight cannot recover it (RS-MON-026).
      context.dm(
          "AmmunitionDestroyed",
          Map.of(
              "characterId",
              attacker.entry().character(),
              "itemId",
              shot.id(),
              "itemKey",
              shot.key()));
    }
    recordAttack(context, request, weapon, hit, attack.critical(), cover);
    return hit;
  }

  private static void prepareAttackResult(
      Context context, Attack request, boolean hit, boolean critical, Source coverSource) {
    context.result("actorId", request.actor());
    context.result("action", "attack");
    context.result("cover", request.cover());
    context.result("coverSource", coverSource);
    context.result("outcome", hit ? (critical ? "critical-hit" : "hit") : "miss");
    context.result("hit", hit);
  }

  private static void recordAttack(
      Context context,
      Attack request,
      CombatRoster.AttackOption weapon,
      boolean hit,
      boolean critical,
      Assessment cover) {
    CombatStealth.clear(context, context.creature(request.actor()));
    SpellConditions.endOnCast(context, request.actor());
    showCover(
        context,
        cover,
        context.creature(request.actor()).owner(),
        context.creature(request.target()).owner());
    context.dm(
        "AttackResolved",
        Map.of(
            "actorId",
            request.actor(),
            "targetId",
            request.target(),
            "cover",
            request.cover(),
            "coverSource",
            cover.source(),
            "weapon",
            weapon.key(),
            "hit",
            hit,
            "critical",
            hit && critical));
  }

  static void showCover(Context context, Assessment cover, UUID first, UUID second) {
    String degree =
        switch (cover.degree()) {
          case NONE -> "No cover";
          case HALF -> "Half cover";
          case THREE_QUARTERS -> "Three-quarters cover";
          case TOTAL -> "Total cover";
        };
    String line =
        switch (cover.source()) {
          case DM_OVERRIDE -> "DM ruled " + degree.toLowerCase(java.util.Locale.ROOT) + ".";
          case CREATURE -> degree + " from an intervening creature.";
          case SOLID_TERRAIN, PARTIAL_TERRAIN -> degree + " from terrain.";
          case NONE -> cover.degree() == Cover.NONE ? null : degree + " applied to the roll.";
        };
    if (line == null) return;
    if (first != null) context.tell("CoverApplied", first, line);
    if (second != null && !second.equals(first)) context.tell("CoverApplied", second, line);
  }

  private static com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item attackItem(
      Context context, Creature attacker, UUID id) {
    return context.inventory(attacker).stream()
        .filter(item -> item.id().equals(id))
        .findFirst()
        .orElseThrow(EncounterCommands::invalid);
  }

  private static com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item ammunition(
      Context context, Creature attacker, String key) {
    return context.inventory(attacker).stream()
        .filter(entry -> entry.key().equals(key) && entry.container() == null)
        .findFirst()
        .orElseThrow(
            () ->
                CampaignException.ruleRefusal(
                    new CampaignException.FieldError("attackKey", "INCORRECT")));
  }

  private static com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item
      spendAmmunition(Context context, Creature attacker, String key) {
    var item = ammunition(context, attacker, key);
    context.consumeMaterial(attacker, item);
    context.dm(
        "AmmunitionSpent",
        Map.of(
            "characterId",
            attacker.entry().character(),
            "itemId",
            item.id(),
            "itemKey",
            item.key()));
    return item;
  }

  public Reply featureUse(
      UUID campaign, UUID id, UUID actor, Envelope envelope, CombatFeatures.Use form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "feature-uses",
        form,
        true,
        context -> CombatFeatures.use(context, form));
  }

  public Reply manualMove(UUID campaign, UUID id, UUID actor, Envelope envelope, ManualMove move) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "manual-moves",
        move,
        true,
        context -> resolveManualMove(context, move));
  }

  static void resolveManualMove(Context context, ManualMove move) {
    context.geometry.requireManualMovement();
    resolveMove(context, move);
  }

  // Step 14 supplies reach exits from the map through this same movement resolver.
  static void resolveMove(Context context, ManualMove move) {
    var mover = context.acting(move.actorId());
    if (mover.incapacitated() || mover.entry().tactics().surprised())
      throw new CampaignException(Code.NO_ACTIONS_LEFT);
    if (!Encounters.ties(context).isEmpty()) throw invalid();
    for (UUID id : move.leavesReachOf()) {
      if (!context.entries.containsKey(id) || id.equals(move.actorId())) throw invalid();
    }
    int cost =
        TurnBudget.movementCost(
            move.distanceFeet(), false, mover.conditions().contains(CombatConditions.PRONE), false);
    if (cost > context.table.budget().movementRemaining(mover.speed()))
      throw new CampaignException(Code.NO_ACTIONS_LEFT);

    boolean disengaged = context.table.budget().disengaged();
    for (UUID id : move.leavesReachOf()) {
      var reactor = context.creature(id);
      String reason =
          disengaged
              ? "The mover used Disengage."
              : opportunityRestriction(reactor, mover, seesMover(context, reactor, mover));
      if (reason == null && opportunityWeapons(context, reactor, mover).isEmpty())
        reason = "No eligible melee attack is available.";
      if (reason != null)
        context.dm(
            "OpportunityAttackSkipped",
            Map.of("reactorId", id, "reactor", reactor.name(), "reason", reason));
    }

    if (!disengaged && !move.leavesReachOf().isEmpty()) {
      offerOpportunityWindow(
          context,
          move.actorId(),
          move.leavesReachOf(),
          reactor -> opportunityWeapons(context, reactor, mover),
          () -> mayFinishMove(context, context.creature(move.actorId()), cost));
    }

    var after = context.creature(move.actorId());
    boolean applied = mayFinishMove(context, after, cost);
    if (applied) spend(context, budget -> budget.move(cost, after.speed()));
    var movement =
        Map.of(
            "actorId",
            move.actorId(),
            "distanceFeet",
            applied ? move.distanceFeet() : 0,
            "movementSpent",
            applied ? cost : 0);
    context.dm(applied ? "MovementResolved" : "MovementInterrupted", movement);
    context.result("actorId", move.actorId());
    context.result("action", "manual-move");
    context.result("outcome", applied ? "moved" : "interrupted");
    context.result("movement", movement);
  }

  private static boolean mayFinishMove(Context context, Creature mover, int cost) {
    return mover.vitals().health().current() > 0
        && !mover.incapacitated()
        && cost <= context.table.budget().movementRemaining(mover.speed());
  }

  static void mappedOpportunityWindow(
      Context context, UUID moverId, Map<UUID, Set<String>> choices, int cost) {
    if (choices.isEmpty()) return;
    offerOpportunityWindow(
        context,
        moverId,
        List.copyOf(choices.keySet()),
        reactor ->
            opportunityWeapons(context, reactor, context.creature(moverId)).stream()
                .filter(weapon -> choices.get(reactor.entry().id()).contains(weapon.key()))
                .toList(),
        () -> MappedEncounters.canMove(context, context.creature(moverId), cost));
  }

  private static void offerOpportunityWindow(
      Context context,
      UUID moverId,
      List<UUID> reactors,
      java.util.function.Function<Creature, List<CombatRoster.AttackOption>> weapons,
      java.util.function.BooleanSupplier canMove) {
    var settings = new ArrayList<String>();
    if (reactors.stream()
        .map(context::creature)
        .flatMap(creature -> weapons.apply(creature).stream())
        .anyMatch(CombatActions::hasDamageDice)) settings.add("criticalDiceMode");
    if (reactors.stream()
        .map(context::creature)
        .anyMatch(
            reactor -> reactor.vitals().inspiration() != null && !weapons.apply(reactor).isEmpty()))
      settings.add("rollDecisionInfo");
    if (reactors.stream()
        .map(context::creature)
        .anyMatch(
            reactor ->
                !weapons.apply(reactor).isEmpty()
                    && !DivineSmite.available(context, reactor).isEmpty()))
      settings.add(DivineSmite.SETTING);
    context.preflight(settings);
    context
        .reactions()
        .window(
            Point.ON_MOVE_STEP,
            () -> {
              if (!canMove.getAsBoolean()) return List.of();
              return reactors.stream()
                  .map(context::creature)
                  .flatMap(
                      reactor ->
                          weapons.apply(reactor).stream()
                              .map(
                                  weapon ->
                                      new Offer(
                                          Step.DEFENDING_RESULT,
                                          reactor.entry().id(),
                                          reactor.entry().initiative(),
                                          0,
                                          new Option(
                                              "opportunity:" + weapon.key(),
                                              "Opportunity attack: " + weapon.label(),
                                              true,
                                              null,
                                              0))))
                  .toList();
            },
            null,
            (reactor, key) -> opportunityAttack(context, moverId, reactor, key));
  }

  private static String opportunityRestriction(
      Creature reactor, Creature mover, boolean seesMover) {
    if (!Encounters.present(reactor.entry())) return "The creature is not in the encounter.";
    if (!reactor.entry().tactics().reactionAvailable()) return "Reaction already used this round.";
    if (!canReact(reactor)) return "The creature cannot react.";
    if (sourced(reactor, "srd-5.1:charmed", mover.entry().id()))
      return "The creature cannot attack the mover while charmed by it.";
    if (!seesMover) return "The creature cannot see the mover.";
    return null;
  }

  private static boolean seesMover(Context context, Creature reactor, Creature mover) {
    return context.automaticSight()
        ? MappedEncounters.canSee(context, reactor, mover)
        : CombatConditions.canSee(
            reactor.conditions(),
            mover.conditions(),
            mover.entry().tactics().hiddenFrom(reactor.entry().id()));
  }

  private static List<CombatRoster.AttackOption> opportunityWeapons(
      Context context, Creature reactor, Creature mover) {
    return opportunityWeapons(reactor, mover, seesMover(context, reactor, mover));
  }

  static List<CombatRoster.AttackOption> opportunityWeapons(
      Creature reactor, Creature mover, boolean seesMover) {
    if (opportunityRestriction(reactor, mover, seesMover) != null) return List.of();
    var weapons =
        reactor.attacks().stream()
            .filter(weapon -> !weapon.ranged() && !weapon.offHand())
            .filter(weapon -> reactor.entry().character() != null || !weapon.magical())
            .toList();
    if (reactor.entry().character() == null || !weapons.isEmpty()) return weapons;
    int strength = reactor.abilities().get(Ability.STR);
    int level = reactor.classLevels().values().stream().mapToInt(Integer::intValue).sum();
    int damage = Math.max(0, 1 + strength);
    var unarmed =
        new CombatRoster.AttackOption(
            "unarmed",
            "Unarmed strike",
            strength + ProficiencyBonus.forLevel(level),
            20,
            false,
            5,
            5,
            false,
            false,
            false,
            List.of(new CombatRoster.DamageDice(Integer.toString(damage), "bludgeoning")));
    return List.of(unarmed);
  }

  private static void opportunityAttack(
      Context context, UUID mover, UUID reactorId, String option) {
    var reactor = context.creature(reactorId);
    var weapon =
        opportunityWeapons(context, reactor, context.creature(mover)).stream()
            .filter(attack -> option.equals("opportunity:" + attack.key()))
            .findFirst()
            .orElseThrow();
    context.update(reactor.entry().tactics(reactor.entry().tactics().spendReaction()));
    context.dm("ReactionUsed", Map.of("deciderId", reactorId, "optionKey", option));
    var attack =
        new Attack(
            reactorId,
            mover,
            weapon.key(),
            weapon.longRange(),
            Cover.NONE,
            RollMode.NORMAL,
            false,
            false,
            false,
            false,
            false,
            false,
            List.of(),
            null,
            null,
            null);
    context
        .reactions()
        .nested(
            "opportunity-attack",
            () -> {
              resolveAttack(context, attack, context.creature(reactorId), weapon, true, null);
              return null;
            });
  }

  private static boolean hasDamageDice(CombatRoster.AttackOption weapon) {
    return weapon.damage().stream().anyMatch(dice -> dice.notation().contains("d"));
  }

  private static void protection(
      Context context, Attack request, Creature target, List<String> disadvantages) {
    var candidates = request.protectingAllyIds();
    if (candidates.isEmpty() || context.reactions() == null || request.targetAbsent()) return;
    for (UUID id : candidates) {
      if (!context.entries.containsKey(id)
          || id.equals(request.actor())
          || id.equals(request.target())) throw invalid();
    }
    context
        .reactions()
        .window(
            Point.BEFORE_ATTACK_ROLL,
            () ->
                candidates.stream()
                    .map(context::creature)
                    .filter(creature -> Encounters.present(creature.entry()))
                    .filter(CombatActions::canReact)
                    .filter(
                        creature ->
                            creature.shield() && creature.features().contains("srd-5.1:protection"))
                    .filter(creature -> MappedEncounters.canSee(context, creature, target))
                    .map(
                        creature ->
                            new Offer(
                                Step.DEFENDING_RESULT,
                                creature.entry().id(),
                                creature.entry().initiative(),
                                0,
                                new Option("protection", "Protection", true, null, 0)))
                    .toList(),
            null,
            (decider, key) -> {
              var defender = context.creature(decider);
              context.update(defender.entry().tactics(defender.entry().tactics().spendReaction()));
              disadvantages.add("Protection");
              context.dm("ReactionUsed", Map.of("deciderId", decider, "optionKey", key));
            });
  }

  static boolean canReact(Creature creature) {
    var tactics = creature.entry().tactics();
    return !creature.conditions().contains(SpellConditions.DISRUPTED)
        && !creature.conditions().contains(SpellConditions.SLOWED)
        && CombatConditions.canReact(
            creature.conditions(), tactics.reactionAvailable(), tactics.surprised());
  }

  public Reply hide(UUID campaign, UUID id, UUID actor, Envelope envelope, Hide form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "hides",
        form,
        true,
        context -> {
          CombatStealth.requireObservers(context, form.observers());
          if (context.table.phase() == EncounterState.Phase.ACTIVE) {
            var creature = context.canAct(form.actor());
            if (Boolean.TRUE.equals(form.hasteAction())) {
              if (Boolean.TRUE.equals(form.bonusAction())) throw invalidHasteAction();
              spendHasteAction(context, creature, "hide", false);
            } else
              spendRogueAction(
                  context,
                  creature,
                  form.bonusAction(),
                  "srd-5.1:cunning-action",
                  "monster:bonus-hide");
          } else if (context.table.phase() != EncounterState.Phase.SETUP
              || Boolean.TRUE.equals(form.bonusAction())
              || Boolean.TRUE.equals(form.hasteAction())) throw invalid();
          CombatStealth.hideFrom(context, target(context, form.actor()), form.observers());
        });
  }

  public Reply hidingRuling(
      UUID campaign, UUID id, UUID actor, Envelope envelope, HidingRuling form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "hiding-rulings",
        form,
        true,
        context -> {
          if (context.table.phase() != EncounterState.Phase.SETUP
              && context.table.phase() != EncounterState.Phase.ACTIVE) throw invalid();
          if (!context.entries.containsKey(form.actor()))
            throw CombatSpellcasting.invalid("actorId", "INCORRECT");
          CombatStealth.requireObservers(context, form.observers());
          CombatStealth.rule(
              context, target(context, form.actor()), form.observers(), form.hidden());
        });
  }

  public Reply stealthTies(UUID campaign, UUID id, UUID actor, Envelope envelope, StealthTie form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "stealth-ties",
        form,
        true,
        context -> {
          if (context.table.phase() != EncounterState.Phase.SETUP
              && context.table.phase() != EncounterState.Phase.ACTIVE) throw invalid();
          CombatStealth.resolveTies(context, target(context, form.actor()), form.noticed());
        });
  }

  private static void spendRogueAction(
      Context context, Creature creature, Boolean bonus, String... features) {
    if (Boolean.TRUE.equals(bonus)) {
      if (java.util.Arrays.stream(features).noneMatch(creature.features()::contains))
        throw invalid();
      spend(context, TurnBudget::bonusAction);
    } else spend(context, TurnBudget::action);
  }

  private static Creature spendAfterActor(Context context, UUID actor) {
    var creature = context.canAct(actor);
    spend(context, TurnBudget::action);
    return creature;
  }

  public record Hide(
      UUID actor,
      List<UUID> observers,
      @JsonInclude(JsonInclude.Include.NON_NULL) Boolean bonusAction,
      @JsonInclude(JsonInclude.Include.NON_NULL) Boolean hasteAction) {
    public Hide {
      observers = CombatStealth.checkedObserverIds(actor, observers);
    }
  }

  public record HidingRuling(UUID actor, List<UUID> observers, Boolean hidden) {
    public HidingRuling {
      observers = CombatStealth.checkedObserverIds(actor, observers);
      if (hidden == null) throw CombatSpellcasting.invalid("hidden", "REQUIRED");
    }
  }

  public record StealthTie(UUID actor, List<UUID> noticed) {
    public StealthTie {
      noticed = List.copyOf(noticed);
    }
  }

  public Reply simple(
      UUID campaign,
      UUID id,
      UUID actor,
      Envelope envelope,
      UUID creature,
      Simple action,
      boolean bonus,
      Boolean haste) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        action.name(),
        Boolean.TRUE.equals(haste)
            ? Map.of("actor", creature, "bonusAction", bonus, "hasteAction", true)
            : bonus ? Map.of("actor", creature, "bonusAction", true) : creature,
        true,
        context -> {
          var acting = context.canAct(creature, action == Simple.DASH || action == Simple.DODGE);
          if (bonus
              && ((action != Simple.DASH && action != Simple.DISENGAGE)
                  || !acting.features().contains("srd-5.1:cunning-action")
                      && !(action == Simple.DISENGAGE
                          && acting.features().contains("monster:bonus-disengage")))) {
            throw invalid();
          }
          if (Boolean.TRUE.equals(haste)) {
            if (bonus || (action != Simple.DASH && action != Simple.DISENGAGE))
              throw invalidHasteAction();
            spendHasteAction(context, acting, action == Simple.DASH ? "dash" : "disengage", false);
            context.dm(
                "TurnActionResolved",
                Map.of("combatantId", creature, "action", action.name(), "hasteAction", true));
            return;
          }
          var flags = acting.entry().tactics();
          switch (action) {
            case DASH -> spend(context, budget -> budget.dash(bonus));
            case DISENGAGE -> spend(context, budget -> budget.disengage(bonus));
            case DODGE -> {
              spend(context, TurnBudget::action);
              context.update(
                  acting
                      .entry()
                      .tactics(
                          flags.flags(
                              true,
                              flags.hidden(),
                              flags.helping(),
                              flags.helpedTarget(),
                              flags.readied())));
            }
            case STAND -> {
              if (!acting.conditions().contains(CombatConditions.PRONE) || acting.speed() == 0)
                throw invalid();
              spend(context, budget -> budget.move(acting.speed() / 2, acting.speed()));
              removeCondition(context, acting, CombatConditions.PRONE);
            }
            case DROP_PRONE -> addCondition(context, acting, CombatConditions.PRONE, null);
          }
          context.dm(
              "TurnActionResolved", Map.of("combatantId", creature, "action", action.name()));
        });
  }

  public Reply help(UUID campaign, UUID id, UUID actor, Envelope envelope, Help form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "helps",
        form,
        true,
        context -> {
          var helping = context.canAct(form.actor());
          target(context, form.recipient());
          if (form.actor().equals(form.recipient()) || form.recipient().equals(form.target()))
            throw invalid();
          if (form.target() != null) {
            target(context, form.target());
            if (form.distance() < 0 || form.distance() > 5)
              throw new CampaignException(Code.TARGET_OUT_OF_RANGE);
          }
          spend(context, TurnBudget::action);
          Tactics flags = helping.entry().tactics();
          context.update(
              helping
                  .entry()
                  .tactics(
                      flags.flags(
                          flags.dodging(),
                          flags.hidden(),
                          form.recipient(),
                          form.target(),
                          flags.readied())));
          context.dm(
              "HelpApplied", Map.of("combatantId", form.actor(), "recipient", form.recipient()));
        });
  }

  public Reply ready(UUID campaign, UUID id, UUID actor, Envelope envelope, Ready form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "readies",
        form,
        true,
        context -> {
          var acting = context.canAct(form.actor());
          if (form.trigger() == null
              || form.trigger().isBlank()
              || form.trigger().length() > 200
              || !List.of("attack", "move", "other").contains(form.action())) throw invalid();
          spend(context, TurnBudget::action);
          Tactics flags = acting.entry().tactics();
          context.update(
              acting
                  .entry()
                  .tactics(
                      flags.flags(
                          flags.dodging(),
                          flags.hidden(),
                          flags.helping(),
                          flags.helpedTarget(),
                          form.action() + ": " + form.trigger())));
          context.dm(
              "ActionReadied",
              Map.of(
                  "combatantId", form.actor(), "trigger", form.trigger(), "action", form.action()));
        });
  }

  public Reply objectUse(UUID campaign, UUID id, UUID actor, Envelope envelope, ObjectUse form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "object-uses",
        form,
        true,
        context -> {
          var acting = context.canAct(form.actor());
          if (form.note() == null || form.note().length() > 200) throw invalid();
          if (form.lightAction() != null) {
            ItemLighting.use(context, acting, form);
            return;
          }
          if (form.lightFacing() != null)
            throw CombatSpellcasting.invalid("lightFacing", "INCORRECT");
          if (form.fuelItemId() != null)
            throw CombatSpellcasting.invalid("fuelItemId", "INCORRECT");
          if (form.groundAction() != null) {
            groundInteraction(context, acting, form);
            return;
          }
          if (form.distanceFeet() != null
              && (form.equipmentSlot() != null || Boolean.TRUE.equals(form.extinguish())))
            throw CombatSpellcasting.invalid("distanceFeet", "INCORRECT");
          if (Boolean.TRUE.equals(form.extinguish())) {
            ThrownItems.extinguish(context, acting, form);
            return;
          }
          var equipment =
              form.equipmentSlot() == null ? null : ItemUses.equip(context, acting, form);
          if (equipment != null) {
            if (form.hasteAction() == Boolean.TRUE || form.bonusAction() == Boolean.TRUE)
              throw invalid();
            if (equipment.action()) spend(context, TurnBudget::action);
            else useObjectBudget(context, form.usesAction());
            var next =
                equipment.item().container() == null
                    ? equipment.item().equipped(equipment.slot(), equipment.overrideNote())
                    : equipment.item().storedIn(null);
            context.changeItem(acting, equipment.item(), next);
            context.dm(
                "EquipmentChanged",
                Map.of(
                    "combatantId",
                    form.actor(),
                    "itemId",
                    equipment.item().id(),
                    "slot",
                    java.util.Objects.toString(equipment.slot(), "CARRIED"),
                    "note",
                    form.note()));
            return;
          }
          if (form.distanceFeet() == null && ItemUses.toggleLight(context, acting, form)) return;
          var use = ItemUses.select(context, acting, form);
          if (!use.throwRule().isEmpty()) {
            ThrownItems.use(context, acting, form, use.item(), use.throwRule());
            return;
          }
          if (form.distanceFeet() != null)
            throw CombatSpellcasting.invalid("distanceFeet", "INCORRECT");
          useObjectBudget(context, acting, form, use.requiresAction());
          if (!ItemUses.resolve(context, acting, use))
            context.dm("ObjectUsed", Map.of("combatantId", form.actor(), "note", form.note()));
        });
  }

  private static void groundInteraction(Context context, Creature actor, ObjectUse form) {
    if (context.table.mapId() == null
        || actor.entry().position() == null
        || actor.entry().character() == null
        || form.itemKey() != null
        || form.targetId() != null
        || form.equipmentSlot() != null
        || Boolean.TRUE.equals(form.extinguish())
        || form.distanceFeet() != null)
      throw CombatSpellcasting.invalid("groundAction", "INCORRECT");
    if (form.itemId() == null) throw CombatSpellcasting.invalid("itemId", "REQUIRED");
    com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item item;
    if (form.groundAction() == GroundAction.DROP) {
      item =
          context.inventory(actor).stream()
              .filter(stack -> form.itemId().equals(stack.id()))
              .findFirst()
              .orElseThrow(() -> CombatSpellcasting.invalid("itemId", "INCORRECT"));
    } else {
      var ground =
          context.mappedGroundItems().stream()
              .filter(groundItem -> groundItem.item().id().equals(form.itemId()))
              .findFirst()
              .orElseThrow(() -> CombatSpellcasting.invalid("itemId", "INCORRECT"));
      MappedEncounters.requireGroundReach(context, actor, ground.position());
      item = ground.item();
      context.requireCarryCapacity(actor, item);
    }
    useObjectBudget(context, actor, form, false);
    context.moveItemOnMap(actor, item, form.groundAction());
    context.dm(
        form.groundAction() == GroundAction.DROP ? "ItemDropped" : "ItemPickedUp",
        Map.of("combatantId", actor.entry().id(), "itemId", form.itemId()));
  }

  static void useObjectBudget(
      Context context, Creature actor, ObjectUse form, boolean requiresAction) {
    if (Boolean.TRUE.equals(form.hasteAction())) {
      if (requiresAction || Boolean.TRUE.equals(form.bonusAction())) throw invalidHasteAction();
      spendHasteAction(context, actor, "use_object", false);
    } else if (Boolean.TRUE.equals(form.bonusAction())) {
      if (requiresAction) throw invalid();
      spendRogueAction(context, actor, true, "srd-5.1:fast-hands");
    } else if (requiresAction) {
      spend(context, TurnBudget::action);
    } else {
      useObjectBudget(context, form.usesAction());
    }
  }

  private static void useObjectBudget(Context context, boolean usesAction) {
    context.preflight(List.of("objectInteraction"));
    context.setting("objectInteraction", String.class);
    if (!usesAction && !context.table.budget().interactionAvailable())
      throw new CampaignException(Code.NO_ACTIONS_LEFT);
    spend(context, budget -> budget.interact(usesAction));
  }

  public Reply releaseGrapple(UUID campaign, UUID id, UUID actor, Envelope envelope, Help form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "grapple-releases",
        form,
        true,
        context -> {
          var holder = target(context, form.actor());
          var grabbed = target(context, form.recipient());
          if (!sourced(grabbed, CombatConditions.GRAPPLED, holder.entry().id())) throw invalid();
          CombatEffects.remove(context, grabbed, CombatConditions.GRAPPLED, holder.entry().id());
          context.dm(
              "GrappleReleased", Map.of("actorId", form.actor(), "targetId", form.recipient()));
        });
  }

  public Reply contest(UUID campaign, UUID id, UUID actor, Envelope envelope, Contest form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        form.kind().name(),
        form,
        true,
        context -> {
          var first = context.canAct(form.actor(), form.kind() == ContestKind.ESCAPE);
          var second = target(context, form.target());
          if (first.entry().id().equals(second.entry().id())) throw invalid();
          if (form.distance() < 0 || form.distance() > 5)
            throw new CampaignException(Code.TARGET_OUT_OF_RANGE);
          if (form.kind() != ContestKind.ESCAPE
              && SIZES.indexOf(second.size()) > SIZES.indexOf(first.size()) + 1)
            throw new CampaignException(Code.INVALID_TARGET);
          if (form.kind() == ContestKind.ESCAPE
              && !sourced(first, CombatConditions.GRAPPLED, second.entry().id()))
            throw new CampaignException(Code.INVALID_TARGET);
          spend(
              context,
              budget ->
                  form.kind() == ContestKind.ESCAPE
                      ? budget.action()
                      : budget.attack(first.attacksPerAction(), false));
          boolean won = second.incapacitated();
          if (!won) {
            var check =
                CombatRolls.d20(
                    "Athletics",
                    first.skills().getOrDefault("athletics", first.abilities().get(Ability.STR)),
                    checkSources(context, first, null, Ability.STR).mode(),
                    context.random());
            String defense = form.acrobatics() ? "acrobatics" : "athletics";
            Ability ability = form.acrobatics() ? Ability.DEX : Ability.STR;
            var opposed =
                CombatRolls.d20(
                    defense,
                    second.skills().getOrDefault(defense, second.abilities().get(ability)),
                    checkSources(context, second, null, ability).mode(),
                    context.random());
            context.dice("Contest", form.actor(), check);
            context.dice("Contest defense", form.target(), opposed);
            won =
                CheckRules.contest(check.total(), opposed.total())
                    == CheckRules.ContestResult.WIN_A;
          }
          if (won) {
            switch (form.kind()) {
              case GRAPPLE ->
                  addCondition(context, second, CombatConditions.GRAPPLED, first.entry().id());
              case SHOVE_PRONE -> addCondition(context, second, CombatConditions.PRONE, null);
              case SHOVE_PUSH -> context.result("pushedFeet", 5);
              case ESCAPE ->
                  CombatEffects.remove(
                      context, first, CombatConditions.GRAPPLED, second.entry().id());
            }
          }
          context.dm(
              "ContestResolved",
              Map.of(
                  "type",
                  form.kind().name(),
                  "actorId",
                  form.actor(),
                  "targetId",
                  form.target(),
                  "success",
                  won));
          context.result("success", won);
        });
  }

  public Reply check(UUID campaign, UUID id, UUID actor, Envelope envelope, Check form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        form.save() ? "saving-throws" : "ability-checks",
        form,
        true,
        context -> resolveCheck(context, form));
  }

  static List<Map<String, Object>> resolveCheck(Context context, Check form) {
    return resolveCheck(context, form, false);
  }

  static List<Map<String, Object>> resolveCheck(Context context, Check form, boolean internal) {
    return resolveCheck(context, form, internal, RollMode.NORMAL);
  }

  static List<Map<String, Object>> resolveCheck(
      Context context, Check form, boolean internal, RollMode selectedMode) {
    return resolveCheck(context, form, internal, selectedMode, java.util.Set.of());
  }

  static List<Map<String, Object>> resolveCheck(
      Context context,
      Check form,
      boolean internal,
      RollMode selectedMode,
      java.util.Set<UUID> automaticSuccess) {
    return resolveCheck(
        context, form, internal, selectedMode, automaticSuccess, java.util.Set.of());
  }

  static List<Map<String, Object>> resolveCheck(
      Context context,
      Check form,
      boolean internal,
      RollMode selectedMode,
      java.util.Set<UUID> automaticSuccess,
      java.util.Set<UUID> disadvantaged) {
    return resolveCheck(
        context, form, internal, selectedMode, automaticSuccess, disadvantaged, Map.of());
  }

  static List<Map<String, Object>> resolveCheck(
      Context context,
      Check form,
      boolean internal,
      RollMode selectedMode,
      java.util.Set<UUID> automaticSuccess,
      java.util.Set<UUID> disadvantaged,
      Map<UUID, Source> coverSources) {
    if (!internal) context.acting(form.actor());
    if (form.ability() == null
        || form.combatants().isEmpty()
        || form.combatants().size() > 30
        || new HashSet<>(form.combatants()).size() != form.combatants().size()
        || (form.dc() == null && form.save())
        || (form.dc() != null && (form.dc() < 1 || !internal && form.dc() > 40))) throw invalid();
    if (!form.combatants().containsAll(form.cover().keySet())
        || !form.cover().isEmpty() && (!form.save() || form.ability() != Ability.DEX))
      throw invalid();
    if (form.cover().entrySet().stream()
        .anyMatch(
            entry -> entry.getValue() == Cover.TOTAL && !coverSources.containsKey(entry.getKey())))
      throw new CampaignException(Code.TOTAL_COVER);
    if (Boolean.TRUE.equals(form.bonusAction())) {
      if (form.save()
          || !"sleight_of_hand".equals(form.skill())
          || !form.combatants().equals(List.of(form.actor()))) throw invalid();
      spendRogueAction(context, context.canAct(form.actor()), true, "srd-5.1:fast-hands");
    }
    if (form.searchTarget() != null) {
      if (form.save()
          || form.ability() != Ability.WIS
          || !"perception".equals(form.skill())
          || !form.combatants().equals(List.of(form.actor()))
          || form.dc() != null) throw invalid();
      var subject = target(context, form.searchTarget());
      if (!subject.entry().tactics().hiddenFrom(form.actor())
          || subject.entry().tactics().stealth() == null
          || subject.entry().tactics().stealth().total() == null) throw invalid();
      spendAfterActor(context, form.actor());
    }
    var rolling =
        form.combatants().stream()
            .map(id -> target(context, id))
            .filter(subject -> !automaticSuccess.contains(subject.entry().id()))
            .filter(subject -> !forcedFailure(form, subject))
            .toList();
    var decisions = new ArrayList<String>();
    if (form.dc() != null && !rolling.isEmpty()) decisions.add("autoOutcomeOnNat20Checks");
    if (rolling.stream()
        .anyMatch(
            subject ->
                subject.vitals().inspiration() != null
                    || !form.save()
                        && !CuttingWords.offers(
                                context, subject.entry().id(), Step.DEFENDING_RESULT)
                            .isEmpty())) decisions.add("rollDecisionInfo");
    context.preflight(decisions);
    var naturalMode =
        decisions.contains("autoOutcomeOnNat20Checks")
            ? D20Test.NaturalMode.valueOf(context.setting("autoOutcomeOnNat20Checks", String.class))
            : null;
    var kind = form.save() ? D20Test.Kind.SAVING_THROW : D20Test.Kind.ABILITY_CHECK;
    var outcome = new ArrayList<Map<String, Object>>();
    for (UUID subject : form.combatants()) {
      var creature = target(context, subject);
      Map<String, Object> result = new LinkedHashMap<>();
      result.put("combatantId", subject);
      if (automaticSuccess.contains(subject)) {
        result.put("automaticFailure", false);
        result.put("automaticSuccess", true);
        result.put("success", true);
        outcome.add(result);
        continue;
      }
      boolean forced = forcedFailure(form, creature);
      result.put("automaticFailure", forced);
      if (!forced) {
        int bonus =
            form.save()
                ? creature.saves().get(form.ability())
                : form.skill() == null
                    ? creature.abilityCheck(form.ability())
                    : creature
                        .skills()
                        .getOrDefault(form.skill(), creature.abilities().get(form.ability()));
        boolean dodge =
            form.save()
                && form.ability() == Ability.DEX
                && creature.entry().tactics().dodging()
                && creature.speed() > 0
                && !creature.incapacitated();
        boolean restraint =
            form.save()
                && form.ability() == Ability.DEX
                && creature.conditions().contains("srd-5.1:restrained");
        var authored = CombatEffects.rollSources(context, creature, "save", "holder", null, null);
        var saveAdvantages = new ArrayList<>(authored.advantages());
        var savePenalties = new ArrayList<>(authored.disadvantages());
        if (form.save())
          savePenalties.addAll(
              CombatAfflictions.penalties(context, subject, RollKind.SAVING_THROW, form.ability()));
        if (dodge) saveAdvantages.add("Dodge");
        if (selectedMode == RollMode.ADVANTAGE) saveAdvantages.add("Spell");
        if (selectedMode == RollMode.DISADVANTAGE || disadvantaged.contains(subject))
          savePenalties.add("Spell");
        if (form.ability() == Ability.DEX && creature.conditions().contains(SpellFocus.HASTED))
          saveAdvantages.add("Haste");
        if (restraint) savePenalties.add("Restrained");
        if (Exhaustion.disadvantagesAttacksAndSaves(creature.vitals().exhaustion()))
          savePenalties.add("Exhaustion");
        var sources =
            form.save()
                ? new AdvantageSources(saveAdvantages, savePenalties)
                : assistedCheck(
                    context, creature, form.ability(), form.skill(), form.fearSourceVisible());
        // Keen senses: advantage on a Perception check that relies on the named sense (RS-MON-029).
        if (form.sense() != null && "perception".equals(form.skill()) && !form.save()) {
          boolean keen =
              MonsterTraits.effects(context, creature.entry(), "keen_senses").stream()
                  .anyMatch(
                      effect ->
                          effect.get("senses") instanceof List<?> senses
                              && senses.contains(form.sense()));
          if (keen) {
            var advantages = new ArrayList<>(sources.advantages());
            advantages.add("Keen senses");
            sources = new AdvantageSources(advantages, sources.disadvantages());
          }
        }
        boolean reliesOnSight =
            form.requiresSight()
                || "sight".equals(form.sense())
                || form.sense() == null && form.searchTarget() != null;
        boolean perception = form.ability() == Ability.WIS && "perception".equals(form.skill());
        if (!form.save() && (form.lightModifier() != null || reliesOnSight)) {
          var sight =
              SightPerception.of(
                  context.sightObscurement(
                      subject, form.searchTarget() == null ? subject : form.searchTarget()),
                  perception && reliesOnSight,
                  form.lightModifier() == null
                      ? SightPerception.DmModifier.NONE
                      : SightPerception.DmModifier.valueOf(form.lightModifier()));
          result.put("lightPenalty", sight.passiveReduction());
          sources = withLightPenalty(sources, sight);
        }
        if (!form.save()
            && perception
            && (reliesOnSight || form.sense() == null && form.lightModifier() != null)
            && MappedSight.sunlightSensitivity(context, creature)) {
          var penalties = new ArrayList<>(sources.disadvantages());
          penalties.add("Sunlight Sensitivity");
          sources = new AdvantageSources(sources.advantages(), penalties);
        }
        if (context.escapeDisadvantage != null && !form.save()) {
          var penalties = new ArrayList<>(sources.disadvantages());
          penalties.add("Adhesive");
          sources = new AdvantageSources(sources.advantages(), penalties);
        }
        if ((form.ability() == Ability.STR || form.ability() == Ability.DEX)
            && !context.proficientArmor(creature)) {
          var penalties = new ArrayList<>(sources.disadvantages());
          penalties.add("Armor proficiency");
          sources = new AdvantageSources(sources.advantages(), penalties);
        }
        if (creature.heavilyEncumbered()
            && (form.ability() == Ability.STR
                || form.ability() == Ability.DEX
                || form.ability() == Ability.CON)) {
          var penalties = new ArrayList<>(sources.disadvantages());
          penalties.add("Encumbrance");
          sources = new AdvantageSources(sources.advantages(), penalties);
        }
        Cover cover = form.cover().getOrDefault(subject, Cover.NONE);
        Assessment assessment = null;
        if (form.save() && form.ability() == Ability.DEX) {
          assessment = new Assessment(cover, coverSources.getOrDefault(subject, Source.NONE));
          result.put("cover", cover);
          if (coverSources.containsKey(subject)) result.put("coverSource", assessment.source());
          showCover(context, assessment, creature.owner(), null);
        }
        var roll = CombatRolls.coveredSave(bonus, cover, sources.mode(), context.random());
        if (form.save()
            && form.ability() == Ability.DEX
            && creature.conditions().contains(SpellConditions.SLOWED))
          roll =
              roll.withBonus(
                  com.github.sbadolankaur.rpg.engine.dice.RollPlan.builder()
                      .fixed("Slow", "srd-5.1:slow", -2)
                      .build()
                      .roll(context.random()));
        if (form.save()) roll = SpellConditions.rollBonus(context, creature, roll);
        Map<String, com.github.sbadolankaur.rpg.engine.vision.SightState> sightRulings = Map.of();
        if (!form.save()
            && perception
            && reliesOnSight
            && form.searchTarget() != null
            && context.automaticSight()) {
          var ruling = context.sight().ruling(creature, form.searchTarget());
          if (ruling != null && ruling.override() != null) {
            sightRulings = Map.of("viewer", ruling.override());
            if (creature.owner() != null)
              context.tell(
                  "SightRulingApplied", creature.owner(), "A DM sight ruling applied to the roll.");
          }
        }
        context.dice(
            form.save() ? "Saving throw" : "Ability check",
            subject,
            roll,
            assessment,
            sightRulings);
        Boolean success =
            form.dc() == null
                ? null
                : D20Test.resolve(roll, form.dc(), kind, naturalMode).success();
        roll =
            CombatFeatures.inspireRoll(
                context,
                creature,
                roll,
                form.save() ? Point.AFTER_SAVE_ROLL : Point.AFTER_CHECK_ROLL,
                success);
        if (!form.save()) {
          roll =
              CuttingWords.lowerRoll(
                  context,
                  subject,
                  Point.AFTER_CHECK_ROLL,
                  roll,
                  candidate ->
                      form.dc() == null
                          ? null
                          : D20Test.resolve(candidate, form.dc(), kind, naturalMode).success());
        }
        if (form.searchTarget() != null)
          result.put(
              "detected",
              CombatStealth.search(
                  context,
                  context.creature(form.searchTarget()),
                  creature,
                  roll.total(),
                  form.noticedOnTie()));
        result.put("roll", roll);
        if (form.dc() != null) {
          boolean passed = D20Test.resolve(roll, form.dc(), kind, naturalMode).success();
          if (!passed && form.save() && LegendaryActions.resistance(context, subject, false)) {
            passed = true;
            result.put("legendaryResistance", true);
          }
          result.put("success", passed);
        }
      } else {
        boolean passed = form.save() && LegendaryActions.resistance(context, subject, true);
        if (passed) result.put("legendaryResistance", true);
        result.put("success", passed);
      }
      outcome.add(result);
    }
    context.result("outcomes", outcome);
    context.dm("TestResolved", Map.of("outcomes", outcome));
    return List.copyOf(outcome);
  }

  private static boolean forcedFailure(Check form, Creature creature) {
    return form.save()
        ? CombatConditions.forcedSaveFailure(creature.conditions(), form.ability())
        : CombatConditions.forcedCheckFailure(
            creature.conditions(), form.requiresSight(), form.requiresHearing());
  }

  public Reply firstAid(UUID campaign, UUID id, UUID actor, Envelope envelope, Help form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "stabilizations",
        form,
        true,
        context -> {
          var helper = context.canAct(form.actor());
          var target = target(context, form.recipient());
          if (target.vitals().health().state() != State.DYING
              || form.distance() > 5
              || form.distance() < 0) throw new CampaignException(Code.INVALID_TARGET);
          spend(context, TurnBudget::action);
          var roll =
              CombatRolls.d20(
                  "Medicine",
                  helper.skills().getOrDefault("medicine", helper.abilities().get(Ability.WIS)),
                  checkSources(context, helper, "medicine", Ability.WIS).mode(),
                  context.random());
          context.dice("Stabilize", form.actor(), roll);
          boolean success =
              roll.total() >= 10
                  && context.health(target, target.vitals().health().stabilize()).health().state()
                      == State.STABLE;
          context.dm("FirstAidResolved", Map.of("targetId", form.recipient(), "success", success));
          context.result("success", success);
        });
  }

  static void addCondition(Context context, Creature creature, String key, UUID source) {
    CombatEffects.add(context, creature, new ConditionInstance(key, source));
  }

  static void removeCondition(Context context, Creature creature, String key) {
    CombatEffects.remove(context, creature, key, null);
  }

  static boolean sourced(Creature creature, String condition, UUID source) {
    return creature.entry().tactics().conditions().contains(new Condition(condition, source))
        || creature.vitals().effects().stream()
            .anyMatch(effect -> effect.sameSource(new ConditionInstance(condition, source)));
  }

  static Creature target(Context context, UUID target) {
    var creature = context.creature(target);
    if (!Encounters.present(creature.entry()) || creature.vitals().health().state() == State.DEAD)
      throw new CampaignException(Code.INVALID_TARGET);
    return creature;
  }

  private static AdvantageSources assistedCheck(
      Context context,
      Creature creature,
      Ability ability,
      String skill,
      boolean fearSourceVisible) {
    var sources = checkSources(context, creature, skill, ability, fearSourceVisible);
    var bonuses = new ArrayList<>(sources.advantages());
    context.entries.values().stream()
        .filter(Encounters::present)
        .filter(
            entry ->
                creature.entry().id().equals(entry.tactics().helping())
                    && entry.tactics().helpedTarget() == null)
        .findFirst()
        .ifPresent(
            helper -> {
              bonuses.add("Help");
              var flags = helper.tactics();
              context.update(
                  helper.tactics(
                      flags.flags(flags.dodging(), flags.hidden(), null, null, flags.readied())));
            });
    return new AdvantageSources(bonuses, sources.disadvantages());
  }

  static AdvantageSources withLightPenalty(
      AdvantageSources sources, SightPerception.Modifier light) {
    if (!light.disadvantage()) return sources;
    var penalties = new ArrayList<>(sources.disadvantages());
    penalties.add("Light");
    return new AdvantageSources(sources.advantages(), penalties);
  }

  static AdvantageSources checkSources(
      Context context, Creature creature, String skill, Ability ability) {
    return checkSources(context, creature, skill, ability, false);
  }

  private static AdvantageSources checkSources(
      Context context,
      Creature creature,
      String skill,
      Ability ability,
      boolean fearSourceVisible) {
    var authored = CombatEffects.rollSources(context, creature, "check", "holder", null, null);
    var penalties = new ArrayList<>(authored.disadvantages());
    penalties.addAll(
        CombatAfflictions.penalties(
            context, creature.entry().id(), RollKind.ABILITY_CHECK, ability));
    if (MappedSight.fearSourceInLine(context, creature, fearSourceVisible))
      penalties.add("Frightened");
    if (creature.conditions().contains("srd-5.1:poisoned")) penalties.add("Poisoned");
    if (Exhaustion.disadvantagesChecks(creature.vitals().exhaustion())) penalties.add("Exhaustion");
    if ("stealth".equals(skill) && creature.noisyArmor()) penalties.add("Armor");
    return new AdvantageSources(authored.advantages(), penalties);
  }

  static boolean defense(Creature target, String kind, String type, boolean magical) {
    return defense(target, kind, type, magical, false);
  }

  private static boolean defense(
      Creature target, String kind, String type, boolean magical, boolean silvered) {
    if (kind.equals("resistance")
        && type.equals("fire")
        && UnderwaterCombat.fireResistance(target.entry().underwater())) return true;
    return target.defenses().stream()
        .anyMatch(
            defense ->
                defense.kind().equals(kind)
                    && defense.applies(type, magical)
                    && !(silvered && defense.unless().contains("silver")));
  }

  private static CampaignException invalidHasteAction() {
    return CombatSpellcasting.invalid("hasteAction", "INCORRECT");
  }

  private static void spendHasteAction(
      Context context, Creature actor, String action, boolean lightAttack) {
    if (!SpellFocus.hasteActions(context.content, actor.conditions()).contains(action)
        || context.table.budget().hasteActionSpent()) throw invalidHasteAction();
    spend(
        context,
        budget ->
            budget.hasteAction(lightAttack, action.equals("dash"), action.equals("disengage")));
    context.dm("HasteActionUsed", Map.of("combatantId", actor.entry().id(), "action", action));
  }

  static void spend(Context context, UnaryOperator<TurnBudget> spend) {
    var table = context.table;
    try {
      var next = spend.apply(table.budget());
      validateSlowBudget(context, next);
      context.table = table.position(table.phase(), table.round(), table.acting(), next);
    } catch (IllegalStateException spent) {
      throw new CampaignException(Code.NO_ACTIONS_LEFT);
    }
  }

  static void validateSlowBudget(Context context, TurnBudget next) {
    UUID actor = context.table.acting();
    if (actor == null || !context.creature(actor).conditions().contains(SpellConditions.SLOWED))
      return;
    var before = context.table.budget();
    if (next.actions() < before.actions() && !before.bonusAvailable()
        || before.bonusAvailable() && !next.bonusAvailable() && before.actions() == 0)
      throw new CampaignException(Code.NO_ACTIONS_LEFT);
  }

  record AttackUndo(
      TurnBudget budget,
      EncounterState.Entry attacker,
      EncounterState.Entry target,
      EncounterState.Entry helper,
      Vitals targetVitals,
      Map<UUID, String> equipment,
      boolean hit) {}

  public enum Simple {
    DASH,
    DODGE,
    DISENGAGE,
    STAND,
    DROP_PRONE
  }

  public enum ContestKind {
    GRAPPLE,
    ESCAPE,
    SHOVE_PRONE,
    SHOVE_PUSH
  }

  public record Attack(
      UUID actor,
      UUID target,
      String key,
      int distance,
      Cover cover,
      RollMode mode,
      boolean knockOut,
      boolean attackerObscured,
      boolean targetObscured,
      boolean nearbyHostile,
      boolean fearSourceVisible,
      boolean targetAbsent,
      @JsonInclude(JsonInclude.Include.NON_EMPTY) List<UUID> protectingAllyIds,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer smiteSlotLevel,
      @JsonInclude(JsonInclude.Include.NON_NULL) Boolean enemyNearTarget,
      @JsonInclude(JsonInclude.Include.NON_NULL) Boolean hasteAction,
      @JsonInclude(JsonInclude.Include.NON_NULL) Boolean clearCover) {
    public Attack(
        UUID actor,
        UUID target,
        String key,
        int distance,
        Cover cover,
        RollMode mode,
        boolean knockOut,
        boolean attackerObscured,
        boolean targetObscured,
        boolean nearbyHostile,
        boolean fearSourceVisible,
        boolean targetAbsent,
        List<UUID> protectingAllyIds,
        Integer smiteSlotLevel,
        Boolean enemyNearTarget,
        Boolean hasteAction) {
      this(
          actor,
          target,
          key,
          distance,
          cover,
          mode,
          knockOut,
          attackerObscured,
          targetObscured,
          nearbyHostile,
          fearSourceVisible,
          targetAbsent,
          protectingAllyIds,
          smiteSlotLevel,
          enemyNearTarget,
          hasteAction,
          null);
    }

    boolean coverOverridden() {
      return cover != Cover.NONE || Boolean.TRUE.equals(clearCover);
    }

    Attack geometry(int distance, Cover cover) {
      return new Attack(
          actor,
          target,
          key,
          distance,
          cover,
          mode,
          knockOut,
          attackerObscured,
          targetObscured,
          nearbyHostile,
          fearSourceVisible,
          targetAbsent,
          protectingAllyIds,
          smiteSlotLevel,
          enemyNearTarget,
          hasteAction,
          clearCover);
    }

    public Attack {
      if (smiteSlotLevel != null && (smiteSlotLevel < 1 || smiteSlotLevel > 9)) throw invalid();
      protectingAllyIds =
          protectingAllyIds == null
              ? List.of()
              : protectingAllyIds.stream().distinct().sorted().toList();
    }
  }

  public record ManualMove(UUID actorId, int distanceFeet, List<UUID> leavesReachOf) {
    public ManualMove {
      if (actorId == null || distanceFeet < 1 || distanceFeet > 1000 || leavesReachOf.size() > 30)
        throw invalid();
      leavesReachOf = leavesReachOf.stream().distinct().sorted().toList();
    }
  }

  public record Contest(
      UUID actor, UUID target, int distance, ContestKind kind, boolean acrobatics) {}

  public record Check(
      UUID actor,
      List<UUID> combatants,
      Ability ability,
      String skill,
      Integer dc,
      boolean save,
      Map<UUID, Cover> cover,
      UUID searchTarget,
      Boolean noticedOnTie,
      boolean requiresSight,
      boolean requiresHearing,
      boolean fearSourceVisible,
      @JsonInclude(JsonInclude.Include.NON_NULL) Boolean bonusAction,
      @JsonInclude(JsonInclude.Include.NON_NULL) String sense,
      @JsonInclude(JsonInclude.Include.NON_NULL) String lightModifier) {
    public Check(
        UUID actor,
        List<UUID> combatants,
        Ability ability,
        String skill,
        Integer dc,
        boolean save,
        Map<UUID, Cover> cover,
        UUID searchTarget,
        Boolean noticedOnTie,
        boolean requiresSight,
        boolean requiresHearing,
        boolean fearSourceVisible,
        Boolean bonusAction,
        String sense) {
      this(
          actor,
          combatants,
          ability,
          skill,
          dc,
          save,
          cover,
          searchTarget,
          noticedOnTie,
          requiresSight,
          requiresHearing,
          fearSourceVisible,
          bonusAction,
          sense,
          null);
    }

    public Check(
        UUID actor,
        List<UUID> combatants,
        Ability ability,
        String skill,
        Integer dc,
        boolean save,
        Map<UUID, Cover> cover,
        UUID searchTarget,
        Boolean noticedOnTie,
        boolean requiresSight,
        boolean requiresHearing,
        boolean fearSourceVisible,
        Boolean bonusAction) {
      this(
          actor,
          combatants,
          ability,
          skill,
          dc,
          save,
          cover,
          searchTarget,
          noticedOnTie,
          requiresSight,
          requiresHearing,
          fearSourceVisible,
          bonusAction,
          null);
    }

    public Check {
      if (sense != null && !List.of("hearing", "sight", "smell").contains(sense)) throw invalid();
      if (lightModifier != null && (save || !List.of("ADD", "REMOVE").contains(lightModifier)))
        throw CombatSpellcasting.invalid("lightModifier", "INCORRECT");
      combatants = List.copyOf(combatants);
      cover = java.util.Collections.unmodifiableMap(new java.util.TreeMap<>(cover));
    }
  }

  public record Help(UUID actor, UUID recipient, UUID target, int distance) {}

  public record Ready(UUID actor, String trigger, String action) {}

  public enum GroundAction {
    DROP,
    PICK_UP
  }

  public record ObjectUse(
      UUID actor,
      String note,
      boolean usesAction,
      @JsonInclude(JsonInclude.Include.NON_NULL) Boolean bonusAction,
      @JsonInclude(JsonInclude.Include.NON_NULL) Boolean hasteAction,
      @JsonInclude(JsonInclude.Include.NON_NULL) String itemKey,
      @JsonInclude(JsonInclude.Include.NON_NULL) UUID itemId,
      @JsonInclude(JsonInclude.Include.NON_NULL) UUID targetId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String equipmentSlot,
      @JsonInclude(JsonInclude.Include.NON_NULL) Boolean extinguish,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer distanceFeet,
      @JsonInclude(JsonInclude.Include.NON_NULL) GroundAction groundAction,
      @JsonInclude(JsonInclude.Include.NON_NULL) LightAction lightAction,
      @JsonInclude(JsonInclude.Include.NON_NULL)
          com.github.sbadolankaur.rpg.engine.equipment.ItemLight.Facing lightFacing,
      @JsonInclude(JsonInclude.Include.NON_NULL) UUID fuelItemId) {}

  public enum LightAction {
    LIGHT,
    DOUSE,
    AIM,
    LOWER_HOOD,
    RAISE_HOOD
  }
}
