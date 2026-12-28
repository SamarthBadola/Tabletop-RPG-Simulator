package com.github.sbadolankaur.rpg.journal.application;

import java.util.List;
import java.util.UUID;

public interface HandoutView {
  List<Handout> handouts(UUID campaign, UUID viewer);

  record Handout(String title, String assetId) {}
}
