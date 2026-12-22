package com.github.sbadolankaur.rpg.campaign.application;

import java.util.List;
import java.util.UUID;

public interface RestPlanningLifecycle {
  boolean resolving(UUID campaign);

  List<UUID> discardPlanning(UUID campaign);
}
