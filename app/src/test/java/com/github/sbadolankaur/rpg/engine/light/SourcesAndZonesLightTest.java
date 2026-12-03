package com.github.sbadolankaur.rpg.engine.light;

import static com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.ZoneFlag.LIGHT_BRIGHT;
import static com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.ZoneFlag.LIGHT_DIM;
import static com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.ZoneFlag.MAGICAL_DARKNESS;
import static com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.ZoneFlag.OBSCURE_HEAVY;
import static com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.ZoneFlag.OBSCURE_LIGHT;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape;
import com.github.sbadolankaur.rpg.engine.grid.DistanceMetric;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Lattice;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.Emitter;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.ZoneFlag;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SourcesAndZonesLightTest {
  private static final LightScene DARK = new LightScene(LightLevel.DARKNESS, false, 0);
  private static final LightResult DIM = new LightResult(LightLevel.DIM, false);
  private static final LightResult BRIGHT = new LightResult(LightLevel.BRIGHT, false);

  @Test
  void measuredEmitterHasABrightRadiusAndADimOuterRadius() {
    var torch = new Emitter(space(0, 0), 5, 10, false, null);
    var actual = model(DistanceMetric.TRUE_DIAGONAL, (x, y) -> false, List.of(torch), Map.of());
    assertThat(at(actual, 1, 0)).isEqualTo(BRIGHT);
    assertThat(at(actual, 1, 1)).isEqualTo(DIM);
    assertThat(at(actual, 2, 0)).isEqualTo(DIM);
    assertThat(at(actual, 2, 1)).isEqualTo(LightResult.DARK);
    var equalCost = model(DistanceMetric.EQUAL_COST, (x, y) -> false, List.of(torch), Map.of());
    assertThat(at(equalCost, 1, 1)).isEqualTo(BRIGHT);
  }

  @Test
  void lightingFollowsTheResolvedAnchorAndStopsAtAClosedDoorOrHeavyFog() {
    var oldTorch = new Emitter(space(0, 0), 20, 40, false, null);
    var movedTorch = new Emitter(space(8, 0), 20, 40, false, null);
    var old = model(DistanceMetric.EQUAL_COST, (x, y) -> false, List.of(oldTorch), Map.of());
    var moved = model(DistanceMetric.EQUAL_COST, (x, y) -> false, List.of(movedTorch), Map.of());
    var closed =
        model(DistanceMetric.EQUAL_COST, (x, y) -> x == 1 && y == 0, List.of(oldTorch), Map.of());
    var heavy =
        model(
            DistanceMetric.EQUAL_COST,
            (x, y) -> false,
            List.of(oldTorch),
            Map.of(new Cell(1, 0), Set.of(OBSCURE_HEAVY)));
    var thin =
        model(
            DistanceMetric.EQUAL_COST,
            (x, y) -> false,
            List.of(oldTorch),
            Map.of(new Cell(1, 0), Set.of(OBSCURE_LIGHT)));
    var doused = model(DistanceMetric.EQUAL_COST, (x, y) -> false, List.of(), Map.of());

    assertThat(at(old, 3, 0)).isEqualTo(BRIGHT);
    assertThat(at(moved, 3, 0)).isEqualTo(DIM);
    assertThat(at(closed, 3, 0)).isEqualTo(LightResult.DARK);
    assertThat(at(heavy, 3, 0)).isEqualTo(LightResult.DARK);
    assertThat(at(thin, 3, 0)).isEqualTo(BRIGHT);
    assertThat(at(doused, 3, 0)).isEqualTo(LightResult.DARK);
  }

  @Test
  void strongLightWinsAndMagicalDarknessAndOverridesTakePrecedence() {
    var sunlight = new Emitter(space(0, 0), 5, 10, true, null);
    var magicalCell = new Cell(1, 0);
    var model =
        model(
            DistanceMetric.EQUAL_COST,
            (x, y) -> false,
            List.of(sunlight),
            Map.of(
                magicalCell,
                Set.of(LIGHT_BRIGHT, MAGICAL_DARKNESS),
                new Cell(0, 0),
                Set.of(LIGHT_DIM),
                new Cell(2, 0),
                Set.of(LIGHT_BRIGHT)));
    assertThat(at(model, 0, 0)).isEqualTo(new LightResult(LightLevel.BRIGHT, true));
    assertThat(at(model, 1, 0)).isEqualTo(LightResult.DARK);
    assertThat(at(model, 2, 0)).isEqualTo(BRIGHT);
    assertThat(model.lightAt(DARK, new LightSpot(DIM, false, magicalCell))).isEqualTo(DIM);
    assertThat(
            model.lightAt(
                new LightScene(LightLevel.DIM, false, 1),
                new LightSpot(null, false, new Cell(20, 0))))
        .isEqualTo(DIM);
  }

  @Test
  void directedLanternUsesTheSameConeShapeAsSpells() {
    var cone =
        new AreaShape.Cone(new AreaShape.Intersection(0, 0), new AreaShape.Intersection(2, 0), 20);
    var lantern = new Emitter(space(0, 0), 10, 20, false, cone);
    var model = model(DistanceMetric.EQUAL_COST, (x, y) -> false, List.of(lantern), Map.of());
    assertThat(at(model, 2, 0)).isEqualTo(BRIGHT);
    assertThat(at(model, 3, 0)).isEqualTo(DIM);
    assertThat(at(model, 0, 2)).isEqualTo(LightResult.DARK);
  }

  private static SourcesAndZonesLight model(
      DistanceMetric metric,
      Lattice.Cells blocksSight,
      List<Emitter> emitters,
      Map<Cell, Set<ZoneFlag>> zones) {
    return new SourcesAndZonesLight(
        metric, blocksSight, true, AreaShape.Coverage.HALF_ALL, emitters, zones);
  }

  private static LightResult at(LightModel model, int x, int y) {
    return model.lightAt(DARK, new LightSpot(null, false, new Cell(x, y)));
  }

  private static GridSpace space(int x, int y) {
    return new GridSpace(new Cell(x, y), 1);
  }
}
