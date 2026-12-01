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

  /** What the water does to one attack roll. */
  public enum Effect {
    NONE,
    DISADVANTAGE,
    AUTO_MISS
  }

  /**
   * The weapon of an attack, as its item data describes it.
   *
   * @param ranged whether the attack is a ranged weapon attack (a thrown spear counts as ranged)
   * @param unaffected a dagger, javelin, shortsword, spear or trident for a melee attack, and a
   *     crossbow, a net or a weapon thrown like a javelin for a ranged attack
   * @param normalRangeFeet the normal range of a ranged weapon, and 0 for a melee weapon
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
   * <p>A melee attack has disadvantage when the attacker has no swimming speed, unless the weapon
   * is unaffected. A ranged attack automatically misses a target beyond the weapon's normal range,
   * and within it has disadvantage unless the weapon is unaffected. Swimming speed does not help a
   * ranged attack.
   *
   * @param distanceFeet the distance to the target, or null when it is not known (the DM rules)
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
