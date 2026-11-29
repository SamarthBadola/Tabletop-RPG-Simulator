package com.github.sbadolankaur.rpg.engine.affliction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.affliction.Affliction.Kind;
import com.github.sbadolankaur.rpg.engine.affliction.Affliction.State;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The record keeps what Lay on Hands relied on while it grows (RS-MAD-001). */
class AfflictionTest {
  private static final UUID ID = new UUID(0, 9);

  @Test
  void theShortConstructorStillBuildsAnAfflictionForLayOnHands() {
    var poison = new Affliction(ID, Kind.POISON, State.ACTIVE, null, null, null);

    assertThat(poison.canLayOnHandsCure(100)).isTrue();
    assertThat(poison.progress()).isEqualTo(0);
    assertThat(poison.creature()).isNull();
  }

  @Test
  void layOnHandsCuresOnlyAnActiveDiseaseOrPoisonThatHasNotRunOut() {
    assertThat(
            new Affliction(ID, Kind.DISEASE, State.ACTIVE, 500L, null, null).canLayOnHandsCure(499))
        .isTrue();
    assertThat(
            new Affliction(ID, Kind.DISEASE, State.ACTIVE, 500L, null, null).canLayOnHandsCure(500))
        .isFalse();
    assertThat(
            new Affliction(ID, Kind.DISEASE, State.SUPPRESSED, null, null, null)
                .canLayOnHandsCure(1))
        .isFalse();
    assertThat(
            new Affliction(ID, Kind.MADNESS_SHORT, State.ACTIVE, null, null, null)
                .canLayOnHandsCure(1))
        .isFalse();
  }

  @Test
  void aCureKeepsEveryOtherFieldOfTheInstance() {
    var cause = new UUID(0, 5);
    var disease =
        new Affliction(
            ID,
            Kind.DISEASE,
            State.ACTIVE,
            null,
            null,
            null,
            new UUID(0, 1),
            new UUID(0, 2),
            "srd-5.1:sewer-plague",
            40L,
            2,
            cause);

    var cured = disease.cure(900);

    assertThat(cured.state()).isEqualTo(State.ENDED);
    assertThat(cured.endedAt()).isEqualTo(900L);
    assertThat(cured.endReason()).isEqualTo("CURED");
    assertThat(cured.definitionKey()).isEqualTo("srd-5.1:sewer-plague");
    assertThat(cured.progress()).isEqualTo(2);
    assertThat(cured.causedBy()).isEqualTo(cause);
    assertThat(cured.startedAt()).isEqualTo(40L);
    assertThat(disease.state()).isEqualTo(State.ACTIVE);
  }

  @Test
  void anAfflictionNeedsItsBasicFieldsAndNoNegativeNumbers() {
    assertThatThrownBy(() -> new Affliction(null, Kind.DISEASE, State.ACTIVE, null, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () ->
                new Affliction(
                    ID,
                    Kind.DISEASE,
                    State.ACTIVE,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    -1L,
                    0,
                    null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () ->
                new Affliction(
                    ID,
                    Kind.DISEASE,
                    State.ACTIVE,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    0L,
                    -1,
                    null))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theTimeLeftIsEmptyWithoutAnEndAndNeverNegative() {
    var timed = new Affliction(ID, Kind.MADNESS_SHORT, State.ACTIVE, 300L, null, null);

    assertThat(timed.timeLeft(100)).isEqualTo(200L);
    assertThat(timed.timeLeft(400)).isEqualTo(0L);
    assertThat(new Affliction(ID, Kind.DISEASE, State.ACTIVE, null, null, null).timeLeft(100))
        .isNull();
  }
}
