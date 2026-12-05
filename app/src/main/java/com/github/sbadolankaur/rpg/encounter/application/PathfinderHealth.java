package com.github.sbadolankaur.rpg.encounter.application;

import org.springframework.stereotype.Component;

@Component
public final class PathfinderHealth {
  private final CppPathfinderClient client;

  PathfinderHealth(CppPathfinderClient client) {
    this.client = client;
  }

  public String status() {
    if (!client.remoteEnabled()) {
      return "Off. Using the Java pathfinder.";
    }
    return client.healthy() ? "Available" : "Unavailable. Using the Java pathfinder.";
  }
}
