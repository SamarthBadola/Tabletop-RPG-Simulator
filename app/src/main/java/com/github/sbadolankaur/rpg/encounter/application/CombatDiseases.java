package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.affliction.Affliction;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.content.Definition;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class CombatDiseases {
  private CombatDiseases() {}

  static Affliction schedule(
      Context context, UUID target, Definition definition, Affliction instance) {
    var disease = object(definition.fields().get("disease"));
    var save = object(object(disease.get("perRest")).get("save"));
    Integer dc =
        save.isEmpty()
            ? null
            : CombatSpellcasting.formula(
                context, definition.name() + " save DC", target, text(save, "dc"), Map.of());
    Long at =
        disease.get("incubation") instanceof Map<?, ?> incubation
            ? CombatPoisons.deadline(context, target, definition.name() + " incubation", incubation)
            : null;
    return instance.advance(new Affliction.Timing(at, at == null, dc), 0, instance.endsAt());
  }

  static void symptoms(Context context, UUID target, Definition definition, Affliction instance) {
    var symptoms = object(object(definition.fields().get("disease")).get("symptoms"));
    var next =
        instance.advance(
            instance.timing().activated(), number(symptoms, "progress"), instance.endsAt());
    context.affliction(target, next);
    CombatAfflictions.applyConditions(context, target, definition, next);
    effects(context, target, next, symptoms.get("effects"));
    context.dm("DiseaseSymptomsStarted", Map.of("targetId", target, "afflictionId", next.id()));
  }

  static void activate(Context context, UUID target, Affliction instance) {
    symptoms(
        context,
        target,
        context.content.find("affliction", instance.definitionKey()).orElseThrow(),
        instance);
  }

  static void afterLongRest(Context context, UUID target, Affliction instance, boolean requested) {
    var definition = context.content.find("affliction", instance.definitionKey()).orElseThrow();
    var disease = object(definition.fields().get("disease"));
    var rest = object(disease.get("perRest"));
    if (rest.isEmpty()) return;
    var save = object(rest.get("save"));
    Integer dc = instance.timing().currentDc();
    if (dc != null && !requested) {
      context.dm(
          "DiseaseSaveOffered",
          Map.of("targetId", target, "afflictionId", instance.id(), "dc", dc));
      return;
    }
    boolean passed =
        dc != null
            && (dc == 0
                || CombatAfflictions.saveSucceeds(
                    context,
                    target,
                    Ability.valueOf(text(save, "ability").toUpperCase(Locale.ROOT)),
                    dc));
    var step = object(rest.get(passed ? "better" : "worse"));
    var timing = instance.timing();
    if (step.containsKey("dcDrop")) {
      int drop =
          CombatSpellcasting.formula(
              context, definition.name() + " DC reduction", target, text(step, "dcDrop"), Map.of());
      timing = timing.dc(Math.max(0, Math.subtractExact(dc, drop)));
    }
    int progress = Math.max(0, Math.addExact(instance.progress(), number(step, "progress")));
    var next = instance.advance(timing, progress, instance.endsAt());
    context.affliction(target, next);
    effects(context, target, next, step.get("effects"));
    context.dm(
        "DiseaseProgressed",
        Map.of(
            "targetId",
            target,
            "afflictionId",
            instance.id(),
            "progress",
            progress,
            "saveSucceeded",
            passed));
    var recovery = object(disease.get("recoverWhen"));
    if (!recovery.isEmpty()
        && metric(context, target, next, text(recovery, "metric")) <= number(recovery, "atMost")) {
      cure(context, target, next);
      return;
    }
    var result = object(disease.get("result"));
    int threshold = number(result, "atProgress");
    if (result.isEmpty() || instance.progress() >= threshold || progress < threshold) return;
    effects(context, target, next, result.get("effects"));
    if (result.get("startAffliction") instanceof String kind) {
      String table =
          context.content.index().values().stream()
              .filter(
                  row ->
                      row.kind().equals("afflictionTable")
                          && kind.equals(row.fields().get("afflictionKind")))
              .sorted(java.util.Comparator.comparing(Definition::key))
              .map(Definition::key)
              .findFirst()
              .orElseThrow();
      CombatAfflictions.start(
          context,
          new CombatAfflictions.Start(
              target, null, table, definition.name(), null, null, null, null),
          instance.id());
    }
    if (Boolean.TRUE.equals(result.get("endsDisease"))) cure(context, target, next);
  }

  private static void cure(Context context, UUID target, Affliction instance) {
    context.affliction(target, instance.cure(context.seconds));
    CombatEffects.removeAfflictionEffects(context, context.creature(target), instance.id());
    context.dm(
        "AfflictionEnded",
        Map.of("targetId", target, "afflictionId", instance.id(), "reason", Affliction.CURED));
  }

  private static int metric(Context context, UUID target, Affliction instance, String metric) {
    return switch (metric) {
      case "progress" -> instance.progress();
      case "exhaustion" -> context.creature(target).vitals().exhaustion();
      case "dc" -> instance.timing().currentDc();
      default -> throw new IllegalStateException("Unvalidated disease recovery metric");
    };
  }

  private static int number(Map<?, ?> fields, String name) {
    return fields.get(name) instanceof Number number ? number.intValue() : 0;
  }

  private static void effects(Context context, UUID target, Affliction instance, Object raw) {
    if (!(raw instanceof List<?> list)) return;
    var end =
        instance.endsAt() == null
            ? ConditionInstance.End.untilDispelled()
            : ConditionInstance.End.clock(instance.endsAt());
    for (var value : list) {
      var fields = object(value);
      var creature = context.creature(target);
      switch (text(fields, "type")) {
        case "condition" -> {
          String key = text(fields, "condition");
          if ("srd-5.1:exhaustion".equals(key)) {
            int levels = fields.containsKey("levels") ? number(fields, "levels") : 1;
            int current = creature.vitals().exhaustion();
            context.exhaustion(creature, Math.clamp(current + levels, 0, 6));
          } else {
            CombatEffects.add(context, creature, new ConditionInstance(key, instance.id(), end));
          }
        }
        case "damage" -> {
          String type = text(fields, "damageType");
          int amount =
              CombatSpellcasting.formula(
                  context, "Disease " + type, target, text(fields, "amount"), Map.of());
          CombatSpellcasting.environmentalDamage(context, target, type, amount);
        }
        case "heal" -> {
          int amount =
              CombatSpellcasting.formula(
                  context, "Disease healing", target, text(fields, "amount"), Map.of());
          context.health(creature, creature.vitals().health().heal(amount));
        }
        default ->
            throw new IllegalStateException("Unsupported disease effect " + text(fields, "type"));
      }
    }
  }
}
