package com.github.sbadolankaur.rpg.campaign.application;

import java.util.List;
import java.util.UUID;

public interface ReminderPreview {
  List<Crossing> crossings(UUID campaign, UUID dm, long start, long end);

  java.util.Optional<Offer> next(UUID campaign, UUID dm);

  record Offer(UUID id, String note) {}

  record Crossing(UUID id, String note, long gameTime, long elapsedSeconds) {}
}
