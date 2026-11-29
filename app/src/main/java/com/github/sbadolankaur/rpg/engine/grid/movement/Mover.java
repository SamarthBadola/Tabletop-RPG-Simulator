package com.github.sbadolankaur.rpg.engine.grid.movement;

import java.util.UUID;

/** The creature whose cost map is built. */
public record Mover(UUID id, CreatureSize size, boolean crawling, boolean swarm) {}
