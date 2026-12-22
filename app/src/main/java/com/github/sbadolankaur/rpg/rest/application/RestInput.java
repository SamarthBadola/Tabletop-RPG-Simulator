package com.github.sbadolankaur.rpg.rest.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Kind;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Plan;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Request;
import com.github.sbadolankaur.rpg.engine.rest.RestResolver.Song;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** The ordered participant list and canonical choice maps are signed with the action. */
public record RestInput(
    Kind kind,
    int durationMinutes,
    List<UUID> participantIds,
    Map<UUID, Integer> spendCount,
    Map<UUID, Integer> spendUntil,
    boolean interrupted,
    Map<UUID, Boolean> ateAndDrank,
    Map<UUID, Map<Integer, Integer>> recoverHitDice,
    Map<UUID, Map<Integer, Integer>> arcaneRecovery,
    List<UUID> songOfRestPerformerIds,
    List<UUID> songOfRestExcludedIds,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
        Map<UUID, UUID> studyItemId,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
        List<UUID> diseaseSaveIds,
    @com.fasterxml.jackson.annotation.JsonInclude(
            com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
        Map<UUID, Boolean> oneByOne) {

  public RestInput(
      Kind kind,
      int durationMinutes,
      List<UUID> participantIds,
      Map<UUID, Integer> spendCount,
      Map<UUID, Integer> spendUntil,
      boolean interrupted,
      Map<UUID, Boolean> ateAndDrank,
      Map<UUID, Map<Integer, Integer>> recoverHitDice,
      Map<UUID, Map<Integer, Integer>> arcaneRecovery,
      List<UUID> songOfRestPerformerIds,
      List<UUID> songOfRestExcludedIds,
      Map<UUID, UUID> studyItemId,
      List<UUID> diseaseSaveIds) {
    this(
        kind,
        durationMinutes,
        participantIds,
        spendCount,
        spendUntil,
        interrupted,
        ateAndDrank,
        recoverHitDice,
        arcaneRecovery,
        songOfRestPerformerIds,
        songOfRestExcludedIds,
        studyItemId,
        diseaseSaveIds,
        Map.of());
  }

  public RestInput(
      Kind kind,
      int durationMinutes,
      List<UUID> participantIds,
      Map<UUID, Integer> spendCount,
      Map<UUID, Integer> spendUntil,
      boolean interrupted,
      Map<UUID, Boolean> ateAndDrank,
      Map<UUID, Map<Integer, Integer>> recoverHitDice,
      Map<UUID, Map<Integer, Integer>> arcaneRecovery,
      List<UUID> songOfRestPerformerIds,
      List<UUID> songOfRestExcludedIds,
      Map<UUID, UUID> studyItemId) {
    this(
        kind,
        durationMinutes,
        participantIds,
        spendCount,
        spendUntil,
        interrupted,
        ateAndDrank,
        recoverHitDice,
        arcaneRecovery,
        songOfRestPerformerIds,
        songOfRestExcludedIds,
        studyItemId,
        List.of());
  }

  public RestInput {
    participantIds = List.copyOf(participantIds);
    spendCount = sorted(spendCount);
    spendUntil = sorted(spendUntil);
    oneByOne = sorted(oneByOne == null ? Map.of() : oneByOne);
    ateAndDrank = sorted(ateAndDrank);
    recoverHitDice = sortedChoices(recoverHitDice);
    arcaneRecovery = sortedChoices(arcaneRecovery);
    songOfRestPerformerIds = List.copyOf(songOfRestPerformerIds);
    songOfRestExcludedIds = List.copyOf(songOfRestExcludedIds);
    studyItemId = sorted(studyItemId == null ? Map.of() : studyItemId);
    diseaseSaveIds = diseaseSaveIds == null ? List.of() : diseaseSaveIds.stream().sorted().toList();
    if (diseaseSaveIds.size() > 120
        || new HashSet<>(diseaseSaveIds).size() != diseaseSaveIds.size()
        || !diseaseSaveIds.isEmpty() && (kind != Kind.LONG || interrupted))
      throw invalid("diseaseSaveIds", "INCORRECT");
  }

  public record PlayerPlan(
      Integer spendCount,
      Integer spendUntil,
      Map<Integer, Integer> recoverHitDice,
      Map<Integer, Integer> arcaneRecovery,
      UUID studyItemId,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_DEFAULT)
          Boolean oneByOne) {
    public PlayerPlan {
      oneByOne = Boolean.TRUE.equals(oneByOne);
      if (spendCount != null && spendUntil != null) throw invalid("spendUntil", "INCORRECT");
      if (oneByOne && (spendCount != null || spendUntil != null))
        throw invalid("oneByOne", "INCORRECT");
      recoverHitDice = recoverHitDice == null ? null : sorted(recoverHitDice);
      arcaneRecovery = arcaneRecovery == null ? null : sorted(arcaneRecovery);
    }

    public PlayerPlan(RestInput input, UUID character) {
      this(
          input.spendCount().get(character),
          input.spendUntil().get(character),
          input.recoverHitDice().get(character),
          input.arcaneRecovery().get(character),
          input.studyItemId().get(character),
          input.oneByOne().getOrDefault(character, false));
    }

    boolean empty() {
      return spendCount == null
          && spendUntil == null
          && recoverHitDice == null
          && arcaneRecovery == null
          && studyItemId == null
          && !oneByOne;
    }
  }

  RestInput withPlan(UUID character, PlayerPlan plan) {
    return new RestInput(
        kind,
        durationMinutes,
        participantIds,
        replace(spendCount, character, plan.spendCount()),
        replace(spendUntil, character, plan.spendUntil()),
        interrupted,
        ateAndDrank,
        replace(recoverHitDice, character, plan.recoverHitDice()),
        replace(arcaneRecovery, character, plan.arcaneRecovery()),
        songOfRestPerformerIds,
        songOfRestExcludedIds,
        replace(studyItemId, character, plan.studyItemId()),
        diseaseSaveIds,
        replace(oneByOne, character, plan.oneByOne() ? true : null));
  }

  private static <V> Map<UUID, V> replace(Map<UUID, V> choices, UUID character, V value) {
    var next = new TreeMap<>(choices);
    if (value == null) next.remove(character);
    else next.put(character, value);
    return next;
  }

  Request toRequest(boolean spendAllowed) {
    var participants = new HashSet<>(participantIds);
    if (participants.isEmpty()
        || participants.size() > 30
        || participants.size() != participantIds.size())
      throw invalid("participantIds", "INCORRECT");
    checkParticipants(participants, spendCount, "spendCount", spendAllowed);
    checkParticipants(participants, spendUntil, "spendUntil", spendAllowed);
    checkParticipants(participants, oneByOne, "oneByOne", spendAllowed);
    checkParticipants(participants, ateAndDrank, "ateAndDrank", kind == Kind.LONG);
    checkParticipants(participants, recoverHitDice, "recoverHitDice", kind == Kind.LONG);
    checkParticipants(participants, arcaneRecovery, "arcaneRecovery", kind == Kind.SHORT);
    checkParticipants(participants, studyItemId, "studyItemId", kind == Kind.SHORT);
    if (!songOfRestExcludedIds.isEmpty()
        && (kind != Kind.SHORT || !participants.containsAll(songOfRestExcludedIds)))
      throw invalid("songOfRestExcludedIds", "INCORRECT");
    var listeners = new HashSet<>(participants);
    listeners.removeAll(songOfRestExcludedIds);
    var plans =
        participantIds.stream()
            .map(
                id ->
                    new Plan(
                        id,
                        spendCount.get(id),
                        spendUntil.get(id),
                        ateAndDrank.getOrDefault(id, true),
                        recoverHitDice.get(id),
                        arcaneRecovery.getOrDefault(id, Map.of()),
                        oneByOne.getOrDefault(id, false)))
            .toList();
    var songs = songOfRestPerformerIds.stream().map(id -> new Song(id, listeners)).toList();
    return new Request(kind, durationMinutes, interrupted, plans, songs);
  }

  private static void checkParticipants(
      HashSet<UUID> participants, Map<UUID, ?> choices, String field, boolean permitted) {
    if (!choices.isEmpty() && (!permitted || !participants.containsAll(choices.keySet())))
      throw invalid(field, "INCORRECT");
  }

  public static CampaignException invalid(String field, String code) {
    return new CampaignException(new FieldError(field, code));
  }

  private static <K extends Comparable<K>, V> Map<K, V> sorted(Map<K, V> input) {
    return Collections.unmodifiableMap(new TreeMap<>(input));
  }

  private static Map<UUID, Map<Integer, Integer>> sortedChoices(
      Map<UUID, Map<Integer, Integer>> input) {
    var sorted = new TreeMap<UUID, Map<Integer, Integer>>();
    input.forEach((id, values) -> sorted.put(id, sorted(values)));
    return Collections.unmodifiableMap(sorted);
  }
}
