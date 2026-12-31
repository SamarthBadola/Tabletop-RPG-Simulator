package com.github.sbadolankaur.rpg.campaign.application;

import java.util.List;
import java.util.UUID;

public interface MapCueView {
  List<Cue> forScene(UUID campaign, UUID dm, UUID scene);

  record Cue(UUID id, String name, String note, UUID soundId, UUID encounterId) {}
}
