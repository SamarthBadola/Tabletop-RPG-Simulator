package com.github.sbadolankaur.rpg.engine.grid.movement;

import static com.github.sbadolankaur.rpg.engine.grid.movement.TestMaps.id;
import static com.github.sbadolankaur.rpg.engine.grid.movement.TestMaps.map;
import static com.github.sbadolankaur.rpg.engine.grid.movement.TestMaps.mover;
import static com.github.sbadolankaur.rpg.engine.grid.movement.TestMaps.occupant;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Corners;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Metric;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.GridMap;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.JavaPathfinder;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.Limits;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.PathRequest;
import com.github.sbadolankaur.rpg.engine.grid.pathfinder.PathResult;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class MovePlannerTest {
  private static final Function<PathRequest, PathResult> JAVA =
      request -> JavaPathfinder.path(request, Limits.standard(() -> 0L));

  private static MovePlanner.Plan plan(
      GridMap terrain,
      List<Occupant> occupants,
      List<Threat> threats,
      Cell goal,
      Function<PathRequest, PathResult> finder) {
    return MovePlanner.plan(
        terrain,
        mover(CreatureSize.MEDIUM),
        occupants,
        threats,
        Metric.EQUAL_COST,
        Corners.FORBID_IF_BLOCKED,
        new Cell(0, 0),
        goal,
        10_000,
        finder);
  }

  @Test
  void aPlannedMoveCarriesThePathItsCostAndTheCreaturesItLeavesBehind() {
    var guard = new Threat(id(1), new Cell(0, 1), CreatureSize.MEDIUM, 5);
    var result = plan(map("1111", "1111"), List.of(), List.of(guard), new Cell(3, 0), JAVA);
    assertThat(result.ok()).isTrue();
    assertThat(result.path().getFirst()).isEqualTo(new Cell(0, 0));
    assertThat(result.path().getLast()).isEqualTo(new Cell(3, 0));
    assertThat(result.cost()).isEqualTo(300);
    assertThat(result.leavesReachOf()).containsExactly(id(1));
  }

  @Test
  void aMoveThatStaysOutOfEveryReachListsNobody() {
    var far = new Threat(id(1), new Cell(0, 5), CreatureSize.MEDIUM, 5);
    var result = plan(map("1111", "1111"), List.of(), List.of(far), new Cell(3, 0), JAVA);
    assertThat(result.ok()).isTrue();
    assertThat(result.leavesReachOf()).isEmpty();
  }

  @Test
  void theFindersReasonIsPassedOn() {
    var wall = plan(map("101"), List.of(), List.of(), new Cell(1, 0), JAVA);
    assertThat(wall.ok()).isFalse();
    assertThat(wall.reason()).isEqualTo(PathResult.GOAL_BLOCKED);
    var ally = List.of(occupant(2, 2, 0, CreatureSize.MEDIUM, false));
    var crowded = plan(map("111"), ally, List.of(), new Cell(2, 0), JAVA);
    assertThat(crowded.ok()).isFalse();
    assertThat(crowded.reason()).isEqualTo(PathResult.GOAL_NO_STOP);
  }

  @Test
  void aPathTheEngineDoesNotAcceptIsRefusedWhoeverFoundIt() {
    Function<PathRequest, PathResult> liar =
        request -> new PathResult(true, List.of(new Cell(0, 0), new Cell(3, 0)), 300, 0, null);
    var result = plan(map("1111"), List.of(), List.of(), new Cell(3, 0), liar);
    assertThat(result.ok()).isFalse();
    assertThat(result.reason()).isEqualTo(MovePlanner.INVALID_PATH);
    assertThat(result.path()).isEmpty();
  }
}
