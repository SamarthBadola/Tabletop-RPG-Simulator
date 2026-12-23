package com.github.sbadolankaur.rpg.campaign.application;

import com.github.sbadolankaur.rpg.engine.dice.RollResult;
import java.util.List;
import java.util.UUID;

public interface PlayerRestView {
  List<Invitation> invitations(UUID campaign, UUID actor);

  Progress progress(UUID campaign, UUID actor);

  List<Result> results(UUID campaign, UUID actor);

  boolean waiting(UUID campaign, UUID actor);

  record Result(
      UUID character, int hp, int maximumHp, int regained, int diceLeft, List<RollResult> rolls) {
    public Result {
      rolls = List.copyOf(rolls);
    }
  }

  record Progress(
      UUID restId,
      UUID decisionId,
      com.github.sbadolankaur.rpg.engine.rest.RestResolver.LiveRoll roll,
      long expectedVersion,
      UUID actionId,
      boolean dm,
      boolean paused,
      String name) {}

  record Invitation(
      UUID restId,
      UUID characterId,
      String name,
      String kind,
      Integer spendCount,
      Integer spendUntil,
      boolean replied,
      boolean oneByOne,
      long expectedVersion,
      UUID actionId) {}
}
