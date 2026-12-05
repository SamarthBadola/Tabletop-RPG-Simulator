package com.github.sbadolankaur.rpg.engine.vision;

import com.github.sbadolankaur.rpg.engine.light.LightLevel;

/**
 * What a viewer can see of a target: one pure function with a fixed order (E-137, RS-ENV-015). It
 * takes no clock and no random source, so the same inputs give the same answer on every call.
 */
public final class SightResolver {
  private SightResolver() {}

  /**
   * The order: the DM's ruling for the pair, no line of sight, blindsight, blindness, an invisible
   * target, and last the obscurement of the target's cell.
   */
  public static SightState stateOf(SightQuery query) {
    if (query.dmOverride() != null) return query.dmOverride();
    if (!query.lineOfSight()) return SightState.NOT_SEEN;
    var senses = query.viewer();
    if (within(senses.blindsightFt(), query.distanceFt())) return SightState.SEEN;

    if (query.viewerBlinded()) return SightState.NOT_SEEN;
    boolean truesight = within(senses.truesightFt(), query.distanceFt());
    if (query.targetInvisible() && !truesight) return SightState.NOT_SEEN;
    return switch (obscurementOf(query)) {
      case HEAVY -> SightState.NOT_SEEN;
      case LIGHT -> SightState.SEEN_OBSCURED;
      case NONE -> SightState.SEEN;
    };
  }

  /**
   * How much the target's cell hides it from this viewer: the worse of what the light gives (after
   * darkvision and truesight) and what a zone flag gives (RS-ENV-009, RS-ENV-011, RS-ENV-013).
   * Darkvision does not work in magical darkness, and truesight does not see through fog.
   */
  public static Obscurement obscurementOf(SightQuery query) {
    var senses = query.viewer();
    LightLevel level = query.targetLight().level();
    boolean truesight = within(senses.truesightFt(), query.distanceFt());
    Obscurement fromLight =
        switch (level) {
          case BRIGHT -> Obscurement.NONE;
          case DIM -> Obscurement.LIGHT;
          case DARKNESS -> Obscurement.HEAVY;
        };
    if (truesight) {
      fromLight = Obscurement.NONE;
    } else if (level == LightLevel.DARKNESS
        && !query.magicalDarkness()
        && within(senses.darkvisionFt(), query.distanceFt())) {
      fromLight = Obscurement.LIGHT;
    }
    return fromLight.worse(query.zoneObscurement());
  }

  /** The DM confirms a shared surface. Tremorsense locates a creature without seeing it. */
  public static boolean locatedByTremor(SightQuery query) {
    return query.tremorLocated() && within(query.viewer().tremorsenseFt(), query.distanceFt());
  }

  private static boolean within(int rangeFt, int distanceFt) {
    return rangeFt > 0 && distanceFt <= rangeFt;
  }
}
