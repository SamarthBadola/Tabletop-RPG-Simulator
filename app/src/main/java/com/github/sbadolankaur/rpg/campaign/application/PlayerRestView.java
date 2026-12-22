package com.github.sbadolankaur.rpg.campaign.application;

import java.util.List;
import java.util.UUID;

public interface PlayerRestView {
  List<Invitation> invitations(UUID campaign, UUID actor);

  record Invitation(
      UUID restId,
      UUID characterId,
      String name,
      String kind,
      Integer spendCount,
      Integer spendUntil,
      boolean replied,
      long expectedVersion,
      UUID actionId) {}
}
