package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.invalid;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.affliction.Affliction;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class SpellRemedies {
  static final String REVIVIFY = "srd-5.1:revivify";

  private SpellRemedies() {}

  static Map<?, ?> choice(List<Map<?, ?>> effects) {
    return effects.stream()
        .map(effect -> object(effect.get("choice")))
        .filter(choice -> !choice.isEmpty())
        .findFirst()
        .orElse(Map.of());
  }

  static List<?> keys(Map<?, ?> choice, String key) {
    return choice.get(key) instanceof List<?> keys ? keys : List.of();
  }

  static void requireChoice(Map<?, ?> choice, String condition, UUID effect) {
    String kind = String.valueOf(choice.get("kind"));
    boolean conditionAllowed = kind.equals("condition") || kind.equals("condition_or_effect");
    boolean effectAllowed = kind.equals("effect") || kind.equals("condition_or_effect");
    if (condition != null && !conditionAllowed) throw invalid("conditionKey", "INCORRECT");
    if (effect != null && (!effectAllowed || condition != null))
      throw invalid("effectId", "INCORRECT");
    if (condition == null && effect == null && !choice.isEmpty())
      throw invalid(kind.equals("effect") ? "effectId" : "conditionKey", "REQUIRED");
    if (condition != null && !keys(choice, "conditionKeys").contains(condition))
      throw invalid("conditionKey", "INCORRECT");
  }

  static void validate(
      Context context, CombatSpellcasting.Cast cast, List<Map<?, ?>> effects, List<UUID> targets) {
    var choice = choice(effects);
    var cure = SpellAfflictions.cureEffect(effects);
    if (cure.isEmpty()) requireChoice(choice, cast.conditionKey(), cast.effectId());
    else SpellAfflictions.validateCure(context, cast, cure, targets);
    if (!choice.isEmpty()) {
      if (targets.size() != 1) throw invalid("targetIds", "OUT_OF_RANGE");
      UUID target = targets.getFirst();
      if (cast.conditionKey() != null
          && !context.creature(target).conditions().contains(cast.conditionKey()))
        throw invalid("conditionKey", "INCORRECT");
      if (cast.effectId() != null) {
        var affliction = context.afflictions(target).get(cast.effectId());
        var kinds = keys(choice, "afflictionKinds");
        if (!kinds.isEmpty()) {
          if (!active(affliction, context.seconds) || !kinds.contains(affliction.kind().name()))
            throw invalid("effectId", "INCORRECT");
        } else if (!activeSpells(context, target).containsKey(cast.effectId())) {
          throw invalid("effectId", "INCORRECT");
        }
      }
    }
    var types = effects.stream().map(effect -> effect.get("type")).toList();
    if (types.contains("revive")) {
      if (targets.size() != 1) throw invalid("targetIds", "OUT_OF_RANGE");
      UUID id = targets.getFirst();
      var target = context.creature(id);
      Long death = context.timeOfDeath(id);
      if (!Encounters.present(target.entry())
          || target.vitals().health().state() != State.DEAD
          || death == null
          || context.seconds - death > 60) throw new CampaignException(Code.INVALID_TARGET);
    }
  }

  static void restore(Context context, CombatSpellcasting.Cast cast) {
    UUID id = cast.targetIds().getFirst();
    var creature = context.creature(id);
    if (cast.effectId() != null) {
      var instance = context.afflictions(id).get(cast.effectId());
      context.affliction(id, instance.cure(context.seconds));
      CombatEffects.removeAfflictionEffects(context, creature, instance.id());
      context.dm(
          "AfflictionEnded",
          Map.of("targetId", id, "afflictionId", instance.id(), "reason", Affliction.CURED));
    } else if (cast.conditionKey() != null) {
      CombatEffects.remove(context, creature, cast.conditionKey(), null);
      context.dm("SpellConditionRemoved", Map.of("targetId", id, "condition", cast.conditionKey()));
    }
  }

  static boolean active(Affliction effect, long now) {
    return effect != null && effect.live() && (effect.endsAt() == null || now < effect.endsAt());
  }

  static void dispel(
      Context context,
      CombatSpellcasting.Cast cast,
      CombatSpellcasting.Caster caster,
      int slot,
      Map<?, ?> definition) {
    UUID target = cast.targetIds().getFirst();
    for (var entry : activeSpells(context, target).entrySet()) {
      UUID source = entry.getKey();
      var effect = entry.getValue();
      if (!source.equals(cast.effectId())) continue;
      int level = effect.spell().slotLevel();
      if (level > slot) {
        var profile =
            com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.profile(
                    context.content, caster.classKey())
                .orElseThrow();
        String checkAbility =
            com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text(
                definition, "checkAbility");
        var ability =
            checkAbility.isEmpty() || checkAbility.equals("spellcasting")
                ? profile.ability()
                : com.github.sbadolankaur.rpg.engine.kernel.Ability.valueOf(
                    checkAbility.toUpperCase(java.util.Locale.ROOT));
        var results =
            CombatActions.resolveCheck(
                context,
                new CombatActions.Check(
                    context.table.acting(),
                    List.of(cast.actor()),
                    ability,
                    null,
                    10 + level,
                    false,
                    Map.of(),
                    null,
                    null,
                    false,
                    false,
                    false,
                    null));
        if (!Boolean.TRUE.equals(results.getFirst().get("success"))) continue;
      }
      var concentrator =
          context.entries.keySet().stream()
              .filter(
                  id ->
                      context.creature(id).vitals().effects().stream()
                          .anyMatch(
                              marker ->
                                  marker.concentrationRecord() && source.equals(marker.source())))
              .findFirst();
      if (concentrator.isPresent())
        SpellFocus.end(context, concentrator.orElseThrow(), "DISPELLED");
      else CombatEffects.removeAfflictionEffects(context, context.creature(target), source);
      context.dm("SpellDispelled", Map.of("targetId", target, "effectId", source));
    }
  }

  private static Map<UUID, ConditionInstance> activeSpells(Context context, UUID creature) {
    var distinct = new LinkedHashMap<UUID, ConditionInstance>();
    context.creature(creature).vitals().effects().stream()
        .filter(effect -> effect.spell() != null && effect.source() != null)
        .forEach(
            effect ->
                distinct.merge(
                    effect.source(),
                    effect,
                    (first, second) -> second.concentrationRecord() ? second : first));
    return distinct;
  }

  static void revive(Context context, UUID id) {
    var creature = context.creature(id);
    context.health(creature, CombatHealth.of(1, creature.vitals().health().maximum(), 0));
    context.dm("CreatureRevived", Map.of("combatantId", id));
  }
}
