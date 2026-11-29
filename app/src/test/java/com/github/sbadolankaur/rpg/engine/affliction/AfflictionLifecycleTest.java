package com.github.sbadolankaur.rpg.engine.affliction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.affliction.Affliction.Kind;
import com.github.sbadolankaur.rpg.engine.affliction.Affliction.State;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T-94 (durations and starting), T-96 (expiry) and WE-H7 (suppress and resume). */
class AfflictionLifecycleTest {
  private static final UUID ANNA = new UUID(0, 1);
  private static final UUID HORROR = new UUID(0, 50);
  private static final long TWO_PM = 14 * 3600L;

  private static Affliction madness(long id, Kind kind, long now, Long duration) {
    return Afflictions.start(new UUID(0, id), ANNA, kind, HORROR, "key-" + id, now, duration);
  }

  @Test
  void theDurationsAreRolledByKindAndEmptyWhereTheRuleSaysSo() {
    assertThat(Afflictions.rolledDuration(Kind.MADNESS_SHORT, 7)).isEqualTo(420L);
    assertThat(Afflictions.rolledDuration(Kind.MADNESS_LONG, 3)).isEqualTo(108000L);
    assertThat(Afflictions.rolledDuration(Kind.MADNESS_INDEFINITE, 5)).isNull();
    assertThat(Afflictions.rolledDuration(Kind.DISEASE, 5)).isNull();
    assertThatThrownBy(() -> Afflictions.rolledDuration(Kind.MADNESS_SHORT, 11))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void anInstanceStoresItsEndAsAnAbsoluteSecondOnTheClock() {
    var short1 = madness(1, Kind.MADNESS_SHORT, TWO_PM, 420L);

    assertThat(short1.state()).isEqualTo(State.ACTIVE);
    assertThat(short1.endsAt()).isEqualTo(TWO_PM + 420);
    assertThat(short1.startedAt()).isEqualTo(TWO_PM);
    assertThat(short1.creature()).isEqualTo(ANNA);
    assertThat(short1.source()).isEqualTo(HORROR);
    assertThat(madness(2, Kind.MADNESS_INDEFINITE, TWO_PM, null).endsAt()).isNull();
  }

  @Test
  void theDmCanEnterADurationInsteadOfTheRolledOne() {
    var entered = madness(3, Kind.MADNESS_INDEFINITE, TWO_PM, 7200L);

    assertThat(entered.endsAt()).isEqualTo(TWO_PM + 7200);
  }

  @Test
  void aClockAdvanceEndsAnInstanceAtItsOwnEndTimeNotAtTheTimeOfTheAdvance() {
    var short1 = madness(1, Kind.MADNESS_SHORT, 0, 240L);

    var result = Afflictions.expire(List.of(short1), 3 * 3600L);
    var done = result.afflictions().getFirst();

    assertThat(done.state()).isEqualTo(State.ENDED);
    assertThat(done.endedAt()).isEqualTo(240L);
    assertThat(done.endReason()).isEqualTo("EXPIRED");
    assertThat(result.ended().size()).isEqualTo(1);
  }

  @Test
  void aSecondAdvanceAReplayAndARetryEndNothingTwice() {
    var list =
        List.of(madness(1, Kind.MADNESS_SHORT, 0, 240L), madness(2, Kind.MADNESS_LONG, 0, 36000L));

    var first = Afflictions.expire(list, 500L);
    var again = Afflictions.expire(first.afflictions(), 500L);
    var later = Afflictions.expire(first.afflictions(), 600L);
    var replay = Afflictions.expire(list, 500L);

    assertThat(first.ended().size()).isEqualTo(1);
    assertThat(again.ended().isEmpty()).isTrue();
    assertThat(later.ended().isEmpty()).isTrue();
    assertThat(again.afflictions()).isEqualTo(first.afflictions());
    assertThat(replay).isEqualTo(first);
    assertThat(first.afflictions().get(1).state()).isEqualTo(State.ACTIVE);
  }

  @Test
  void anInstanceWithNoEndTimeNeverExpires() {
    var indefinite = madness(2, Kind.MADNESS_INDEFINITE, 0, null);

    assertThat(Afflictions.expire(List.of(indefinite), Long.MAX_VALUE / 2).ended().isEmpty())
        .isTrue();
  }

  @Test
  void aSuppressedInstanceKeepsCountingAndCanExpireWhileSuppressed() {
    var instance = madness(1, Kind.MADNESS_SHORT, 0, 420L);
    var calm = Afflictions.suppress(instance, 180);

    assertThat(calm.state()).isEqualTo(State.SUPPRESSED);
    var result = Afflictions.expire(List.of(calm), 421L);
    assertThat(result.afflictions().getFirst().state()).isEqualTo(State.ENDED);
    assertThat(result.afflictions().getFirst().endedAt()).isEqualTo(420L);
    assertThat(result.afflictions().getFirst().endReason()).isEqualTo("EXPIRED");
  }

  @Test
  void horrorCalmEmotionsAndTheTimeThatIsLeft() {
    // 14:00:00 start, 7 minutes. Calm emotions at 14:03:00, its concentration breaks at 14:03:30.
    var instance = madness(1, Kind.MADNESS_SHORT, TWO_PM, 420L);
    assertThat(instance.endsAt()).isEqualTo(TWO_PM + 420);

    var calm = Afflictions.suppress(instance, TWO_PM + 180);
    assertThat(calm.state()).isEqualTo(State.SUPPRESSED);

    var back = Afflictions.resume(calm, TWO_PM + 210);
    assertThat(back.state()).isEqualTo(State.ACTIVE);
    assertThat(back.timeLeft(TWO_PM + 210)).isEqualTo(210L);
    assertThat(back.endsAt()).isEqualTo(TWO_PM + 420);

    var done = Afflictions.expire(List.of(back), TWO_PM + 420).afflictions().getFirst();
    assertThat(done.state()).isEqualTo(State.ENDED);
    assertThat(done.endedAt()).isEqualTo(TWO_PM + 420);
    assertThat(done.endReason()).isEqualTo("EXPIRED");
  }

  @Test
  void anInstanceThatRanOutDuringTheSuppressionEndedAsExpiredAndNeverResumed() {
    var instance = madness(1, Kind.MADNESS_SHORT, 0, 300L);
    var calm = Afflictions.suppress(instance, 100);

    var resumed = Afflictions.resume(calm, 500);

    assertThat(resumed.state()).isEqualTo(State.ENDED);
    assertThat(resumed.endedAt()).isEqualTo(300L);
    assertThat(resumed.endReason()).isEqualTo("EXPIRED");
  }

  @Test
  void suppressingOrResumingTheWrongStateChangesNothing() {
    var active = madness(1, Kind.MADNESS_INDEFINITE, 0, null);
    assertThat(Afflictions.resume(active, 10)).isEqualTo(active);
    var ended = Afflictions.endByDm(active, 20);
    assertThat(ended.endReason()).isEqualTo("DM_ENDED");
    assertThat(Afflictions.suppress(ended, 30)).isEqualTo(ended);
    assertThat(Afflictions.endByDm(ended, 99)).isEqualTo(ended);
  }

  @Test
  void aCureEndsTheLiveInstancesOfTheKindsItNamesAndNoOthers() {
    var shortTerm = madness(1, Kind.MADNESS_SHORT, 0, 600L);
    var longTerm = madness(2, Kind.MADNESS_LONG, 0, 36000L);
    var indefinite = madness(3, Kind.MADNESS_INDEFINITE, 0, null);
    var all = List.of(shortTerm, longTerm, indefinite);

    var lesser = Afflictions.cure(all, Set.of(Kind.MADNESS_SHORT, Kind.MADNESS_LONG), 50);

    assertThat(lesser.get(0).endReason()).isEqualTo("CURED");
    assertThat(lesser.get(1).endReason()).isEqualTo("CURED");
    assertThat(lesser.get(2).state()).isEqualTo(State.ACTIVE);
    var greater = Afflictions.cure(lesser, Set.of(Kind.MADNESS_INDEFINITE), 60);
    assertThat(greater.get(2).endReason()).isEqualTo("CURED");
    assertThat(greater.get(0).endedAt()).isEqualTo(50L);
  }

  @Test
  void aSuppressionEffectSuppressesOnlyTheKindsItNames() {
    var shortTerm = madness(1, Kind.MADNESS_SHORT, 0, 600L);
    var disease = madness(2, Kind.DISEASE, 0, null);

    var calm = Afflictions.suppress(List.of(shortTerm, disease), Set.of(Kind.MADNESS_SHORT), 10);

    assertThat(calm.get(0).state()).isEqualTo(State.SUPPRESSED);
    assertThat(calm.get(1).state()).isEqualTo(State.ACTIVE);
  }

  @Test
  void aCureJudgedByTheDmIsOnlyOfferedAndNothingChanges() {
    var indefinite = madness(3, Kind.MADNESS_INDEFINITE, 0, null);
    var gone = Afflictions.endByDm(madness(4, Kind.MADNESS_INDEFINITE, 0, null), 5);
    var all = List.of(indefinite, gone);

    var offered = Afflictions.offeredForCure(all, Set.of(Kind.MADNESS_INDEFINITE));

    assertThat(offered).isEqualTo(List.of(indefinite));
    assertThat(all.get(0).state()).isEqualTo(State.ACTIVE);
  }

  @Test
  void aCreatureCanCarrySeveralInstancesAndEachIsItsOwnRecord() {
    var a = madness(1, Kind.MADNESS_SHORT, 0, 600L);
    var b = madness(2, Kind.MADNESS_SHORT, 0, 600L);

    assertThat(a.id()).isEqualTo(new UUID(0, 1));
    assertThat(b.id()).isEqualTo(new UUID(0, 2));
    assertThat(Afflictions.endByDm(a, 10).state()).isEqualTo(State.ENDED);
    assertThat(b.state()).isEqualTo(State.ACTIVE);
  }
}
