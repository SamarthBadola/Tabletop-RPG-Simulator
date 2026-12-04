package com.github.sbadolankaur.rpg.campaign.application;

import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import java.util.List;
import java.util.UUID;

public interface SceneHazardVisibility {
  List<Visible> visible(UUID campaign, UUID scene, ContentSet content);

  TrapBoard visibleTraps(UUID campaign, UUID scene, UUID actor);

  record Visible(String name, String text, String area) {}

  record TrapBoard(int columns, int rows, int squareSizePx, List<VisibleTrap> traps) {}

  record VisibleTrap(
      String name, com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell position, int span) {}
}
