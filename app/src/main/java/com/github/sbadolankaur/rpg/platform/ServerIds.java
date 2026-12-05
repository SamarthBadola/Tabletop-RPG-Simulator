package com.github.sbadolankaur.rpg.platform;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

/** Creates a UUID version 7 using the record's creation instant and secure random bits. */
public final class ServerIds {
  private ServerIds() {}

  public static UUID at(Instant instant) {
    return withTime(instant.toEpochMilli(), UUID.randomUUID());
  }

  /** An entity materialized from a persisted queue entry gets the same id on each replay. */
  public static UUID child(UUID queuedId, int index) {
    UUID bits = UUID.nameUUIDFromBytes((queuedId + ":" + index).getBytes(StandardCharsets.UTF_8));
    return withTime(queuedId.getMostSignificantBits() >>> 16, bits);
  }

  private static UUID withTime(long millis, UUID bits) {
    long time = millis & 0xffff_ffff_ffffL;
    long versionAndRandom = 0x7000L | (bits.getMostSignificantBits() & 0xfffL);
    return new UUID((time << 16) | versionAndRandom, bits.getLeastSignificantBits());
  }
}
