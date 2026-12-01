package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.invalid;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.character.application.CharacterCatalog.Choice;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.engine.affliction.Affliction;
import com.github.sbadolankaur.rpg.engine.affliction.AfflictionDefinitions;
import com.github.sbadolankaur.rpg.engine.affliction.AfflictionTable;
import com.github.sbadolankaur.rpg.engine.affliction.Afflictions;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources.RollKind;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Event;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CombatAfflictions {
  private CombatAfflictions() {}

  static List<Choice> choices(ContentSet content, String kind) {
    return content.index().values().stream()
        .filter(definition -> definition.kind().equals(kind))
        .map(definition -> new Choice(definition.key(), definition.name()))
        .sorted(java.util.Comparator.comparing(Choice::label).thenComparing(Choice::key))
        .toList();
  }

  public record Start(
      UUID targetId,
      String definitionKey,
      String tableKey,
      String source,
      Long durationSeconds,
      Ability saveAbility,
      Integer saveDc,
      String note) {
    public Start {
      if (targetId == null) throw invalid("targetId", "REQUIRED");
      if (definitionKey == null && tableKey == null) throw invalid("definitionKey", "REQUIRED");
      if (definitionKey != null && tableKey != null) throw invalid("tableKey", "INCORRECT");
      if (source == null) throw invalid("source", "REQUIRED");
      if (source.length() > 120) throw invalid("source", "OUT_OF_RANGE");
      if (note != null && note.length() > 300) throw invalid("note", "OUT_OF_RANGE");
      if (durationSeconds != null && (durationSeconds < 1 || durationSeconds > Integer.MAX_VALUE))
        throw invalid("durationSeconds", "OUT_OF_RANGE");
      if (saveAbility == null && saveDc != null) throw invalid("saveAbility", "REQUIRED");
      if (saveAbility != null && saveDc == null) throw invalid("saveDc", "REQUIRED");
      if (saveDc != null && (saveDc < 1 || saveDc > 40)) throw invalid("saveDc", "OUT_OF_RANGE");
    }
  }

  static void start(Context context, Start request) {
    start(context, request, null);
  }

  static void start(Context context, Start request, UUID cause) {
    if (context.table.phase() != Phase.ACTIVE) throw new CampaignException(Code.NOT_YOUR_TURN);
    var target = CombatActions.target(context, request.targetId());
    var definition =
        request.definitionKey() == null
            ? null
            : context
                .content
                .find("affliction", request.definitionKey())
                .orElseThrow(() -> invalid("definitionKey", "UNKNOWN_VALUE"));
    var table =
        request.tableKey() == null
            ? null
            : context
                .content
                .find("afflictionTable", request.tableKey())
                .orElseThrow(() -> invalid("tableKey", "UNKNOWN_VALUE"));
    var result = new LinkedHashMap<String, Object>();
    result.put("targetId", request.targetId());
    if (table != null) result.put("tableKey", table.key());
    if (definition != null) result.put("definitionKey", definition.key());
    if (request.saveAbility() != null
        && saveSucceeds(context, request.targetId(), request.saveAbility(), request.saveDc())) {
      result.put("applied", false);
      context.dm("AfflictionResisted", result);
      context.result("affliction", result);
      return;
    }
    if (table != null) {
      int face =
          CombatSpellcasting.formula(
              context, table.name(), request.targetId(), text(table.fields(), "die"), Map.of());
      var rows =
          ((List<?>) table.fields().get("rows"))
              .stream()
                  .map(
                      value -> {
                        var row = object(value);
                        return new AfflictionTable.Row(
                            ((Number) row.get("from")).intValue(),
                            ((Number) row.get("to")).intValue(),
                            text(row, "affliction"));
                      })
                  .toList();
      String key = new AfflictionTable(100, rows).pick(face);
      definition = context.content.find("affliction", key).orElseThrow();
      if (!table.fields().get("afflictionKind").equals(definition.fields().get("afflictionKind")))
        throw invalid("tableKey", "INCORRECT");
      result.put("d100", face);
      result.put("definitionKey", key);
    }
    var fields = java.util.Objects.requireNonNull(definition).fields();
    var kind = Affliction.Kind.valueOf(text(fields, "afflictionKind"));
    var duration = request.durationSeconds();
    var authored = object(fields.get("duration"));
    if (duration == null && "CLOCK".equals(text(authored, "kind"))) {
      int amount =
          CombatSpellcasting.formula(
              context,
              definition.name() + " duration",
              request.targetId(),
              text(authored, "amount"),
              Map.of());
      duration = Math.multiplyExact((long) amount, ((Number) authored.get("seconds")).longValue());
      if (duration <= 0) throw invalid("durationSeconds", "OUT_OF_RANGE");
    }
    UUID owner =
        target.entry().character() == null ? request.targetId() : target.entry().character();
    var instance =
        Afflictions.start(
            ServerIds.at(Instant.now()),
            owner,
            kind,
            null,
            definition.key(),
            context.seconds,
            duration);
    Integer conditionRoll = null;
    String chosenCondition = null;
    if (fields.containsKey("conditionChoice")) {
      conditionRoll =
          CombatSpellcasting.formula(
              context, definition.name() + " condition", request.targetId(), "1d100", Map.of());
      chosenCondition = AfflictionDefinitions.chooseCondition(definition, conditionRoll);
      result.put("conditionRoll", conditionRoll);
      result.put("chosenCondition", chosenCondition);
    }
    if (fields.containsKey("dmToggle")) result.put("toggleOn", false);
    instance =
        instance.withDetails(
            new Affliction.Details(conditionRoll, chosenCondition, false, request.note()));
    context.disableUndo();
    if (cause != null) instance = instance.causedBy(cause);
    boolean disease = fields.containsKey("disease");
    if (disease)
      instance = CombatDiseases.schedule(context, request.targetId(), definition, instance);
    context.addAffliction(request.targetId(), request.source(), instance);
    if (!instance.timing().applied()) result.put("activationAt", instance.timing().activationAt());
    else if (disease) CombatDiseases.symptoms(context, request.targetId(), definition, instance);
    else applyConditions(context, request.targetId(), definition, instance);
    result.put("afflictionId", instance.id());
    result.put("applied", true);
    context.dm("AfflictionStarted", result);
    context.result("affliction", result);
  }

  static void applyConditions(
      Context context,
      UUID target,
      com.github.sbadolankaur.rpg.engine.content.Definition definition,
      Affliction instance) {
    var end =
        instance.endsAt() == null
            ? ConditionInstance.End.untilDispelled()
            : ConditionInstance.End.clock(instance.endsAt());
    for (var value : (List<?>) definition.fields().get("effects")) {
      var effect = object(value);
      if ("condition".equals(text(effect, "type"))) {
        CombatEffects.add(
            context,
            context.creature(target),
            new ConditionInstance(text(effect, "condition"), instance.id(), end));
      }
    }
    if (instance.details().chosenCondition() != null)
      CombatEffects.add(
          context,
          context.creature(target),
          new ConditionInstance(instance.details().chosenCondition(), instance.id(), end));
  }

  public enum ChangeKind {
    ENABLE_TOGGLE,
    DISABLE_TOGGLE,
    CURE_REMOVE_CURSE,
    CURE_DISPEL_EVIL,
    REPEAT_POISON,
    END
  }

  public record Change(UUID targetId, UUID afflictionId, ChangeKind operation) {
    public Change {
      if (targetId == null) throw invalid("targetId", "REQUIRED");
      if (afflictionId == null) throw invalid("afflictionId", "REQUIRED");
      if (operation == null) throw invalid("operation", "REQUIRED");
    }
  }

  static void change(Context context, Change request) {
    if (!context.entries.containsKey(request.targetId())) throw invalid("targetId", "INCORRECT");
    var before = context.afflictions(request.targetId()).get(request.afflictionId());
    if (before == null) throw invalid("afflictionId", "INCORRECT");
    if (request.operation() == ChangeKind.REPEAT_POISON) {
      CombatPoisons.repeatInScene(context, request.targetId(), before);
      return;
    }
    if (request.operation() == ChangeKind.CURE_REMOVE_CURSE
        || request.operation() == ChangeKind.CURE_DISPEL_EVIL) {
      if (!SpellRemedies.active(before, context.seconds)
          || !before.kind().name().startsWith("MADNESS_"))
        throw invalid("afflictionId", "INCORRECT");
      String spell =
          request.operation() == ChangeKind.CURE_REMOVE_CURSE
              ? "srd-5.1:remove-curse"
              : "srd-5.1:dispel-evil-and-good";
      context.disableUndo();
      context.affliction(request.targetId(), before.cure(context.seconds));
      CombatEffects.removeAfflictionEffects(
          context, context.creature(request.targetId()), before.id());
      var details =
          Map.of(
              "targetId",
              request.targetId(),
              "afflictionId",
              before.id(),
              "reason",
              Affliction.CURED,
              "spellKey",
              spell);
      context.dm("AfflictionEnded", details);
      context.result("affliction", details);
      return;
    }
    if (request.operation() == ChangeKind.END) {
      if (!before.live()) return;
      var ended = Afflictions.endByDm(before, context.seconds);
      context.affliction(request.targetId(), ended);
      CombatEffects.removeAfflictionEffects(
          context, context.creature(request.targetId()), ended.id());
      var result =
          Map.of(
              "targetId",
              request.targetId(),
              "afflictionId",
              ended.id(),
              "state",
              ended.state(),
              "reason",
              ended.endReason());
      context.dm("AfflictionEnded", result);
      context.result("affliction", result);
      return;
    }
    var definition = context.content.find("affliction", before.definitionKey()).orElse(null);
    if (!before.live() || definition == null || !definition.fields().containsKey("dmToggle"))
      throw invalid("afflictionId", "INCORRECT");
    boolean on = request.operation() == ChangeKind.ENABLE_TOGGLE;
    var result =
        Map.of("targetId", request.targetId(), "afflictionId", before.id(), "toggleOn", on);
    if (on != before.details().toggleOn()) {
      context.affliction(request.targetId(), before.toggle(on));
      context.dm("AfflictionToggleChanged", result);
    }
    context.result("affliction", result);
  }

  static boolean saveSucceeds(Context context, UUID creature, Ability ability, int dc) {
    return savingThrow(context, creature, ability, dc).succeeded();
  }

  record Save(boolean succeeded, Integer total) {}

  static Save savingThrow(Context context, UUID creature, Ability ability, int dc) {
    var save =
        new CombatActions.Check(
            null,
            List.of(creature),
            ability,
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
    var outcome = CombatActions.resolveCheck(context, save, true).getFirst();
    var roll = (com.github.sbadolankaur.rpg.engine.dice.RollResult) outcome.get("roll");
    return new Save(
        Boolean.TRUE.equals(outcome.get("success")), roll == null ? null : roll.total());
  }

  static List<String> penalties(Context context, UUID target, RollKind roll, Ability ability) {
    return AfflictionDefinitions.penalties(
        context.content, context.afflictions(target).values(), context.seconds, roll, ability);
  }

  static void afterDamage(Context context, UUID target, int damage) {
    for (var instance :
        context.afflictions(target).values().stream()
            .sorted(java.util.Comparator.comparing(Affliction::id))
            .toList()) {
      if (!AfflictionDefinitions.endsOnDamage(context.content, instance, context.seconds, damage))
        continue;
      var ended = instance.ended(context.seconds, Affliction.DAMAGED);
      context.affliction(target, ended);
      CombatEffects.removeAfflictionEffects(context, context.creature(target), ended.id());
      context.dm(
          "AfflictionEnded",
          Map.of("combatantId", target, "afflictionId", ended.id(), "reason", ended.endReason()));
    }
  }

  static List<Event> expire(Context context) {
    var events = new ArrayList<Event>();
    for (var active : context.expiringAfflictions()) {
      var instance = active.affliction();
      var ended = instance.ended(instance.endsAt(), Affliction.EXPIRED);
      context.affliction(active.target(), ended);
      CombatEffects.removeAfflictionEffects(context, context.creature(active.target()), ended.id());
      events.add(
          new Event(
              "AfflictionEnded",
              ended.endedAt(),
              null,
              Map.of(
                  "combatantId",
                  active.target(),
                  "afflictionId",
                  ended.id(),
                  "reason",
                  Affliction.EXPIRED)));
    }
    return List.copyOf(events);
  }
}
