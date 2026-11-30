package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.combat.TurnBudget;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

public final class MonsterLairs {
  static final int INITIATIVE = 20;

  private MonsterLairs() {}

  static List<Source> entries(
      ContentSet content, List<Entry> entries, Function<Entry, State> state) {
    return entries.stream()
        .filter(entry -> entry.monster() != null && entry.present())
        .filter(entry -> state.apply(entry) != State.DEAD)
        .filter(entry -> !entry.tactics().surprised())
        .sorted(Encounters.ORDER)
        .flatMap(
            entry ->
                content.find("monster", entry.monster()).stream()
                    .map(
                        definition -> {
                          var fields = definition.fields();
                          var options =
                              fields.get("lairOptions") instanceof List<?> list
                                  ? list.stream()
                                      .map(SpellDefinition::object)
                                      .map(
                                          option ->
                                              new Option(
                                                  SpellDefinition.text(option, "name"),
                                                  SpellDefinition.text(option, "text")))
                                      .toList()
                                  : List.<Option>of();
                          return new Source(
                              entry.id(),
                              definition.name(),
                              SpellDefinition.text(fields, "lairActions"),
                              options);
                        }))
        .filter(source -> !source.text().isBlank() || !source.options().isEmpty())
        .toList();
  }

  static boolean due(Context context, List<Entry> roster, List<Entry> possible, int round) {
    Entry previous = context.entries.get(context.table.acting());
    boolean countPassed =
        context.table.round() == round
            && (context.table.lairTurn() || previous != null && previous.initiative() < INITIATIVE);
    return context.table.inLair()
        && !countPassed
        && (possible.isEmpty() || possible.getFirst().initiative() < INITIATIVE)
        && !entries(
                context.content,
                roster,
                entry -> context.creature(entry.id()).vitals().health().state())
            .isEmpty()
        && context.lairEvents(round).stream()
            .noneMatch(event -> event.round() == round && "LairTurnStarted".equals(event.type()));
  }

  static void start(Context context, int round, long previous) {
    context.table = context.table.position(Phase.ACTIVE, round, null, TurnBudget.start());
    context.sweepRoundClock(previous);
    context.dm("LairTurnStarted", Map.of("initiative", INITIATIVE));
  }

  static void execute(Context context, Use use) {
    if (!context.table.lairTurn()) throw new CampaignException(Code.NOT_YOUR_TURN);
    Entry entry = context.entries.get(use.creatureId());
    if (entry == null || entry.monster() == null || !entry.present()) throw incorrect("creatureId");
    var fields = context.content.find("monster", entry.monster()).orElseThrow().fields();
    if (!(fields.get("lairOptions") instanceof List<?> options) || options.isEmpty())
      throw incorrect("creatureId");
    var option =
        options.stream()
            .map(SpellDefinition::object)
            .filter(value -> use.optionName().equals(SpellDefinition.text(value, "name")))
            .findFirst()
            .orElseThrow(() -> incorrect("optionName"));
    var source = context.creature(entry.id());
    if (source.incapacitated()
        || source.vitals().health().state() != State.ALIVE
        || source.conditions().contains(SpellFocus.LETHARGY)
        || source.conditions().contains("srd-5.1:turned")
        || entry.tactics().surprised()) throw refused("creatureId");

    int round = context.table.round();
    for (var event : context.lairEvents(Math.max(1, round - 1))) {
      if (!"lair_action_used".equals(event.type())) continue;
      if (event.round() == round) throw refused("optionName");
      if (event.round() == round - 1
          && Boolean.TRUE.equals(option.get("noRepeat"))
          && use.creatureId().toString().equals(event.payload().path("creatureId").asString())
          && use.optionName().equals(event.payload().path("optionName").asString()))
        throw refused("optionName");
    }
    MonsterActions.execute(context, source, option, use.targetIds());
    context.dm(
        "lair_action_used",
        Map.of(
            "creatureId",
            use.creatureId(),
            "optionName",
            use.optionName(),
            "round",
            round,
            "targetIds",
            use.targetIds()));
  }

  private static CampaignException incorrect(String field) {
    return new CampaignException(new FieldError(field, "INCORRECT"));
  }

  private static CampaignException refused(String field) {
    return CampaignException.ruleRefusal(new FieldError(field, "INCORRECT"));
  }

  public record Use(UUID creatureId, String optionName, List<UUID> targetIds) {
    public Use {
      if (creatureId == null) throw incorrect("creatureId");
      if (optionName == null || optionName.isBlank() || optionName.length() > 120)
        throw incorrect("optionName");
      if (targetIds.size() > 30 || new HashSet<>(targetIds).size() != targetIds.size())
        throw incorrect("targetIds");
      targetIds = List.copyOf(targetIds);
    }
  }

  public record Source(UUID creatureId, String name, String text, List<Option> options) {}

  public record Option(String name, String text) {}
}
