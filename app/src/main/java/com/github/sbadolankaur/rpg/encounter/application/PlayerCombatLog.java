package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.encounter.persistence.EncounterStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

@Service
public class PlayerCombatLog {
  private final EncounterStore encounters;
  private final PlayerViewFilter views;

  PlayerCombatLog(EncounterStore encounters, PlayerViewFilter views) {
    this.encounters = encounters;
    this.views = views;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Page page(UUID campaign, UUID encounter, UUID viewer, String before, int limit) {
    views.encounter(campaign, encounter, viewer);
    if (limit < 1 || limit > 200)
      throw new CampaignException(new FieldError("limit", "OUT_OF_RANGE"));
    long sequence = Long.MAX_VALUE;
    if (before != null) {
      UUID cursor;
      try {
        cursor = UUID.fromString(before);
      } catch (IllegalArgumentException error) {
        throw invalidCursor();
      }
      var event =
          encounters
              .visibleLogEntry(encounter, viewer, cursor)
              .orElseThrow(PlayerCombatLog::invalidCursor);
      sequence = event.sequence();
    }
    var rows = encounters.playerLog(encounter, viewer, sequence, limit + 1);
    int count = Math.min(rows.size(), limit);
    var entries =
        rows.subList(0, count).stream().map(row -> row.payload().path("text").asString()).toList();
    return new Page(entries, rows.size() > limit ? rows.get(limit - 1).id() : null);
  }

  private static CampaignException invalidCursor() {
    return new CampaignException(new FieldError("before", "INCORRECT"));
  }

  static Map<String, PlayerViewFilter.Row> visibleRows(PlayerViewFilter.Table table) {
    return table.creatures().stream()
        .collect(Collectors.toUnmodifiableMap(row -> row.id().toString(), Function.identity()));
  }

  static String line(String type, JsonNode data, Map<String, PlayerViewFilter.Row> visible) {
    var actor = visible.get(data.path("actorId").asString(""));
    var target = visible.get(data.path("targetId").asString(""));
    var subject = visible.get(data.path("combatantId").asString(""));
    return switch (type) {
      case "TurnStarted" -> subject == null ? null : subject.name() + "'s turn begins.";
      case "AttackResolved" ->
          actor == null || target == null
              ? null
              : actor.name()
                  + (data.path("hit").asBoolean() ? " hit " : " missed ")
                  + target.name()
                  + ".";
      case "CorrectionApplied" -> correction(subject, data);
      case "DamageTaken" -> target == null ? null : target.name() + " took damage.";
      case "HitPointsRegained" -> target == null ? null : target.name() + " recovered.";
      case "RegenerationRegained", "StableRecovered" ->
          subject == null ? null : subject.name() + " recovered.";
      default -> null;
    };
  }

  private static String correction(PlayerViewFilter.Row subject, JsonNode data) {
    if (subject == null || data.path("quiet").asBoolean()) return null;
    String property =
        switch (data.path("kind").asString()) {
          case "SET_HIT_POINTS", "ADJUST_HIT_POINTS" ->
              subject.ownHitPoints() != null || subject.healthDescriptor() != null
                  ? "hit points"
                  : null;
          case "SET_RESOURCE" -> subject.ownHitPoints() != null ? "resources" : null;
          case "SET_EXHAUSTION" -> subject.ownHitPoints() != null ? "exhaustion" : null;
          case "ADD_CONDITION", "REMOVE_CONDITION" -> "conditions";
          case "SET_INITIATIVE" -> "initiative";
          default -> null;
        };
    return property == null ? null : "The DM corrected " + subject.name() + "'s " + property + ".";
  }

  public record Page(List<String> entries, UUID nextCursor) {
    public Page {
      entries = List.copyOf(entries);
    }
  }
}
