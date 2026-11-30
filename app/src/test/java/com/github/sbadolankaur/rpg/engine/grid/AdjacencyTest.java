package com.github.sbadolankaur.rpg.engine.grid;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Creature;
import java.util.List;
import org.junit.jupiter.api.Test;

/** T-73: adjacency from the engine grid, for Pack Tactics, Martial Advantage and auras. */
class AdjacencyTest {
  private static Creature medium(String id, int column, int row, boolean incapacitated) {
    return new Creature(id, new Cell(column, row), 1, incapacitated);
  }

  @Test
  void anAllyOnAnyOfTheEightNeighboursCountsIncludingTheDiagonals() {
    var target = medium("character", 5, 5, false);
    var wolf = medium("wolf one", 0, 0, false);
    for (int dx = -1; dx <= 1; dx++)
      for (int dy = -1; dy <= 1; dy++) {
        if (dx == 0 && dy == 0) continue;
        var ally = medium("wolf two", 5 + dx, 5 + dy, false);
        assertThat(Adjacency.allyNextToTarget(wolf, List.of(wolf, ally), target)).isTrue();
      }
    var far = medium("wolf two", 7, 5, false);
    assertThat(Adjacency.allyNextToTarget(wolf, List.of(wolf, far), target)).isFalse();
  }

  @Test
  void anUnconsciousAllyDoesNotCountAndTheAttackerDoesNotCountItself() {
    var target = medium("character", 5, 5, false);
    var wolf = medium("wolf one", 4, 5, false);
    var fallen = medium("wolf two", 6, 5, true);
    assertThat(Adjacency.allyNextToTarget(wolf, List.of(wolf, fallen), target)).isFalse();
    assertThat(Adjacency.allyNextToTarget(wolf, List.of(wolf), target)).isFalse();
  }

  @Test
  void aLargeCreatureIsReachedFromAnySquareItFills() {
    var ogre = new Creature("ogre", new Cell(10, 10), 2, false);
    var wolf = medium("wolf one", 0, 0, false);
    assertThat(Adjacency.allyNextToTarget(wolf, List.of(medium("wolf two", 12, 11, false)), ogre))
        .isTrue();
    assertThat(Adjacency.allyNextToTarget(wolf, List.of(medium("wolf two", 13, 11, false)), ogre))
        .isFalse();
  }
}
