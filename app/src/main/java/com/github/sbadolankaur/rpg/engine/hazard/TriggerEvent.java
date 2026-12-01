package com.github.sbadolankaur.rpg.engine.hazard;

import java.util.UUID;

/** Something that could set a hazard off: a step, an action, a turn start, or the DM's button. */
public record TriggerEvent(UUID id, TriggerKind kind, UUID creature, boolean byDm) {
  public TriggerEvent {
    if (id == null || kind == null) throw new IllegalArgumentException("An event needs an id");
  }
}
