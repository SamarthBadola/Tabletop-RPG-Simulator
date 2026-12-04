package com.github.sbadolankaur.rpg.engine.vision;

import com.github.sbadolankaur.rpg.engine.grid.DistanceMetric;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import com.github.sbadolankaur.rpg.engine.grid.geometry.LineOfSight;
import com.github.sbadolankaur.rpg.engine.light.LightResult;
import com.github.sbadolankaur.rpg.engine.light.LightScene;
import com.github.sbadolankaur.rpg.engine.light.LightSpot;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.ZoneFlag;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;

/** Memo for one immutable snapshot of the terrain, light and zones (RS-ENV-008, E-151). */
public final class GridSight {
  // The 30-creature reference workload has 900 ordered pairs. Cap the cache when
  // previews also ask about many intermediate squares on a large map.
  private static final int MAX_ENTRIES = 4096;

  private final LightScene scene;
  private final SourcesAndZonesLight lighting;
  private final DistanceMetric metric;
  private final boolean centers;
  private final Map<Footprints, PairGeometry> geometry = new HashMap<>();
  private final Map<LightSpot, LightResult> light = new HashMap<>();

  public GridSight(
      LightScene scene, SourcesAndZonesLight lighting, DistanceMetric metric, boolean centers) {
    this.scene = scene;
    this.lighting = lighting;
    this.metric = metric;
    this.centers = centers;
  }

  public boolean lineOfSight(GridSpace viewer, GridSpace target) {
    return pair(viewer, target).visible();
  }

  public LightResult lightAt(GridSpace target, LightResult override) {
    var spot = new LightSpot(override, false, target.anchor());
    var existing = light.get(spot);
    if (existing != null) return existing;
    var result = lighting.lightAt(scene, spot);
    if (light.size() < MAX_ENTRIES) light.put(spot, result);
    return result;
  }

  public SightQuery query(
      GridSpace viewer,
      GridSpace target,
      Senses senses,
      boolean blinded,
      boolean invisible,
      LightResult override) {
    var pair = pair(viewer, target);
    var flags = lighting.flagsAt(target.anchor());
    var obscured =
        flags.contains(ZoneFlag.OBSCURE_HEAVY)
            ? Obscurement.HEAVY
            : flags.contains(ZoneFlag.OBSCURE_LIGHT) ? Obscurement.LIGHT : Obscurement.NONE;
    return new SightQuery(
        senses,
        blinded,
        pair.visible(),
        pair.distanceFt(),
        false,
        invisible,
        lightAt(target, override),
        flags.contains(ZoneFlag.MAGICAL_DARKNESS),
        obscured,
        null);
  }

  private PairGeometry pair(GridSpace viewer, GridSpace target) {
    var key = new Footprints(viewer, target);
    var saved = geometry.get(key);
    if (saved != null) return saved;
    var result =
        new PairGeometry(
            LineOfSight.exists(viewer, target, lighting::blocksSight, centers),
            viewer.distanceFt(target, metric).setScale(0, RoundingMode.CEILING).intValueExact());
    if (geometry.size() < MAX_ENTRIES) geometry.put(key, result);
    return result;
  }

  private record Footprints(GridSpace viewer, GridSpace target) {}

  private record PairGeometry(boolean visible, int distanceFt) {}
}
