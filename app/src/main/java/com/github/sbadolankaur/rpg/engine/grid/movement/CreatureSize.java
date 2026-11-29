package com.github.sbadolankaur.rpg.engine.grid.movement;

/**
 * The size categories and the squares they occupy (RS-MOV-008, E-20). Tiny takes a whole square in
 * version 1, and a Gargantuan creature takes 4 by 4 squares, the smallest space the SRD allows.
 */
public enum CreatureSize {
  TINY("Tiny", 1),
  SMALL("Small", 1),
  MEDIUM("Medium", 1),
  LARGE("Large", 2),
  HUGE("Huge", 3),
  GARGANTUAN("Gargantuan", 4);

  private final String label;
  private final int footprint;

  CreatureSize(String label, int footprint) {
    this.label = label;
    this.footprint = footprint;
  }

  /** The side of the footprint in squares. */
  public int footprint() {
    return footprint;
  }

  /** The next size down, or null for Tiny. */
  public CreatureSize smaller() {
    return this == TINY ? null : values()[ordinal() - 1];
  }

  /** How many sizes apart two creatures are. */
  public int gap(CreatureSize other) {
    return Math.abs(ordinal() - other.ordinal());
  }

  /** The size of a content value such as "Large", ignoring case, or null. */
  public static CreatureSize ofLabel(String label) {
    for (var size : values()) {
      if (size.label.equalsIgnoreCase(label)) return size;
    }
    return null;
  }
}
