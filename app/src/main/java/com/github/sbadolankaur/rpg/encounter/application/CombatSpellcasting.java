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
import com.github.sbadolankaur.rpg.engine.grid.geometry.CoverCalculator.Assessment;
import com.github.sbadolankaur.rpg.engine.grid.geometry.CoverCalculator.Source;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.ProficiencyBonus;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Offer;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Option;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Point;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Step;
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
        campaign,
        encounter,
        dm,
        envelope,
        cast.readiedTrigger() == null ? "spells" : "readies",
        cast,
        true,
        context -> resolve(context, cast));
  }

  public Reply completeDelayed(
      UUID campaign, UUID encounter, UUID dm, Envelope envelope, CompleteDelayed request) {
    return commands.run(
        campaign,
        encounter,
        dm,
        envelope,
        "spell-completions",
        request,
        true,
        context -> completeDelayed(context, request));
  }

  static void completeDelayed(Context context, CompleteDelayed request) {
    var caster = context.canAct(request.actor());
    var delayed =
        caster.entry().tactics().pendingSpells().stream()
            .filter(
                spell ->
                    !spell.held()
                        && spell.instance().equals(request.spellInstance())
                        && spell.dueRound() == context.table.round())
            .findFirst()
            .orElseThrow(() -> invalid("spellInstance", "INCORRECT"));
    var original = delayed.cast();
    var spell = SpellDefinition.find(context.content, original.spellKey()).orElseThrow();
    var cast = MappedSpellTargeting.resolve(context, original, spell);
    var casting = known(context, caster, spell);
    if (casting == null) throw invalid("spellInstance", "INCORRECT");
    var budget = context.table.budget();
    if (budget.actions() == 0) throw new CampaignException(Code.NO_ACTIONS_LEFT);
    if (!permits(context, caster, spell, SpellTurn.CastingTime.ACTION))
      throw new CampaignException(Code.SPELL_BONUS_ACTION_RULE);
    var picked = targets(context, cast, spell, delayed.slot());
    var effects = effects(spell);
    SpellRemedies.validate(context, cast, effects, picked);
    var next = budget.action();
    CombatActions.validateSlowBudget(context, next);
    context.paySpellAction(next);
    var tactics = caster.entry().tactics();
    var remaining =
        tactics.pendingSpells().stream().filter(value -> !value.equals(delayed)).toList();
    context.update(
        caster
            .entry()
            .tactics(
                tactics
                    .pendingSpells(remaining)
                    .spellTurn(
                        tactics
                            .spellTurn()
                            .record(SpellTurn.CastingTime.ACTION, spell.level(), true))));
    context.spellEffectSource = delayed.instance();
    if (spell.concentration()) {
      SpellFocus.end(context, cast.actor(), "NEW_SPELL");
      SpellFocus.start(context, cast.actor(), spell, delayed.slot());
    }
    resolveEffects(context, cast, spell, casting, delayed.slot(), picked, effects);
    SpellConditions.endOnCast(context, cast.actor());
    context.dm(
        "DelayedSpellCompleted",
        Map.of(
            "actorId", cast.actor(), "spellInstance", delayed.instance(), "spellKey", spell.key()));
    context.result("outcome", "resolved");
  }

  static void expireDelayed(Context context, UUID actor) {
    var entry = context.creature(actor).entry();
    var spells = entry.tactics().pendingSpells();
    var remaining =
        spells.stream()
            .filter(spell -> spell.held() || spell.dueRound() > context.table.round())
            .toList();
    if (remaining.size() == spells.size()) return;
    context.update(entry.tactics(entry.tactics().pendingSpells(remaining)));
    spells.stream()
        .filter(spell -> !spell.held() && spell.dueRound() <= context.table.round())
        .forEach(
            spell ->
                context.dm(
                    "DelayedSpellWasted",
                    Map.of(
                        "actorId",
                        actor,
                        "spellInstance",
                        spell.instance(),
                        "spellKey",
                        spell.cast().spellKey())));
  }

  public Reply triggerReadied(
      UUID campaign, UUID encounter, UUID dm, Envelope envelope, TriggerReadied request) {
    return commands.run(
        campaign,
        encounter,
        dm,
        envelope,
        "readied-spell-triggers",
        request,
        true,
        context -> triggerReadied(context, request));
  }

  static void triggerReadied(Context context, TriggerReadied request) {
    if (context.table.phase() != EncounterState.Phase.ACTIVE || request.actor() == null)
      throw invalid("actorId", "INCORRECT");
    var reactor = CombatActions.target(context, request.actor());
    var held =
        reactor.entry().tactics().pendingSpells().stream()
            .filter(spell -> spell.held() && spell.instance().equals(request.spellInstance()))
            .findFirst()
            .orElseThrow(() -> invalid("spellInstance", "INCORRECT"));
    if (!CombatActions.canReact(reactor)) throw new CampaignException(Code.REACTION_NOT_AVAILABLE);
    var original = held.cast();
    var spell = SpellDefinition.find(context.content, original.spellKey()).orElseThrow();
    var cast = MappedSpellTargeting.resolve(context, original, spell);
    var casting = known(context, reactor, spell);
    if (casting == null) throw invalid("spellInstance", "INCORRECT");
    var picked = targets(context, cast, spell, held.slot());
    var effects = effects(spell);
    SpellRemedies.validate(context, cast, effects, picked);
    var option = new Option("release-readied-spell", "Release " + spell.name(), true, null, 0);
    var offer =
        new Offer(Step.DEFENDING_RESULT, request.actor(), reactor.entry().initiative(), 0, option);
    context
        .reactions()
        .window(
            Point.ON_READIED_TRIGGER,
            () ->
                context.creature(request.actor()).entry().tactics().reactionAvailable()
                    ? List.of(offer)
                    : List.of(),
            null,
            (decider, selected) -> {
              var current = context.creature(decider).entry();
              context.update(current.tactics(current.tactics().spendReaction()));
              SpellFocus.end(context, decider, "RELEASED");
              context.spellEffectSource = held.instance();
              if (spell.concentration()) SpellFocus.start(context, decider, spell, held.slot());
              resolveEffects(context, cast, spell, casting, held.slot(), picked, effects);
              context.dm(
                  "ReadiedSpellReleased",
                  Map.of(
                      "actorId",
                      decider,
                      "spellKey",
                      spell.key(),
                      "spellInstance",
                      held.instance()));
              context.result("outcome", "resolved");
            });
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
    if (request.webTarget() != null) {
      if (request.amount() == null) throw invalid("amount", "REQUIRED");
      SpellConditions.strikeWeb(
          context,
          request.webTarget(),
          request.damageType(),
          request.amount(),
          Boolean.TRUE.equals(request.underwater()));
      return;
    }
    if (request.actor() == null) throw invalid("actorId", "INCORRECT");
    if (request.wakeTarget() == null) SpellConditions.escapeWeb(context, request.actor());
    else SpellConditions.shake(context, request.actor(), request.wakeTarget());
  }

  static void resolve(Context context, Cast original) {
    Creature caster = context.canAct(original.actor());
    SpellDefinition spell =
        SpellDefinition.find(context.content, original.spellKey())
            .orElseThrow(() -> invalid("spellKey", "INCORRECT"));
    Cast request = MappedSpellTargeting.resolve(context, original, spell);
    boolean longSceneCast = context.scene && CampaignSpellcasting.longCasting(spell);
    var time =
        switch (spell.castingKind()) {
          case "action" -> SpellTurn.CastingTime.ACTION;
          case "bonus_action" -> SpellTurn.CastingTime.BONUS_ACTION;
          case "reaction" -> throw invalid("spellKey", "INCORRECT");
          default -> {
            if (!longSceneCast) throw new CampaignException(Code.CAST_TIME_TOO_LONG);
            yield SpellTurn.CastingTime.ACTION;
          }
        };
    boolean readied = request.readiedTrigger() != null;
    if (readied
        && (time != SpellTurn.CastingTime.ACTION
            || request.readiedTrigger().isBlank()
            || request.readiedTrigger().length() > 200)) throw invalid("trigger", "INCORRECT");
    boolean concentrates = readied || spell.concentration();
    int slot = request.slotLevel() == null ? spell.level() : request.slotLevel();
    if (slot < 0 || slot > 9) throw invalid("slotLevel", "OUT_OF_RANGE");
    if (context.scene)
      ItemIdentification.validate(spell, request.identifyItemId(), request.targetIds());
    else if (request.identifyItemId() != null) throw ItemIdentification.invalid();
    ItemIdentification.select(context, request.identifyItemId());
    var targets = targets(context, request, spell, slot);
    var itemCast = ItemCasts.select(context, caster, request, spell, slot);
    if (!speechPermits(caster.conditions(), itemCast == null && spell.verbal()))
      throw new CampaignException(Code.CAST_COMPONENTS_MISSING);
    Caster casting = itemCast == null ? known(context, caster, spell) : ItemCasts.profile(caster);
    if (casting == null) throw invalid("spellKey", "INCORRECT");
    if (itemCast == null && !casting.slots().canSpend(spell.level(), slot))
      throw invalid("slotLevel", "OUT_OF_RANGE");
    var material =
        SpellMaterials.select(
            context.content, context.inventory(caster), spell, request.materialItemId());
    if (itemCast == null) {
      if (caster.entry().monster() == null
          && !componentsAvailable(context, caster, spell, casting.classKey(), material.item()))
        throw new CampaignException(Code.CAST_COMPONENTS_MISSING);
      if (!context.proficientArmor(caster))
        throw new CampaignException(Code.CAST_ARMOR_NOT_PROFICIENT);
    }
    var budget = context.table.budget();
    if (!context.scene
        && (time == SpellTurn.CastingTime.ACTION
            ? budget.actions() == 0
            : !budget.bonusAvailable())) throw new CampaignException(Code.NO_ACTIONS_LEFT);
    List<Map<?, ?>> effects = effects(spell);
    SpellRemedies.validate(context, request, effects, targets);
    validateSculptedTargets(context, caster, request, spell, slot, targets, effects);
    var settings = new ArrayList<String>();
    boolean counterable = SpellReactions.canCounter(context, caster);
    if (counterable) settings.add("counterspellInfo");
    if (!context.scene
        && (counterable
            || time == SpellTurn.CastingTime.BONUS_ACTION
            || spell.key().equals(SpellReactions.MAGIC_MISSILE)
                && SpellReactions.canShield(context, targets)))
      settings.add("bonusActionSpellRule");
    if (spell.key().equals(SpellReactions.MAGIC_MISSILE))
      settings.addAll(List.of("missileDamageSources", "missileRoll"));
    boolean spellAttack =
        effects.stream().anyMatch(effect -> "spell_attack".equals(effect.get("type")));
    if (spellAttack) settings.add("criticalDiceMode");
    if ((spellAttack || effects.stream().anyMatch(effect -> "damage".equals(effect.get("type"))))
        && !targets.isEmpty()
        && (!CuttingWords.offers(context, request.actor(), Step.DEFENDING_RESULT).isEmpty()
            || spellAttack && caster.vitals().inspiration() != null))
      settings.add("rollDecisionInfo");
    if (effects.stream().anyMatch(effect -> "save".equals(effect.get("type")))
        && targets.stream().anyMatch(target -> !request.sculptedTargetIds().contains(target)))
      settings.add("autoOutcomeOnNat20Checks");
    context.preflight(settings);
    if (!permits(context, caster, spell, time))
      throw new CampaignException(Code.SPELL_BONUS_ACTION_RULE);
    if (!context.scene) {
      var next = time == SpellTurn.CastingTime.ACTION ? budget.action() : budget.bonusAction();
      CombatActions.validateSlowBudget(context, next);
      context.paySpellAction(next);
    }
    if (longSceneCast) {
      context.endPreviousFocus(request.actor());
      context.advanceSceneCast(spell.castingSeconds());
    }
    UUID instance =
        commit(
            context,
            context.creature(request.actor()),
            spell,
            slot,
            casting,
            time,
            targets,
            material,
            itemCast);
    boolean endOld =
        concentrates && context.setting("counteredConcentration", String.class).equals("ENDS_OLD");
    if (endOld && !longSceneCast) context.endPreviousFocus(caster.entry().id());
    boolean countered = SpellReactions.onCast(context, caster.entry().id(), spell, slot, targets);
    context.result("spellKey", spell.key());
    context.result("slotLevel", slot);
    if (countered) {
      SpellConditions.endOnCast(context, request.actor());
      context.result("outcome", "countered");
      return;
    }
    if (!context.scene
        && time == SpellTurn.CastingTime.ACTION
        && caster.conditions().contains(SpellConditions.SLOWED)
        && formula(context, "Slow casting", request.actor(), "1d20", Map.of()) >= 11) {
      if (readied) {
        context.dm(
            "ReadiedSpellWasted",
            Map.of(
                "actorId",
                request.actor(),
                "spellKey",
                spell.key(),
                "spellInstance",
                instance,
                "reason",
                "SLOW"));
        context.result("outcome", "wasted");
        return;
      }
      var current = context.creature(request.actor()).entry();
      var tactics = current.tactics();
      int due = context.table.round() + 1;
      var delayed = new ArrayList<>(tactics.pendingSpells());
      delayed.add(new PendingSpell(instance, original, slot, due));
      context.update(current.tactics(tactics.pendingSpells(delayed)));
      context.dm(
          "SpellDelayed",
          Map.of(
              "actorId",
              request.actor(),
              "spellInstance",
              instance,
              "spellKey",
              spell.key(),
              "dueRound",
              due));
      context.result("outcome", "delayed");
      return;
    }
    if (concentrates) {
      if (!endOld) SpellFocus.end(context, caster.entry().id(), "NEW_SPELL");
      if (readied) {
        var current = context.creature(request.actor()).entry();
        int due = context.table.round() + 1;
        var pending = new ArrayList<>(current.tactics().pendingSpells());
        pending.add(new PendingSpell(instance, original, slot, due));
        context.update(current.tactics(current.tactics().pendingSpells(pending)));
        SpellFocus.hold(context, request.actor(), spell, slot, due);
        SpellConditions.endOnCast(context, request.actor());
        context.dm(
            "SpellReadied",
            Map.of(
                "actorId",
                request.actor(),
                "spellKey",
                spell.key(),
                "spellInstance",
                instance,
                "trigger",
                request.readiedTrigger()));
        context.result("outcome", "readied");
        return;
      }
      SpellFocus.start(context, caster.entry().id(), spell, slot);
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
      List<UUID> targets,
      SpellMaterials.Selection material) {
    return commit(context, caster, spell, slot, casting, time, targets, material, null);
  }

  private static UUID commit(
      Context context,
      Creature caster,
      SpellDefinition spell,
      int slot,
      Caster casting,
      SpellTurn.CastingTime time,
      List<UUID> targets,
      SpellMaterials.Selection material,
      ItemCasts.Selection item) {
    UUID casterId = caster.entry().id();
    UUID spellInstance = context.nextSpellInstance();
    int used =
        slot == 0 || item != null ? 0 : casting.slots().spend(spell.level(), slot).used().get(slot);
    if (item != null) ItemCasts.spend(context, caster, item);
    var tactics = caster.entry().tactics();
    if (time == SpellTurn.CastingTime.REACTION) tactics = tactics.spendReaction();
    if (!context.scene)
      tactics =
          tactics.spellTurn(
              tactics
                  .spellTurn()
                  .record(time, spell.level(), casterId.equals(context.table.acting())));
    context.paySpell(caster, item == null ? slot : 0, used, tactics);
    if (material.consumed()) {
      context.consumeMaterial(context.creature(casterId), material.item());
      context.dm("SpellMaterialConsumed", material.event(casterId));
    }
    var event = new java.util.LinkedHashMap<String, Object>();
    event.put("actorId", casterId);
    event.put("spellKey", spell.key());
    event.put("slotLevel", slot);
    event.put("castingClass", casting.classKey());
    event.put("effectId", spellInstance);
    event.put("targets", targets);
    if (Boolean.TRUE.equals(spell.section("targeting").get("requiresSight"))
        && context.automaticSight()) {
      var rulings = new TreeMap<UUID, com.github.sbadolankaur.rpg.engine.vision.SightState>();
      for (UUID target : targets) {
        var ruling = context.sight().ruling(caster, target);
        if (ruling != null && ruling.override() != null) rulings.put(target, ruling.override());
      }
      if (!rulings.isEmpty()) {
        event.put("sightRulings", rulings);
        if (caster.owner() != null)
          context.tell(
              "SightRulingApplied", caster.owner(), "A DM sight ruling applied to the cast.");
      }
    }
    if (item != null) event.put("itemId", item.item().id());
    else if (material.untracked()) event.put("material", "Material was not tracked");
    else if (material.item() != null) event.put("materialItemId", material.item().id());
    context.dm("SpellCast", event);
    return spellInstance;
  }

  static boolean permits(
      Context context, Creature caster, SpellDefinition spell, SpellTurn.CastingTime time) {
    if (context.scene) return true;
    var rule = SpellTurn.Rule.valueOf(context.setting("bonusActionSpellRule", String.class));
    return caster
        .entry()
        .tactics()
        .spellTurn()
        .permits(rule, time, spell.level(), caster.entry().id().equals(context.table.acting()));
  }

  static Caster known(Context context, Creature creature, SpellDefinition spell) {
    if (creature.entry().monster() != null)
      return MonsterSpellcasting.profile(context, creature, spell);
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
      Context context,
      Creature caster,
      SpellDefinition spell,
      String classKey,
      com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item selected) {
    return componentsAvailable(
        context.setting("componentEnforcement", String.class),
        caster.conditions(),
        context.inventory(caster),
        spell,
        classKey,
        selected);
  }

  static boolean speechPermits(java.util.Set<String> conditions, boolean needsSpeech) {
    return !conditions.contains("srd-5.1:madness-babbling")
        && !(needsSpeech && conditions.contains("srd-5.1:madness-mute"));
  }

  static boolean componentsAvailable(
      String enforcement,
      java.util.Set<String> conditions,
      List<com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item> inventory,
      SpellDefinition spell,
      String classKey,
      com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item selected) {
    if (!speechPermits(conditions, spell.verbal())) return false;
    if (enforcement.equals("OFF")) return true;
    if (spell.verbal()
        && (conditions.contains("srd-5.1:silenced") || conditions.contains("srd-5.1:gagged")))
      return false;
    var components = spell.section("components");
    var material = object(components.get("material"));
    boolean priced = number(material, "cost") > 0;
    if (!enforcement.equals("FULL")) return true;

    var substitutes = inventory.stream().filter(item -> focus(classKey, item.key())).toList();
    if (!material.isEmpty() && !priced && substitutes.isEmpty()) return false;
    if (!Boolean.TRUE.equals(components.get("somatic"))) return true;
    var slots =
        inventory.stream().map(item -> item.slot()).filter(java.util.Objects::nonNull).toList();
    if (!slots.contains("BOTH_HANDS")
        && !(slots.contains("MAIN_HAND") && slots.contains("OFF_HAND"))) return true;
    if (material.isEmpty()) return false;
    return selected != null && held(selected.slot())
        || !priced && substitutes.stream().anyMatch(item -> held(item.slot()));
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
    if (!request.targetIds().containsAll(request.targetDistanceFeet().keySet()))
      throw invalid("targetDistanceFeet", "INCORRECT");
    if (!request.targetIds().containsAll(request.targetCover().keySet()))
      throw invalid("targetCover", "INCORRECT");
    if (!spell.area() && request.targetCover().containsValue(Cover.TOTAL))
      throw new CampaignException(Code.CAST_NO_CLEAR_PATH);
    if (context.geometry == EncounterGeometry.UNMAPPED
        && request.targetDistanceFeet().values().stream()
            .anyMatch(
                value ->
                    value < 0
                        || value > 1000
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
        && !MappedEncounters.canSee(context, caster, target))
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
      if (targetId.equals(cast.actor()) || !MappedEncounters.canSee(context, caster, target))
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
    if (!request.sculptedTargetIds().isEmpty()) {
      context.result("sculptedTargetIds", request.sculptedTargetIds());
      context.dm(
          "SpellSculpted",
          Map.of("actorId", request.actor(), "targetIds", request.sculptedTargetIds()));
    }
    var variables = caster.variables(spell.level(), slot);
    if (request.identifyItemId() != null) {
      ItemIdentification.reveal(
          context, ItemIdentification.select(context, request.identifyItemId()));
    }
    if (spell.tier() == 0) {
      manualEffect(context, request, spell);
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
              damageFormula(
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
      if (type.equals("zone")) {
        if (!SpellLighting.create(context, request, spell, slot, effect))
          manualEffect(context, request, spell);
      } else if (type.equals("damage")) {
        Integer shared =
            !attack && !targets.isEmpty()
                ? damageFormula(
                    context,
                    spell.name() + " damage",
                    request.actor(),
                    text(effect, "amount"),
                    variables,
                    false)
                : null;
        if (saves == null)
          saves = spellSaves(context, request, spell, caster, targets, save.orElse(null));
        for (UUID target : targets) {
          if (request.sculptedTargetIds().contains(target) || attack && !hit.get(target).hit())
            continue;
          int value =
              shared == null
                  ? damageFormula(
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
        if (saves == null)
          saves = spellSaves(context, request, spell, caster, targets, save.orElse(null));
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
        if (saves == null)
          saves = spellSaves(context, request, spell, caster, targets, save.orElse(null));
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
        SpellRemedies.dispel(context, request, caster, slot, effect);
      } else if (type.equals("ends_affliction")) {
        SpellAfflictions.cure(context, request, targets, effect);
      } else if (type.equals("suppress_affliction")) {
        if (saves == null)
          saves = spellSaves(context, request, spell, caster, targets, save.orElse(null));
        for (UUID target : targets) {
          if (!saves.getOrDefault(target, false))
            SpellAfflictions.suppress(context, target, spell, request.actor(), slot, effect);
        }
      } else if (type.equals("revive")) {
        SpellRemedies.revive(context, targets.getFirst());
      } else if (type.equals("create_creature")) {
        MonsterSpawns.create(context, request, spell, slot, effect);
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

  private static void manualEffect(Context context, Cast request, SpellDefinition spell) {
    Object effectText = spell.definition().fields().get("text");
    if (effectText != null) {
      context.result("manualEffectText", effectText);
      var event = new java.util.LinkedHashMap<String, Object>();
      event.put("spellKey", spell.key());
      event.put("text", effectText);
      if (request.zoneItemId() != null) event.put("zoneItemId", request.zoneItemId());
      context.dm("SpellManualEffect", event);
    }
  }

  private static Map<UUID, Boolean> spellSaves(
      Context context,
      Cast cast,
      SpellDefinition spell,
      Caster caster,
      List<UUID> targets,
      Map<?, ?> save) {
    if (save == null || targets.isEmpty()) return Map.of();
    var ability = Ability.valueOf(text(save, "ability").toUpperCase(Locale.ROOT));
    var disadvantage =
        "srd-5.1:shatter".equals(spell.key())
            ? targets.stream()
                .filter(target -> context.inorganic(context.creature(target)))
                .collect(java.util.stream.Collectors.toUnmodifiableSet())
            : java.util.Set.<UUID>of();
    var results =
        CombatActions.resolveCheck(
            context,
            new CombatActions.Check(
                context.table.acting(),
                targets,
                ability,
                null,
                caster.dc(),
                true,
                ability == Ability.DEX
                    ? cast.targetCover().entrySet().stream()
                        .filter(
                            entry ->
                                entry.getValue() != Cover.TOTAL
                                    || cast.coverSources().containsKey(entry.getKey()))
                        .collect(
                            java.util.stream.Collectors.toMap(
                                Map.Entry::getKey, Map.Entry::getValue))
                    : Map.of(),
                null,
                null,
                false,
                false,
                false,
                null),
            false,
            RollMode.NORMAL,
            java.util.Set.copyOf(cast.sculptedTargetIds()),
            disadvantage,
            cast.coverSources());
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
    Cover cover = cast.targetCover().getOrDefault(target, Cover.NONE);
    var assessment = new Assessment(cover, cast.coverSources().getOrDefault(target, Source.NONE));
    CombatActions.showCover(context, assessment, attacker.owner(), defender.owner());
    int distance = cast.targetDistanceFeet().getOrDefault(target, spell.rangeFeet() == 5 ? 5 : 10);
    boolean defenderSees = MappedEncounters.canSee(context, defender, attacker);
    boolean rangedThreat =
        "ranged".equals(text(spell.section("range"), "kind"))
            && (cast.nearbyHostile()
                || context.geometry == EncounterGeometry.UNMAPPED
                    && distance <= 5
                    && defenderSees
                    && !defender.incapacitated());
    var sources =
        CombatConditions.attack(
            MappedSight.attackConditions(context, attacker),
            MappedSight.attackConditions(context, defender),
            distance,
            MappedEncounters.canSee(context, attacker, defender),
            defenderSees,
            rangedThreat,
            defender.entry().tactics().dodging()
                && defender.speed() > 0
                && !defender.incapacitated(),
            false,
            MappedSight.fearSourceInLine(context, attacker, false),
            RollMode.NORMAL);
    var advantages = new ArrayList<>(sources.advantages());
    if ("touch".equals(text(spell.section("range"), "kind"))
        && MappedEncounters.flanks(context, attacker, defender)) advantages.add("Flanking");
    var penalties = new ArrayList<>(sources.disadvantages());
    var ability =
        SpellDefinition.profile(context.content, caster.classKey())
            .map(SpellDefinition.ClassProfile::ability)
            .orElse(null);
    penalties.addAll(
        CombatAfflictions.penalties(
            context,
            cast.actor(),
            com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources.RollKind.ATTACK,
            ability));
    if (MappedSight.sunlightSensitivity(context, attacker)) penalties.add("Sunlight Sensitivity");
    if (attacker.conditions().contains(SpellConditions.MOCKED)) penalties.add("Vicious Mockery");
    if (SpellConditions.chilledUndeadAttacksCaster(attacker, defender))
      penalties.add("Chill Touch");
    if ("srd-5.1:shocking-grasp".equals(spell.key()) && context.wearsMetalArmor(defender))
      advantages.add("Metal armor");
    if (defender.conditions().contains(SpellConditions.BLURRED)) penalties.add("Blur");
    if (defender.conditions().contains(SpellConditions.ILLUMINATED)
        && MappedEncounters.canSee(context, attacker, defender)) advantages.add("Faerie Fire");
    sources = new com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources(advantages, penalties);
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
    context.dice(
        "Spell attack",
        cast.actor(),
        attack.roll(),
        assessment,
        MappedSight.attackRulings(context, attacker, defender, false, false));
    var point = Point.AFTER_ATTACK_ROLL;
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
    boolean hit =
        attack.hit() && SpellReactions.defendHit(context, target, attack, cast.actor(), 20);
    CombatStealth.clear(context, context.creature(cast.actor()));
    context.dm(
        "SpellAttackCover",
        Map.of(
            "casterId",
            cast.actor(),
            "targetId",
            target,
            "cover",
            cover,
            "coverSource",
            assessment.source(),
            "hit",
            hit));
    return hit == attack.hit()
        ? attack
        : new CombatRolls.Attack(attack.roll(), attack.target(), false, false);
  }

  static CombatHealth heal(Context context, Creature creature, int amount) {
    var before = creature.vitals().health();
    var after = context.health(creature, before.heal(amount)).health();
    context.dm(
        "HitPointsRegained",
        Map.of("targetId", creature.entry().id(), "amount", after.current() - before.current()));
    return after;
  }

  static void damage(Context context, UUID target, String type, int value) {
    damage(context, target, type, value, false);
  }

  static void environmentalDamage(Context context, UUID target, String type, int value) {
    damage(context, target, type, value, false, false);
  }

  private static void damage(
      Context context, UUID target, String type, int value, boolean critical) {
    damage(context, target, type, value, critical, true);
  }

  private static void damage(
      Context context, UUID target, String type, int value, boolean critical, boolean magical) {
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
    MonsterTraits.applyDamage(context, creature, after, Map.of(type, amount), critical);
    context.dm(
        amount > 0 ? "DamageTaken" : "DamageBlocked",
        Map.of(
            "targetId",
            target,
            "magical",
            magical,
            "damageInstanceId",
            context.nextDamageInstance(),
            "damage",
            Map.of(type, amount),
            "absorbed",
            after.absorbed(),
            "critical",
            critical,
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

  private static int damageFormula(
      Context context,
      String purpose,
      UUID caster,
      String expression,
      Map<String, Object> variables,
      boolean critical) {
    int damage = formula(context, purpose, caster, expression, variables, critical);
    return CuttingWords.lowerDamage(context, caster, damage);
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

  static List<Map<?, ?>> sections(SpellDefinition spell, String key) {
    if (!(spell.definition().fields().get(key) instanceof List<?> list)) return List.of();
    return list.stream().map(SpellDefinition::object).toList();
  }

  static CampaignException invalid(String field, String code) {
    return new CampaignException(new FieldError(field, code));
  }

  public record Concentration(UUID caster, Integer dc) {}

  public record Support(
      UUID actor,
      UUID wakeTarget,
      UUID webTarget,
      Integer amount,
      String damageType,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          Boolean underwater) {
    public Support(UUID actor, UUID wakeTarget) {
      this(actor, wakeTarget, null, null, null, null);
    }

    public Support(UUID actor, UUID wakeTarget, UUID webTarget, Integer amount, String damageType) {
      this(actor, wakeTarget, webTarget, amount, damageType, null);
    }
  }

  public record ApplyRoll(UUID rollId, UUID targetId, Integer amount, String damageType) {}

  public record CompleteDelayed(UUID actor, UUID spellInstance) {}

  public record TriggerReadied(UUID actor, UUID spellInstance) {}

  public record PendingSpell(UUID instance, Cast cast, int slot, int dueRound) {
    boolean held() {
      return cast.readiedTrigger() != null;
    }
  }

  public record Cast(
      UUID actor,
      String spellKey,
      Integer slotLevel,
      List<UUID> targetIds,
      String targetPoint,
      Map<UUID, Integer> targetDistanceFeet,
      Map<UUID, Cover> targetCover,
      String conditionKey,
      UUID effectId,
      List<UUID> sculptedTargetIds,
      boolean nearbyHostile,
      String readiedTrigger,
      UUID materialItemId,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          UUID itemId,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          UUID identifyItemId,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String creatureKey,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String directionPoint,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String cubeCorner,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          UUID zoneItemId,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
          Map<UUID, Cover> targetCoverOverride,
      @com.fasterxml.jackson.annotation.JsonIgnore Map<UUID, Source> coverSources) {
    public Cast {
      targetIds = List.copyOf(targetIds);
      sculptedTargetIds =
          sculptedTargetIds == null ? List.of() : sculptedTargetIds.stream().sorted().toList();
      targetDistanceFeet = java.util.Collections.unmodifiableMap(new TreeMap<>(targetDistanceFeet));
      targetCover = java.util.Collections.unmodifiableMap(new TreeMap<>(targetCover));
      targetCoverOverride =
          targetCoverOverride == null
              ? Map.of()
              : java.util.Collections.unmodifiableMap(new TreeMap<>(targetCoverOverride));
      coverSources = coverSources == null ? Map.of() : Map.copyOf(coverSources);
    }

    Cast geometry(
        List<UUID> targets,
        Map<UUID, Integer> distances,
        Map<UUID, Assessment> assessments,
        boolean threatened) {
      var covers = new TreeMap<UUID, Cover>();
      var sources = new TreeMap<UUID, Source>();
      assessments.forEach(
          (target, assessment) -> {
            covers.put(target, assessment.degree());
            sources.put(target, assessment.source());
          });
      return new Cast(
          actor,
          spellKey,
          slotLevel,
          targets,
          targetPoint,
          distances,
          covers,
          conditionKey,
          effectId,
          sculptedTargetIds,
          threatened,
          readiedTrigger,
          materialItemId,
          itemId,
          identifyItemId,
          creatureKey,
          directionPoint,
          cubeCorner,
          zoneItemId,
          targetCoverOverride,
          sources);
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
