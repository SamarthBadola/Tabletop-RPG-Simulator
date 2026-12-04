package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import com.github.sbadolankaur.rpg.engine.light.LightLevel;
import com.github.sbadolankaur.rpg.engine.light.LightResult;
import com.github.sbadolankaur.rpg.engine.light.LightScene;
import com.github.sbadolankaur.rpg.engine.vision.GridSight;
import com.github.sbadolankaur.rpg.engine.vision.Obscurement;
import com.github.sbadolankaur.rpg.engine.vision.SightQuery;
import com.github.sbadolankaur.rpg.engine.vision.SightResolver;
import com.github.sbadolankaur.rpg.engine.vision.SightState;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class MappedSight {
  private static final String BLINDED = "srd-5.1:blinded";
  private static final String INVISIBLE = "srd-5.1:invisible";
  private static final String FRIGHTENED = "srd-5.1:frightened";
  private static final LightScene DEFAULT_LIGHT = new LightScene(LightLevel.BRIGHT, false, 0);

  private final LightScene scene;
  private final Map<UUID, Light> overrides;
  private final GridSight grid;

  MappedSight(Context context, LightScene scene, Map<UUID, Light> overrides) {
    this.scene = scene == null ? DEFAULT_LIGHT : scene;
    this.overrides = overrides;
    var metric = MappedEncounters.metric(context);
    boolean centers = MappedEncounters.centers(context);
    var lighting =
        SpellLighting.model(context, metric, context.mapSquareTraits()::blocksSight, centers);
    grid = new GridSight(this.scene, lighting, metric, centers);
  }

  SightState state(Creature viewer, Creature target, GridSpace targetSpace) {
    return SightResolver.stateOf(query(viewer, target, targetSpace));
  }

  SightState state(Creature viewer, Creature target) {
    return placed(viewer) && placed(target)
        ? state(viewer, target, space(target))
        : SightState.NOT_SEEN;
  }

  Obscurement obscurement(Creature viewer, Creature target) {
    return placed(viewer) && placed(target)
        ? SightResolver.obscurementOf(query(viewer, target, space(target)))
        : Obscurement.NONE;
  }

  boolean canSeeSquare(
      Creature viewer, com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell cell) {
    if (!placed(viewer)) return false;
    var query =
        grid.query(
            space(viewer),
            new GridSpace(cell, 1),
            viewer.senses(),
            viewer.conditions().contains(BLINDED),
            false,
            null);
    return SightResolver.stateOf(query) != SightState.NOT_SEEN;
  }

  boolean lineOfSight(Creature viewer, Creature target) {
    return placed(viewer) && placed(target) && lineOfSight(space(viewer), space(target));
  }

  private boolean lineOfSight(GridSpace viewer, GridSpace target) {
    return grid.lineOfSight(viewer, target);
  }

  private SightQuery query(Creature viewer, Creature target, GridSpace targetSpace) {
    var conditions = target.conditions();
    boolean invisible =
        conditions.contains(INVISIBLE)
            && !conditions.contains("srd-5.1:glowing")
            && !conditions.contains("srd-5.1:branded");
    return grid.query(
        space(viewer),
        targetSpace,
        viewer.senses(),
        viewer.conditions().contains(BLINDED),
        invisible,
        override(target));
  }

  private LightResult lightAt(Creature creature, GridSpace space) {
    return grid.lightAt(space, override(creature));
  }

  static boolean fearSourceInLine(Context context, Creature creature, boolean dmRuling) {
    if (!creature.conditions().contains(FRIGHTENED)) return false;
    if (context.geometry != EncounterGeometry.MAPPED || !placed(creature)) return dmRuling;

    var ruleSources = fearSources(creature);
    boolean unplacedSource = ruleSources.isEmpty();
    for (UUID source : ruleSources) {
      var entry = source == null ? null : context.entries.get(source);
      if (entry == null) unplacedSource = true;
      else if (Encounters.present(entry)) {
        if (entry.position() == null) unplacedSource = true;
        else if (context.sight().lineOfSight(creature, context.creature(source))) return true;
      }
    }
    return unplacedSource && dmRuling;
  }

  static java.util.List<UUID> fearSources(Creature creature) {
    return java.util.stream.Stream.concat(
            creature.vitals().effects().stream()
                .filter(effect -> FRIGHTENED.equals(effect.key()))
                .map(effect -> effect.spell() == null ? effect.source() : effect.spell().caster()),
            creature.entry().tactics().conditions().stream()
                .filter(condition -> FRIGHTENED.equals(condition.key()))
                .map(condition -> condition.source()))
        .distinct()
        .toList();
  }

  static boolean sunlightSensitivity(Context context, Creature creature) {
    var entry = creature.entry();
    if (entry.monster() == null
        || MonsterTraits.effects(context, entry, "sunlight_sensitivity").isEmpty()) return false;
    var state = entry.state();
    if (state.sunlightOverride() != null) return state.sunlightOverride();
    return state.inSunlight()
        || context.automaticSight()
            && placed(creature)
            && context.sight().lightAt(creature, space(creature)).sunlit();
  }

  private LightResult override(Creature creature) {
    var explicit = creature.entry().lightOverride();
    if (explicit != null)
      return new LightResult(explicit, scene.sunlit() && explicit != LightLevel.DARKNESS);
    UUID character = creature.entry().character();
    var override = character == null ? null : overrides.get(character);
    return override == null ? null : override.override(scene.sunlit());
  }

  private static boolean placed(Creature creature) {
    return creature.entry().position() != null;
  }

  private static GridSpace space(Creature creature) {
    return MappedEncounters.space(creature, creature.entry().position());
  }

  static Set<String> attackConditions(Context context, Creature creature) {
    var conditions = creature.conditions();
    if (!conditions.contains(BLINDED) || !context.automaticSight()) return conditions;
    // Automatic sight already accounts for blindness and the senses that can bypass it.
    var remaining = new HashSet<>(conditions);
    remaining.remove(BLINDED);
    return remaining;
  }
}
