package com.github.sbadolankaur.rpg.engine.monster;

import java.util.List;

/**
 * Encounter experience points (RS-MON-044 to RS-MON-046): each monster's XP comes from its
 * challenge rating. The total counts every monster of the encounter, defeated or not, and leaves
 * out created creatures and objects. Nothing is awarded to a character.
 */
public final class EncounterXp {
  public record Participant(Object challengeRating, boolean created, boolean object) {}

  private EncounterXp() {}

  public static int forMonster(Object challengeRating) {
    return ChallengeRating.xp(challengeRating);
  }

  public static long total(List<Participant> participants) {
    return participants.stream()
        .filter(participant -> !participant.created() && !participant.object())
        .mapToLong(participant -> forMonster(participant.challengeRating()))
        .sum();
  }
}
