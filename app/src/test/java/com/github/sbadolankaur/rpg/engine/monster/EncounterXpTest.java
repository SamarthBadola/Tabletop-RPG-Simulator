package com.github.sbadolankaur.rpg.engine.monster;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.monster.EncounterXp.Participant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** T-78 and worked example WE-G8. */
class EncounterXpTest {
  @Test
  void fourGoblinsAndAHobgoblinAreWorthThreeHundredWithNoMultiplier() {
    var goblin = new Participant("1/4", false, false);
    var hobgoblin = new Participant("1/2", false, false);
    assertThat(EncounterXp.total(List.of(goblin, goblin, goblin, goblin, hobgoblin)))
        .isEqualTo(300);
  }

  @Test
  void createdCreaturesAndObjectsAreLeftOut() {
    var total =
        EncounterXp.total(
            List.of(
                new Participant(3L, false, false),
                new Participant("1/4", true, false),
                new Participant(0L, false, true)));
    assertThat(total).isEqualTo(700);
  }

  @Test
  void perMonsterXpReadsTheChallengeRatingTable() {
    assertThat(EncounterXp.forMonster(17L)).isEqualTo(18000);
    assertThat(EncounterXp.forMonster("1/8")).isEqualTo(25);
  }
}
