package com.github.sbadolankaur.rpg.engine.fall;

/** The states of a fall (RS-ENV-036). LANDED and CANCELLED are final. */
public enum FallState {
  PENDING,
  DESCENDING,
  LANDED,
  CANCELLED;

  public boolean isFinal() {
    return this == LANDED || this == CANCELLED;
  }
}
