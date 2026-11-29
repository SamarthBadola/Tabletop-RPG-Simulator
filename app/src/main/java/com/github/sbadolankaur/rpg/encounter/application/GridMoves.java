package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.encounter.application.CombatActions.ManualMove;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.AttackOption;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.combat.CombatConditions;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Corners;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Metric;
import com.github.sbadolankaur.rpg.engine.grid.movement.CreatureSize;
import com.github.sbadolankaur.rpg.engine.grid.movement.MovePlanner;
import com.github.sbadolankaur.rpg.engine.grid.movement.Mover;
import com.github.sbadolankaur.rpg.engine.grid.movement.Occupant;
import com.github.sbadolankaur.rpg.engine.grid.movement.Threat;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.GridMap;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.JavaPathfinder;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.Limits;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns a destination on the map into the move the combat flow already knows (Step 14): the
 * distance of the cheapest path and the creatures whose reach it leaves. The plan is computed from
 * stored state only, so a move that waits in a reaction window plans the same path when it resumes.
 */
final class GridMoves {
  /** Squares and the metric price 5 feet at 100. */
  private static final int PER_FOOT = 20;

  /**
   * The search is bounded by the expansion cap alone. A wall-clock deadline would make a replayed
   * move depend on how busy the machine is.
   */
  private static final Limits LIMITS = new Limits(Limits.EXPANSION_CAP, Long.MAX_VALUE, () -> 0L);

  private GridMoves() {}

  static ManualMove plan(Context context, ManualMove move) {
    if (context.geometry != EncounterGeometry.MAPPED) throw EncounterCommands.invalid();
    var mover = context.acting(move.actorId());
    context.preflight(List.of("diagonalCornerCutting"));
    var maps = context.maps();
    var encounter = context.table.id();
    var stored = maps.find(encounter).orElseThrow(EncounterCommands::invalid);
    var terrain = GridMap.of(stored.width(), stored.height(), stored.rows(), List.of());
    var positions = maps.positions(encounter);
    var start = positions.get(move.actorId());
    if (start == null) throw EncounterCommands.invalid();

    var metric = Metric.valueOf(context.setting("distanceMetric", String.class));
    var corners =
        context.setting("diagonalCornerCutting", Boolean.class)
            ? Corners.ALLOW
            : Corners.FORBID_IF_BLOCKED;
    int remaining = context.table.budget().movementRemaining(mover.speed());
    // A prone mover pays double (TurnBudget), so it can cover half the distance.
    boolean prone = mover.conditions().contains(CombatConditions.PRONE);
    int budgetFeet = prone ? remaining / 2 : remaining;

    boolean moverIsCharacter = mover.entry().character() != null;
    var occupants = new ArrayList<Occupant>();
    var threats = new ArrayList<Threat>();
    for (var entry : context.entries.values()) {
      var spot = positions.get(entry.id());
      if (entry.id().equals(move.actorId()) || spot == null || !Encounters.present(entry)) continue;
      var other = context.creature(entry.id());
      var size = CreatureSize.ofLabel(other.size());
      boolean hostile = (entry.character() != null) != moverIsCharacter;
      occupants.add(new Occupant(entry.id(), spot, size, hostile, false));
      if (hostile) threats.add(new Threat(entry.id(), spot, size, reach(other)));
    }

    var plan =
        MovePlanner.plan(
            terrain,
            new Mover(move.actorId(), CreatureSize.ofLabel(mover.size()), false, false),
            occupants,
            threats,
            metric,
            corners,
            start,
            move.destination(),
            budgetFeet * PER_FOOT,
            request -> JavaPathfinder.path(request, LIMITS));
    if (!plan.ok()) throw EncounterCommands.invalid();
    int feet = (plan.cost() + PER_FOOT - 1) / PER_FOOT;
    return new ManualMove(move.actorId(), feet, plan.leavesReachOf(), move.destination());
  }

  /** The longest reach of its melee attacks, 5 feet when it has none. */
  private static int reach(CombatRoster.Creature creature) {
    return creature.attacks().stream()
        .filter(attack -> !attack.ranged())
        .mapToInt(AttackOption::normalRange)
        .max()
        .orElse(5);
  }
}
