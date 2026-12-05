package com.github.sbadolankaur.rpg.engine.equipment;

/** Fuel is an absolute deadline while burning and the remaining duration while doused. */
public record ItemLight(Long endsAt, long fuelSeconds, Facing facing, boolean hooded) {
  public boolean burning(long seconds) {
    return endsAt != null && endsAt > seconds;
  }

  public long fuelAt(long seconds) {
    return endsAt == null ? fuelSeconds : Math.max(0, endsAt - seconds);
  }

  public ItemLight ignite(long seconds, long fuel) {
    return new ItemLight(Math.addExact(seconds, fuel), 0, facing, hooded);
  }

  public ItemLight douse(long seconds) {
    return new ItemLight(null, fuelAt(seconds), facing, hooded);
  }

  public ItemLight facing(Facing direction) {
    return new ItemLight(endsAt, fuelSeconds, direction, hooded);
  }

  public ItemLight hooded(boolean lower) {
    return new ItemLight(endsAt, fuelSeconds, facing, lower);
  }

  public enum Facing {
    N(0, -1),
    NE(1, -1),
    E(1, 0),
    SE(1, 1),
    S(0, 1),
    SW(-1, 1),
    W(-1, 0),
    NW(-1, -1);

    private final int dx;
    private final int dy;

    Facing(int dx, int dy) {
      this.dx = dx;
      this.dy = dy;
    }

    public int dx() {
      return dx;
    }

    public int dy() {
      return dy;
    }
  }
}
