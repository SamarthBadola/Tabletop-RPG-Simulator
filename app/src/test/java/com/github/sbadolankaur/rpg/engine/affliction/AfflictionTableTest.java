package com.github.sbadolankaur.rpg.engine.affliction;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.engine.affliction.AfflictionTable.Row;
import java.util.List;
import org.junit.jupiter.api.Test;

/** T-94: a recorded d100 picks a row, the DM can pick one, and a table covers the die once. */
class AfflictionTableTest {
  /** The ten rows of the short-term madness table (RS-MAD-004). */
  private static AfflictionTable shortTerm() {
    return new AfflictionTable(
        100,
        List.of(
            new Row(1, 20, "paralyzed"),
            new Row(21, 30, "incapacitated"),
            new Row(31, 40, "frightened-flee"),
            new Row(41, 50, "babbling"),
            new Row(51, 60, "attack-nearest"),
            new Row(61, 70, "hallucinations"),
            new Row(71, 75, "obeys-orders"),
            new Row(76, 80, "urge-to-eat"),
            new Row(81, 90, "stunned"),
            new Row(91, 100, "unconscious")));
  }

  @Test
  void aRecordedRollPicksTheRowThatContainsItAndPicksItAgainOnAReplay() {
    var table = shortTerm();

    assertThat(table.pick(34)).isEqualTo("frightened-flee");
    assertThat(table.pick(34)).isEqualTo("frightened-flee");
    assertThat(table.pick(1)).isEqualTo("paralyzed");
    assertThat(table.pick(20)).isEqualTo("paralyzed");
    assertThat(table.pick(21)).isEqualTo("incapacitated");
    assertThat(table.pick(100)).isEqualTo("unconscious");
  }

  @Test
  void theDmCanPickARowByItsPlaceInTheTable() {
    var table = shortTerm();

    assertThat(table.row(8)).isEqualTo("stunned");
    assertThat(table.facesOf(2).size()).isEqualTo(10);
    assertThat(table.facesOf(2).getFirst()).isEqualTo(31);
    assertThatThrownBy(() -> table.row(10)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aRollOffTheDieIsRejected() {
    var table = shortTerm();

    assertThatThrownBy(() -> table.pick(0)).isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> table.pick(101)).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void aTableMustCoverEveryFaceOnceInOrder() {
    assertThatThrownBy(
            () -> new AfflictionTable(100, List.of(new Row(1, 50, "a"), new Row(52, 100, "b"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new AfflictionTable(100, List.of(new Row(1, 60, "a"), new Row(50, 100, "b"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AfflictionTable(100, List.of(new Row(1, 90, "a"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AfflictionTable(100, List.of(new Row(1, 101, "a"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new Row(5, 4, "a")).isInstanceOf(IllegalArgumentException.class);
  }
}
