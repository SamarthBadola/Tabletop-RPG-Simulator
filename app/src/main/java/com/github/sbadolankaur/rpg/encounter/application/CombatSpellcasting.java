package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.engine.combat.CombatConditions;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.content.ContentExpression;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.ProficiencyBonus;
import com.github.sbadolankaur.rpg.engine.spell.SlotPool;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import com.github.sbadolankaur.rpg.engine.spell.SpellScaling;
import com.github.sbadolankaur.rpg.engine.spell.SpellTurn;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class CombatSpellcasting {
  private static final String SCULPT_SPELLS = "srd-5.1:sculpt-spells";

  private final EncounterCommands commands;

  CombatSpellcasting(EncounterCommands commands) {
    this.commands = commands;
  }

  public Reply cast(UUID campaign, UUID encounter, UUID dm, Envelope envelope, Cast cast) {
    return commands.run(
        campaign, encounter, dm, envelope, "spells", cast, true, context -> resolve(context, cast));
  }

  public Reply applyRoll(
      UUID campaign, UUID encounter, UUID dm, Envelope envelope, ApplyRoll request) {
    return commands.run(
        campaign,
        encounter,
        dm,
        envelope,
        "spell-roll-applications",
        request,
        true,
        context -> applyRoll(context, request));
  }

  static void applyRoll(Context context, ApplyRoll request) {
    if (context.table.phase() != EncounterState.Phase.ACTIVE) throw invalid("rollId", "INCORRECT");
    var roll =
        context
            .spellRoll(request.rollId(), request.targetId())
            .orElseThrow(() -> invalid("rollId", "INCORRECT"));
    var creature = CombatActions.target(context, request.targetId());
    String id = creature.entry().id().toString();
    if (roll.path("targets")
        .valueStream()
        .noneMatch(target -> id.equals(target.path("id").asString())))
      throw invalid("targetId", "INCORRECT");
    int total = roll.path("total").asInt();
    int amount = request.amount() == null ? total : request.amount();
    if (amount < 0 || amount > total) throw invalid("amount", "OUT_OF_RANGE");
    String kind = roll.path("applyAs").asString();
    if ("glyph_damage".equals(kind)) {
      if (request.damageType() == null
          || !List.of("acid", "cold", "fire", "lightning", "thunder")
              .contains(request.damageType())) throw invalid("damageType", "INCORRECT");
      kind = request.damageType();
    } else if (request.damageType() != null) {
      throw invalid("damageType", "INCORRECT");
    }
    if ("healing".equals(kind)) heal(context, creature, amount);
    else damage(context, request.targetId(), kind, amount);
    context.dm(
        "SpellRollApplied",
        Map.of(
            "rollId",
            request.rollId(),
            "targetId",
            request.targetId(),
            "applyAs",
            kind,
            "amount",
            amount));
  }

  public Reply concentration(
      UUID campaign, UUID encounter, UUID dm, Envelope envelope, Concentration request) {
    return commands.run(
        campaign,
        encounter,
        dm,
        envelope,
        "concentration",
        request,
        true,
        context -> SpellFocus.resolve(context, request));
  }

  public Reply support(UUID campaign, UUID encounter, UUID dm, Envelope envelope, Support request) {
    return commands.run(
        campaign,
        encounter,
        dm,
        envelope,
        "spell-support",
        request,
        true,
        context -> support(context, request));
  }

  static void support(Context context, Support request) {
    if (request.actor() == null) throw invalid("actorId", "INCORRECT");
    if (request.wakeTarget() == null) SpellConditions.escapeWeb(context, request.actor());
    else SpellConditions.shake(context, request.actor(), request.wakeTarget());
  }

  static void resolve(Context context, Cast request) {
    Creature caster = context.canAct(request.actor());
    SpellDefinition spell =
        SpellDefinition.find(context.content, request.spellKey())
            .orElseThrow(() -> invalid("spellKey", "INCORRECT"));
    var time =
        switch (spell.castingKind()) {
          case "action" -> SpellTurn.CastingTime.ACTION;
          case "bonus_action" -> SpellTurn.CastingTime.BONUS_ACTION;
          case "reaction" -> throw invalid("spellKey", "INCORRECT");
          default -> throw new CampaignException(Code.CAST_TIME_TOO_LONG);
        };
    int slot = request.slotLevel() == null ? spell.level() : request.slotLevel();
    if (slot < 0 || slot > 9) throw invalid("slotLevel", "OUT_OF_RANGE");
    var targets = targets(context, request, spell, slot);
    Caster casting = known(context, caster, spell);
    if (casting == null) throw invalid("spellKey", "INCORRECT");
    if (!casting.slots().canSpend(spell.level(), slot)) throw invalid("slotLevel", "OUT_OF_RANGE");
    if (!componentsAvailable(context, caster, spell, casting.classKey()))
      throw new CampaignException(Code.CAST_COMPONENTS_MISSING);
    if (!context.proficientArmor(caster))
      throw new CampaignException(Code.CAST_ARMOR_NOT_PROFICIENT);
    var budget = context.table.budget();
    if (time == SpellTurn.CastingTime.ACTION ? budget.actions() == 0 : !budget.bonusAvailable())
      throw new CampaignException(Code.NO_ACTIONS_LEFT);
    List<Map<?, ?>> effects = effects(spell);
    SpellRemedies.validate(context, request, effects, targets);
    validateSculptedTargets(context, caster, request, spell, slot, targets, effects);
    var settings = new ArrayList<String>();
    boolean counterable = SpellReactions.canCounter(context, caster);
    if (counterable) settings.add("counterspellInfo");
    if (counterable
        || time == SpellTurn.CastingTime.BONUS_ACTION
        || spell.key().equals(SpellReactions.MAGIC_MISSILE)
            && SpellReactions.canShield(context, targets)) settings.add("bonusActionSpellRule");
    if (spell.key().equals(SpellReactions.MAGIC_MISSILE))
      settings.addAll(List.of("missileDamageSources", "missileRoll"));
    if (effects.stream().anyMatch(effect -> "spell_attack".equals(effect.get("type"))))
      settings.add("criticalDiceMode");
    if (effects.stream().anyMatch(effect -> "save".equals(effect.get("type")))
        && targets.stream().anyMatch(target -> !request.sculptedTargetIds().contains(target)))
      settings.add("autoOutcomeOnNat20Checks");
    context.preflight(settings);
    if (!permits(context, caster, spell, time))
      throw new CampaignException(Code.SPELL_BONUS_ACTION_RULE);
    var next = time == SpellTurn.CastingTime.ACTION ? budget.action() : budget.bonusAction();
    CombatActions.validateSlowBudget(context, next);
    context.paySpellAction(next);
    commit(context, caster, spell, slot, casting, time, targets);
    boolean endOld =
        spell.concentration()
            && context.setting("counteredConcentration", String.class).equals("ENDS_OLD");
    if (endOld) context.endPreviousFocus(caster.entry().id());
    boolean countered = SpellReactions.onCast(context, caster.entry().id(), spell, slot, targets);
    context.result("spellKey", spell.key());
    context.result("slotLevel", slot);
    if (countered) {
      SpellConditions.endOnCast(context, request.actor());
      context.result("outcome", "countered");
      return;
    }
    if (spell.concentration()) {
      if (!endOld) SpellFocus.end(context, caster.entry().id(), "NEW_SPELL");
      SpellFocus.start(context, caster.entry().id(), spell, slot);
    }
    if (!request.sculptedTargetIds().isEmpty()) {
      context.result("sculptedTargetIds", request.sculptedTargetIds());
      context.dm(
          "SpellSculpted",
          Map.of("actorId", request.actor(), "targetIds", request.sculptedTargetIds()));
    }
    resolveEffects(context, request, spell, casting, slot, targets, effects);
    SpellConditions.endOnCast(context, request.actor());
    context.result("outcome", "resolved");
  }

  static UUID commit(
      Context context,
      Creature caster,
      SpellDefinition spell,
      int slot,
      Caster casting,
      SpellTurn.CastingTime time,
      List<UUID> targets) {
    UUID casterId = caster.entry().id();
    UUID spellInstance = context.nextSpellInstance();
    int used = slot == 0 ? 0 : casting.slots().spend(spell.level(), slot).used().get(slot);
    var tactics = caster.entry().tactics();
    if (time == SpellTurn.CastingTime.REACTION) tactics = tactics.spendReaction();
    tactics =
        tactics.spellTurn(
            tactics
                .spellTurn()
                .record(time, spell.level(), casterId.equals(context.table.acting())));
    context.paySpell(caster, slot, used, tactics);
    var material = object(spell.section("components").get("material"));
    if (Boolean.TRUE.equals(material.get("consumed"))
        && !context.setting("componentEnforcement", String.class).equals("OFF")) {
      var item =
          context.inventory(context.creature(casterId)).stream()
              .filter(entry -> entry.key().equals(material.get("item")))
              .findFirst()
              .orElseThrow();
      context.consumeMaterial(context.creature(casterId), item);
    }
    context.dm(
        "SpellCast",
        Map.of(
            "actorId",
            casterId,
            "spellKey",
            spell.key(),
            "slotLevel",
            slot,
            "castingClass",
            casting.classKey(),
            "effectId",
            spellInstance,
            "targets",
            targets));
    return spellInstance;
  }

  static boolean permits(
      Context context, Creature caster, SpellDefinition spell, SpellTurn.CastingTime time) {
    var rule = SpellTurn.Rule.valueOf(context.setting("bonusActionSpellRule", String.class));
    return caster
        .entry()
        .tactics()
        .spellTurn()
        .permits(rule, time, spell.level(), caster.entry().id().equals(context.table.acting()));
  }

  static Caster known(Context context, Creature creature, SpellDefinition spell) {
    for (var spellSelection : context.spells(creature)) {
      if (!spellSelection.castable() || !spellSelection.spellKey().equals(spell.key())) continue;
      String cls = spellSelection.classKey();
      var profile = SpellDefinition.profile(context.content, cls).orElse(null);
      if (profile == null) continue;
      var slots =
          SlotPool.forClass(
                  context.content, cls, creature.classLevel(cls), context.spellSlots(creature))
              .orElse(null);
      if (slots == null) continue;
      int level = creature.classLevels().values().stream().mapToInt(Integer::intValue).sum();
      int modifier = creature.abilities().get(profile.ability());
      return new Caster(cls, slots, level, modifier, ProficiencyBonus.forLevel(level));
    }
    return null;
  }

  static boolean componentsAvailable(
      Context context, Creature caster, SpellDefinition spell, String classKey) {
    return componentsAvailable(
        context.setting("componentEnforcement", String.class),
        caster.conditions(),
        context.inventory(caster),
        spell,
        classKey);
  }

  static boolean componentsAvailable(
      String enforcement,
      java.util.Set<String> conditions,
      List<com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item> inventory,
      SpellDefinition spell,
      String classKey) {
    if (enforcement.equals("OFF")) return true;
    if (spell.verbal()
        && (conditions.contains("srd-5.1:silenced") || conditions.contains("srd-5.1:gagged")))
      return false;
    var components = spell.section("components");
    var material = object(components.get("material"));
    boolean itemRequired =
        number(material, "cost") > 0 || Boolean.TRUE.equals(material.get("consumed"));
    var matching =
        inventory.stream().filter(item -> item.key().equals(material.get("item"))).toList();
    if (itemRequired && matching.isEmpty()) return false;
    if (!enforcement.equals("FULL")) return true;

    var substitutes = inventory.stream().filter(item -> focus(classKey, item.key())).toList();
    if (!material.isEmpty() && matching.isEmpty() && substitutes.isEmpty()) return false;
    if (!Boolean.TRUE.equals(components.get("somatic"))) return true;
    var slots =
        inventory.stream().map(item -> item.slot()).filter(java.util.Objects::nonNull).toList();
    if (!slots.contains("BOTH_HANDS")
        && !(slots.contains("MAIN_HAND") && slots.contains("OFF_HAND"))) return true;
    if (material.isEmpty()) return false;
    return matching.stream().anyMatch(item -> held(item.slot()))
        || !itemRequired && substitutes.stream().anyMatch(item -> held(item.slot()));
  }

  private static boolean held(String slot) {
    return "MAIN_HAND".equals(slot) || "OFF_HAND".equals(slot) || "BOTH_HANDS".equals(slot);
  }

  private static boolean focus(String classKey, String item) {
    if ("srd-5.1:component-pouch".equals(item)) return true;
    return switch (classKey) {
      case "srd-5.1:wizard" -> "srd-5.1:arcane-focus".equals(item);
      case "srd-5.1:paladin" -> "srd-5.1:holy-symbol".equals(item);
      case "srd-5.1:bard" ->
          java.util.Set.of(
                  "srd-5.1:bagpipes",
                  "srd-5.1:drum",
                  "srd-5.1:dulcimer",
                  "srd-5.1:flute",
                  "srd-5.1:horn",
                  "srd-5.1:lute",
                  "srd-5.1:lyre",
                  "srd-5.1:pan-flute",
                  "srd-5.1:shawm",
                  "srd-5.1:viol")
              .contains(item);
      default -> false;
    };
  }

  private static List<UUID> targets(
      Context context, Cast request, SpellDefinition spell, int slot) {
    if (request.targetIds().size() > 30) throw invalid("targetIds", "OUT_OF_RANGE");
    boolean missiles = spell.key().equals(SpellReactions.MAGIC_MISSILE);
    int count = request.targetIds().size();
    if (missiles && count != 1 && count != SpellScaling.missileDarts(slot))
      throw invalid("targetIds", "OUT_OF_RANGE");
    boolean rays = spell.key().equals("srd-5.1:scorching-ray");
    if (!missiles && !rays && new HashSet<>(request.targetIds()).size() != count)
      throw invalid("targetIds", "INCORRECT");
    if (spell.key().equals("srd-5.1:scorching-ray")
        && count != 1
        && count != SpellScaling.scorchingRays(slot)) throw invalid("targetIds", "OUT_OF_RANGE");
    if (spell.key().equals(SpellFocus.HASTE) && count != 1)
      throw invalid("targetIds", "OUT_OF_RANGE");
    if (request.targetCell() != null) throw invalid("targetCell", "INCORRECT");
    boolean mapped = context.geometry == EncounterGeometry.MAPPED;
    if (mapped && request.nearbyHostile()) throw invalid("nearbyHostile", "INCORRECT");
    if (mapped && !request.targetDistanceFeet().isEmpty()
        || !request.targetIds().containsAll(request.targetDistanceFeet().keySet()))
      throw invalid("targetDistanceFeet", "INCORRECT");
    if (mapped && !request.targetCover().isEmpty()
        || !request.targetIds().containsAll(request.targetCover().keySet()))
      throw invalid("targetCover", "INCORRECT");
    if (request.targetCover().containsValue(Cover.TOTAL))
      throw new CampaignException(Code.CAST_NO_CLEAR_PATH);
    if (request.targetDistanceFeet().values().stream()
        .anyMatch(
            value ->
                value < 0
                    || (spell.rangeFeet() != 0 || !spell.area()) && value > spell.rangeFeet()))
      throw invalid("targetDistanceFeet", "OUT_OF_RANGE");
    if (!spell.area()
        && spell.rangeFeet() == 0
        && request.targetIds().stream().anyMatch(id -> !id.equals(request.actor())))
      throw invalid("targetIds", "INCORRECT");
    if (spell.area() && spell.rangeFeet() == 0 && request.targetIds().contains(request.actor()))
      throw invalid("targetIds", "INCORRECT");
    var targeting = spell.section("targeting");
    if (count < number(targeting, "min") || count > spell.maximumTargets(slot))
      throw invalid("targetIds", "OUT_OF_RANGE");
    var origin = context.creature(request.actor());
    var entries =
        request.targetIds().stream()
            .map(
                id ->
                    spell.key().equals(SpellRemedies.REVIVIFY)
                        ? context.creature(id).entry()
                        : CombatActions.target(context, id).entry())
            .toList();
    for (var entry : entries)
      validateTarget(context, origin, context.creature(entry.id()), targeting);
    if (rays && count == 1)
      return java.util.Collections.nCopies(
          SpellScaling.scorchingRays(slot), entries.getFirst().id());
    if (missiles || rays) return entries.stream().map(Entry::id).toList();
    if (count == 0 && !spell.area() && spell.rangeFeet() == 0) return List.of(request.actor());
    return entries.stream().sorted(Encounters.ORDER).map(Entry::id).toList();
  }

  private static void validateTarget(
      Context context, Creature caster, Creature target, Map<?, ?> targeting) {
    String type = context.creatureType(target);
    if (targeting.get("includeTypes") instanceof List<?> included && !included.contains(type)
        || targeting.get("excludeTypes") instanceof List<?> excluded && excluded.contains(type))
      throw new CampaignException(Code.INVALID_TARGET);
    if (Boolean.TRUE.equals(targeting.get("requiresSight"))
        && !CombatConditions.canSee(
            caster.conditions(),
            target.conditions(),
            target.entry().tactics().hiddenFrom(caster.entry().id())))
      throw new CampaignException(Code.INVALID_TARGET);
    if (Boolean.TRUE.equals(targeting.get("requiresHearing"))
        && target.conditions().contains("srd-5.1:deafened"))
      throw new CampaignException(Code.INVALID_TARGET);
    if (Boolean.TRUE.equals(targeting.get("unarmored"))
        && context.equipment(target).containsValue("ARMOR"))
      throw new CampaignException(Code.INVALID_TARGET);
  }

  private static void validateSculptedTargets(
      Context context,
      Creature caster,
      Cast cast,
      SpellDefinition spell,
      int slot,
      List<UUID> targets,
      List<Map<?, ?>> effects) {
    var selected = cast.sculptedTargetIds();
    if (selected.isEmpty()) return;
    if (!caster.features().contains(SCULPT_SPELLS)
        || !"evocation".equals(spell.definition().fields().get("school"))
        || (spell.tier() == 2
            && effects.stream().noneMatch(effect -> "save".equals(effect.get("type"))))
        || !targets.containsAll(selected)
        || new HashSet<>(selected).size() != selected.size())
      throw invalid("sculptedTargetIds", "INCORRECT");
    if (selected.size() > 1 + slot) throw invalid("sculptedTargetIds", "OUT_OF_RANGE");
    for (var targetId : selected) {
      var target = context.creature(targetId);
      if (targetId.equals(cast.actor())
          || !CombatConditions.canSee(
              caster.conditions(),
              target.conditions(),
              target.entry().tactics().hiddenFrom(cast.actor())))
        throw invalid("sculptedTargetIds", "INCORRECT");
    }
  }

  private static void resolveEffects(
      Context context,
      Cast request,
      SpellDefinition spell,
      Caster caster,
      int slot,
      List<UUID> targets,
      List<Map<?, ?>> effects) {
    var variables = caster.variables(spell.level(), slot);
    if (spell.tier() == 0) {
      Object effectText = spell.definition().fields().get("text");
      if (effectText != null) {
        context.result("manualEffectText", effectText);
        context.dm("SpellManualEffect", Map.of("spellKey", spell.key(), "text", effectText));
      }
      return;
    }
    if (spell.tier() == 1) {
      var recipients =
          targets.stream()
              .filter(target -> !request.sculptedTargetIds().contains(target))
              .map(target -> Map.of("id", target, "name", context.creature(target).name()))
              .toList();
      for (var roll : sections(spell, "rolls")) {
        String label = text(roll, "label");
        int total = formula(context, label, request.actor(), text(roll, "roll"), variables);
        if (roll.get("applyAs") instanceof String kind)
          context.dm(
              "SpellEffectRolled",
              Map.of(
                  "spellKey",
                  spell.key(),
                  "label",
                  label,
                  "applyAs",
                  kind,
                  "total",
                  Math.max(0, total),
                  "targets",
                  recipients));
      }
      return;
    }
    if (spell.key().equals(SpellReactions.MAGIC_MISSILE)) {
      SpellReactions.missiles(context, request.actor(), targets, slot);
      return;
    }
    if (spell.key().equals(SpellFocus.HASTE) && !targets.isEmpty()) {
      SpellFocus.haste(context, request.actor(), targets.getFirst(), slot);
      return;
    }
    if (spell.key().equals("srd-5.1:scorching-ray")) {
      var effect =
          effects.stream()
              .filter(entry -> "damage".equals(entry.get("type")))
              .findFirst()
              .orElseThrow();
      for (UUID target : targets) {
        var ray = spellHit(context, request, spell, caster, target);
        if (ray.hit()) {
          int amount =
              formula(
                  context,
                  "Scorching Ray damage",
                  request.actor(),
                  text(effect, "amount"),
                  variables,
                  ray.critical());
          damage(context, target, text(effect, "damageType"), amount, ray.critical());
        }
      }
      return;
    }
    var save = effects.stream().filter(effect -> "save".equals(effect.get("type"))).findFirst();
    Map<UUID, Boolean> saves = null;
    var attack = effects.stream().anyMatch(effect -> "spell_attack".equals(effect.get("type")));
    var hit = new java.util.HashMap<UUID, CombatRolls.Attack>();
    if (attack)
      for (UUID target : targets)
        hit.put(target, spellHit(context, request, spell, caster, target));
    for (var effect : effects) {
      String type = text(effect, "type");
      if (type.equals("damage")) {
        Integer shared =
            !attack && !targets.isEmpty()
                ? formula(
                    context,
                    spell.name() + " damage",
                    request.actor(),
                    text(effect, "amount"),
                    variables)
                : null;
        if (saves == null) saves = spellSaves(context, request, caster, targets, save.orElse(null));
        for (UUID target : targets) {
          if (request.sculptedTargetIds().contains(target) || attack && !hit.get(target).hit())
            continue;
          int value =
              shared == null
                  ? formula(
                      context,
                      spell.name() + " damage",
                      request.actor(),
                      text(effect, "amount"),
                      variables,
                      attack && hit.get(target).critical())
                  : shared;
          if (saves.getOrDefault(target, false))
            value = Boolean.TRUE.equals(effect.get("halfOnSave")) ? value / 2 : 0;
          damage(
              context,
              target,
              text(effect, "damageType"),
              value,
              attack && hit.get(target).critical());
        }
      } else if (type.equals("condition")) {
        if (saves == null) saves = spellSaves(context, request, caster, targets, save.orElse(null));
        for (UUID target : targets) {
          if (!saves.getOrDefault(target, false) && (!attack || hit.get(target).hit()))
            SpellConditions.apply(
                context,
                request.actor(),
                target,
                spell,
                slot,
                SpellConditions.HEROIC.equals(effect.get("condition"))
                    ? caster.modifier()
                    : caster.dc(),
                effect);
        }
      } else if (type.equals("forced_movement")) {
        if (saves == null) saves = spellSaves(context, request, caster, targets, save.orElse(null));
        for (var target : targets)
          if (!saves.getOrDefault(target, false))
            context.dm(
                "SpellForcedMovement",
                Map.of(
                    "actorId",
                    request.actor(),
                    "targetId",
                    target,
                    "distanceFeet",
                    number(effect, "distanceFeet"),
                    "direction",
                    "away"));
      } else if (type.equals("next_hit_rider")) {
        SpellConditions.apply(
            context,
            request.actor(),
            request.actor(),
            spell,
            slot,
            caster.dc(),
            Map.of("condition", "rider:" + spell.key()));
      } else if (type.equals("remove_condition")) {
        SpellRemedies.restore(context, request);
      } else if (type.equals("dispel")) {
        SpellRemedies.dispel(context, request, caster, slot);
      } else if (type.equals("revive")) {
        SpellRemedies.revive(context, targets.getFirst());
      } else if (type.equals("teleport")) {
        context.dm("TeleportResolved", Map.of("combatantId", request.actor(), "distanceLimit", 30));
      } else if (type.equals("hp_pool")) {
        SpellConditions.hitPointPool(
            context, request.actor(), spell, slot, targets, effect, variables);
      } else if (type.equals("heal")) {
        for (UUID target : targets) {
          var creature = context.creature(target);
          if (List.of("undead", "construct").contains(context.creatureType(creature))
              || creature.conditions().contains(SpellConditions.CHILLED)) continue;
          int value =
              Math.max(
                  0,
                  formula(
                      context,
                      spell.name() + " healing",
                      request.actor(),
                      text(effect, "amount"),
                      variables));
          heal(context, creature, value);
        }
      }
    }
  }

  private static Map<UUID, Boolean> spellSaves(
      Context context, Cast cast, Caster caster, List<UUID> targets, Map<?, ?> save) {
    if (save == null || targets.isEmpty()) return Map.of();
    var ability = Ability.valueOf(text(save, "ability").toUpperCase(Locale.ROOT));
    var results =
        CombatActions.resolveCheck(
            context,
            new CombatActions.Check(
                cast.actor(),
                targets,
                ability,
                null,
                caster.dc(),
                true,
                ability == Ability.DEX ? cast.targetCover() : Map.of(),
                null,
                null,
                false,
                false,
                false,
                null),
            false,
            RollMode.NORMAL,
            java.util.Set.copyOf(cast.sculptedTargetIds()));
    var outcomes = new java.util.HashMap<UUID, Boolean>();
    for (var result : results)
      outcomes.put((UUID) result.get("combatantId"), Boolean.TRUE.equals(result.get("success")));
    context.result("spellSaves", results);
    return outcomes;
  }

  private static CombatRolls.Attack spellHit(
      Context context, Cast cast, SpellDefinition spell, Caster caster, UUID target) {
    var defender = context.creature(target);
    var attacker = context.creature(cast.actor());
    int distance = cast.targetDistanceFeet().getOrDefault(target, spell.rangeFeet() == 5 ? 5 : 10);
    boolean defenderSees =
        CombatConditions.canSee(
            defender.conditions(),
            attacker.conditions(),
            attacker.entry().tactics().hiddenFrom(target));
    boolean rangedThreat =
        "ranged".equals(text(spell.section("range"), "kind"))
            && (cast.nearbyHostile() || distance <= 5 && defenderSees && !defender.incapacitated());
    var sources =
        CombatConditions.attack(
            attacker.conditions(),
            defender.conditions(),
            distance,
            CombatConditions.canSee(
                attacker.conditions(),
                defender.conditions(),
                defender.entry().tactics().hiddenFrom(cast.actor())),
            defenderSees,
            rangedThreat,
            defender.entry().tactics().dodging()
                && defender.speed() > 0
                && !defender.incapacitated(),
            false,
            false,
            RollMode.NORMAL);
    var advantages = new ArrayList<>(sources.advantages());
    var penalties = new ArrayList<>(sources.disadvantages());
    if (attacker.conditions().contains(SpellConditions.MOCKED)) penalties.add("Vicious Mockery");
    if (defender.conditions().contains(SpellConditions.BLURRED)) penalties.add("Blur");
    if (defender.conditions().contains(SpellConditions.ILLUMINATED)
        && CombatConditions.canSee(
            attacker.conditions(),
            defender.conditions(),
            defender.entry().tactics().hiddenFrom(cast.actor()))) advantages.add("Faerie Fire");
    sources = new com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources(advantages, penalties);
    var cover = cast.targetCover().getOrDefault(target, Cover.NONE);
    var attack =
        CombatRolls.attack(
            caster.modifier() + caster.proficiency(),
            SpellReactions.armor(defender),
            cover,
            20,
            CombatConditions.automaticCritical(defender.conditions(), distance),
            sources.mode(),
            context.random());
    attack =
        CombatRolls.attackOutcome(
            SpellConditions.rollBonus(context, attacker, attack.roll()),
            attack.target(),
            20,
            CombatConditions.automaticCritical(defender.conditions(), distance));
    context.dice("Spell attack", cast.actor(), attack.roll());
    var point = com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Point.AFTER_ATTACK_ROLL;
    int targetArmor = attack.target();
    boolean automaticCritical = CombatConditions.automaticCritical(defender.conditions(), distance);
    var roll = CombatFeatures.inspireRoll(context, attacker, attack.roll(), point, attack.hit());
    roll =
        CuttingWords.lowerRoll(
            context,
            cast.actor(),
            point,
            roll,
            candidate ->
                CombatRolls.attackOutcome(candidate, targetArmor, 20, automaticCritical).hit());
    attack = CombatRolls.attackOutcome(roll, targetArmor, 20, automaticCritical);
    SpellConditions.endOnAttackRoll(context, cast.actor());
    if (!attack.hit() || SpellReactions.defendHit(context, target, attack, cast.actor(), 20))
      return attack;
    return new CombatRolls.Attack(attack.roll(), attack.target(), false, false);
  }

  private static void heal(Context context, Creature creature, int amount) {
    var before = creature.vitals().health();
    var after = before.heal(amount);
    context.health(creature, after);
    context.dm(
        "HitPointsRegained",
        Map.of("targetId", creature.entry().id(), "amount", after.current() - before.current()));
  }

  static void damage(Context context, UUID target, String type, int value) {
    damage(context, target, type, value, false);
  }

  private static void damage(
      Context context, UUID target, String type, int value, boolean critical) {
    var creature = context.creature(target);
    int amount =
        CombatHealth.damageAmount(
            Math.max(0, value),
            0,
            false,
            CombatActions.defense(creature, "resistance", type, true)
                || creature.conditions().contains("srd-5.1:petrified"),
            CombatActions.defense(creature, "vulnerability", type, true),
            CombatActions.defense(creature, "immunity", type, true));
    boolean absorb =
        creature.vitals().health().current() == 0
            && creature.vitals().health().temporary() > 0
            && context.setting("temporaryHpAbsorbsDeathSaveFailure", Boolean.class);
    var after =
        creature.vitals().health().damage(amount, critical, creature.deathMode(), false, absorb);
    context.health(creature, after.health());
    context.dm(
        amount > 0 ? "DamageTaken" : "DamageBlocked",
        Map.of(
            "targetId",
            target,
            "magical",
            true,
            "damageInstanceId",
            context.nextDamageInstance(),
            "damage",
            Map.of(type, amount),
            "absorbed",
            after.absorbed(),
            "hitPointsLost",
            after.hitPointsLost(),
            "state",
            after.health().state()));
    SpellConditions.afterDamage(context, target, amount);
    SpellFocus.afterDamage(context, target, amount);
    if (creature.owner() != null && after.hitPointsLost() > 0)
      context.tell(
          "OwnHitPointsChanged",
          creature.owner(),
          creature.name() + " now has " + after.health().current() + " hit points.");
  }

  static int formula(
      Context context, String purpose, UUID actor, String expression, Map<String, Object> values) {
    return formula(context, purpose, actor, expression, values, false);
  }

  static int formula(
      Context context,
      String purpose,
      UUID actor,
      String expression,
      Map<String, Object> values,
      boolean critical) {
    var types = new java.util.HashMap<String, ContentExpression.Type>();
    values.keySet().forEach(key -> types.put(key, ContentExpression.Type.INT));
    var result =
        ContentExpression.parse(expression, types)
            .evaluateDice(
                values,
                context.random(),
                dice -> {
                  var rolled =
                      critical
                          ? CombatRolls.damage(
                              CombatRolls.weaponDamage(purpose, null, dice.canonical()),
                              true,
                              com.github.sbadolankaur.rpg.engine.dice.CriticalDiceMode.valueOf(
                                  context.setting("criticalDiceMode", String.class)),
                              context.random())
                          : dice.roll(context.random());
                  context.dice(purpose, actor, rolled);
                  return rolled;
                });
    return Math.toIntExact((Long) result);
  }

  private static List<Map<?, ?>> effects(SpellDefinition spell) {
    return sections(spell, "effects");
  }

  private static List<Map<?, ?>> sections(SpellDefinition spell, String key) {
    if (!(spell.definition().fields().get(key) instanceof List<?> list)) return List.of();
    return list.stream().map(SpellDefinition::object).toList();
  }

  static CampaignException invalid(String field, String code) {
    return new CampaignException(new FieldError(field, code));
  }

  public record Concentration(UUID caster, Integer dc) {}

  public record Support(UUID actor, UUID wakeTarget) {}

  public record ApplyRoll(UUID rollId, UUID targetId, Integer amount, String damageType) {}

  public record Cast(
      UUID actor,
      String spellKey,
      Integer slotLevel,
      List<UUID> targetIds,
      String targetCell,
      Map<UUID, Integer> targetDistanceFeet,
      Map<UUID, Cover> targetCover,
      String conditionKey,
      UUID effectId,
      List<UUID> sculptedTargetIds,
      boolean nearbyHostile) {
    public Cast {
      targetIds = List.copyOf(targetIds);
      sculptedTargetIds =
          sculptedTargetIds == null ? List.of() : sculptedTargetIds.stream().sorted().toList();
      targetDistanceFeet = java.util.Collections.unmodifiableMap(new TreeMap<>(targetDistanceFeet));
      targetCover = java.util.Collections.unmodifiableMap(new TreeMap<>(targetCover));
    }
  }

  record Caster(String classKey, SlotPool slots, int level, int modifier, int proficiency) {
    int dc() {
      return 8 + modifier + proficiency;
    }

    Map<String, Object> variables(int spell, int slot) {
      return Map.of(
          "level",
          (long) level,
          "prof",
          (long) proficiency,
          "spell_mod",
          (long) modifier,
          "spell_dc",
          (long) dc(),
          "spell_attack_bonus",
          (long) (modifier + proficiency),
          "slot_level",
          (long) slot,
          "spell_level",
          (long) spell,
          "cantrip_dice",
          (long) SpellScaling.cantripDice(level));
    }
  }
}
