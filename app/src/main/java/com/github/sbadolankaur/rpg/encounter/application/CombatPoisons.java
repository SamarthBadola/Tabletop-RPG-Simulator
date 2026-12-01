package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.invalid;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.engine.affliction.Affliction;
import com.github.sbadolankaur.rpg.engine.affliction.Afflictions;
import com.github.sbadolankaur.rpg.engine.content.Definition;
import com.github.sbadolankaur.rpg.engine.hazard.HazardEffect.OnSuccess;
import com.github.sbadolankaur.rpg.engine.hazard.PoisonDefinition;
import com.github.sbadolankaur.rpg.engine.hazard.PoisonDelivery;
import com.github.sbadolankaur.rpg.engine.hazard.PoisonEffect;
import com.github.sbadolankaur.rpg.engine.hazard.PoisonOutcome;
import com.github.sbadolankaur.rpg.engine.hazard.PoisonRolls;
import com.github.sbadolankaur.rpg.engine.hazard.Poisons;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.Delay;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.time.Instant;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class CombatPoisons {
  private CombatPoisons() {}

  public record Exposure(UUID targetId, String poisonKey, String source) {
    public Exposure {
      if (targetId == null) throw invalid("targetId", "REQUIRED");
      if (poisonKey == null) throw invalid("poisonKey", "REQUIRED");
      if (source == null) throw invalid("source", "REQUIRED");
      if (source.length() > 120) throw invalid("source", "OUT_OF_RANGE");
    }
  }

  static void expose(Context context, Exposure exposure) {
    if (context.table.phase() != Phase.ACTIVE) throw new CampaignException(Code.NOT_YOUR_TURN);
    var target = CombatActions.target(context, exposure.targetId());
    UUID targetId = target.entry().id();
    var definition =
        context
            .content
            .find("poison", exposure.poisonKey())
            .orElseThrow(() -> invalid("poisonKey", "UNKNOWN_VALUE"));
    UUID owner = target.entry().character() == null ? targetId : target.entry().character();
    var instance =
        Afflictions.start(
            ServerIds.at(Instant.now()),
            owner,
            Affliction.Kind.POISON,
            null,
            definition.key(),
            context.seconds,
            null);
    context.disableUndo();
    if (definition.fields().get("onset") instanceof Map<?, ?> onset) {
      long at = deadline(context, targetId, definition.name() + " onset", onset);
      var pending = instance.advance(new Affliction.Timing(at, false, null), 0, null);
      context.addAffliction(targetId, exposure.source(), pending);
      var result =
          Map.of(
              "afflictionId",
              pending.id(),
              "targetId",
              targetId,
              "poisonKey",
              definition.key(),
              "activationAt",
              at);
      context.dm("PoisonScheduled", result);
      context.result("poison", result);
      return;
    }
    takeHold(context, targetId, definition, instance, exposure.source());
  }

  static long deadline(Context context, UUID target, String purpose, Map<?, ?> fields) {
    return Delay.from(fields)
        .endAt(
            context.seconds,
            LocalTime.parse(context.setting("startTimeOfDay", String.class)).toSecondOfDay(),
            expression ->
                CombatSpellcasting.formula(context, purpose, target, expression, Map.of()));
  }

  static void activate(Context context, UUID target, Affliction pending) {
    var definition = context.content.find("poison", pending.definitionKey()).orElseThrow();
    takeHold(context, target, definition, pending, null);
  }

  private static void takeHold(
      Context context, UUID targetId, Definition definition, Affliction instance, String source) {
    var target = context.creature(targetId);
    var fields = definition.fields();
    var save = object(fields.get("save"));
    String ability = text(save, "ability");
    int dc =
        CombatSpellcasting.formula(
            context, definition.name() + " DC", targetId, text(save, "dc"), Map.of());
    var delivery = PoisonDelivery.valueOf(text(fields, "delivery").toUpperCase(Locale.ROOT));
    var effects = ((List<?>) fields.get("effects")).stream().map(CombatPoisons::effect).toList();
    var onSuccess = "half".equals(text(save, "onSuccess")) ? OnSuccess.HALF : OnSuccess.NONE;
    boolean saved =
        CombatAfflictions.saveSucceeds(
            context, targetId, Ability.valueOf(ability.toUpperCase(Locale.ROOT)), dc);
    boolean lasting = effects.stream().anyMatch(effect -> effect instanceof PoisonEffect.Condition);
    // A successful save leaves no condition, so the duration receives no roll in that case.
    long duration = lasting ? saved ? 1L : duration(context, targetId, fields) : 0L;
    UUID id = instance.id();
    var poison =
        new PoisonDefinition(
            definition.key(), delivery, ability, dc, onSuccess, effects, duration, 0);
    var outcomes =
        Poisons.expose(
            poison,
            targetId,
            id,
            context.seconds,
            new RolledSave(context, definition.name(), targetId, saved));
    var result = new LinkedHashMap<String, Object>();
    result.put("exposureId", id);
    result.put("targetId", targetId);
    result.put("poisonKey", definition.key());
    result.put("delivery", delivery);
    result.put("saveSucceeded", saved);
    for (var outcome : outcomes) {
      switch (outcome) {
        case PoisonOutcome.DamageDealt damage ->
            CombatSpellcasting.environmentalDamage(
                context, targetId, damage.damageType(), damage.amount());
        case PoisonOutcome.ConditionApplied condition -> {
          if (!target.immunities().contains(condition.instance().key())) {
            CombatEffects.add(context, context.creature(targetId), condition.instance());
            result.put("afflictionId", id);
          }
        }
        case PoisonOutcome.SaveRolled ignored -> {}
        case PoisonOutcome.TimerSet ignored -> throw new IllegalStateException("Unexpected timer");
      }
    }
    boolean applied = result.containsKey("afflictionId");
    Long endsAt = applied ? Math.addExact(context.seconds, duration) : null;
    var after = instance.advance(instance.timing().activated(), 0, endsAt);
    if (source == null) {
      context.affliction(
          targetId,
          applied ? after : after.ended(context.seconds, saved ? "RESISTED" : "RESOLVED"));
      result.put("afflictionId", id);
    } else if (applied) {
      context.addAffliction(targetId, source, after);
    }
    context.dm(source == null ? "PoisonActivated" : "PoisonExposed", result);
    context.result("poison", result);
  }

  static void afterDamage(Context context, UUID target) {
    for (var instance : activePoisons(context, target)) {
      var existing = context.creature(target).vitals().effects();
      for (var effect : conditions(context, instance)) {
        String condition = text(effect, "condition");
        if (!"damage".equals(text(effect, "endsOn"))
            || existing.stream()
                .noneMatch(
                    current ->
                        instance.id().equals(current.source()) && condition.equals(current.key())))
          continue;
        CombatEffects.remove(context, context.creature(target), condition, instance.id());
        context.dm(
            "PoisonConditionEnded",
            Map.of(
                "targetId",
                target,
                "afflictionId",
                instance.id(),
                "condition",
                condition,
                "reason",
                "DAMAGED"));
      }
    }
  }

  static void repeatAtEndOfTurn(Context context, UUID target) {
    if (context.creature(target).vitals().health().state()
        == com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State.DEAD) return;
    for (var instance : activePoisons(context, target)) {
      boolean repeat =
          conditions(context, instance).stream()
              .anyMatch(effect -> "end_turn".equals(text(effect, "repeatSave")));
      if (!repeat) continue;
      var definition = context.content.find("poison", instance.definitionKey()).orElseThrow();
      var save = object(definition.fields().get("save"));
      int dc =
          CombatSpellcasting.formula(
              context, definition.name() + " DC", target, text(save, "dc"), Map.of());
      var ability = Ability.valueOf(text(save, "ability").toUpperCase(Locale.ROOT));
      boolean saved = CombatAfflictions.saveSucceeds(context, target, ability, dc);
      context.dm(
          "PoisonSaveRepeated",
          Map.of("targetId", target, "afflictionId", instance.id(), "saveSucceeded", saved));
      if (!saved) continue;
      context.disableUndo();
      context.affliction(target, instance.ended(context.seconds, "RESISTED"));
      CombatEffects.removeAfflictionEffects(context, context.creature(target), instance.id());
    }
  }

  private static List<Affliction> activePoisons(Context context, UUID target) {
    return context.afflictions(target).values().stream()
        .filter(
            instance ->
                instance.kind() == Affliction.Kind.POISON
                    && instance.state() == Affliction.State.ACTIVE
                    && instance.timing().applied()
                    && (instance.endsAt() == null || instance.endsAt() > context.seconds))
        .sorted(java.util.Comparator.comparing(Affliction::id))
        .toList();
  }

  private static List<Map<?, ?>> conditions(Context context, Affliction instance) {
    var definition = context.content.find("poison", instance.definitionKey()).orElse(null);
    if (definition == null) return List.of();
    return ((List<?>) definition.fields().get("effects"))
        .stream()
            .map(com.github.sbadolankaur.rpg.engine.spell.SpellDefinition::object)
            .filter(effect -> "condition".equals(effect.get("type")))
            .toList();
  }

  private static long duration(Context context, UUID target, Map<?, ?> fields) {
    var duration = object(fields.get("duration"));
    if (!"CLOCK".equals(text(duration, "kind"))) throw invalid("poisonKey", "INCORRECT");
    int amount =
        CombatSpellcasting.formula(
            context, "Poison duration", target, text(duration, "amount"), Map.of());
    if (amount < 1) throw invalid("poisonKey", "INCORRECT");
    return Math.multiplyExact((long) amount, ((Number) duration.get("seconds")).longValue());
  }

  private static PoisonEffect effect(Object value) {
    var data = object(value);
    return switch (text(data, "type")) {
      case "damage" -> new PoisonEffect.Damage(text(data, "amount"), text(data, "damageType"));
      case "condition" -> new PoisonEffect.Condition(text(data, "condition"));
      default -> throw invalid("poisonKey", "INCORRECT");
    };
  }

  private record RolledSave(Context context, String label, UUID target, boolean saved)
      implements PoisonRolls {
    @Override
    public boolean saveSucceeds(UUID creature, String ability, int dc) {
      return saved;
    }

    @Override
    public int rollDamage(String notation, String type) {
      return CombatSpellcasting.formula(context, label + " " + type, target, notation, Map.of());
    }
  }
}
