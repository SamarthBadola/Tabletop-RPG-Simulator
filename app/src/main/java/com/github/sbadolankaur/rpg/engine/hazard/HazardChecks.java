package com.github.sbadolankaur.rpg.engine.hazard;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Detecting and disabling a hazard (RS-ENV-050, T-92). A check meets a DC when its total is at
 * least the DC. The engine compares with the DCs of the data and records the result as a hazard
 * state. A found hazard is found for every player at the table (RS-ENV-R32). Whether a trap is
 * magic is the DM's call in version 1, so it is an input and not a field of the data.
 */
public final class HazardChecks {
  public static final String PERCEPTION = "perception";
  public static final String ARCANA = "arcana";

  private HazardChecks() {}

  /** NOT_ALLOWED: the check cannot work on this hazard. NOT_NEEDED: there is nothing to do. */
  public enum Outcome {
    NOT_ALLOWED,
    NOT_NEEDED,
    SUCCESS,
    FAILURE
  }

  /** The result of one attempt. {@code margin} is the total minus the DC, for the DM to use. */
  public record Attempt(Outcome outcome, int margin, HazardInstance instance) {}

  /** A creature and its passive Perception, as the view of the scene builds it. */
  public record Observer(UUID creature, int passivePerception) {}

  /**
   * An active search. Wisdom (Perception) works on any hazard that can be found, the check the data
   * names works too, and Intelligence (Arcana) works only on a magic trap. All use the same DC.
   */
  public static Attempt detect(
      HazardDefinition definition,
      HazardInstance instance,
      String check,
      int total,
      boolean magicTrap) {
    var dc = definition.detection();
    if (dc == null) return new Attempt(Outcome.NOT_ALLOWED, 0, instance);
    boolean allowed =
        check.equals(PERCEPTION) || check.equals(dc.check()) || (magicTrap && check.equals(ARCANA));
    if (!allowed) return new Attempt(Outcome.NOT_ALLOWED, 0, instance);
    if (instance.state() != HazardState.HIDDEN) {
      return new Attempt(Outcome.NOT_NEEDED, 0, instance);
    }
    int margin = total - dc.dc();
    return margin >= 0
        ? new Attempt(Outcome.SUCCESS, margin, instance.detect())
        : new Attempt(Outcome.FAILURE, margin, instance);
  }

  /**
   * Who might notice a hidden hazard in passing: the creatures whose passive Perception meets the
   * detection DC, in the order given. This is offered to the DM at the start of a scene or when a
   * creature enters the area. Nothing is detected until the DM accepts it.
   */
  public static List<UUID> passiveNoticing(
      HazardDefinition definition, HazardInstance instance, List<Observer> observers) {
    var dc = definition.detection();
    if (dc == null || instance.state() != HazardState.HIDDEN) return List.of();
    var noticing = new ArrayList<UUID>();
    for (var observer : observers) {
      if (observer.passivePerception() >= dc.dc()) noticing.add(observer.creature());
    }
    return List.copyOf(noticing);
  }

  /** Detect magic shows a magic trap. It shows nothing else. */
  public static HazardInstance detectMagic(HazardInstance instance, boolean magicTrap) {
    return magicTrap ? instance.detect() : instance;
  }

  /**
   * An attempt to make the hazard safe with the check the data names, or with Intelligence (Arcana)
   * on a magic trap. The DM decides what a bad failure costs, so the margin is returned.
   */
  public static Attempt disable(
      HazardDefinition definition,
      HazardInstance instance,
      String check,
      int total,
      boolean magicTrap) {
    var dc = definition.disabling();
    if (dc == null) return new Attempt(Outcome.NOT_ALLOWED, 0, instance);
    boolean allowed = check.equals(dc.check()) || (magicTrap && check.equals(ARCANA));
    if (!allowed) return new Attempt(Outcome.NOT_ALLOWED, 0, instance);
    return resolve(dc, instance, total);
  }

  /** Dispel magic can disable a magic trap with the DC of its data. */
  public static Attempt dispelMagic(
      HazardDefinition definition, HazardInstance instance, boolean magicTrap, int total) {
    var dc = definition.disabling();
    if (dc == null || !magicTrap) return new Attempt(Outcome.NOT_ALLOWED, 0, instance);
    return resolve(dc, instance, total);
  }

  private static Attempt resolve(HazardCheck dc, HazardInstance instance, int total) {
    if (!instance.state().canFire()) return new Attempt(Outcome.NOT_NEEDED, 0, instance);
    int margin = total - dc.dc();
    return margin >= 0
        ? new Attempt(Outcome.SUCCESS, margin, instance.disable())
        : new Attempt(Outcome.FAILURE, margin, instance);
  }
}
