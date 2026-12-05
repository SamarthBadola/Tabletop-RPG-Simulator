package com.github.sbadolankaur.rpg.engine.vision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.light.LightLevel;
import com.github.sbadolankaur.rpg.engine.light.LightResult;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import org.junit.jupiter.api.Test;

/** T-81: one case for each step of the fixed order, WE-H1, WE-H2 and RS-ENV-R1 to RS-ENV-R6. */
class SightResolverTest {
  private static final LightResult BRIGHT = new LightResult(LightLevel.BRIGHT, false);
  private static final LightResult DIM = new LightResult(LightLevel.DIM, false);
  private static final LightResult DARK = LightResult.DARK;

  private static SightState state(SightQuery query) {
    return SightResolver.stateOf(query);
  }

  private static SightQuery look(Senses viewer, int feet, LightResult light) {
    return SightQuery.of(viewer, feet, light, false);
  }

  @Test
  void theDmRulingForAPairIsReadFirst() {
    var wall = look(Senses.NORMAL, 10, BRIGHT).withoutLineOfSight();
    assertThat(state(wall)).isEqualTo(SightState.NOT_SEEN);
    assertThat(state(wall.ruledBy(SightState.SEEN))).isEqualTo(SightState.SEEN);
    assertThat(state(look(Senses.NORMAL, 10, BRIGHT).ruledBy(SightState.NOT_SEEN)))
        .isEqualTo(SightState.NOT_SEEN);
    assertThat(state(look(Senses.NORMAL, 10, BRIGHT).ruledBy(SightState.SEEN_OBSCURED)))
        .isEqualTo(SightState.SEEN_OBSCURED);
  }

  @Test
  void withoutALineOfSightNothingIsSeenNotEvenWithBlindsight() {
    var blindsight = Senses.NORMAL.withBlindsight(60);
    assertThat(state(look(Senses.NORMAL, 5, BRIGHT).withoutLineOfSight()))
        .isEqualTo(SightState.NOT_SEEN);
    assertThat(state(look(blindsight, 5, BRIGHT).withoutLineOfSight()))
        .isEqualTo(SightState.NOT_SEEN);
  }

  @Test
  void blindsightWorksInRangeEvenWhenBlindedInTheDarkAgainstAnInvisibleTarget() {
    var viewer = Senses.NORMAL.withBlindsight(10);
    var query = look(viewer, 10, DARK).blinded().invisibleTarget();
    assertThat(state(query)).isEqualTo(SightState.SEEN);
    assertThat(state(look(viewer, 15, DARK).blinded())).isEqualTo(SightState.NOT_SEEN);
  }

  @Test
  void tremorsenseNeedsTheDmToConfirmTheTargetAndAnInRangeTarget() {
    var viewer = Senses.NORMAL.withTremorsense(30);
    var dark = look(viewer, 20, DARK);
    assertThat(state(dark)).isEqualTo(SightState.NOT_SEEN);
    assertThat(SightResolver.locatedByTremor(dark)).isFalse();
    assertThat(SightResolver.locatedByTremor(dark.locatedByTremor().withoutLineOfSight())).isTrue();
    assertThat(state(dark.locatedByTremor())).isEqualTo(SightState.NOT_SEEN);
    assertThat(SightResolver.locatedByTremor(look(viewer, 35, DARK).locatedByTremor())).isFalse();
  }

  @Test
  void aBlindedViewerHasNoOtherSense() {
    assertThat(state(look(Senses.NORMAL, 5, BRIGHT).blinded())).isEqualTo(SightState.NOT_SEEN);
    assertThat(state(look(Senses.NORMAL.withDarkvision(60), 5, DIM).blinded()))
        .isEqualTo(SightState.NOT_SEEN);
  }

  @Test
  void anInvisibleTargetIsSeenOnlyWithTruesightInRange() {
    var invisible = look(Senses.NORMAL, 30, BRIGHT).invisibleTarget();
    assertThat(state(invisible)).isEqualTo(SightState.NOT_SEEN);
    var truesight = Senses.NORMAL.withTruesight(60);
    assertThat(state(look(truesight, 30, BRIGHT).invisibleTarget())).isEqualTo(SightState.SEEN);
    assertThat(state(look(truesight, 65, BRIGHT).invisibleTarget())).isEqualTo(SightState.NOT_SEEN);
  }

  @Test
  void obscurementFollowsTheLightOfTheTargetsCell() {
    assertThat(state(look(Senses.NORMAL, 30, BRIGHT))).isEqualTo(SightState.SEEN);
    assertThat(state(look(Senses.NORMAL, 30, DIM))).isEqualTo(SightState.SEEN_OBSCURED);
    assertThat(state(look(Senses.NORMAL, 30, DARK))).isEqualTo(SightState.NOT_SEEN);
  }

  @Test
  void darkvisionTurnsDarknessIntoDimLightWithinItsRangeOnly() {
    var viewer = Senses.NORMAL.withDarkvision(60);
    assertThat(state(look(viewer, 60, DARK))).isEqualTo(SightState.SEEN_OBSCURED);
    assertThat(state(look(viewer, 65, DARK))).isEqualTo(SightState.NOT_SEEN);
  }

  @Test
  void darkvisionDoesNotHelpAgainstFogOnlyAgainstDarkness() {
    var viewer = Senses.NORMAL.withDarkvision(60);
    var denseFog = look(viewer, 30, BRIGHT).inZone(Obscurement.HEAVY);
    var thinFog = look(viewer, 30, BRIGHT).inZone(Obscurement.LIGHT);
    assertThat(state(denseFog)).isEqualTo(SightState.NOT_SEEN);
    assertThat(state(thinFog)).isEqualTo(SightState.SEEN_OBSCURED);
    assertThat(state(look(viewer, 30, DARK).inZone(Obscurement.HEAVY)))
        .isEqualTo(SightState.NOT_SEEN);
  }

  @Test
  void aFogBankBetweenViewerAndTargetBlocksTheLineAsAWallDoes() {
    var query = look(Senses.NORMAL, 30, BRIGHT).withoutLineOfSight();
    assertThat(state(query)).isEqualTo(SightState.NOT_SEEN);
  }

  @Test
  void darkvisionSeesNothingInMagicalDarkness() {
    var viewer = Senses.NORMAL.withDarkvision(60);
    assertThat(state(SightQuery.of(viewer, 30, DARK, true))).isEqualTo(SightState.NOT_SEEN);
    assertThat(state(SightQuery.of(viewer, 30, DARK, false))).isEqualTo(SightState.SEEN_OBSCURED);
  }

  @Test
  void truesightSeesInMagicalDarknessAndTheInvisibleButNotThroughFog() {
    var viewer = Senses.NORMAL.withTruesight(120);
    assertThat(state(SightQuery.of(viewer, 30, DARK, true))).isEqualTo(SightState.SEEN);
    assertThat(state(SightQuery.of(viewer, 30, DARK, true).invisibleTarget()))
        .isEqualTo(SightState.SEEN);
    assertThat(state(SightQuery.of(viewer, 30, DARK, false).inZone(Obscurement.HEAVY)))
        .isEqualTo(SightState.NOT_SEEN);
  }

  @Test
  void aViewerInDarknessSeesACreatureInTorchlightButNotTheOtherWayRound() {
    assertThat(state(look(Senses.NORMAL, 20, BRIGHT))).isEqualTo(SightState.SEEN);
    assertThat(state(look(Senses.NORMAL, 20, DARK))).isEqualTo(SightState.NOT_SEEN);
  }

  @Test
  void theGuardWithATorchAndTheDwarfWithDarkvision() {
    var dwarf = Senses.NORMAL.withDarkvision(60);
    var guard = Senses.NORMAL;
    assertThat(state(look(dwarf, 50, BRIGHT))).isEqualTo(SightState.SEEN);
    assertThat(state(look(guard, 50, DARK))).isEqualTo(SightState.NOT_SEEN);
    assertThat(state(look(guard, 35, DIM))).isEqualTo(SightState.SEEN_OBSCURED);
  }

  @Test
  void theDwarfTheElfAndTheCultistInMagicalDarkness() {
    var dwarf = Senses.NORMAL.withDarkvision(60);
    var elf = Senses.NORMAL.withTruesight(120);
    var cultist = Senses.NORMAL;
    assertThat(state(SightQuery.of(dwarf, 30, DARK, true))).isEqualTo(SightState.NOT_SEEN);
    assertThat(state(SightQuery.of(elf, 30, DARK, true))).isEqualTo(SightState.SEEN);
    assertThat(state(SightQuery.of(cultist, 30, DARK, true))).isEqualTo(SightState.NOT_SEEN);
  }

  @Test
  void aSceneIsResolvedTheSameWayOnEveryCall() {
    var query = SightQuery.of(Senses.NORMAL.withDarkvision(60), 45, DARK, false);
    assertThat(state(query)).isEqualTo(state(query));
    assertThat(SightResolver.obscurementOf(query)).isEqualTo(Obscurement.LIGHT);
  }

  @Test
  void theResolverTakesOnlyTheQueryNoClockAndNoRandomSource() {
    for (Method method : SightResolver.class.getDeclaredMethods()) {
      if (Modifier.isPublic(method.getModifiers())) {
        assertThat(method.getParameterCount()).isEqualTo(1);
        assertThat(method.getParameterTypes()[0]).isEqualTo(SightQuery.class);
      }
    }
  }

  @Test
  void theCanSeePredicateIsTrueUnlessTheTargetIsNotSeen() {
    assertThat(SightState.SEEN.canSee()).isTrue();
    assertThat(SightState.SEEN_OBSCURED.canSee()).isTrue();
    assertThat(SightState.NOT_SEEN.canSee()).isFalse();
  }

  @Test
  void impossibleInputsAreRejected() {
    assertThatThrownBy(() -> look(Senses.NORMAL, -1, BRIGHT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> Senses.NORMAL.withDarkvision(-5))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
