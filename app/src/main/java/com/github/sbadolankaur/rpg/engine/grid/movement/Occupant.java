package com.github.sbadolankaur.rpg.engine.grid.movement;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import java.util.UUID;

/**
 * A creature on the map. The anchor is the top-left square of its footprint.
 *
 * @param hostile whether the creature is hostile to the one that moves
 * @param swarm whether it is a swarm, which can share a space (RS-MOV-006)
 */
public record Occupant(UUID id, Cell anchor, CreatureSize size, boolean hostile, boolean swarm) {
  public boolean covers(int x, int y) {
    int side = size.footprint();
    return x >= anchor.x() && x < anchor.x() + side && y >= anchor.y() && y < anchor.y() + side;
  }
}
