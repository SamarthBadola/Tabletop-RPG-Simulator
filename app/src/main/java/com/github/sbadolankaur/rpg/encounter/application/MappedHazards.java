package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.persistence.HazardStore.MapPlacement;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.hazard.TriggerKind;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class MappedHazards {
  private MappedHazards() {}

  static boolean entered(Context context, UUID mover, Cell from, Cell to) {
    if (!context.automaticHazards) return false;
    var creature = context.creature(mover);
    var before = Set.copyOf(MappedEncounters.space(creature, from).cells());
    var after = Set.copyOf(MappedEncounters.space(creature, to).cells());
    UUID event = context.nextDamageInstance();
    boolean fired = false;
    for (var placed : ordered(context)) {
      var placement = placed.getValue();
      var cells = placement.triggerCells();
      if (cells.isEmpty() || cells.stream().noneMatch(after::contains)) continue;
      var kind = trigger(context, placed.getKey());
      boolean entered =
          kind == TriggerKind.STEP_ON
                  && cells.stream().anyMatch(cell -> after.contains(cell) && !before.contains(cell))
              || kind == TriggerKind.ENTER_AREA && cells.stream().noneMatch(before::contains);
      if (entered) fired |= fire(context, placed, event);
    }
    return fired;
  }

  static void startTurn(Context context, UUID active) {
    if (!context.automaticHazards || context.table.mapId() == null) return;
    var creature = context.creature(active);
    var position = creature.entry().position();
    if (position == null || creature.vitals().health().state() == State.DEAD) return;
    var occupied = Set.copyOf(MappedEncounters.space(creature, position).cells());
    UUID event = context.nextDamageInstance();
    for (var placed : ordered(context)) {
      if (placed.getValue().areaCells().stream().anyMatch(occupied::contains)
          && trigger(context, placed.getKey()) == TriggerKind.START_TURN_IN_AREA)
        fire(context, placed, event);
    }
  }

  private static List<Map.Entry<UUID, MapPlacement>> ordered(Context context) {
    return context.mappedHazards().entrySet().stream()
        .filter(entry -> entry.getValue().mapId().equals(context.table.mapId()))
        .sorted(Map.Entry.comparingByKey())
        .toList();
  }

  private static TriggerKind trigger(Context context, UUID id) {
    var instance = context.activeHazard(id);
    if (!instance.state().canFire()) return null;
    var data = context.content.find("hazard", instance.definitionKey()).orElseThrow();
    if (Boolean.TRUE.equals(data.fields().get("requiresDmConfirmation"))) return null;
    return TriggerKind.valueOf(SpellDefinition.text(data.fields(), "trigger"));
  }

  private static boolean fire(Context context, Map.Entry<UUID, MapPlacement> placed, UUID event) {
    var affected = Set.copyOf(placed.getValue().areaCells());
    var targets =
        context.entries.values().stream()
            .filter(Encounters::present)
            .filter(entry -> entry.position() != null)
            .sorted(Encounters.ORDER)
            .map(entry -> context.creature(entry.id()))
            .filter(creature -> creature.vitals().health().state() != State.DEAD)
            .filter(
                creature ->
                    MappedEncounters.space(creature, creature.entry().position()).cells().stream()
                        .anyMatch(affected::contains))
            .map(creature -> creature.entry().id())
            .toList();
    if (targets.isEmpty()
        && !context
            .content
            .find("hazard", context.activeHazard(placed.getKey()).definitionKey())
            .orElseThrow()
            .fields()
            .containsKey("move")) return false;
    EncounterHazards.trigger(context, new Encounters.HazardInput(placed.getKey(), targets), event);
    return true;
  }
}
