package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.hazard.HazardDefinition;
import com.github.sbadolankaur.rpg.engine.hazard.HazardEffect;
import com.github.sbadolankaur.rpg.engine.hazard.HazardOutcome;
import com.github.sbadolankaur.rpg.engine.hazard.HazardResolver;
import com.github.sbadolankaur.rpg.engine.hazard.HazardRolls;
import com.github.sbadolankaur.rpg.engine.hazard.TriggerKind;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class EncounterHazards {
  private EncounterHazards() {}

  static void trigger(Context context, Encounters.HazardInput request) {
    trigger(context, request, context.rootActionId);
  }

  static void trigger(Context context, Encounters.HazardInput request, UUID triggerEvent) {
    if (context.table.phase() != Phase.ACTIVE) throw new CampaignException(Code.NOT_YOUR_TURN);
    request.targetIds().forEach(id -> CombatActions.target(context, id));
    var instance = context.activeHazard(request.hazardId());
    var data =
        context
            .content
            .find("hazard", instance.definitionKey())
            .orElseThrow(() -> CombatSpellcasting.invalid("hazardId", "INCORRECT"));
    var fields = data.fields();
    if (Boolean.TRUE.equals(fields.get("requiresDmConfirmation")) && !request.confirmTrigger())
      throw CombatSpellcasting.invalid("confirmTrigger", "REQUIRED");
    var move = object(fields.get("move"));
    var placement = move.isEmpty() ? null : MovingTraps.placement(context, instance.id());
    var attack = object(fields.get("attack"));
    if (move.isEmpty() && attack.isEmpty() && request.targetIds().isEmpty())
      throw CombatSpellcasting.invalid("targetIds", "REQUIRED");
    var effects = new ArrayList<>(effects((List<?>) fields.get("effects")));
    if (!attack.isEmpty()) effects.add(attack(context, attack, instance.id()));
    boolean resets = Boolean.TRUE.equals(fields.get("resets"));
    var firing =
        instance.trigger(resets, context.hazardTriggered(request.hazardId(), triggerEvent));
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
      if (!effects.isEmpty()) {
        var definition =
            new HazardDefinition(
                data.key(),
                TriggerKind.valueOf(text(fields, "trigger")),
                !"visible".equals(text(fields, "visibility")),
                resets,
                Boolean.TRUE.equals(fields.get("requiresDmConfirmation")),
                effects);
        HazardResolver.resolve(
            definition,
            request.targetIds(),
            new CombatHazardRolls(
                context,
                data.name(),
                instance.id(),
                request.targetIds().isEmpty() ? instance.id() : request.targetIds().getFirst()),
            context::nextDamageInstance,
            data.key(),
            outcome -> apply(context, outcome, instance.id(), data.key()),
            falls -> EncounterFalls.beginHazardFalls(context, falls));
      }
      if (!attack.isEmpty() && request.targetIds().isEmpty())
        context.dm("HazardAttacksHitNothing", Map.of("hazardId", instance.id()));
      context.hazardFired(instance, firing.instance(), triggerEvent);
      context.dm("HazardTriggered", result);
      if (placement != null) MovingTraps.start(context, instance.id(), data.key(), move, placement);
    }
    context.result("hazard", result);
  }

  private static HazardEffect.Attack attack(Context context, Map<?, ?> block, UUID hazard) {
    var action = object(block.get("action"));
    var weapon = object(action.get("attack"));
    int count = Math.toIntExact(((Number) block.get("count")).longValue());
    int bonus =
        CombatSpellcasting.formula(
            context, text(action, "name"), hazard, text(weapon, "bonus"), Map.of());
    var onHit = new ArrayList<HazardEffect>();
    for (Object value : (List<?>) weapon.get("hits")) {
      var damage = object(value);
      onHit.add(new HazardEffect.Damage(text(damage, "roll"), text(damage, "damageType")));
    }
    var subsequent =
        action.get("effects") instanceof List<?> values ? effects(values) : List.<HazardEffect>of();
    var save = object(action.get("save"));
    if (save.isEmpty()) {
      onHit.addAll(subsequent);
    } else {
      int dc =
          CombatSpellcasting.formula(
              context, text(action, "name"), hazard, text(save, "dc"), Map.of());
      onHit.add(
          new HazardEffect.Save(
              text(save, "ability"),
              dc,
              "half".equals(text(save, "onSuccess"))
                  ? HazardEffect.OnSuccess.HALF
                  : HazardEffect.OnSuccess.NONE,
              subsequent));
    }
    return new HazardEffect.Attack(count, bonus, onHit);
  }

  private static List<HazardEffect> effects(List<?> values) {
    return values.stream().map(EncounterHazards::effect).toList();
  }

  private static HazardEffect effect(Object value) {
    var field = object(value);
    return switch (text(field, "type")) {
      case "damage" -> new HazardEffect.Damage(text(field, "amount"), text(field, "damageType"));
      case "condition" -> {
        var duration = object(field.get("duration"));
        String name = text(field, "condition");
        if (duration.isEmpty()) yield new HazardEffect.Condition(name);
        if (!"CLOCK".equals(text(duration, "kind"))) throw unsupported();
        yield new HazardEffect.Condition(
            name, text(duration, "amount"), ((Number) duration.get("seconds")).longValue());
      }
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

  private static void applyCondition(
      Context context, HazardOutcome.ConditionApplied condition, UUID hazard, String key) {
    var target = context.creature(condition.creature());
    if (target.immunities().contains(condition.condition())) return;
    var end = ConditionInstance.End.untilDispelled();
    UUID source = hazard;
    if (condition.clockAmount() != null) {
      int amount =
          CombatSpellcasting.formula(
              context,
              "Hazard condition duration",
              condition.creature(),
              condition.clockAmount(),
              Map.of());
      long duration = Math.multiplyExact(amount, condition.clockUnitSeconds());
      end = ConditionInstance.End.clock(Math.addExact(context.seconds, duration));
      if ("srd-5.1:poisoned".equals(condition.condition())) {
        source = context.nextDamageInstance();
        var affliction =
            com.github.sbadolankaur.rpg.engine.affliction.Afflictions.start(
                source,
                condition.creature(),
                com.github.sbadolankaur.rpg.engine.affliction.Affliction.Kind.POISON,
                hazard,
                key,
                context.seconds,
                duration);
        context.disableUndo();
        context.addAffliction(condition.creature(), key, affliction);
      }
    }
    CombatEffects.add(context, target, new ConditionInstance(condition.condition(), source, end));
  }

  private static CampaignException unsupported() {
    return CampaignException.ruleRefusal(new FieldError("hazardId", "INCORRECT"));
  }

  private static void apply(Context context, HazardOutcome outcome, UUID hazard, String key) {
    switch (outcome) {
      case HazardOutcome.AttackAttempt attack ->
          context.dm(
              "HazardAttacked",
              Map.of(
                  "hazardId",
                  hazard,
                  "targetId",
                  attack.creature(),
                  "hit",
                  attack.hit(),
                  "critical",
                  attack.critical()));
      case HazardOutcome.ConditionApplied condition ->
          applyCondition(context, condition, hazard, key);
      case HazardOutcome.DamageDealt damage ->
          CombatSpellcasting.environmentalDamage(
              context, damage.creature(), damage.damageType(), damage.amount());
      case HazardOutcome.FallBegan falling ->
          EncounterFalls.beginHazardFalls(context, List.of(falling.fall()));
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

  private record CombatHazardRolls(Context context, String name, UUID hazardId, UUID roller)
      implements HazardRolls {
    @Override
    public int rollDamage(String roll, String damageType) {
      return CombatSpellcasting.formula(context, name + " " + damageType, roller, roll, Map.of());
    }

    @Override
    public int rollDamage(String roll, String damageType, boolean critical) {
      return CombatSpellcasting.formula(
          context, name + " " + damageType, roller, roll, Map.of(), critical);
    }

    @Override
    public UUID chooseTarget(List<UUID> creatures) {
      int index =
          creatures.size() == 1
              ? 0
              : CombatSpellcasting.formula(
                      context, name + " target", roller, "1d" + creatures.size(), Map.of())
                  - 1;
      UUID target = creatures.get(index);
      context.dm(
          "HazardTargetPicked",
          Map.of("index", index + 1, "targetId", target, "candidateCount", creatures.size()));
      return target;
    }

    @Override
    public AttackResult attack(UUID target, int bonus) {
      var defender = context.creature(target);
      var result =
          CombatRolls.attack(
              bonus,
              SpellReactions.armor(defender),
              CombatRolls.Cover.NONE,
              20,
              false,
              RollMode.NORMAL,
              context.random());
      context.dice(name + " attack", target, result.roll());
      boolean hit = result.hit() && SpellReactions.defendHit(context, target, result, hazardId, 20);
      return new AttackResult(hit, hit && result.critical());
    }

    @Override
    public boolean canSave(UUID creature) {
      return context.creature(creature).vitals().health().state()
          != com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State.DEAD;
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
