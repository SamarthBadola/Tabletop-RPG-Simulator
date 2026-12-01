package com.github.sbadolankaur.rpg.engine.hazard;

/** The version 1 adapter: the DM triggers every hazard, whatever its trigger kind says. */
public final class DmTriggers implements HazardTrigger {
  @Override
  public boolean sets(HazardDefinition definition, TriggerEvent event) {
    return event.byDm();
  }
}
