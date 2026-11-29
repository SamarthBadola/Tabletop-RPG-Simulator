package com.github.sbadolankaur.rpg.engine.fall;

class DmEnteredFallDistanceTest extends FallDistanceProviderContractTest {
  @Override
  FallDistanceProvider providerFor(int feet) {
    return new DmEnteredFallDistance();
  }
}
