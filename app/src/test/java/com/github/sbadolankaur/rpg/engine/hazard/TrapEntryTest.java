package com.github.sbadolankaur.rpg.engine.hazard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.monster.LairActions;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-91 and WE-H8: a complex trap is a TRAP entry that leaves the order when its data says. */
class TrapEntryTest {
  private static final UUID ID = new UUID(0, 5);
  private static final List<HazardEffect> HIT =
      List.of(new HazardEffect.Damage("10d10", "bludgeoning"));

  private static TrapEntry sphere() {
    return TrapEntry.join(
        ID,
        "srd-5.1:rolling-sphere",
        14,
        3,
        List.of(
            new TrapAction("Roll", HIT, false),
            new TrapAction("Roll", HIT, false),
            new TrapAction("Stop", List.of(), true)));
  }

  @Test
  void itJoinsWithOneD20AndTheBonusOfItsData() {
    assertThat(sphere().count()).isEqualTo(17);
    assertThat(sphere().finished()).isFalse();
    assertThatThrownBy(
            () -> TrapEntry.join(ID, "k", 21, 0, List.of(new TrapAction("a", HIT, true))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void itIsNotACombatantAndLosesEveryTieLikeALairEntry() {
    var slots =
        List.of(
            new LairActions.Slot("goblin", 17, false),
            sphere().slot(),
            new LairActions.Slot("anna", 20, false));

    var order = LairActions.order(slots);

    assertThat(order.get(0).id()).isEqualTo("anna");
    assertThat(order.get(1).id()).isEqualTo("goblin");
    assertThat(order.get(2).id()).isEqualTo(ID.toString());
    assertThat(order.get(2).lair()).isTrue();
  }

  @Test
  void itRunsTheActionsOfItsScriptOneForEachTurnAndThenLeaves() {
    var entry = sphere();
    var first = entry.takeTurn();
    var second = first.entry().takeTurn();
    var third = second.entry().takeTurn();

    assertThat(first.action().name()).isEqualTo("Roll");
    assertThat(first.entry().finished()).isFalse();
    assertThat(second.entry().finished()).isFalse();
    assertThat(third.action().name()).isEqualTo("Stop");
    assertThat(third.entry().finished()).isTrue();
    assertThat(entry.finished()).isFalse();
  }

  @Test
  void anActionThatSaysItIsLastEndsTheTrapEarly() {
    var entry =
        TrapEntry.join(
            ID,
            "k",
            10,
            0,
            List.of(new TrapAction("Crush", HIT, true), new TrapAction("Never", HIT, false)));

    assertThat(entry.takeTurn().entry().finished()).isTrue();
  }

  @Test
  void aFinishedTrapDoesNothingMore() {
    var done = sphere().takeTurn().entry().takeTurn().entry().takeTurn().entry();
    var turn = done.takeTurn();

    assertThat(turn.action()).isNull();
    assertThat(turn.entry()).isEqualTo(done);
  }

  @Test
  void aTrapNeedsAScript() {
    assertThatThrownBy(() -> TrapEntry.join(ID, "k", 10, 0, List.of()))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
