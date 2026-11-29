package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.invalid;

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
import java.util.Set;
import java.util.UUID;

final class SpellRemedies {
  static final String REVIVIFY = "srd-5.1:revivify";
  private static final Set<String> CONDITIONS =
      Set.of("srd-5.1:blinded", "srd-5.1:deafened", "srd-5.1:paralyzed", "srd-5.1:poisoned");

  private SpellRemedies() {}

  static void validate(
      Context context, CombatSpellcasting.Cast cast, List<Map<?, ?>> effects, List<UUID> targets) {
    var types = effects.stream().map(effect -> effect.get("type")).toList();
    boolean restore = types.contains("remove_condition");
    boolean dispel = types.contains("dispel");
    if (cast.conditionKey() != null && !restore) throw invalid("conditionKey", "INCORRECT");
    if (cast.effectId() != null && !dispel && !(restore && "disease".equals(cast.conditionKey())))
      throw invalid("effectId", "INCORRECT");
    if (restore) {
      if (targets.size() != 1) throw invalid("targetIds", "OUT_OF_RANGE");
      if ("disease".equals(cast.conditionKey())) {
        disease(context, targets.getFirst(), cast.effectId());
      } else if (cast.conditionKey() == null
          || !CONDITIONS.contains(cast.conditionKey())
          || !context.creature(targets.getFirst()).conditions().contains(cast.conditionKey())) {
        throw invalid("conditionKey", "INCORRECT");
      }
    }
    if (dispel) {
      if (targets.size() != 1) throw invalid("targetIds", "OUT_OF_RANGE");
      if (cast.effectId() != null
          && !activeSpells(context, targets.getFirst()).containsKey(cast.effectId()))
        throw invalid("effectId", "INCORRECT");
    }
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
    if ("disease".equals(cast.conditionKey())) {
      var instance = disease(context, id, cast.effectId());
      context.affliction(id, instance.cure(context.seconds));
      CombatEffects.removeAfflictionEffects(context, creature, instance.id());
      context.dm("AfflictionEnded", Map.of("targetId", id, "afflictionId", instance.id()));
    } else {
      CombatEffects.remove(context, creature, cast.conditionKey(), null);
      context.dm("SpellConditionRemoved", Map.of("targetId", id, "condition", cast.conditionKey()));
    }
  }

  private static Affliction disease(Context context, UUID id, UUID selected) {
    var choices =
        context.afflictions(id).values().stream()
            .filter(
                entry ->
                    entry.kind() == Affliction.Kind.DISEASE
                        && entry.canLayOnHandsCure(context.seconds))
            .filter(entry -> selected == null || selected.equals(entry.id()))
            .toList();
    if (choices.size() != 1) throw invalid("effectId", "INCORRECT");
    return choices.getFirst();
  }

  static void dispel(
      Context context, CombatSpellcasting.Cast cast, CombatSpellcasting.Caster caster, int slot) {
    UUID target = cast.targetIds().getFirst();
    for (var entry : activeSpells(context, target).entrySet()) {
      UUID source = entry.getKey();
      var effect = entry.getValue();
      if (cast.effectId() != null && !cast.effectId().equals(source)) continue;
      int level = effect.spell().slotLevel();
      if (level > slot) {
        var profile =
            com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.profile(
                    context.content, caster.classKey())
                .orElseThrow();
        var results =
            CombatActions.resolveCheck(
                context,
                new CombatActions.Check(
                    cast.actor(),
                    List.of(cast.actor()),
                    profile.ability(),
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
      if (effect.concentrationRecord()) SpellFocus.end(context, target, "DISPELLED");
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
