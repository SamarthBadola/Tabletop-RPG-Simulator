package com.github.sbadolankaur.rpg.engine.hazard;

/** What sets a hazard off (RS-ENV-044). In version 1 the DM triggers every hazard. */
public enum TriggerKind {
  STEP_ON,
  ENTER_AREA,
  START_TURN_IN_AREA,
  ACTION,
  DM
}
