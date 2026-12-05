package com.github.sbadolankaur.rpg.engine.light;

import static com.github.sbadolankaur.rpg.engine.grid.DistanceMetric.COST_PER_FOOT;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape;
import com.github.sbadolankaur.rpg.engine.grid.DistanceMetric;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Lattice;
import com.github.sbadolankaur.rpg.engine.grid.geometry.LineOfSight;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Derives light from ambient light and a snapshot of the map's sources and zones (RS-ENV-002). */
public final class SourcesAndZonesLight implements LightModel {
  private final DistanceMetric metric;
  private final Lattice.Cells terrain;
  private final boolean centers;
  private final AreaShape.Coverage coverage;
  private final List<Emitter> emitters;
  private final Map<Cell, Set<ZoneFlag>> zones;

  public SourcesAndZonesLight(
      DistanceMetric metric,
      Lattice.Cells terrain,
      boolean centers,
      AreaShape.Coverage coverage,
      List<Emitter> emitters,
      Map<Cell, Set<ZoneFlag>> zones) {
    this.metric = Objects.requireNonNull(metric);
    this.terrain = Objects.requireNonNull(terrain);
    this.centers = centers;
    this.coverage = Objects.requireNonNull(coverage);
    this.emitters = List.copyOf(emitters);
    var copy = new HashMap<Cell, Set<ZoneFlag>>();
    zones.forEach((cell, flags) -> copy.put(cell, Set.copyOf(flags)));
    this.zones = Map.copyOf(copy);
  }

  @Override
  public LightResult lightAt(LightScene scene, LightSpot spot) {
    if (spot.override() != null) return spot.override();
    if (spot.magicalDarkness()) return LightResult.DARK;
    Cell cell = spot.cell();
    if (cell == null) return scene.ambientLight();

    var flags = flagsAt(cell);
    // Spell overlap is settled by the spell effects before lighting is queried.
    if (flags.contains(ZoneFlag.MAGICAL_DARKNESS)) return LightResult.DARK;
    var light = scene.ambientLight();
    if (flags.contains(ZoneFlag.LIGHT_BRIGHT)) {
      light = light.best(new LightResult(LightLevel.BRIGHT, false));
    } else if (flags.contains(ZoneFlag.LIGHT_DIM)) {
      light = light.best(new LightResult(LightLevel.DIM, false));
    }
    if (light.level() == LightLevel.BRIGHT && light.sunlit()) return light;
    var target = new GridSpace(cell, 1);
    for (var emitter : emitters) light = light.best(emittedLight(emitter, target));
    return light;
  }

  public Set<ZoneFlag> flagsAt(Cell cell) {
    return zones.getOrDefault(cell, Set.of());
  }

  public boolean blocksSight(int column, int row) {
    return terrain.contains(column, row)
        || flagsAt(new Cell(column, row)).contains(ZoneFlag.OBSCURE_HEAVY);
  }

  private LightResult emittedLight(Emitter emitter, GridSpace target) {
    var cell = target.anchor();
    var anchor = emitter.anchor();
    var point = emitter.point();
    int distance =
        point == null
            ? metric.distance(
                gap(cell.column(), anchor.anchor().column(), anchor.lastColumn()),
                gap(cell.row(), anchor.anchor().row(), anchor.lastRow()))
            : metric.distance(
                Math.abs(2 * cell.column() + 1 - point.x()),
                Math.abs(2 * cell.row() + 1 - point.y()));
    long costPerFoot = point == null ? COST_PER_FOOT : 2L * COST_PER_FOOT;
    if (distance > costPerFoot * emitter.dimFeet()) return LightResult.DARK;
    if (emitter.cone() != null
        && !emitter.cone().contains(new AreaShape.Square(cell.column(), cell.row()), coverage))
      return LightResult.DARK;
    if (point == null
        ? !LineOfSight.exists(anchor, target, this::blocksSight, centers)
        : !visibleFromPoint(point, target)) return LightResult.DARK;
    var level = distance <= costPerFoot * emitter.brightFeet() ? LightLevel.BRIGHT : LightLevel.DIM;
    return new LightResult(level, emitter.sunlit());
  }

  private boolean visibleFromPoint(Lattice.Point point, GridSpace target) {
    Lattice.Cells blockers =
        (column, row) -> !target.contains(new Cell(column, row)) && blocksSight(column, row);
    if (centers) return !Lattice.blocked(point, Lattice.center(target), blockers);
    return Lattice.corners(target).stream().anyMatch(end -> !Lattice.blocked(point, end, blockers));
  }

  private static int gap(int coordinate, int first, int last) {
    return Math.max(0, Math.max(first - coordinate, coordinate - last));
  }

  /** The anchor space is resolved for this snapshot from the current creature, item or cell. */
  public record Emitter(
      GridSpace anchor,
      int brightFeet,
      int dimFeet,
      boolean sunlit,
      AreaShape.Cone cone,
      Lattice.Point point) {
    public Emitter(
        GridSpace anchor, int brightFeet, int dimFeet, boolean sunlit, AreaShape.Cone cone) {
      this(anchor, brightFeet, dimFeet, sunlit, cone, null);
    }

    public static Emitter atPoint(
        Lattice.Point point, int brightFeet, int dimFeet, boolean sunlit) {
      return new Emitter(null, brightFeet, dimFeet, sunlit, null, Objects.requireNonNull(point));
    }

    public Emitter {
      if ((anchor == null) == (point == null))
        throw new IllegalArgumentException("Expected one emitter origin");
      if (brightFeet < 0 || dimFeet < brightFeet || dimFeet == 0)
        throw new IllegalArgumentException("Expected a positive outer light radius");
    }
  }

  public enum ZoneFlag {
    MAGICAL_DARKNESS,
    OBSCURE_LIGHT,
    OBSCURE_HEAVY,
    LIGHT_BRIGHT,
    LIGHT_DIM,
    UNDERWATER
  }
}
