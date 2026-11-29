package com.github.sbadolankaur.rpg.engine.hazard;

/**
 * The port that decides whether an event sets a hazard off (13.9). Version 1 has one adapter, the
 * DM's. Version 1.5 adds a step listener that runs STEP_ON and ENTER_AREA by itself.
 */
public interface HazardTrigger {
  boolean sets(HazardDefinition definition, TriggerEvent event);
}
