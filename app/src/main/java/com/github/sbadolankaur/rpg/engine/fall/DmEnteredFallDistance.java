package com.github.sbadolankaur.rpg.engine.fall;

/** The adapter of versions 1 and 1.5: the DM types the distance when the fall starts. */
public final class DmEnteredFallDistance implements FallDistanceProvider {
  @Override
  public int distanceFeet(FallRequest request) {
    return request.enteredFeet();
  }
}
