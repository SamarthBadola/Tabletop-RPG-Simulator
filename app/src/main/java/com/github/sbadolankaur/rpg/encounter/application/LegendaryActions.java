package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Offer;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Option;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Point;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Step;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Legendary actions at the end of other turns and Legendary Resistance (RS-MON-030 to 033). */
final class LegendaryActions {
  private static final String PREFIX = "legendary:";
  private static final String DONE = "done";

  private LegendaryActions() {}

  /**
   * ON_TURN_END (RS-MON-031): one window per eligible creature, in initiative order starting after
   * the creature whose turn ended. A creature never acts at the end of its own turn.
   */
  static void afterTurnEnd(Context context, UUID ended) {
    var replay = context.reactions();
    if (replay == null) return;
    var order =
        context.entries.values().stream()
            .filter(Encounters::present)
            .sorted(Encounters.ORDER)
            .toList();
    int from = 0;
    for (int i = 0; i < order.size(); i++) if (order.get(i).id().equals(ended)) from = i + 1;
    for (int step = 0; step < order.size(); step++) {
      UUID id = order.get((from + step) % order.size()).id();
      if (id.equals(ended) || !eligible(context, id)) continue;
      replay.window(
          Point.ON_TURN_END,
          () -> offers(context, id),
          null,
          (decider, key) -> use(context, decider, key.substring(PREFIX.length())));
    }
  }

  private static boolean eligible(Context context, UUID id) {
    var creature = context.creature(id);
    var entry = creature.entry();
    return entry.monster() != null
        && entry.state().legendaryPoints() > 0
        && creature.vitals().health().state() == State.ALIVE
        && !creature.incapacitated()
        && !entry.tactics().surprised();
  }

  private static List<Offer> offers(Context context, UUID id) {
    if (!eligible(context, id)) return List.of();
    var entry = context.entries.get(id);
    var fields = MonsterTraits.definition(context, entry);
    if (!(object(fields.get("legendaryActions")).get("entries") instanceof List<?> entries))
      return List.of();
    var offers = new ArrayList<Offer>();
    for (var value : entries) {
      var option = object(value);
      int cost = option.containsKey("cost") ? number(option, "cost") : 1;
      if (cost > entry.state().legendaryPoints()
          || !MonsterTraits.inForm(option, entry.state().form())) continue;
      offers.add(
          new Offer(
              Step.ACTING_RESULT,
              id,
              entry.initiative() == null ? 0 : entry.initiative(),
              0,
              new Option(
                  PREFIX + text(option, "name"),
                  text(option, "name"),
                  false,
                  "legendary_actions",
                  cost)));
    }
    return offers;
  }

  private static void use(Context context, UUID id, String name) {
    var entry = context.entries.get(id);
    var fields = MonsterTraits.definition(context, entry);
    var option =
        object(
            object(fields.get("legendaryActions")).get("entries") instanceof List<?> list
                ? list.stream()
                    .filter(v -> name.equals(object(v).get("name")))
                    .findFirst()
                    .orElseThrow()
                : Map.of());
    int cost = option.containsKey("cost") ? number(option, "cost") : 1;
    boolean targeted =
        !object(option.get("attack")).isEmpty()
            || !object(option.get("save")).isEmpty()
            || option.get("attacks") instanceof List<?>
            || option.get("effects") instanceof List<?>;
    boolean single = option.get("attacks") instanceof List<?> slots && slots.size() == 1;
    var targets = new ArrayList<UUID>();
    while (targeted) {
      var choices = new ArrayList<Option>();
      for (var other : context.entries.values()) {
        if (!Encounters.present(other) || other.id().equals(id) || targets.contains(other.id()))
          continue;
        choices.add(
            new Option(other.id().toString(), context.creature(other.id()).name(), false, null, 0));
      }
      if (!single || targets.isEmpty())
        choices.add(new Option(DONE, "No more targets", false, null, 0));
      if (choices.size() == 1 && !targets.isEmpty()) break;
      String picked =
          context.reactions().followUp(Point.ON_TURN_END, Step.ACTING_RESULT, id, choices);
      if (DONE.equals(picked)) break;
      targets.add(UUID.fromString(picked));
      if (single || targets.size() >= 30) break;
    }
    var current = context.entries.get(id);
    context.update(
        current.state(current.state().legendaryPoints(current.state().legendaryPoints() - cost)));
    var ran = MonsterActions.perform(context, id, fields, option, List.of(), targets, null);
    context.dm(
        "LegendaryActionUsed",
        Map.of(
            "creatureId",
            id,
            "optionName",
            name,
            "cost",
            cost,
            "targetIds",
            targets,
            "attacks",
            ran));
  }

  /**
   * Legendary Resistance (RS-MON-032, RS-MON-033): offered at AFTER_SAVE_FAIL, and for an automatic
   * failure only while the campaign setting allows it. Returns true when a use was spent.
   */
  static boolean resistance(Context context, UUID subject, boolean automaticFailure) {
    var replay = context.reactions();
    var entry = context.entries.get(subject);
    if (replay == null || entry == null || entry.monster() == null) return false;
    var trait = resistanceTrait(context, entry);
    if (trait == null || remaining(entry, trait) <= 0) return false;
    if (automaticFailure) {
      context.preflight(List.of("legendaryResistanceOverridesAutoFail"));
      if (!context.setting("legendaryResistanceOverridesAutoFail", Boolean.class)) return false;
    }
    boolean[] spent = {false};
    replay.window(
        Point.AFTER_SAVE_FAIL,
        () -> {
          var current = context.entries.get(subject);
          if (spent[0] || remaining(current, trait) <= 0) return List.of();
          return List.of(
              new Offer(
                  Step.DEFENDING_RESULT,
                  subject,
                  current.initiative() == null ? 0 : current.initiative(),
                  0,
                  new Option(
                      "legendary-resistance",
                      "Succeed instead (" + remaining(current, trait) + " left)",
                      false,
                      "legendary_resistance",
                      1)));
        },
        null,
        (decider, key) -> {
          var current = context.entries.get(decider);
          context.update(
              current.state(
                  current
                      .state()
                      .spent(text(trait, "name"), current.state().spent(text(trait, "name")) + 1)));
          spent[0] = true;
          context.dm(
              "LegendaryResistanceUsed",
              Map.of("combatantId", decider, "automaticFailure", automaticFailure));
        });
    return spent[0];
  }

  private static Map<?, ?> resistanceTrait(Context context, Entry entry) {
    if (!(MonsterTraits.definition(context, entry).get("traits") instanceof List<?> traits))
      return null;
    for (var value : traits) {
      var trait = object(value);
      if (!MonsterTraits.effects(context, entry, "legendary_resistance").isEmpty()
          && trait.get("effects") instanceof List<?> effects
          && effects.stream().anyMatch(e -> "legendary_resistance".equals(object(e).get("type"))))
        return trait;
    }
    return null;
  }

  private static int remaining(Entry entry, Map<?, ?> trait) {
    int uses = Integer.parseInt(text(object(trait.get("limit")), "uses"));
    return uses - entry.state().spent(text(trait, "name"));
  }

  /** Returns to full uses on a long rest (RS-MON-032). */
  static void restore(Context context, UUID id) {
    var entry = context.entries.get(id);
    var trait = resistanceTrait(context, entry);
    if (trait != null) context.update(entry.state(entry.state().spent(text(trait, "name"), 0)));
  }
}
