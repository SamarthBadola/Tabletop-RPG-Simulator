package com.github.sbadolankaur.rpg.campaign.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

@Component
public class ImportLimiter {
  private static final Duration WINDOW = Duration.ofHours(1);
  private final Map<UUID, ArrayDeque<Instant>> times = new HashMap<>();
  private final Semaphore archiveWork = new Semaphore(1);

  public <T> T importFile(UUID actor, Supplier<T> work) {
    return confirmFile(
        () -> {
          take(actor);
          return work.get();
        });
  }

  public <T> T confirmFile(Supplier<T> work) {
    if (!archiveWork.tryAcquire()) throw new CampaignException(Code.RATE_LIMITED, 1);
    try {
      return work.get();
    } finally {
      archiveWork.release();
    }
  }

  private synchronized void take(UUID actor) {
    Instant now = Instant.now();
    var recent = times.computeIfAbsent(actor, key -> new ArrayDeque<>());
    while (!recent.isEmpty() && !recent.getFirst().plus(WINDOW).isAfter(now)) recent.removeFirst();
    if (recent.size() >= 5)
      throw new CampaignException(
          Code.RATE_LIMITED,
          Math.max(1, Duration.between(now, recent.getFirst().plus(WINDOW)).toSeconds()));
    recent.addLast(now);
  }
}
