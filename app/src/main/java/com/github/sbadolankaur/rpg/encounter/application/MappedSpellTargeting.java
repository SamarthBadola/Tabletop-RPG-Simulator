package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.invalid;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.Cast;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape.Coverage;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape.Intersection;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape.Square;
import com.github.sbadolankaur.rpg.engine.grid.CostGrid;
import com.github.sbadolankaur.rpg.engine.grid.DistanceMetric;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import com.github.sbadolankaur.rpg.engine.grid.geometry.CoverCalculator;
import com.github.sbadolankaur.rpg.engine.grid.geometry.CoverCalculator.Assessment;
import com.github.sbadolankaur.rpg.engine.grid.geometry.CoverCalculator.CellCover;
import com.github.sbadolankaur.rpg.engine.grid.geometry.CoverCalculator.Source;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Lattice;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Lattice.Point;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

final class MappedSpellTargeting {
  private MappedSpellTargeting() {}

  static Cast resolve(Context context, Cast request, SpellDefinition spell) {
    boolean mapped = context.geometry == EncounterGeometry.MAPPED;
    context.geometry.validateSpellOverrides(
        !request.targetDistanceFeet().isEmpty(), !request.targetCover().isEmpty());
    SpellZoneTargets.validate(context, request, spell);
    if ((!mapped || request.zoneItemId() != null) && !request.targetCoverOverride().isEmpty())
      throw invalid("targetCoverOverride", "INCORRECT");
    if (request.zoneItemId() != null) return request;
    if (!mapped || !spell.area()) {
      if (request.targetPoint() != null) throw invalid("targetPoint", "INCORRECT");
      if (request.directionPoint() != null) throw invalid("directionPoint", "INCORRECT");
      if (request.cubeCorner() != null) throw invalid("cubeCorner", "INCORRECT");
    }
    if (!mapped) return request;
    if (request.nearbyHostile()) throw invalid("nearbyHostile", "INCORRECT");
    var caster = context.creature(request.actor());
    boolean threatened = MappedEncounters.threatened(context, caster);
    return spell.area()
        ? area(context, caster, request, spell, threatened)
        : direct(context, caster, request, spell, threatened);
  }

  private static Cast direct(
      Context context, Creature caster, Cast request, SpellDefinition spell, boolean threatened) {
    var distances = new TreeMap<UUID, Integer>();
    var covers = new TreeMap<UUID, Assessment>();
    if (!request.targetIds().containsAll(request.targetCoverOverride().keySet())
        || request.targetCoverOverride().containsKey(caster.entry().id()))
      throw invalid("targetCoverOverride", "INCORRECT");
    for (UUID id : request.targetIds()) {
      if (id.equals(caster.entry().id())) continue;
      var target = context.creature(id);
      int range = MappedEncounters.distance(context, caster, target);
      if (range > spell.rangeFeet()) throw new CampaignException(Code.TARGET_OUT_OF_RANGE);
      Cover override = request.targetCoverOverride().get(id);
      var cover =
          override == null
              ? MappedEncounters.assessCover(context, caster, target)
              : new Assessment(override, Source.DM_OVERRIDE);
      if (cover.degree() == Cover.TOTAL) throw new CampaignException(Code.CAST_NO_CLEAR_PATH);
      distances.put(id, range);
      covers.put(id, cover);
    }
    return request.geometry(request.targetIds(), distances, covers, threatened);
  }

  private static Cast area(
      Context context, Creature caster, Cast request, SpellDefinition spell, boolean threatened) {
    if (!request.targetIds().isEmpty()) throw invalid("targetIds", "INCORRECT");
    if (caster.entry().position() == null) throw invalid("targetPoint", "INCORRECT");
    var terrain = context.terrain();
    var choice = spell.section("area");
    String kind = text(choice, "shape");
    int size = number(choice, "size");
    var origin = intersection(terrain, request.targetPoint(), "targetPoint");
    boolean directional = kind.equals("cone") || kind.equals("line");
    if (!directional && request.directionPoint() != null)
      throw invalid("directionPoint", "INCORRECT");
    if (!kind.equals("cube") && request.cubeCorner() != null)
      throw invalid("cubeCorner", "INCORRECT");
    var direction =
        directional ? intersection(terrain, request.directionPoint(), "directionPoint") : null;
    if (origin.equals(direction)) throw invalid("directionPoint", "INCORRECT");
    var corner =
        kind.equals("cube") ? intersection(terrain, request.cubeCorner(), "cubeCorner") : null;
    var casterSpace = MappedEncounters.space(caster, caster.entry().position());
    boolean fromSelf = spell.rangeFeet() == 0;
    if (fromSelf && !boundary(casterSpace, origin)) throw invalid("targetPoint", "INCORRECT");
    CellCover walls = MappedEncounters.terrainCover(context);
    if (!fromSelf) {
      requireInRange(context, casterSpace, origin, spell.rangeFeet());
      var near = nearSide(casterSpace, origin, walls);
      direction = translate(direction, origin, near);
      corner = translate(corner, origin, near);
      origin = near;
    }
    var shape =
        switch (kind) {
          case "sphere", "cylinder" -> new AreaShape.Sphere(origin, size);
          case "cone" -> new AreaShape.Cone(origin, direction, size);
          case "line" ->
              new AreaShape.Line(
                  origin,
                  direction,
                  size,
                  choice.containsKey("width")
                      ? number(choice, "width")
                      : DistanceMetric.FEET_PER_SQUARE);
          case "cube" -> cube(casterSpace, origin, corner, size, fromSelf);
          default -> throw invalid("targetPoint", "INCORRECT");
        };
    context.preflight(List.of("areaCoverageRule"));
    var coverage = Coverage.valueOf(context.setting("areaCoverageRule", String.class));
    var cells = affectedCells(terrain, shape, coverage, walls);
    if (spell.zoneAnchor() == SpellDefinition.ZoneAnchor.POINT_OR_ITEM) {
      if (!request.targetCoverOverride().isEmpty())
        throw invalid("targetCoverOverride", "INCORRECT");
      context.lightPoint = point(origin);
      context.result("areaCells", cells);
      return request.geometry(List.of(), Map.of(), Map.of(), threatened);
    }
    var originPoint = point(origin);
    var eligible =
        context.entries.values().stream()
            .filter(Encounters::present)
            .filter(entry -> entry.position() != null)
            .filter(entry -> !fromSelf || !entry.id().equals(caster.entry().id()))
            .sorted(Encounters.ORDER)
            .map(entry -> context.creature(entry.id()))
            .filter(target -> target.vitals().health().state() != State.DEAD)
            .filter(
                target ->
                    MappedEncounters.space(target, target.entry().position()).cells().stream()
                        .anyMatch(cells::contains))
            .toList();
    var targets = eligible.stream().map(target -> target.entry().id()).toList();
    if (!targets.containsAll(request.targetCoverOverride().keySet()))
      throw invalid("targetCoverOverride", "INCORRECT");
    var covers = new TreeMap<UUID, Assessment>();
    for (var target : eligible) {
      UUID id = target.entry().id();
      Cover override = request.targetCoverOverride().get(id);
      var position = MappedEncounters.space(target, target.entry().position());
      var cover =
          override == null
              ? CoverCalculator.assessFromOrigin(
                  originPoint, position, walls, MappedEncounters.occupants(context, id))
              : new Assessment(override, Source.DM_OVERRIDE);
      covers.put(id, cover);
    }
    context.result("areaCells", cells);
    return request.geometry(targets, Map.of(), covers, threatened);
  }

  private static LinkedHashSet<Cell> affectedCells(
      CostGrid terrain, AreaShape shape, Coverage coverage, CellCover walls) {
    var result = new LinkedHashSet<Cell>();
    Point origin = point(shape.origin());
    for (int row = 0; row < terrain.height(); row++) {
      for (int column = 0; column < terrain.width(); column++) {
        if (!shape.contains(new Square(column, row), coverage)) continue;
        var cell = new Cell(column, row);
        if (walls.cover(column, row) != Cover.TOTAL
            && CoverCalculator.lineOfEffect(origin, cell, walls)) result.add(cell);
      }
    }
    return result;
  }

  private static AreaShape.Cube cube(
      GridSpace caster, Intersection origin, Intersection corner, int side, boolean fromSelf) {
    try {
      var cube = new AreaShape.Cube(origin, corner, side);
      if (fromSelf && !sharedEdge(caster, corner, side)) throw invalid("cubeCorner", "INCORRECT");
      return cube;
    } catch (IllegalArgumentException malformed) {
      throw invalid("cubeCorner", "INCORRECT");
    }
  }

  private static boolean sharedEdge(GridSpace caster, Intersection corner, int side) {
    int scale = DistanceMetric.FEET_PER_SQUARE;
    int left = 2 * scale * caster.anchor().column();
    int top = 2 * scale * caster.anchor().row();
    int right = 2 * scale * (caster.lastColumn() + 1);
    int bottom = 2 * scale * (caster.lastRow() + 1);
    int x = scale * corner.x();
    int y = scale * corner.y();
    long endX = x + 2L * side;
    long endY = y + 2L * side;
    return (x == right || endX == left) && y <= top && endY >= bottom
        || (y == bottom || endY == top) && x <= left && endX >= right;
  }

  private static boolean boundary(GridSpace caster, Intersection origin) {
    int left = 2 * caster.anchor().column();
    int top = 2 * caster.anchor().row();
    int right = 2 * (caster.lastColumn() + 1);
    int bottom = 2 * (caster.lastRow() + 1);
    int x = origin.x();
    int y = origin.y();
    return left <= x
        && x <= right
        && top <= y
        && y <= bottom
        && (x == left || x == right || y == top || y == bottom);
  }

  private static void requireInRange(
      Context context, GridSpace caster, Intersection origin, int feet) {
    var metric = MappedEncounters.metric(context);
    int units =
        caster.cells().stream()
            .mapToInt(
                cell ->
                    metric.distance(
                        Math.abs(2 * cell.column() + 1 - origin.x()),
                        Math.abs(2 * cell.row() + 1 - origin.y())))
            .min()
            .orElseThrow();
    if (units > 2L * feet * DistanceMetric.COST_PER_FOOT)
      throw new CampaignException(Code.TARGET_OUT_OF_RANGE);
  }

  /** An obstructed point falls on the nearest clear intersection towards the caster. */
  private static Intersection nearSide(GridSpace caster, Intersection chosen, CellCover cover) {
    Point wanted = point(chosen);
    var corners = Lattice.corners(caster);
    Lattice.Cells blockers =
        (x, y) -> !caster.contains(new Cell(x, y)) && cover.cover(x, y) == Cover.TOTAL;
    if (corners.stream().anyMatch(corner -> !Lattice.blocked(corner, wanted, blockers)))
      return chosen;
    Point start =
        corners.stream()
            .min(
                Comparator.comparingInt(
                    corner -> square(corner.x() - wanted.x()) + square(corner.y() - wanted.y())))
            .orElseThrow();
    int dx = (start.x() - wanted.x()) / 2;
    int dy = (start.y() - wanted.y()) / 2;
    int steps = Math.max(Math.abs(dx), Math.abs(dy));
    for (int step = 1; step < steps; step++) {
      var candidate =
          new Point(
              wanted.x() + 2 * Math.floorDiv(dx * step + steps / 2, steps),
              wanted.y() + 2 * Math.floorDiv(dy * step + steps / 2, steps));
      if (!Lattice.blocked(start, candidate, blockers))
        return new Intersection(candidate.x(), candidate.y());
    }
    return new Intersection(start.x(), start.y());
  }

  private static int square(int number) {
    return number * number;
  }

  private static Intersection translate(Intersection end, Intersection from, Intersection to) {
    return end == null
        ? null
        : new Intersection(end.x() + to.x() - from.x(), end.y() + to.y() - from.y());
  }

  private static Point point(Intersection intersection) {
    return new Point(intersection.x(), intersection.y());
  }

  private static Intersection intersection(CostGrid terrain, String raw, String field) {
    if (raw == null) throw invalid(field, "REQUIRED");
    String[] parts = raw.split(",", -1);
    if (parts.length != 2) throw invalid(field, "INCORRECT");
    try {
      int x = Integer.parseInt(parts[0].strip());
      int y = Integer.parseInt(parts[1].strip());
      if (x < 0 || x > terrain.width() || y < 0 || y > terrain.height())
        throw invalid(field, "INCORRECT");
      return new Intersection(2 * x, 2 * y);
    } catch (IllegalArgumentException malformed) {
      throw invalid(field, "INCORRECT");
    }
  }
}
