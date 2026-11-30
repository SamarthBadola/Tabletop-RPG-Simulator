package com.github.sbadolankaur.rpg.engine.monster;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class StatBlockValidatorTest {
  private static Map<String, Object> mage() {
    return Map.of(
        "size", "medium",
        "abilities", Map.of("str", 9L, "dex", 14L, "con", 11L, "int", 17L, "wis", 12L, "cha", 11L),
        "hp", Map.of("dice", "9d8", "average", 40L),
        "saves", Map.of("int", 6L, "wis", 4L),
        "skills", Map.of("arcana", 6L, "history", 6L),
        "challenge", Map.of("cr", 6L, "xp", 2300L, "proficiencyBonus", 3L),
        "actions",
            List.of(
                Map.of(
                    "name",
                    "Dagger",
                    "attack",
                    Map.of("kind", "melee_weapon", "bonus", "5", "hits", List.of()))));
  }

  @Test
  void theMageOfWorkedExampleG4Passes() {
    assertThat(StatBlockValidator.check(mage())).isEmpty();
  }

  @Test
  void aWrongBonusAverageProficiencyOrExperienceIsFlagged() {
    var wrongSave = new java.util.HashMap<>(mage());
    wrongSave.put("saves", Map.of("int", 8L));
    assertThat(StatBlockValidator.check(wrongSave))
        .extracting("pointer")
        .containsExactly("/saves/int");

    var wrongSkill = new java.util.HashMap<>(mage());
    wrongSkill.put("skills", Map.of("arcana", 8L));
    assertThat(StatBlockValidator.check(wrongSkill))
        .extracting("pointer")
        .containsExactly("/skills/arcana");

    var wrongAttack = new java.util.HashMap<>(mage());
    wrongAttack.put(
        "actions",
        List.of(Map.of("name", "Dagger", "attack", Map.of("bonus", "11", "hits", List.of()))));
    assertThat(StatBlockValidator.check(wrongAttack))
        .extracting("pointer")
        .containsExactly("/actions/0/attack/bonus");

    var wrongAverage = new java.util.HashMap<>(mage());
    wrongAverage.put("hp", Map.of("dice", "9d8", "average", 41L));
    assertThat(StatBlockValidator.check(wrongAverage))
        .extracting("pointer")
        .containsExactly("/hp/average");

    var wrongChallenge = new java.util.HashMap<>(mage());
    wrongChallenge.put("challenge", Map.of("cr", 6L, "xp", 2000L, "proficiencyBonus", 4L));
    assertThat(StatBlockValidator.check(wrongChallenge))
        .extracting("pointer")
        .containsExactlyInAnyOrder("/challenge/xp", "/challenge/proficiencyBonus");
  }

  @Test
  void hitDiceFollowSizeAndTheConstitutionModifier() {
    var wrongDie = new java.util.HashMap<>(mage());
    wrongDie.put("size", "large");
    assertThat(StatBlockValidator.check(wrongDie)).extracting("pointer").contains("/hp/dice");
  }

  @Test
  void challengeRatingTablesMatchTheRuleset() {
    assertThat(ChallengeRating.xp("1/8")).isEqualTo(25);
    assertThat(ChallengeRating.xp(30L)).isEqualTo(155000);
    assertThat(ChallengeRating.xp(27L)).isEqualTo(105000);
    assertThat(ChallengeRating.proficiencyBonus(0L)).isEqualTo(2);
    assertThat(ChallengeRating.proficiencyBonus(4L)).isEqualTo(2);
    assertThat(ChallengeRating.proficiencyBonus(5L)).isEqualTo(3);
    assertThat(ChallengeRating.proficiencyBonus(9L)).isEqualTo(4);
    assertThat(ChallengeRating.proficiencyBonus(17L)).isEqualTo(6);
    assertThat(ChallengeRating.proficiencyBonus(30L)).isEqualTo(9);
    assertThat(ChallengeRating.xpMatches(0L, 10)).isTrue();
    assertThat(ChallengeRating.xpMatches(1L, 10)).isFalse();
    assertThatThrownBy(() -> ChallengeRating.xp("31")).isInstanceOf(IllegalArgumentException.class);
  }
}
