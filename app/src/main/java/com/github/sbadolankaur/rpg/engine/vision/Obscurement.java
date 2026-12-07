package com.github.sbadolankaur.rpg.engine.vision;

public enum Obscurement {
  NONE,
  LIGHT,
  HEAVY;

  public Obscurement worse(Obscurement other) {
    return compareTo(other) >= 0 ? this : other;
  }
}
