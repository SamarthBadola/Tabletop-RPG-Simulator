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
import com.github.sbadolankaur.rpg.engine.affliction.Afflictions;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources.RollKind;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Event;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class CombatAfflictions {
  private CombatAfflictions() {}

  static List<Choice> choices(ContentSet content) {
    return content.index().values().stream()
        .filter(definition -> definition.kind().equals("affliction"))
        .map(definition -> new Choice(definition.key(), definition.name()))
        .sorted(java.util.Comparator.comparing(Choice::label).thenComparing(Choice::key))
        .toList();
  }

  public record Start(
      UUID targetId,
      String definitionKey,
      String source,
      Long durationSeconds,
      Ability saveAbility,
      Integer saveDc) {
    public Start {
      if (targetId == null) throw invalid("targetId", "REQUIRED");
      if (definitionKey == null) throw invalid("definitionKey", "REQUIRED");
      if (source == null) throw invalid("source", "REQUIRED");
      if (source.length() > 120) throw invalid("source", "OUT_OF_RANGE");
      if (durationSeconds != null && (durationSeconds < 1 || durationSeconds > Integer.MAX_VALUE))
        throw invalid("durationSeconds", "OUT_OF_RANGE");
      if (saveAbility == null && saveDc != null) throw invalid("saveAbility", "REQUIRED");
      if (saveAbility != null && saveDc == null) throw invalid("saveDc", "REQUIRED");
      if (saveDc != null && (saveDc < 1 || saveDc > 40)) throw invalid("saveDc", "OUT_OF_RANGE");
    }
  }

  static void start(Context context, Start request) {
    if (context.table.phase() != Phase.ACTIVE) throw new CampaignException(Code.NOT_YOUR_TURN);
    var target = CombatActions.target(context, request.targetId());
    var definition =
        context
            .content
            .find("affliction", request.definitionKey())
            .orElseThrow(() -> invalid("definitionKey", "UNKNOWN_VALUE"));
    var fields = definition.fields();
    var kind = Affliction.Kind.valueOf(text(fields, "afflictionKind"));
    if (request.saveAbility() != null
        && saveSucceeds(context, request.targetId(), request.saveAbility(), request.saveDc())) {
      var result =
          Map.of(
              "targetId", request.targetId(), "definitionKey", definition.key(), "applied", false);
      context.dm("AfflictionResisted", result);
      context.result("affliction", result);
      return;
    }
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
    context.disableUndo();
    context.addAffliction(request.targetId(), request.source(), instance);
    var end =
        instance.endsAt() == null
            ? ConditionInstance.End.untilDispelled()
            : ConditionInstance.End.clock(instance.endsAt());
    for (var value : (List<?>) fields.get("effects")) {
      var effect = object(value);
      if ("condition".equals(text(effect, "type"))) {
        CombatEffects.add(
            context,
            context.creature(request.targetId()),
            new ConditionInstance(text(effect, "condition"), instance.id(), end));
      }
    }
    var result =
        Map.of(
            "targetId",
            request.targetId(),
            "definitionKey",
            definition.key(),
            "afflictionId",
            instance.id(),
            "applied",
            true);
    context.dm("AfflictionStarted", result);
    context.result("affliction", result);
  }

  static boolean saveSucceeds(Context context, UUID creature, Ability ability, int dc) {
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
    return Boolean.TRUE.equals(
        CombatActions.resolveCheck(context, save, true).getFirst().get("success"));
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
