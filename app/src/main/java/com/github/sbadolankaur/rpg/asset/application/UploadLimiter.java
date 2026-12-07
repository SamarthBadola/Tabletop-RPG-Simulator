package com.github.sbadolankaur.rpg.asset.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Twenty image uploads an hour for each user, shared by map and monster images and portraits (UX
 * and API 3.8).
 */
@Component
class UploadLimiter {
  private static final int LIMIT = 20;
  private static final Duration WINDOW = Duration.ofHours(1);
  private final Map<UUID, Deque<Instant>> uploads = new HashMap<>();

  synchronized void take(UUID user) {
    Instant now = Instant.now();
    var times = uploads.computeIfAbsent(user, ignored -> new ArrayDeque<>());
    while (!times.isEmpty() && times.peekFirst().plus(WINDOW).isBefore(now)) times.removeFirst();
    if (times.size() >= LIMIT)
      throw new CampaignException(
          Code.RATE_LIMITED,
          Math.max(1, Duration.between(now, times.peekFirst().plus(WINDOW)).toSeconds()));
    times.addLast(now);
  }
}
