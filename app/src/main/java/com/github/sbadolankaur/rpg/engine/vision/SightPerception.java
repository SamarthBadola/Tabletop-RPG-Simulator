package com.github.sbadolankaur.rpg.engine.vision;

/**
 * Wisdom (Perception) checks that rely on sight (RS-ENV-017, E-136). Disadvantage, and 5 less on a
 * passive score, apply only when the perceived cell is lightly obscured; with no target the
 * viewer's own cell counts. Other checks are untouched.
 */
public final class SightPerception {
  public static final int PASSIVE_REDUCTION = 5;

  private SightPerception() {}

  public enum DmModifier {
    NONE,
    ADD,
    REMOVE
  }

  public record Modifier(boolean disadvantage, int passiveReduction) {
    public static final Modifier NONE = new Modifier(false, 0);
  }

  /** The cell that counts: the perceived thing's, or the viewer's own with no target. */
  public static Obscurement cellOf(Obscurement perceivedCell, Obscurement viewerCell) {
    return perceivedCell != null ? perceivedCell : viewerCell;
  }

  public static Modifier of(Obscurement cell, boolean reliesOnSight, DmModifier dm) {
    boolean byRule = reliesOnSight && cell == Obscurement.LIGHT;
    boolean applies =
        switch (dm) {
          case ADD -> true;
          case REMOVE -> false;
          case NONE -> byRule;
        };
    return applies ? new Modifier(true, PASSIVE_REDUCTION) : Modifier.NONE;
  }

  public static int passive(int passiveScore, Modifier modifier) {
    return passiveScore - modifier.passiveReduction();
  }
}
