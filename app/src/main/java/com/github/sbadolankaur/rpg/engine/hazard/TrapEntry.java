package com.github.sbadolankaur.rpg.engine.hazard;

import com.github.sbadolankaur.rpg.engine.monster.LairActions;
import java.util.List;
import java.util.UUID;

/**
 * A complex trap in the initiative order (RS-ENV-049, E-146). It is not a combatant. It joins with
 * the count of one d20 and the initiative bonus of its data, rolled once and recorded, and on each
 * of its turns it runs the next action of its script. It leaves the order when the action that
 * finishes it has run. It uses the same kind of slot as the LAIR entry of E-120, so it goes after
 * every creature that has the same count.
 */
public record TrapEntry(
    UUID id, String hazardKey, int count, List<TrapAction> script, int next, boolean finished) {
  public TrapEntry {
    if (id == null || hazardKey == null) throw new IllegalArgumentException("A trap needs ids");
    if (script == null || script.isEmpty())
      throw new IllegalArgumentException("A trap needs a script");
    if (next < 0 || next > script.size()) throw new IllegalArgumentException("Invalid step");
    script = List.copyOf(script);
  }

  /** What one turn of the trap does, and the entry after it. */
  public record Turn(TrapAction action, TrapEntry entry) {}

  /** The trap joins the order. {@code d20} is the recorded roll of the dice engine. */
  public static TrapEntry join(
      UUID id, String hazardKey, int d20, int bonus, List<TrapAction> script) {
    if (d20 < 1 || d20 > 20) throw new IllegalArgumentException("A d20 shows 1 to 20");
    return new TrapEntry(id, hazardKey, d20 + bonus, script, 0, false);
  }

  /** The slot it takes in the initiative order. */
  public LairActions.Slot slot() {
    return new LairActions.Slot(id.toString(), count, true);
  }

  /**
   * Runs its next action, or nothing when it has finished. The entry is finished after the last
   * action of its script, or after the one that says it is last.
   */
  public Turn takeTurn() {
    if (finished) return new Turn(null, this);
    var action = script.get(next);
    boolean done = action.last() || next + 1 >= script.size();
    return new Turn(action, new TrapEntry(id, hazardKey, count, script, next + 1, done));
  }
}
