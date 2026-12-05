package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.grid.DistanceMetric.FEET_PER_SQUARE;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;

import com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.Cast;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.persistence.SpellLightStore.Effect;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape;
import com.github.sbadolankaur.rpg.engine.grid.DistanceMetric;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Lattice;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Lattice.Point;
import com.github.sbadolankaur.rpg.engine.light.LightLevel;
import com.github.sbadolankaur.rpg.engine.light.LightScene;
import com.github.sbadolankaur.rpg.engine.light.LightSpot;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.Emitter;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.ZoneFlag;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class SpellLighting {
  private static final List<Cell> NEIGHBORS =
      List.of(new Cell(-1, 0), new Cell(0, -1), new Cell(1, 0), new Cell(0, 1));
  private static final LightScene DARK = new LightScene(LightLevel.DARKNESS, false, 0);

  private SpellLighting() {}

  static boolean create(
      Context context, Cast cast, SpellDefinition spell, int slot, Map<?, ?> data) {
    if (!context.observesSpellLight()) return false;
    UUID item = cast.zoneItemId();
    UUID map = item == null ? context.table.mapId() : null;
    Point point = item == null ? context.lightPoint : null;
    if (item == null && (map == null || point == null)) return false;
    var caster = context.creature(cast.actor()).entry();
    UUID owner = caster.character() == null ? caster.id() : caster.character();
    long duration =
        spell.concentration()
            ? SpellFocus.durationSeconds(spell, slot)
            : Math.multiplyExact(
                (long)
                    CombatSpellcasting.formula(
                        context,
                        "Light duration",
                        cast.actor(),
                        SpellDefinition.text(spell.section("duration"), "amount"),
                        Map.of()),
                number(spell.section("duration"), "seconds"));
    var emits = object(data.get("emits"));
    int darkness = data.containsKey("flags") ? number(spell.section("area"), "size") : 0;
    Integer dispels =
        data.containsKey("dispelsOppositeThroughLevel")
            ? number(data, "dispelsOppositeThroughLevel")
            : null;
    var applied =
        new Effect(
            context.spellEffectSource(),
            owner,
            item,
            map,
            point,
            spell.key(),
            slot,
            number(emits, "bright_ft"),
            number(emits, "dim_ft"),
            darkness,
            Boolean.TRUE.equals(emits.get("sunlight")),
            dispels,
            Math.addExact(context.seconds, duration));
    if (Boolean.TRUE.equals(data.get("replacesPrevious"))) {
      for (var prior : List.copyOf(context.spellLights())) {
        if (prior.casterId().equals(owner) && prior.spellKey().equals(spell.key()))
          context.removeSpellLight(prior.id());
      }
    }
    context.addSpellLight(applied);
    var event = new java.util.LinkedHashMap<String, Object>();
    event.put("spellKey", spell.key());
    event.put("spellInstance", applied.id());
    if (item != null) event.put("zoneItemId", item);
    else event.put("targetPoint", cast.targetPoint());
    context.dm("SpellLightCreated", event);
    checkOverlap(context, applied.id());
    return true;
  }

  static SourcesAndZonesLight model(
      Context context, DistanceMetric metric, Lattice.Cells wall, boolean centers) {
    var emitters = new ArrayList<>(ItemLighting.emitters(context));
    var flags = new HashMap<Cell, Set<ZoneFlag>>();
    if (context.automaticSight()) {
      for (var mark : context.mapSquareTraits().markings().values()) {
        switch (mark.fog()) {
          case THIN -> flags.put(mark.cell(), java.util.EnumSet.of(ZoneFlag.OBSCURE_LIGHT));
          case DENSE -> flags.put(mark.cell(), java.util.EnumSet.of(ZoneFlag.OBSCURE_HEAVY));
          case NONE -> {}
        }
      }
    }
    for (var zone : locations(context)) {
      if (zone.effect().darkFeet() == 0) emitters.add(zone.emitter());
      else
        for (var cell : darkness(context, zone))
          flags
              .computeIfAbsent(cell, ignored -> java.util.EnumSet.noneOf(ZoneFlag.class))
              .add(ZoneFlag.MAGICAL_DARKNESS);
    }
    return new SourcesAndZonesLight(
        metric, wall, centers, AreaShape.Coverage.HALF_ALL, emitters, flags);
  }

  static void checkOverlap(Context context, UUID cast) {
    if (context.table.mapId() == null || context.spellLights().size() < 2) return;
    var locations = locations(context);
    for (var dark : locations) {
      if (dark.effect().darkFeet() == 0) continue;
      Set<Cell> area = null;
      for (var light : locations) {
        if (light.effect().darkFeet() > 0
            || (cast != null
                && !cast.equals(dark.effect().id())
                && !cast.equals(light.effect().id()))) continue;
        if (!context.spellLights().contains(dark.effect())
            || !context.spellLights().contains(light.effect())) continue;
        boolean endsDark = dispels(light.effect(), dark.effect());
        boolean endsLight = dispels(dark.effect(), light.effect());
        if ((!endsDark && !endsLight) || !couldOverlap(dark, light)) continue;
        if (area == null) area = darkness(context, dark);
        var bright =
            new SourcesAndZonesLight(
                MappedEncounters.metric(context),
                context.mapSquareTraits()::blocksSight,
                MappedEncounters.centers(context),
                AreaShape.Coverage.HALF_ALL,
                List.of(light.emitter()),
                Map.of());
        if (area.stream()
            .noneMatch(
                cell ->
                    bright.lightAt(DARK, new LightSpot(null, false, cell)).level()
                        != LightLevel.DARKNESS)) continue;
        if (endsDark) dispel(context, dark.effect());
        if (endsLight) dispel(context, light.effect());
      }
    }
  }

  private static boolean dispels(Effect source, Effect target) {
    return source.dispelThroughLevel() != null && source.dispelThroughLevel() >= target.slot();
  }

  private static void dispel(Context context, Effect effect) {
    for (var entry : List.copyOf(context.entries.values())) {
      if (context.creature(entry.id()).vitals().effects().stream()
          .anyMatch(marker -> SpellFocus.isMarker(marker) && effect.id().equals(marker.source()))) {
        SpellFocus.end(context, entry.id(), "DISPELLED");
        break;
      }
    }
    context.removeSpellLight(effect.id());
    context.dm(
        "SpellLightDispelled", Map.of("spellInstance", effect.id(), "spellKey", effect.spellKey()));
  }

  private static boolean couldOverlap(Location dark, Location light) {
    int radius =
        dark.effect().darkFeet()
            + light.effect().dimFeet()
            + light.footprintRadius()
            + FEET_PER_SQUARE;
    return inside(dark.origin(), light.origin().x(), light.origin().y(), radius);
  }

  private static List<Location> locations(Context context) {
    UUID map = context.table.mapId();
    if (map == null || !context.observesSpellLight()) return List.of();
    var effects = context.spellLights();
    if (effects.isEmpty()) return List.of();
    var itemIds = new HashSet<UUID>();
    for (var aura : effects) if (aura.itemId() != null) itemIds.add(aura.itemId());
    var positions = new HashMap<UUID, GridSpace>();
    if (!itemIds.isEmpty()) {
      for (var entry : context.entries.values()) {
        if (!entry.present() || entry.character() == null || entry.position() == null) continue;
        var creature = context.creature(entry.id());
        for (var stack : context.inventory(creature)) {
          if (itemIds.contains(stack.id()))
            positions.put(stack.id(), MappedEncounters.space(creature, entry.position()));
        }
      }
      for (var ground : context.mappedGroundItems()) {
        if (itemIds.contains(ground.item().id()) && context.terrain().contains(ground.position()))
          positions.put(ground.item().id(), new GridSpace(ground.position(), 1));
      }
    }
    var result = new ArrayList<Location>();
    for (var effect : effects) {
      if (map.equals(effect.mapId())) result.add(new Location(effect, effect.point(), null));
      else if (positions.containsKey(effect.itemId())) {
        var anchor = positions.get(effect.itemId());
        result.add(new Location(effect, Lattice.center(anchor), anchor));
      }
    }
    return result;
  }

  private static Set<Cell> darkness(Context context, Location zone) {
    var origin = zone.origin();
    var reached = new HashSet<Cell>();
    var queue = new ArrayDeque<Cell>();
    for (int y = (origin.y() - 1) >> 1; y <= origin.y() >> 1; y++) {
      for (int x = (origin.x() - 1) >> 1; x <= origin.x() >> 1; x++) {
        addCell(context, zone, new Cell(x, y), reached, queue);
      }
    }
    while (!queue.isEmpty()) {
      var cell = queue.removeFirst();
      for (var neighbor : NEIGHBORS)
        addCell(
            context,
            zone,
            new Cell(cell.column() + neighbor.column(), cell.row() + neighbor.row()),
            reached,
            queue);
    }
    return reached;
  }

  private static void addCell(
      Context context, Location zone, Cell cell, Set<Cell> reached, ArrayDeque<Cell> queue) {
    if (context.terrain().contains(cell)
        && !context.mapSquareTraits().blocksSight(cell.column(), cell.row())
        && inside(
            zone.origin(), 2 * cell.column() + 1, 2 * cell.row() + 1, zone.effect().darkFeet())
        && reached.add(cell)) queue.addLast(cell);
  }

  private static boolean inside(Point origin, int x, int y, int radiusFeet) {
    long dx = (x - origin.x()) * (long) FEET_PER_SQUARE;
    long dy = (y - origin.y()) * (long) FEET_PER_SQUARE;
    return dx * dx + dy * dy <= 4L * radiusFeet * radiusFeet;
  }

  private record Location(Effect effect, Point origin, GridSpace anchor) {
    Emitter emitter() {
      return anchor == null
          ? Emitter.atPoint(origin, effect.brightFeet(), effect.dimFeet(), effect.sunlit())
          : new Emitter(anchor, effect.brightFeet(), effect.dimFeet(), effect.sunlit(), null);
    }

    int footprintRadius() {
      return anchor == null ? 0 : FEET_PER_SQUARE * anchor.span();
    }
  }
}
