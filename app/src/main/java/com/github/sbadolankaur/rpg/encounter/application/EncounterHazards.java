package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.engine.hazard.HazardDefinition;
import com.github.sbadolankaur.rpg.engine.hazard.HazardEffect;
import com.github.sbadolankaur.rpg.engine.hazard.HazardOutcome;
import com.github.sbadolankaur.rpg.engine.hazard.HazardResolver;
import com.github.sbadolankaur.rpg.engine.hazard.HazardRolls;
import com.github.sbadolankaur.rpg.engine.hazard.TriggerKind;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class EncounterHazards {
  private EncounterHazards() {}

  static void trigger(Context context, Encounters.HazardInput request) {
    if (context.table.phase() != Phase.ACTIVE) throw new CampaignException(Code.NOT_YOUR_TURN);
    request.targetIds().forEach(id -> CombatActions.target(context, id));
    var instance = context.activeHazard(request.hazardId());
    var data =
        context
            .content
            .find("hazard", instance.definitionKey())
            .orElseThrow(() -> CombatSpellcasting.invalid("hazardId", "INCORRECT"));
    var fields = data.fields();
    var definition =
        new HazardDefinition(
            data.key(),
            TriggerKind.valueOf(text(fields, "trigger")),
            !"visible".equals(text(fields, "visibility")),
            Boolean.TRUE.equals(fields.get("resets")),
            false,
            effects((List<?>) fields.get("effects")));
    var firing = instance.trigger(definition, context.hazardTriggered(request.hazardId()));
    var result =
        Map.of(
            "hazardId",
            instance.id(),
            "state",
            firing.instance().state(),
            "targetIds",
            request.targetIds(),
            "fired",
            firing.fired());
    if (firing.fired()) {
      HazardResolver.resolve(
          definition,
          request.targetIds(),
          new CombatHazardRolls(context, data.name(), request.targetIds().getFirst()),
          context::nextDamageInstance,
          data.key(),
          outcome -> apply(context, outcome));
      context.hazardFired(instance, firing.instance());
      context.dm("HazardTriggered", result);
    }
    context.result("hazard", result);
  }

  private static List<HazardEffect> effects(List<?> values) {
    return values.stream().map(EncounterHazards::effect).toList();
  }

  private static HazardEffect effect(Object value) {
    var field = object(value);
    return switch (text(field, "type")) {
      case "damage" -> new HazardEffect.Damage(text(field, "amount"), text(field, "damageType"));
      case "start_fall" ->
          new HazardEffect.StartFall(((Number) field.get("distanceFeet")).intValue());
      case "save" -> {
        if (!(field.get("dc") instanceof Number dc)
            || !(field.get("effects") instanceof List<?> inner)) throw unsupported();
        yield new HazardEffect.Save(
            text(field, "ability"),
            dc.intValue(),
            "half".equals(text(field, "onSuccess"))
                ? HazardEffect.OnSuccess.HALF
                : HazardEffect.OnSuccess.NONE,
            effects(inner));
      }
      default -> throw unsupported();
    };
  }

  private static CampaignException unsupported() {
    return CampaignException.ruleRefusal(new FieldError("hazardId", "INCORRECT"));
  }

  private static void apply(Context context, HazardOutcome outcome) {
    switch (outcome) {
      case HazardOutcome.DamageDealt damage ->
          CombatSpellcasting.environmentalDamage(
              context, damage.creature(), damage.damageType(), damage.amount());
      case HazardOutcome.FallBegan falling -> {
        var fall = falling.fall();
        CombatEnvironment.land(
            context,
            fall.creature(),
            fall.distanceFeet(),
            fall.distanceFeet(),
            fall.overrideDice(),
            fall.cause());
      }
      case HazardOutcome.SaveRolled save ->
          context.dm(
              "HazardSave",
              Map.of(
                  "targetId",
                  save.creature(),
                  "ability",
                  save.ability(),
                  "dc",
                  save.dc(),
                  "success",
                  save.success()));
    }
  }

  private record CombatHazardRolls(Context context, String name, UUID roller)
      implements HazardRolls {
    @Override
    public int rollDamage(String roll, String damageType) {
      return CombatSpellcasting.formula(context, name + " " + damageType, roller, roll, Map.of());
    }

    @Override
    public boolean saveSucceeds(UUID creature, String ability, int dc) {
      var save =
          new CombatActions.Check(
              null,
              List.of(creature),
              Ability.valueOf(ability.toUpperCase(Locale.ROOT)),
              null,
              dc,
              true,
              Map.of(),
              null,
              null,
              false,
              false,
              false,
              null);
      return Boolean.TRUE.equals(
          CombatActions.resolveCheck(context, save, true).getFirst().get("success"));
    }
  }
}
