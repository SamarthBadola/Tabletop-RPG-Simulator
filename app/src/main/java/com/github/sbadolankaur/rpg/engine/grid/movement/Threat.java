package com.github.sbadolankaur.rpg.engine.grid.movement;

import com.github.sbadolankaur.rpg.engine.grid.geometry.Cell;
import java.util.UUID;

/**
 * A creature that could make an opportunity attack (RS-ENV-030). The caller has already decided
 * that it is hostile and able to attack, so this is only its place and its reach.
 *
 * @param anchor the top-left square of its footprint
 * @param reachFeet its reach in feet, 5 unless its weapon or entry says otherwise, 0 for a swarm
 */
public record Threat(UUID id, Cell anchor, CreatureSize size, int reachFeet) {}
