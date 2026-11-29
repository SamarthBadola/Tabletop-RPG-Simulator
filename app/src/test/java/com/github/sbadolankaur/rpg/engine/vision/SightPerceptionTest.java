package com.github.sbadolankaur.rpg.engine.vision;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.vision.SightPerception.DmModifier;
import com.github.sbadolankaur.rpg.engine.vision.SightPerception.Modifier;
import org.junit.jupiter.api.Test;

/** T-82 and RS-ENV-R7. */
class SightPerceptionTest {
  private static final Modifier APPLIES = new Modifier(true, 5);

  @Test
  void aLightlyObscuredCellGivesDisadvantageAndFiveLessOnAPassiveScore() {
    var modifier = SightPerception.of(Obscurement.LIGHT, true, DmModifier.NONE);

    assertThat(modifier).isEqualTo(APPLIES);
    assertThat(SightPerception.passive(14, modifier)).isEqualTo(9);
  }

  @Test
  void aBrightOrHeavilyObscuredCellIsNotTouchedByThisRule() {
    assertThat(SightPerception.of(Obscurement.NONE, true, DmModifier.NONE))
        .isEqualTo(Modifier.NONE);
    assertThat(SightPerception.of(Obscurement.HEAVY, true, DmModifier.NONE))
        .isEqualTo(Modifier.NONE);
    assertThat(SightPerception.passive(14, Modifier.NONE)).isEqualTo(14);
  }

  @Test
  void aCheckThatDoesNotRelyOnSightIsNotTouched() {
    assertThat(SightPerception.of(Obscurement.LIGHT, false, DmModifier.NONE))
        .isEqualTo(Modifier.NONE);
  }

  @Test
  void theCellOfTheThingPerceivedCountsAndTheViewersOwnCellWhenThereIsNoTarget() {
    assertThat(SightPerception.cellOf(Obscurement.LIGHT, Obscurement.NONE))
        .isEqualTo(Obscurement.LIGHT);
    assertThat(SightPerception.cellOf(Obscurement.NONE, Obscurement.LIGHT))
        .isEqualTo(Obscurement.NONE);
    assertThat(SightPerception.cellOf(null, Obscurement.LIGHT)).isEqualTo(Obscurement.LIGHT);
  }

  @Test
  void aViewerInALitCellSearchingForAHiddenCreatureInADimCell() {
    var cell = SightPerception.cellOf(Obscurement.LIGHT, Obscurement.NONE);
    var modifier = SightPerception.of(cell, true, DmModifier.NONE);

    assertThat(modifier.disadvantage()).isTrue();
    assertThat(SightPerception.passive(12, modifier)).isEqualTo(7);
  }

  @Test
  void theDmCanAddOrRemoveTheModifierOnAnyCheck() {
    assertThat(SightPerception.of(Obscurement.NONE, true, DmModifier.ADD)).isEqualTo(APPLIES);
    assertThat(SightPerception.of(Obscurement.NONE, false, DmModifier.ADD)).isEqualTo(APPLIES);
    assertThat(SightPerception.of(Obscurement.LIGHT, true, DmModifier.REMOVE))
        .isEqualTo(Modifier.NONE);
  }
}
