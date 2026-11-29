package com.github.sbadolankaur.rpg.engine.vision;

/**
 * Wisdom (Perception) checks that rely on sight (RS-ENV-017, E-136). Disadvantage, and 5 less on a
 * passive score, apply only when the cell of the thing perceived is lightly obscured. With no
 * specific target the viewer's own cell counts. Other checks are not touched.
 */
public final class SightPerception {
  public static final int PASSIVE_REDUCTION = 5;

  private SightPerception() {}

  /** The DM can add the modifier to any check or remove it from one. */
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
