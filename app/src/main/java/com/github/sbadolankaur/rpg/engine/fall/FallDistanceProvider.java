package com.github.sbadolankaur.rpg.engine.fall;

/**
 * Where the distance of a fall comes from (RS-ENV-037). The caller rounds the answer, so an adapter
 * returns the raw whole number of feet and never rounds itself.
 */
public interface FallDistanceProvider {
  int distanceFeet(FallRequest request);
}
