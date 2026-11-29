package com.github.sbadolankaur.rpg.engine.fall;

import java.util.UUID;

/** What a provider needs to answer how far a creature falls (RS-ENV-037). */
public record FallRequest(UUID creature, int enteredFeet) {}
