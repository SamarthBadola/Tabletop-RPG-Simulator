package com.github.sbadolankaur.rpg.engine.spell;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SpellBookTest {
  private static final SpellBook.Entry DETECT = new SpellBook.Entry("detect-magic", 1);
  private static final SpellBook.Entry AID = new SpellBook.Entry("aid", 2);
  private static final SpellBook.Entry FIREBALL = new SpellBook.Entry("fireball", 3);

  @Test
  void preparesFromBookOncePerCompletedLongRestAndChargesOnlyChosenSpells() {
    var slots = new SlotPool(Map.of(1, 4, 2, 3), Map.of(2, 3));
    var plan =
        SpellBook.prepare(
            List.of(AID, DETECT),
            Set.of(DETECT.key(), AID.key()),
            Set.of(),
            2,
            slots,
            28_800L,
            null,
            false);
    assertThat(plan).isEqualTo(new SpellBook.Preparation(List.of(AID.key(), DETECT.key()), 180));
    assertThatThrownBy(
            () ->
                SpellBook.prepare(List.of(), Set.of(), Set.of(), 2, slots, 28_800L, 28_800L, false))
        .isInstanceOf(SpellBook.Rejected.class);
    assertThat(
            SpellBook.prepare(
                    List.of(DETECT),
                    Set.of(DETECT.key()),
                    Set.of(),
                    2,
                    slots,
                    57_600L,
                    28_800L,
                    true)
                .seconds())
        .isZero();
  }

  @Test
  void alwaysPreparedDoesNotUseLimitAndDoesNotHaveToBeSelected() {
    var slots = new SlotPool(Map.of(1, 3, 2, 2), Map.of());
    var plan =
        SpellBook.prepare(
            List.of(AID, DETECT),
            Set.of(DETECT.key()),
            Set.of(AID.key()),
            1,
            slots,
            28_800L,
            null,
            false);
    assertThat(plan.spellKeys()).containsExactly(DETECT.key());
    assertThat(plan.seconds()).isEqualTo(60);
  }

  @Test
  void refusesCantripsUnknownSpellsAndSpellsAboveSlotCapacity() {
    var slots = new SlotPool(Map.of(1, 4, 2, 3), Map.of());
    assertThatThrownBy(
            () ->
                SpellBook.prepare(
                    List.of(FIREBALL),
                    Set.of(FIREBALL.key()),
                    Set.of(),
                    3,
                    slots,
                    28_800L,
                    null,
                    false))
        .isInstanceOfSatisfying(
            SpellBook.Rejected.class,
            error -> assertThat(error.reason()).isEqualTo(SpellBook.Refusal.INCORRECT));
    for (var spell : List.of(DETECT, new SpellBook.Entry("light", 0))) {
      assertThatThrownBy(
              () ->
                  SpellBook.prepare(
                      List.of(spell), Set.of("light"), Set.of(), 3, slots, 28_800L, null, false))
          .isInstanceOfSatisfying(
              SpellBook.Rejected.class,
              error -> assertThat(error.reason()).isEqualTo(SpellBook.Refusal.INCORRECT));
    }
  }

  @Test
  void fifthLevelWizardCanPrepareEightSpellsAndCannotPrepareNine() {
    var choices =
        java.util.stream.IntStream.rangeClosed(1, 9)
            .mapToObj(index -> new SpellBook.Entry("test:spell-" + index, index % 3 + 1))
            .toList();
    var eligible =
        choices.stream().map(SpellBook.Entry::key).collect(java.util.stream.Collectors.toSet());
    var slots = new SlotPool(Map.of(1, 4, 2, 3, 3, 2), Map.of());
    var prepared =
        SpellBook.prepare(choices.subList(0, 8), eligible, Set.of(), 8, slots, 28_800L, null, true);
    assertThat(prepared.spellKeys()).hasSize(8);
    assertThat(prepared.seconds()).isZero();
    assertThatThrownBy(
            () -> SpellBook.prepare(choices, eligible, Set.of(), 8, slots, 28_800L, null, false))
        .isInstanceOfSatisfying(
            SpellBook.Rejected.class,
            error -> assertThat(error.reason()).isEqualTo(SpellBook.Refusal.OUT_OF_RANGE));
  }

  @Test
  void ritualUsesCastingTimePlusTenMinutesAndInterruptionPreventsItsEffects() {
    assertThat(SpellBook.ritual(true, true, 3_600, false))
        .isEqualTo(new SpellBook.Ritual(4_200, true));
    assertThat(SpellBook.ritual(true, true, 6, true)).isEqualTo(new SpellBook.Ritual(606, false));
    assertThatThrownBy(() -> SpellBook.ritual(false, true, 6, false))
        .isInstanceOf(SpellBook.Rejected.class);
    assertThatThrownBy(() -> SpellBook.ritual(true, false, 6, false))
        .isInstanceOf(SpellBook.Rejected.class);
  }
}
