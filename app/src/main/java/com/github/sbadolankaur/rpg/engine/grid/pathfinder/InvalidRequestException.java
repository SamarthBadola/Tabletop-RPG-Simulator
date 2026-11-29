package com.github.sbadolankaur.rpg.engine.grid.pathfinder;

/** A request that breaks a rule of the contract (spec 5.6, HTTP 422). */
public final class InvalidRequestException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private final String pointer;

  public InvalidRequestException(String pointer, String detail) {
    super(detail);
    this.pointer = pointer;
  }

  /** The JSON pointer of the offending field. */
  public String pointer() {
    return pointer;
  }
}
