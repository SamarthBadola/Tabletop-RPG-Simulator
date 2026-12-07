package com.github.sbadolankaur.rpg.engine.hazard;

import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources;
import java.util.Set;

/**
 * Underwater combat (RS-ENV-047, T-92). The UNDERWATER flag is set by the DM on a zone, a cell or a
 * creature. Which weapons are unaffected comes from the item data, so this class reads two booleans
 * of the weapon and never a weapon name.
 */
public final class UnderwaterCombat {
  public static final String SOURCE_LABEL = "Underwater";

  private UnderwaterCombat() {}

  public enum Effect {
    NONE,
    DISADVANTAGE,
    AUTO_MISS
  }

  /**
   * The weapon of an attack, as its item data describes it. @param ranged whether it is a ranged
   * attack (a thrown spear counts) @param unaffected a dagger, javelin, shortsword, spear or
   * trident for melee, and a crossbow, net or javelin-thrown weapon for ranged @param
   * normalRangeFeet the normal range of a ranged weapon, 0 for melee
   */
  public record Weapon(boolean ranged, boolean unaffected, int normalRangeFeet) {
    public Weapon {
      if (normalRangeFeet < 0) throw new IllegalArgumentException("A range is not negative");
      if (ranged && normalRangeFeet == 0) {
        throw new IllegalArgumentException("A ranged weapon has a normal range");
      }
    }

    public static Weapon melee(boolean unaffected) {
      return new Weapon(false, unaffected, 0);
    }

    public static Weapon ranged(boolean unaffected, int normalRangeFeet) {
      return new Weapon(true, unaffected, normalRangeFeet);
    }
  }

  /**
   * The effect on one weapon attack.
   *
   * <p>A melee attack has disadvantage without a swimming speed, unless the weapon is unaffected. A
   * ranged attack misses automatically beyond normal range and otherwise has disadvantage unless
   * unaffected. Swimming speed does not help a ranged attack. @param distanceFeet the distance to
   * the target, or null when unknown (the DM rules)
   */
  public static Effect attack(
      boolean underwater, boolean attackerHasSwimSpeed, Weapon weapon, Integer distanceFeet) {
    if (!underwater) return Effect.NONE;
    if (!weapon.ranged()) {
      return attackerHasSwimSpeed || weapon.unaffected() ? Effect.NONE : Effect.DISADVANTAGE;
    }
    if (distanceFeet != null && distanceFeet > weapon.normalRangeFeet()) return Effect.AUTO_MISS;
    return weapon.unaffected() ? Effect.NONE : Effect.DISADVANTAGE;
  }

  /** The disadvantage as a named source for the d20 test, so it cancels with an advantage. */
  public static AdvantageSources.Source disadvantageSource() {
    return new AdvantageSources.Source(
        SOURCE_LABEL, RollMode.DISADVANTAGE, AdvantageSources.RollKind.ATTACK, null, Set.of());
  }

  /** Creatures and objects that are fully immersed have resistance to fire damage. */
  public static boolean fireResistance(boolean fullyImmersed) {
    return fullyImmersed;
  }
}
