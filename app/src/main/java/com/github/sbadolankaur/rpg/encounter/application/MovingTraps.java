package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;

import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.persistence.HazardStore.MapPlacement;
import com.github.sbadolankaur.rpg.encounter.persistence.HazardStore.Trap;
import com.github.sbadolankaur.rpg.encounter.persistence.HazardStore.TrapProgress;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.grid.DistanceMetric;
import com.github.sbadolankaur.rpg.engine.grid.TrapMovement;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class MovingTraps {
  private MovingTraps() {}

  static final Comparator<Trap> ORDER =
      Comparator.<Trap>comparingInt(trap -> trap.progress().initiative())
          .reversed()
          .thenComparing(
              trap -> trap.progress().tie(), Comparator.nullsLast(Comparator.naturalOrder()))
          .thenComparing(Trap::id);

  static boolean before(Trap trap, EncounterState.Entry creature) {
    var progress = trap.progress();
    return creature.initiative() == null
        || progress.initiative() > creature.initiative()
        || progress.initiative() == creature.initiative()
            && progress.tie() != null
            && (creature.tie() == null || progress.tie() < creature.tie());
  }

  static void setTie(Context context, Trap trap, int index) {
    int round = context.table.round();
    var progress = trap.progress();
    boolean passed =
        context.entries.values().stream()
            .filter(Encounters::present)
            .anyMatch(
                entry ->
                    Integer.valueOf(progress.initiative()).equals(entry.initiative())
                        && entry.tactics().lastTurn() == round
                        && entry.tie() != null
                        && entry.tie() > index);
    context.saveTrap(
        trap.update(progress.tied(context.table.id(), index, passed ? round + 1 : round)));
  }

  static MapPlacement placement(Context context, UUID id) {
    var placement = context.mappedHazards().get(id);
    if (placement == null
        || placement.originCell() == null
        || !context.isScene() && !placement.mapId().equals(context.table.mapId()))
      throw CombatSpellcasting.invalid("hazardId", "INCORRECT");
    return placement;
  }

  static void start(Context context, UUID id, String key, Map<?, ?> move, MapPlacement placement) {
    var initiative =
        CombatRolls.d20(
            "Trap initiative", number(move, "initiative"), RollMode.NORMAL, context.random());
    context.dice("TrapInitiative", id, initiative);
    var progress =
        new TrapProgress(placement.originCell(), initiative.total(), null, null, 0, 0, false);
    if (!context.isScene()) {
      var current = context.entries.get(context.table.acting());
      int round = context.table.round();
      boolean passed =
          current != null && current.initiative() < initiative.total()
              || context.table.lairTurn() && initiative.total() >= MonsterLairs.INITIATIVE;
      progress = progress.join(context.table.id(), passed ? round + 1 : round);
    }
    context.saveTrap(
        new Trap(
            id,
            key,
            placement.mapId(),
            placement.originCell(),
            placement.directionCell(),
            progress));
    var data =
        Map.of(
            "hazardId",
            id,
            "initiative",
            initiative.total(),
            "position",
            progress.position(),
            "waitingForEncounter",
            progress.encounterId() == null);
    context.dm("TrapTriggered", data);
    context.result("trap", data);
  }

  static List<Trap> onMap(Context context) {
    if (context.table.mapId() == null) return List.of();
    return context.traps().values().stream()
        .filter(trap -> context.table.mapId().equals(trap.mapId()) && !trap.progress().finished())
        .filter(
            trap ->
                trap.progress().encounterId() == null
                    || context.table.id().equals(trap.progress().encounterId()))
        .sorted(ORDER)
        .toList();
  }

  static void end(Context context, UUID id) {
    if (id == null) throw CombatSpellcasting.invalid("hazardId", "REQUIRED");
    var trap =
        onMap(context).stream()
            .filter(item -> item.id().equals(id))
            .findFirst()
            .orElseThrow(() -> CombatSpellcasting.invalid("hazardId", "INCORRECT"));
    finish(context, trap);
  }

  static void stopIfRunning(Context context, UUID id) {
    var trap = context.traps().get(id);
    if (trap != null && !trap.progress().finished()) finish(context, trap);
  }

  private static void finish(Context context, Trap trap) {
    var motion = trap.progress();
    context.saveTrap(trap.update(motion.moved(motion.position(), motion.lastTurn(), true)));
    context.dm("TrapEnded", Map.of("hazardId", trap.id(), "position", motion.position()));
  }

  static void leaveEncounter(Context context) {
    for (var trap : onMap(context)) {
      if (context.table.id().equals(trap.progress().encounterId()))
        context.saveTrap(trap.update(trap.progress().join(null, 0)));
    }
  }

  static Trap next(Context context, int round) {
    for (var trap : onMap(context)) {
      var motion = trap.progress();
      if (motion.encounterId() == null) {
        trap = trap.update(motion.join(context.table.id(), round));
        context.saveTrap(trap);
        motion = trap.progress();
      }
      if (motion.firstRound() <= round && motion.lastTurn() < round) return trap;
    }
    return null;
  }

  static void turn(Context context, Trap trap, int round) {
    var motion = trap.progress();
    var definition = context.content.find("hazard", trap.definitionKey()).orElseThrow();
    var move = object(definition.fields().get("move"));
    int span = number(move, "sizeFt") / DistanceMetric.FEET_PER_SQUARE;
    var turn =
        TrapMovement.turn(
            context.terrain(),
            motion.position(),
            span,
            TrapMovement.direction(trap.originCell(), trap.directionCell()),
            number(move, "speedFt"),
            MappedEncounters.metric(context),
            context.setting("diagonalCornerCutting", Boolean.class));
    var contact = object(move.get("contact"));
    var targets =
        context.entries.values().stream()
            .filter(Encounters::present)
            .filter(entry -> entry.position() != null)
            .sorted(Encounters.ORDER)
            .toList();

    context.dm("TrapTurnStarted", Map.of("hazardId", trap.id(), "initiative", motion.initiative()));
    for (var step : turn.steps()) {
      for (var entry : targets) {
        var creature = context.creature(entry.id());
        if (creature.vitals().health().state() == State.DEAD
            || !step.contacts(span, MappedEncounters.space(creature, entry.position()))) continue;
        context.dm(
            "TrapContact",
            Map.of("hazardId", trap.id(), "targetId", entry.id(), "position", step.to()));
        MonsterActions.resolveSaveAndEffects(
            context,
            trap.id(),
            trap.id(),
            definition.name(),
            null,
            contact,
            List.of(entry.id()),
            Map.of());
      }
    }
    context.saveTrap(trap.update(motion.moved(turn.destination(), round, turn.finished())));
    context.dm(
        "TrapTurnEnded",
        Map.of("hazardId", trap.id(), "position", turn.destination(), "finished", turn.finished()));
  }

  private static int number(Map<?, ?> values, String field) {
    return ((Number) values.get(field)).intValue();
  }
}
