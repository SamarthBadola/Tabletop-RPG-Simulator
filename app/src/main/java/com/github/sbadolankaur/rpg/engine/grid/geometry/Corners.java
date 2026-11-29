package com.github.sbadolankaur.rpg.engine.grid.geometry;

/** Whether a diagonal step may cut a blocked corner (spec 4.3). */
public enum Corners {
  FORBID_IF_BLOCKED("forbid_if_blocked"),
  ALLOW("allow");

  private final String key;

  Corners(String key) {
    this.key = key;
  }

  public String key() {
    return key;
  }

  /** The rule of a request key, or null when the key is not one of the two. */
  public static Corners ofKey(String key) {
    for (var corners : values()) {
      if (corners.key.equals(key)) return corners;
    }
    return null;
  }
}
