package com.github.sbadolankaur.rpg.engine.dice;

@FunctionalInterface
public interface RandomSource {
  int nextInt(int bound);
}
