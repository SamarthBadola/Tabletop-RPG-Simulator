package com.github.sbadolankaur.rpg.benchmark;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape.Coverage;
import com.github.sbadolankaur.rpg.engine.grid.CostGrid;
import com.github.sbadolankaur.rpg.engine.grid.DistanceMetric;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import com.github.sbadolankaur.rpg.engine.grid.geometry.CoverCalculator;
import com.github.sbadolankaur.rpg.engine.grid.geometry.LineOfSight;
import com.github.sbadolankaur.rpg.engine.light.LightLevel;
import com.github.sbadolankaur.rpg.engine.light.LightScene;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.Emitter;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.ZoneFlag;
import com.github.sbadolankaur.rpg.engine.vision.GridSight;
import com.github.sbadolankaur.rpg.engine.vision.Senses;
import com.github.sbadolankaur.rpg.engine.vision.SightResolver;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.function.IntSupplier;
import org.junit.jupiter.api.Test;

class GridSightBenchmark {
  private static final int SIZE = CostGrid.MAX_SIDE;
  private static final long SEED = 14_099L;
  private static final DistanceMetric METRIC = DistanceMetric.TRUE_DIAGONAL;
  private static final LightScene AMBIENT = new LightScene(LightLevel.DIM, false, 1);
  private static volatile int resultSink;

  @Test
  void mappedEnvironmentBudgets() {
    var reference = new Reference();
    var start = space(1, 1, 1);
    var end = space(SIZE - 2, SIZE - 2, 1);
    var cover =
        (CoverCalculator.CellCover)
            (column, row) -> reference.wall(column, row) ? Cover.TOTAL : Cover.NONE;
    var warm = reference.vision();

    assertThat(LineOfSight.exists(start, end, reference::wall, false)).isTrue();
    assertThat(reference.sweep(warm)).isBetween(31, 900);

    var results =
        List.of(
            new Measurement(
                "Pairwise line of sight",
                0.2,
                time(100, () -> LineOfSight.exists(start, end, reference::wall, false) ? 1 : 0)),
            new Measurement(
                "Pairwise cover",
                1,
                time(
                    100,
                    () -> CoverCalculator.between(start, end, cover, List.of(), false).ordinal())),
            new Measurement(
                "900 ordered sight states, cold",
                100,
                time(4, () -> reference.sweep(reference.vision()))),
            new Measurement(
                "900 ordered sight states, warm", 5, time(10, () -> reference.sweep(warm))));

    System.out.printf(
        Locale.ROOT, "T-99 seed %d, %d by %d map, median elapsed time%n", SEED, SIZE, SIZE);
    for (var result : results)
      System.out.printf(
          Locale.ROOT,
          "%s: %.3f ms (budget %.1f ms)%n",
          result.operation(),
          result.elapsedMs(),
          result.budgetMs());
    assertThat(results.stream().filter(result -> result.elapsedMs() > result.budgetMs()))
        .as("T-99 environment budgets")
        .isEmpty();
  }

  private static double time(int repetitions, IntSupplier measure) {
    for (int i = 0; i < repetitions * 3; i++) resultSink = measure.getAsInt();
    var samples = new double[9];
    for (int sample = 0; sample < samples.length; sample++) {
      int result = 0;
      long start = System.nanoTime();
      for (int i = 0; i < repetitions; i++) result += measure.getAsInt();
      samples[sample] = (System.nanoTime() - start) / (repetitions * 1_000_000.0);
      resultSink = result;
    }
    Arrays.sort(samples);
    return samples[samples.length / 2];
  }

  private static GridSpace space(int column, int row, int span) {
    return new GridSpace(new Cell(column, row), span);
  }

  private record Measurement(String operation, double budgetMs, double elapsedMs) {}

  private static final class Reference {
    private final boolean[][] walls = new boolean[SIZE][SIZE];
    private final List<GridSpace> creatures;
    private final SourcesAndZonesLight sources;

    Reference() {
      var random = new SplittableRandom(SEED);
      for (int row = 0; row < SIZE; row++)
        for (int column = 0; column < SIZE; column++)
          walls[row][column] = random.nextInt(100) < 4 && Math.abs(row - column) > 2;

      var placements = new ArrayList<GridSpace>();
      for (int i = 0; i < 30; i++) {
        var creature =
            space(random.nextInt(2, SIZE - 5), random.nextInt(2, SIZE - 5), i % 5 == 0 ? 2 : 1);
        for (var cell : creature.cells()) walls[cell.row()][cell.column()] = false;
        placements.add(creature);
      }
      creatures = List.copyOf(placements);
      var emitters =
          List.of(
              new Emitter(creatures.get(0), 20, 40, false, null),
              new Emitter(creatures.get(12), 30, 60, false, null));
      var zones =
          Map.of(
              new Cell(15, 20),
              Set.of(ZoneFlag.OBSCURE_HEAVY),
              new Cell(22, 30),
              Set.of(ZoneFlag.MAGICAL_DARKNESS));
      sources =
          new SourcesAndZonesLight(METRIC, this::wall, false, Coverage.HALF_ALL, emitters, zones);
    }

    boolean wall(int column, int row) {
      return column >= 0 && column < SIZE && row >= 0 && row < SIZE && walls[row][column];
    }

    GridSight vision() {
      return new GridSight(AMBIENT, sources, METRIC, false);
    }

    int sweep(GridSight scene) {
      int seen = 0;
      for (var viewer : creatures)
        for (var target : creatures)
          if (SightResolver.stateOf(scene.query(viewer, target, Senses.NORMAL, false, false, null))
              .canSee()) seen++;
      return seen;
    }
  }
}
