package com.github.sbadolankaur.rpg.campaign.application;

import java.util.List;
import java.util.UUID;

public interface RestPlanningLifecycle {
  List<UUID> discardPlanning(UUID campaign);
}
