package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.grid.DistanceMetric;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import com.github.sbadolankaur.rpg.engine.grid.geometry.LineOfSight;
import com.github.sbadolankaur.rpg.engine.light.LightLevel;
import com.github.sbadolankaur.rpg.engine.light.LightResult;
import com.github.sbadolankaur.rpg.engine.light.LightScene;
import com.github.sbadolankaur.rpg.engine.light.LightSpot;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.ZoneFlag;
import com.github.sbadolankaur.rpg.engine.vision.Obscurement;
import com.github.sbadolankaur.rpg.engine.vision.SightQuery;
import com.github.sbadolankaur.rpg.engine.vision.SightResolver;
import com.github.sbadolankaur.rpg.engine.vision.SightState;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

final class MappedSight {
  private static final String BLINDED = "srd-5.1:blinded";
  private static final String INVISIBLE = "srd-5.1:invisible";
  private static final LightScene DEFAULT_LIGHT = new LightScene(LightLevel.BRIGHT, false, 0);

  private final LightScene scene;
  private final Map<UUID, Light> overrides;
  private final SourcesAndZonesLight lighting;
  private final DistanceMetric metric;
  private final boolean centers;

  MappedSight(Context context, LightScene scene, Map<UUID, Light> overrides) {
    this.scene = scene == null ? DEFAULT_LIGHT : scene;
    this.overrides = overrides;
    metric = MappedEncounters.metric(context);
    centers = MappedEncounters.centers(context);
    lighting =
        SpellLighting.model(context, metric, context.mapSquareTraits()::blocksSight, centers);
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

  boolean lineOfSight(Creature viewer, Creature target) {
    return placed(viewer) && placed(target) && lineOfSight(space(viewer), space(target));
  }

  private boolean lineOfSight(GridSpace viewer, GridSpace target) {
    return LineOfSight.exists(viewer, target, lighting::blocksSight, centers);
  }

  private SightQuery query(Creature viewer, Creature target, GridSpace targetSpace) {
    var viewerSpace = space(viewer);
    int feet =
        viewerSpace
            .distanceFt(targetSpace, metric)
            .setScale(0, RoundingMode.CEILING)
            .intValueExact();
    var flags = lighting.flagsAt(targetSpace.anchor());
    var obscured =
        flags.contains(ZoneFlag.OBSCURE_HEAVY)
            ? Obscurement.HEAVY
            : flags.contains(ZoneFlag.OBSCURE_LIGHT) ? Obscurement.LIGHT : Obscurement.NONE;
    var conditions = target.conditions();
    boolean invisible =
        conditions.contains(INVISIBLE)
            && !conditions.contains("srd-5.1:glowing")
            && !conditions.contains("srd-5.1:branded");
    return new SightQuery(
        viewer.senses(),
        viewer.conditions().contains(BLINDED),
        lineOfSight(viewerSpace, targetSpace),
        feet,
        false,
        invisible,
        lightAt(target, targetSpace),
        flags.contains(ZoneFlag.MAGICAL_DARKNESS),
        obscured,
        null);
  }

  private LightResult lightAt(Creature creature, GridSpace space) {
    return lighting.lightAt(scene, new LightSpot(override(creature), false, space.anchor()));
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
