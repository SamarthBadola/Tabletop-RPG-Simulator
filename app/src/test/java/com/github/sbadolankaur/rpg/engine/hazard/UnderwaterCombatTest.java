package com.github.sbadolankaur.rpg.engine.hazard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.hazard.UnderwaterCombat.Effect;
import com.github.sbadolankaur.rpg.engine.hazard.UnderwaterCombat.Weapon;
import com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources;
import java.util.List;
import org.junit.jupiter.api.Test;

/** T-92: the UNDERWATER flag changes attack rolls by the weapon lists of the item data. */
class UnderwaterCombatTest {
  private static final Weapon LONGSWORD = Weapon.melee(false);
  private static final Weapon DAGGER = Weapon.melee(true);
  private static final Weapon LONGBOW = Weapon.ranged(false, 150);
  private static final Weapon CROSSBOW = Weapon.ranged(true, 80);
  private static final Weapon THROWN_SPEAR = Weapon.ranged(true, 20);

  @Test
  void outsideTheWaterNothingChanges() {
    assertThat(UnderwaterCombat.attack(false, false, LONGSWORD, null)).isEqualTo(Effect.NONE);
    assertThat(UnderwaterCombat.attack(false, false, LONGBOW, 400)).isEqualTo(Effect.NONE);
  }

  @Test
  void aMeleeAttackWithoutASwimSpeedHasDisadvantageUnlessTheWeaponIsOnTheList() {
    assertThat(UnderwaterCombat.attack(true, false, LONGSWORD, null))
        .isEqualTo(Effect.DISADVANTAGE);
    assertThat(UnderwaterCombat.attack(true, false, DAGGER, null)).isEqualTo(Effect.NONE);
  }

  @Test
  void aSwimSpeedRemovesTheMeleePenalty() {
    assertThat(UnderwaterCombat.attack(true, true, LONGSWORD, null)).isEqualTo(Effect.NONE);
  }

  @Test
  void aRangedAttackWithinNormalRangeHasDisadvantageUnlessTheWeaponIsOnTheList() {
    assertThat(UnderwaterCombat.attack(true, false, LONGBOW, 100)).isEqualTo(Effect.DISADVANTAGE);
    assertThat(UnderwaterCombat.attack(true, false, CROSSBOW, 60)).isEqualTo(Effect.NONE);
    assertThat(UnderwaterCombat.attack(true, false, THROWN_SPEAR, 15)).isEqualTo(Effect.NONE);
  }

  @Test
  void aRangedAttackBeyondNormalRangeAutomaticallyMissesWhateverTheWeapon() {
    assertThat(UnderwaterCombat.attack(true, false, LONGBOW, 151)).isEqualTo(Effect.AUTO_MISS);
    assertThat(UnderwaterCombat.attack(true, false, CROSSBOW, 81)).isEqualTo(Effect.AUTO_MISS);
    assertThat(UnderwaterCombat.attack(true, false, THROWN_SPEAR, 25)).isEqualTo(Effect.AUTO_MISS);
  }

  @Test
  void exactlyAtNormalRangeIsStillWithinIt() {
    assertThat(UnderwaterCombat.attack(true, false, LONGBOW, 150)).isEqualTo(Effect.DISADVANTAGE);
    assertThat(UnderwaterCombat.attack(true, false, CROSSBOW, 80)).isEqualTo(Effect.NONE);
  }

  @Test
  void aSwimSpeedDoesNotHelpARangedAttack() {
    assertThat(UnderwaterCombat.attack(true, true, LONGBOW, 100)).isEqualTo(Effect.DISADVANTAGE);
  }

  @Test
  void whenTheDistanceIsNotKnownTheRangeIsNotChecked() {
    assertThat(UnderwaterCombat.attack(true, false, LONGBOW, null)).isEqualTo(Effect.DISADVANTAGE);
    assertThat(UnderwaterCombat.attack(true, false, CROSSBOW, null)).isEqualTo(Effect.NONE);
  }

  @Test
  void theDisadvantageIsANamedSourceThatCancelsWithAnAdvantage() {
    var source = UnderwaterCombat.disadvantageSource();
    assertThat(source.label()).isEqualTo("Underwater");
    assertThat(source.mode()).isEqualTo(RollMode.DISADVANTAGE);
    assertThat(source.kind()).isEqualTo(AdvantageSources.RollKind.ATTACK);

    var alone = new AdvantageSources(List.of(), List.of(source.label()));
    var withHelp = new AdvantageSources(List.of("Help"), List.of(source.label()));
    assertThat(alone.mode()).isEqualTo(RollMode.DISADVANTAGE);
    assertThat(withHelp.mode()).isEqualTo(RollMode.NORMAL);
  }

  @Test
  void fullyImmersedCreaturesAndObjectsResistFire() {
    assertThat(UnderwaterCombat.fireResistance(true)).isTrue();
    assertThat(UnderwaterCombat.fireResistance(false)).isFalse();
  }

  @Test
  void aRangedWeaponNeedsARangeAndNoRangeIsNegative() {
    assertThatThrownBy(() -> Weapon.ranged(true, 0)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Weapon(false, false, -5))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
