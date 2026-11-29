package com.github.sbadolankaur.rpg.engine.hazard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-91: states, one firing for a repeated trigger, and the DM's triggers in version 1. */
class HazardInstanceTest {
  private static final UUID ID = new UUID(0, 7);
  private static final List<HazardEffect> EFFECTS = List.of(new HazardEffect.Damage("1d6", "fire"));

  private static HazardDefinition definition(boolean hidden, boolean resets) {
    return new HazardDefinition(
        "srd-5.1:plate", TriggerKind.STEP_ON, hidden, resets, false, EFFECTS);
  }

  @Test
  void aHiddenHazardStartsHiddenAndAVisibleOneDetected() {
    assertThat(HazardInstance.place(ID, definition(true, false)).state())
        .isEqualTo(HazardState.HIDDEN);
    assertThat(HazardInstance.place(ID, definition(false, false)).state())
        .isEqualTo(HazardState.DETECTED);
  }

  @Test
  void aTrapFiresOnceAndIsSpentOrReadyToReset() {
    var spent = definition(true, false);
    var firing = HazardInstance.place(ID, spent).trigger(spent, false);
    assertThat(firing.fired()).isTrue();
    assertThat(firing.instance().state()).isEqualTo(HazardState.SPENT);

    var resetting = definition(true, true);
    var ready = HazardInstance.place(ID, resetting).trigger(resetting, false);
    assertThat(ready.instance().state()).isEqualTo(HazardState.TRIGGERED);
  }

  @Test
  void aRepeatedTriggerEventOrASecondCreatureOnASpentTrapChangesNothing() {
    var def = definition(true, false);
    var instance = HazardInstance.place(ID, def);

    var replay = instance.trigger(def, true);
    assertThat(replay.fired()).isFalse();
    assertThat(replay.instance()).isEqualTo(instance);

    var spent = instance.trigger(def, false).instance();
    var second = spent.trigger(def, false);
    assertThat(second.fired()).isFalse();
    assertThat(second.instance().state()).isEqualTo(HazardState.SPENT);
  }

  @Test
  void aDisabledHazardDoesNotFireAndAFiredOneCannotBeDisabled() {
    var def = definition(true, true);
    var disabled = HazardInstance.place(ID, def).disable();
    assertThat(disabled.state()).isEqualTo(HazardState.DISABLED);
    assertThat(disabled.trigger(def, false).fired()).isFalse();

    var fired = HazardInstance.place(ID, def).trigger(def, false).instance();
    assertThat(fired.disable().state()).isEqualTo(HazardState.TRIGGERED);
  }

  @Test
  void detectingChangesOnlyAHiddenHazardAndStillLetsItFire() {
    var def = definition(true, false);
    var found = HazardInstance.place(ID, def).detect();
    assertThat(found.state()).isEqualTo(HazardState.DETECTED);
    assertThat(found.detect()).isEqualTo(found);
    assertThat(found.trigger(def, false).fired()).isTrue();
  }

  @Test
  void onlyATriggeredHazardCanBeResetAndTheDmChoosesWhetherItHidesAgain() {
    var def = definition(true, true);
    var fired = HazardInstance.place(ID, def).trigger(def, false).instance();
    assertThat(fired.reset(true).state()).isEqualTo(HazardState.HIDDEN);
    assertThat(fired.reset(false).state()).isEqualTo(HazardState.DETECTED);
    var spent = definition(true, false);
    var done = HazardInstance.place(ID, spent).trigger(spent, false).instance();
    assertThat(done.reset(true).state()).isEqualTo(HazardState.SPENT);
  }

  @Test
  void inVersionOneOnlyTheDmSetsAHazardOffWhateverItsTriggerKindIs() {
    var dm = new DmTriggers();
    var plate = definition(true, false);
    var needsConfirmation =
        new HazardDefinition("srd-5.1:chest", TriggerKind.ACTION, true, false, true, EFFECTS);
    var step = new TriggerEvent(new UUID(0, 1), TriggerKind.STEP_ON, new UUID(0, 9), false);
    var button = new TriggerEvent(new UUID(0, 2), TriggerKind.DM, null, true);

    assertThat(dm.sets(plate, step)).isFalse();
    assertThat(dm.sets(plate, button)).isTrue();
    assertThat(dm.sets(needsConfirmation, step)).isFalse();
    assertThat(dm.sets(needsConfirmation, button)).isTrue();
  }

  @Test
  void anIncompleteDefinitionOrInstanceIsRejected() {
    assertThatThrownBy(
            () -> new HazardDefinition("k", TriggerKind.DM, true, false, false, List.of()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new HazardDefinition(" ", TriggerKind.DM, true, false, false, EFFECTS))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new HazardDefinition("k", null, true, false, false, EFFECTS))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new HazardEffect.Save("dex", 0, HazardEffect.OnSuccess.NONE, List.of()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new HazardEffect.StartFall(-10))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
