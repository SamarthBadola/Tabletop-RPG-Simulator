package com.github.sbadolankaur.rpg.engine.kernel;

public enum Ability {
  STR,
  DEX,
  CON,
  INT,
  WIS,
  CHA;

  public String statKey() {
    return switch (this) {
      case STR -> "ability:strength";
      case DEX -> "ability:dexterity";
      case CON -> "ability:constitution";
      case INT -> "ability:intelligence";
      case WIS -> "ability:wisdom";
      case CHA -> "ability:charisma";
    };
  }
}
