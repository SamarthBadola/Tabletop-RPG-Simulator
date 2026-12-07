package com.github.sbadolankaur.rpg.engine.hazard;

import java.util.UUID;

/**
 * A hazard placed in a scene. Firing is idempotent for each trigger event (13.9): the application
 * keeps a log keyed by this instance and the event id, and tells the engine whether the event is
 * already in it.
 */
public record HazardInstance(UUID id, String definitionKey, HazardState state) {
  public HazardInstance {
    if (id == null || definitionKey == null || state == null) {
      throw new IllegalArgumentException("An instance needs an id, a definition and a state");
    }
  }

  public static HazardInstance place(UUID id, HazardDefinition definition) {
    return place(id, definition.key(), definition.hidden());
  }

  public static HazardInstance place(UUID id, String key, boolean hidden) {
    return new HazardInstance(id, key, hidden ? HazardState.HIDDEN : HazardState.DETECTED);
  }

  public record Firing(HazardInstance instance, boolean fired) {}

  /**
   * One trigger event. A hazard fires once: a repeated event id, a second creature on a spent trap
   * and a disabled hazard change nothing. After firing it is TRIGGERED if the data says it resets,
   * SPENT if not.
   */
  public Firing trigger(HazardDefinition definition, boolean eventAlreadyLogged) {
    return trigger(definition.resets(), eventAlreadyLogged);
  }

  public Firing trigger(boolean resets, boolean eventAlreadyLogged) {
    if (eventAlreadyLogged || !state.canFire()) return new Firing(this, false);
    var next = resets ? HazardState.TRIGGERED : HazardState.SPENT;
    return new Firing(with(next), true);
  }

  /** A creature finds the hazard. It is then detected for everyone (T-98). */
  public HazardInstance detect() {
    return state == HazardState.HIDDEN ? with(HazardState.DETECTED) : this;
  }

  /** The hazard is made safe. A hazard that has fired cannot be disabled. */
  public HazardInstance disable() {
    return state.canFire() ? with(HazardState.DISABLED) : this;
  }

  public HazardInstance reset(boolean hiddenAgain) {
    if (state != HazardState.TRIGGERED) return this;
    return with(hiddenAgain ? HazardState.HIDDEN : HazardState.DETECTED);
  }

  private HazardInstance with(HazardState next) {
    return new HazardInstance(id, definitionKey, next);
  }
}
