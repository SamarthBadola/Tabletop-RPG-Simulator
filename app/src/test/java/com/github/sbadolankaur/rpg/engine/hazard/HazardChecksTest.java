package com.github.sbadolankaur.rpg.engine.hazard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.hazard.HazardChecks.Observer;
import com.github.sbadolankaur.rpg.engine.hazard.HazardChecks.Outcome;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-92: detection and disabling against the DCs of the data (RS-ENV-050, RS-ENV-R32). */
class HazardChecksTest {
  private static final UUID ID = new UUID(0, 3);
  private static final List<HazardEffect> EFFECTS =
      List.of(new HazardEffect.Damage("2d10", "piercing"));

  private static HazardDefinition needleTrap() {
    return new HazardDefinition(
        "srd-5.1:poison-needle",
        TriggerKind.ACTION,
        true,
        false,
        false,
        EFFECTS,
        new HazardCheck("investigation", 15),
        new HazardCheck("dex", 15));
  }

  private static HazardInstance hidden() {
    return HazardInstance.place(ID, needleTrap());
  }

  @Test
  void aPerceptionCheckMeetingTheDetectionDcDetectsTheHazardForEveryone() {
    var found = HazardChecks.detect(needleTrap(), hidden(), "perception", 15, false);

    assertThat(found.outcome()).isEqualTo(Outcome.SUCCESS);
    assertThat(found.margin()).isEqualTo(0);
    assertThat(found.instance().state()).isEqualTo(HazardState.DETECTED);
  }

  @Test
  void aCheckBelowTheDcFindsNothingAndTheHazardStaysHidden() {
    var missed = HazardChecks.detect(needleTrap(), hidden(), "perception", 14, false);

    assertThat(missed.outcome()).isEqualTo(Outcome.FAILURE);
    assertThat(missed.margin()).isEqualTo(-1);
    assertThat(missed.instance().state()).isEqualTo(HazardState.HIDDEN);
  }

  @Test
  void theCheckNamedByTheDataDetectsToo() {
    var found = HazardChecks.detect(needleTrap(), hidden(), "investigation", 18, false);

    assertThat(found.outcome()).isEqualTo(Outcome.SUCCESS);
    assertThat(found.margin()).isEqualTo(3);
  }

  @Test
  void arcanaDetectsOnlyAMagicTrapWithTheSameDc() {
    assertThat(HazardChecks.detect(needleTrap(), hidden(), "arcana", 20, false).outcome())
        .isEqualTo(Outcome.NOT_ALLOWED);
    var found = HazardChecks.detect(needleTrap(), hidden(), "arcana", 15, true);
    assertThat(found.outcome()).isEqualTo(Outcome.SUCCESS);
    assertThat(found.instance().state()).isEqualTo(HazardState.DETECTED);
  }

  @Test
  void aHazardWithNoDetectionDataCannotBeSearchedFor() {
    var visible =
        new HazardDefinition("srd-5.1:fire", TriggerKind.ENTER_AREA, false, true, false, EFFECTS);
    var instance = HazardInstance.place(ID, visible);

    assertThat(HazardChecks.detect(visible, instance, "perception", 30, false).outcome())
        .isEqualTo(Outcome.NOT_ALLOWED);
    assertThat(HazardChecks.passiveNoticing(visible, instance, List.of(new Observer(ID, 30))))
        .isEqualTo(List.of());
  }

  @Test
  void aHazardThatIsAlreadyFoundNeedsNoSearch() {
    var known = hidden().detect();
    var result = HazardChecks.detect(needleTrap(), known, "perception", 20, false);

    assertThat(result.outcome()).isEqualTo(Outcome.NOT_NEEDED);
    assertThat(result.instance()).isEqualTo(known);
  }

  @Test
  void passivePerceptionIsComparedWithTheSameDcAndOfferedToTheDm() {
    var anna = new UUID(0, 11);
    var boris = new UUID(0, 12);
    var clara = new UUID(0, 13);
    var observers =
        List.of(new Observer(anna, 14), new Observer(boris, 15), new Observer(clara, 17));

    var offered = HazardChecks.passiveNoticing(needleTrap(), hidden(), observers);

    assertThat(offered).isEqualTo(List.of(boris, clara));
    assertThat(HazardChecks.passiveNoticing(needleTrap(), hidden().detect(), observers))
        .isEqualTo(List.of());
  }

  @Test
  void detectMagicShowsAMagicTrapAndNothingElse() {
    assertThat(HazardChecks.detectMagic(hidden(), true).state()).isEqualTo(HazardState.DETECTED);
    assertThat(HazardChecks.detectMagic(hidden(), false).state()).isEqualTo(HazardState.HIDDEN);
  }

  @Test
  void theCheckNamedForDisablingMeetingItsDcMakesTheHazardSafe() {
    var def = needleTrap();
    var done = HazardChecks.disable(def, hidden().detect(), "dex", 16, false);

    assertThat(done.outcome()).isEqualTo(Outcome.SUCCESS);
    assertThat(done.margin()).isEqualTo(1);
    assertThat(done.instance().state()).isEqualTo(HazardState.DISABLED);
    assertThat(done.instance().trigger(def, false).fired()).isFalse();
  }

  @Test
  void aFailedAttemptChangesNothingAndReportsTheMarginForTheDm() {
    var attempt = HazardChecks.disable(needleTrap(), hidden().detect(), "dex", 9, false);

    assertThat(attempt.outcome()).isEqualTo(Outcome.FAILURE);
    assertThat(attempt.margin()).isEqualTo(-6);
    assertThat(attempt.instance().state()).isEqualTo(HazardState.DETECTED);
  }

  @Test
  void aCheckThatTheDataDoesNotNameCannotDisableItExceptArcanaOnAMagicTrap() {
    var found = hidden().detect();
    assertThat(HazardChecks.disable(needleTrap(), found, "athletics", 25, false).outcome())
        .isEqualTo(Outcome.NOT_ALLOWED);
    assertThat(HazardChecks.disable(needleTrap(), found, "arcana", 25, false).outcome())
        .isEqualTo(Outcome.NOT_ALLOWED);
    var magic = HazardChecks.disable(needleTrap(), found, "arcana", 15, true);
    assertThat(magic.outcome()).isEqualTo(Outcome.SUCCESS);
    assertThat(magic.instance().state()).isEqualTo(HazardState.DISABLED);
  }

  @Test
  void dispelMagicDisablesAMagicTrapWithTheDcOfItsData() {
    var found = hidden().detect();
    assertThat(HazardChecks.dispelMagic(needleTrap(), found, false, 30).outcome())
        .isEqualTo(Outcome.NOT_ALLOWED);
    assertThat(HazardChecks.dispelMagic(needleTrap(), found, true, 14).outcome())
        .isEqualTo(Outcome.FAILURE);
    var done = HazardChecks.dispelMagic(needleTrap(), found, true, 15);
    assertThat(done.outcome()).isEqualTo(Outcome.SUCCESS);
    assertThat(done.instance().state()).isEqualTo(HazardState.DISABLED);
  }

  @Test
  void aHazardThatHasFiredOrIsDisabledNeedsNoDisabling() {
    var def = needleTrap();
    var spent = hidden().trigger(def, false).instance();
    assertThat(HazardChecks.disable(def, spent, "dex", 30, false).outcome())
        .isEqualTo(Outcome.NOT_NEEDED);
    var off = hidden().disable();
    assertThat(HazardChecks.disable(def, off, "dex", 30, false).outcome())
        .isEqualTo(Outcome.NOT_NEEDED);
  }

  @Test
  void aHazardWithNoDisablingDataCannotBeDisabledByCheckOrDispel() {
    var plate =
        new HazardDefinition("srd-5.1:plate", TriggerKind.STEP_ON, true, false, false, EFFECTS);
    var instance = HazardInstance.place(ID, plate);

    assertThat(HazardChecks.disable(plate, instance, "dex", 30, true).outcome())
        .isEqualTo(Outcome.NOT_ALLOWED);
    assertThat(HazardChecks.dispelMagic(plate, instance, true, 30).outcome())
        .isEqualTo(Outcome.NOT_ALLOWED);
  }

  @Test
  void aCheckNeedsANameAndASaneDc() {
    assertThatThrownBy(() -> new HazardCheck(" ", 10)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new HazardCheck("dex", 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new HazardCheck("dex", 41))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
