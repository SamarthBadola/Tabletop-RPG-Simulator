package com.github.sbadolankaur.rpg.campaign.application;

import java.util.List;
import java.util.UUID;

public interface ReminderPreview {
  List<Crossing> crossings(UUID campaign, UUID dm, long start, long end);

  record Crossing(UUID id, String note, long gameTime, long elapsedSeconds) {}
}
