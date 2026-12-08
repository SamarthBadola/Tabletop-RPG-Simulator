package com.github.sbadolankaur.rpg.engine.dice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.dice.ReplayingRandomSource.Draw;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReplayingRandomSourceTest {
  private static final RandomSource NEVER =
      bound -> {
        throw new AssertionError("A recorded draw must not ask for fresh randomness");
      };

  @Test
  void recordedDrawsAreReturnedInOrderWithoutAskingForFreshRandomness() {
    var source = new ReplayingRandomSource(List.of(new Draw(20, 13), new Draw(6, 2)), NEVER);

    assertThat(source.nextInt(20)).isEqualTo(13);
    assertThat(source.nextInt(6)).isEqualTo(2);
    assertThat(source.draws()).containsExactly(new Draw(20, 13), new Draw(6, 2));
  }

  @Test
  void drawsBeyondTheRecordComeFromTheFreshSourceAndAreRecordedWithTheirBound() {
    var asked = new ArrayList<Integer>();
    RandomSource fresh =
        bound -> {
          asked.add(bound);
          return bound - 1;
        };
    var source = new ReplayingRandomSource(List.of(new Draw(20, 4)), fresh);

    assertThat(source.nextInt(20)).isEqualTo(4);
    assertThat(source.nextInt(8)).isEqualTo(7);
    assertThat(source.nextInt(100)).isEqualTo(99);

    assertThat(asked).containsExactly(8, 100);
    assertThat(source.draws()).containsExactly(new Draw(20, 4), new Draw(8, 7), new Draw(100, 99));
  }

  @Test
  void withNoRecordEveryDrawIsFreshAndTheSourceReportsThatItRolled() {
    var source = new ReplayingRandomSource(List.of(), new ForcedDice(5, 1));

    assertThat(source.hasRolled()).isFalse();
    assertThat(source.nextInt(6)).isEqualTo(4);
    assertThat(source.hasRolled()).isTrue();
    assertThat(source.nextInt(4)).isZero();
    assertThat(source.draws()).containsExactly(new Draw(6, 4), new Draw(4, 0));
  }

  @Test
  void aReplayedDrawCountsAsRolled() {
    var source = new ReplayingRandomSource(List.of(new Draw(6, 0)), NEVER);

    assertThat(source.hasRolled()).isFalse();
    source.nextInt(6);
    assertThat(source.hasRolled()).isTrue();
  }

  @Test
  void aDieSizeThatDiffersFromTheRecordIsRefusedAndNotRecorded() {
    var source = new ReplayingRandomSource(List.of(new Draw(20, 13)), NEVER);

    assertThatThrownBy(() -> source.nextInt(12))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("Recorded die size differs on replay");
    assertThat(source.hasRolled()).isFalse();
    assertThatThrownBy(source::draws).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void aSmallerRecordedDieSizeIsAlsoRefused() {
    var source = new ReplayingRandomSource(List.of(new Draw(6, 1)), NEVER);

    assertThatThrownBy(() -> source.nextInt(20)).isInstanceOf(IllegalStateException.class);
  }

  @Test
  void theDrawsCannotBeReadUntilEveryRecordedDrawWasReplayed() {
    var source = new ReplayingRandomSource(List.of(new Draw(20, 1), new Draw(6, 2)), NEVER);

    assertThatThrownBy(source::draws)
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("The action did not replay all its recorded dice");
    source.nextInt(20);
    assertThatThrownBy(source::draws).isInstanceOf(IllegalStateException.class);
    source.nextInt(6);
    assertThat(source.draws()).hasSize(2);
  }

  @Test
  void anEmptyRecordCanBeReadBeforeAnyDraw() {
    assertThat(new ReplayingRandomSource(List.of(), NEVER).draws()).isEmpty();
  }

  @Test
  void aNonPositiveBoundIsRefusedBeforeAnyDrawIsTaken() {
    var source = new ReplayingRandomSource(List.of(new Draw(6, 0)), NEVER);

    assertThatThrownBy(() -> source.nextInt(0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("A draw needs a positive bound");
    assertThatThrownBy(() -> source.nextInt(-3)).isInstanceOf(IllegalArgumentException.class);
    assertThat(source.hasRolled()).isFalse();
  }

  @Test
  void aSingleSidedDieIsAValidDraw() {
    var source = new ReplayingRandomSource(List.of(), new ForcedDice(1));

    assertThat(source.nextInt(1)).isZero();
    assertThat(source.draws()).containsExactly(new Draw(1, 0));
  }

  @Test
  void aFreshValueOutsideItsBoundIsRefusedWhenItIsRecorded() {
    var source = new ReplayingRandomSource(List.of(), bound -> bound);

    assertThatThrownBy(() -> source.nextInt(6)).isInstanceOf(IllegalArgumentException.class);
    assertThat(source.hasRolled()).isFalse();
  }

  @Test
  void theRecordIsCopiedSoLaterChangesToTheCallersListDoNotAffectTheReplay() {
    var record = new ArrayList<>(List.of(new Draw(20, 7)));
    var source = new ReplayingRandomSource(record, NEVER);
    record.clear();

    assertThat(source.nextInt(20)).isEqualTo(7);
    assertThat(source.draws()).containsExactly(new Draw(20, 7));
  }

  @Test
  void theReturnedDrawsAreASnapshotThatCannotBeChanged() {
    var source = new ReplayingRandomSource(List.of(), new ForcedDice(2, 3));
    source.nextInt(6);
    var snapshot = source.draws();
    source.nextInt(6);

    assertThat(snapshot).containsExactly(new Draw(6, 1));
    assertThatThrownBy(() -> snapshot.add(new Draw(6, 0)))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThat(source.draws()).hasSize(2);
  }

  @Test
  void aMissingRecordOrFreshSourceIsRefused() {
    assertThatThrownBy(() -> new ReplayingRandomSource(null, NEVER))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new ReplayingRandomSource(List.of(), null))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  void aRecordedDrawMustLieInsideItsBound() {
    assertThat(new Draw(1, 0)).isEqualTo(new Draw(1, 0));
    assertThat(new Draw(20, 19).value()).isEqualTo(19);
    assertThatThrownBy(() -> new Draw(20, 20)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Draw(20, -1)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Draw(0, 0)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Draw(-1, 0)).isInstanceOf(IllegalArgumentException.class);
  }
}
