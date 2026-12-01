package com.github.sbadolankaur.rpg.engine.affliction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.affliction.Affliction.Kind;
import com.github.sbadolankaur.rpg.engine.affliction.Affliction.State;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-97, the disease part: progress, the long rest save and a cause (RS-MAD-012, RS-ENV-R31). */
class DiseasesTest {
  private static final UUID ANNA = new UUID(0, 1);
  private static final UUID FEVER = new UUID(0, 30);
  private static final UUID MADNESS = new UUID(0, 31);
  private static final UUID SOURCE = new UUID(0, 99);

  /** Three failed saves start indefinite madness, as cackle fever does in this Ruleset. */
  private static DiseaseDefinition cackleFever() {
    return new DiseaseDefinition(
        "srd-5.1:cackle-fever", 3600, "con", 13, 3, Kind.MADNESS_INDEFINITE, "srd-5.1:flaw");
  }

  private static Affliction fever(long now) {
    return Afflictions.start(FEVER, ANNA, Kind.DISEASE, SOURCE, "srd-5.1:cackle-fever", now, null);
  }

  @Test
  void aDiseaseShowsSymptomsOnlyAfterItsTimeOnTheClock() {
    var disease = fever(1000);

    assertThat(Diseases.showingSymptoms(disease, cackleFever(), 4599)).isFalse();
    assertThat(Diseases.showingSymptoms(disease, cackleFever(), 4600)).isTrue();
  }

  @Test
  void onlyActiveDiseasesAreOfferedASaveAtTheEndOfALongRest() {
    var active = fever(0);
    var suppressed =
        Afflictions.suppress(
            Afflictions.start(new UUID(0, 32), ANNA, Kind.DISEASE, SOURCE, "k", 0, null), 5);
    var cured = fever(0).cure(10);
    var madness = Afflictions.start(MADNESS, ANNA, Kind.MADNESS_INDEFINITE, SOURCE, "k", 0, null);
    var poison = Afflictions.start(new UUID(0, 33), ANNA, Kind.POISON, SOURCE, "k", 0, 99999L);

    var offered = Diseases.offeredAtLongRest(List.of(active, suppressed, cured, madness, poison));

    assertThat(offered).isEqualTo(List.of(active));
  }

  @Test
  void aLongRestDoesNotEndMadness() {
    var madness = Afflictions.start(MADNESS, ANNA, Kind.MADNESS_INDEFINITE, SOURCE, "k", 0, null);

    assertThat(Diseases.offeredAtLongRest(List.of(madness)).isEmpty()).isTrue();
    assertThat(madness.state()).isEqualTo(State.ACTIVE);
  }

  @Test
  void aFailedSaveAddsToTheProgressAndASuccessKeepsIt() {
    var disease = fever(0);

    var failed = Diseases.resolveSave(disease, cackleFever(), false, MADNESS, 100, null);
    assertThat(failed.disease().progress()).isEqualTo(1);
    assertThat(failed.started()).isNull();

    var passed = Diseases.resolveSave(failed.disease(), cackleFever(), true, MADNESS, 200, null);
    assertThat(passed.disease().progress()).isEqualTo(1);
    assertThat(passed.started()).isNull();
  }

  @Test
  void theThirdFailedSaveStartsMadnessThatRecordsTheFeverAsItsCause() {
    var disease = fever(0);
    var one = Diseases.resolveSave(disease, cackleFever(), false, MADNESS, 100, null).disease();
    var two = Diseases.resolveSave(one, cackleFever(), false, MADNESS, 200, null).disease();

    var three = Diseases.resolveSave(two, cackleFever(), false, MADNESS, 300, null);

    assertThat(three.disease().progress()).isEqualTo(3);
    var madness = three.started();
    assertThat(madness.id()).isEqualTo(MADNESS);
    assertThat(madness.kind()).isEqualTo(Kind.MADNESS_INDEFINITE);
    assertThat(madness.definitionKey()).isEqualTo("srd-5.1:flaw");
    assertThat(madness.causedBy()).isEqualTo(FEVER);
    assertThat(madness.creature()).isEqualTo(ANNA);
    assertThat(madness.startedAt()).isEqualTo(300L);
    assertThat(madness.endsAt()).isNull();
  }

  @Test
  void theResultStartsOnlyOnceAtTheProgressTheDataAsksFor() {
    var disease = fever(0);
    var four = disease;
    int started = 0;
    for (int i = 0; i < 5; i++) {
      var result =
          Diseases.resolveSave(four, cackleFever(), false, new UUID(0, 100 + i), 10L * i, null);
      if (result.started() != null) started++;
      four = result.disease();
    }

    assertThat(started).isEqualTo(1);
    assertThat(four.progress()).isEqualTo(5);
  }

  @Test
  void curingTheFeverLeavesTheMadnessItStartedUntilItIsCured() {
    var fevered = fever(0);
    var started =
        Diseases.resolveSave(
                new Affliction(
                    FEVER,
                    Kind.DISEASE,
                    State.ACTIVE,
                    null,
                    null,
                    null,
                    ANNA,
                    SOURCE,
                    "k",
                    0L,
                    2,
                    null),
                cackleFever(),
                false,
                MADNESS,
                50,
                null)
            .started();
    var both = List.of(fevered, started);

    var afterCure = Afflictions.cure(both, Set.of(Kind.DISEASE), 60);

    assertThat(afterCure.get(0).state()).isEqualTo(State.ENDED);
    assertThat(afterCure.get(1).state()).isEqualTo(State.ACTIVE);
    assertThat(afterCure.get(1).causedBy()).isEqualTo(FEVER);
    var madnessCured = Afflictions.cure(afterCure, Set.of(Kind.MADNESS_INDEFINITE), 70);
    assertThat(madnessCured.get(1).endReason()).isEqualTo("CURED");
  }

  @Test
  void aDiseaseThatIsNotActiveIsNotAffectedByASave() {
    var suppressed = Afflictions.suppress(fever(0), 5);

    var result = Diseases.resolveSave(suppressed, cackleFever(), false, MADNESS, 10, null);

    assertThat(result.disease()).isEqualTo(suppressed);
    assertThat(result.started()).isNull();
  }

  @Test
  void aDiseaseWithNoResultNeverStartsAnything() {
    var plain = new DiseaseDefinition("srd-5.1:sight-rot", 0, "con", 15, 0, null, null);
    var disease =
        Afflictions.start(FEVER, ANNA, Kind.DISEASE, SOURCE, "srd-5.1:sight-rot", 0, null);

    var result = Diseases.resolveSave(disease, plain, false, MADNESS, 10, null);

    assertThat(result.disease().progress()).isEqualTo(1);
    assertThat(result.started()).isNull();
  }

  @Test
  void anIncompleteDiseaseDefinitionIsRejected() {
    assertThatThrownBy(() -> new DiseaseDefinition(" ", 0, "con", 10, 0, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new DiseaseDefinition("k", 0, "con", 0, 0, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new DiseaseDefinition("k", 0, "con", 10, 3, null, null))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new DiseaseDefinition("k", -1, "con", 10, 0, null, null))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
