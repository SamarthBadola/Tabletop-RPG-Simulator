package com.github.sbadolankaur.rpg.engine.vision;

import com.github.sbadolankaur.rpg.engine.light.LightResult;

/**
 * Everything the sight resolver needs for one viewer and one target. In version 1 the DM or the map
 * supplies the facts about the pair; the resolver reads no clock and no random source.
 *
 * @param viewer the senses of the viewer
 * @param viewerBlinded whether the viewer is blinded
 * @param lineOfSight whether a line of sight exists (a fog bank that blocks lines makes it false)
 * @param distanceFt the distance to the target in the campaign's metric
 * @param tremorLocated whether the DM confirmed that tremorsense locates the target (RS-ENV-014)
 * @param targetInvisible whether the target is invisible
 * @param targetLight the light in the target's cell
 * @param magicalDarkness whether the target's cell is in a MAGICAL_DARKNESS zone
 * @param zoneObscurement the obscurement a zone flag gives the target's cell (fog, foliage)
 * @param dmOverride the DM's ruling for this pair, or null (RS-ENV-018)
 */
public record SightQuery(
    Senses viewer,
    boolean viewerBlinded,
    boolean lineOfSight,
    int distanceFt,
    boolean tremorLocated,
    boolean targetInvisible,
    LightResult targetLight,
    boolean magicalDarkness,
    Obscurement zoneObscurement,
    SightState dmOverride) {
  public SightQuery {
    if (viewer == null || targetLight == null || zoneObscurement == null) {
      throw new IllegalArgumentException("Senses, light and obscurement are required");
    }
    if (distanceFt < 0) throw new IllegalArgumentException("A distance is not negative");
  }

  /** A query with no special facts: clear line, nothing invisible, no zone, no override. */
  public static SightQuery of(
      Senses viewer, int distanceFt, LightResult targetLight, boolean magicalDarkness) {
    return new SightQuery(
        viewer,
        false,
        true,
        distanceFt,
        false,
        false,
        targetLight,
        magicalDarkness,
        Obscurement.NONE,
        null);
  }

  public SightQuery blinded() {
    return new SightQuery(
        viewer,
        true,
        lineOfSight,
        distanceFt,
        tremorLocated,
        targetInvisible,
        targetLight,
        magicalDarkness,
        zoneObscurement,
        dmOverride);
  }

  public SightQuery withoutLineOfSight() {
    return new SightQuery(
        viewer,
        viewerBlinded,
        false,
        distanceFt,
        tremorLocated,
        targetInvisible,
        targetLight,
        magicalDarkness,
        zoneObscurement,
        dmOverride);
  }

  public SightQuery invisibleTarget() {
    return new SightQuery(
        viewer,
        viewerBlinded,
        lineOfSight,
        distanceFt,
        tremorLocated,
        true,
        targetLight,
        magicalDarkness,
        zoneObscurement,
        dmOverride);
  }

  public SightQuery locatedByTremor() {
    return new SightQuery(
        viewer,
        viewerBlinded,
        lineOfSight,
        distanceFt,
        true,
        targetInvisible,
        targetLight,
        magicalDarkness,
        zoneObscurement,
        dmOverride);
  }

  public SightQuery inZone(Obscurement zone) {
    return new SightQuery(
        viewer,
        viewerBlinded,
        lineOfSight,
        distanceFt,
        tremorLocated,
        targetInvisible,
        targetLight,
        magicalDarkness,
        zone,
        dmOverride);
  }

  public SightQuery ruledBy(SightState ruling) {
    return new SightQuery(
        viewer,
        viewerBlinded,
        lineOfSight,
        distanceFt,
        tremorLocated,
        targetInvisible,
        targetLight,
        magicalDarkness,
        zoneObscurement,
        ruling);
  }
}
