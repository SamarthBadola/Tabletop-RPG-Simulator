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
import com.github.sbadolankaur.rpg.engine.hazard.HazardEffect.OnSuccess;
import com.github.sbadolankaur.rpg.engine.hazard.PoisonDefinition;
import com.github.sbadolankaur.rpg.engine.hazard.PoisonDelivery;
import com.github.sbadolankaur.rpg.engine.hazard.PoisonEffect;
import com.github.sbadolankaur.rpg.engine.hazard.PoisonOutcome;
import com.github.sbadolankaur.rpg.engine.hazard.PoisonRolls;
import com.github.sbadolankaur.rpg.engine.hazard.Poisons;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.time.Instant;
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
    UUID id = ServerIds.at(Instant.now());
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
    if (result.containsKey("afflictionId")) {
      UUID owner = target.entry().character() == null ? targetId : target.entry().character();
      var affliction =
          Afflictions.start(
              id, owner, Affliction.Kind.POISON, null, definition.key(), context.seconds, duration);
      context.disableUndo();
      context.addAffliction(targetId, exposure.source(), affliction);
    }
    context.dm("PoisonExposed", result);
    context.result("poison", result);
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
