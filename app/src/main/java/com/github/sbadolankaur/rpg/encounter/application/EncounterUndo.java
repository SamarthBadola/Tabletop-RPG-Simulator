package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignTimeEffects.Delta;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Table;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Vitals;
import com.github.sbadolankaur.rpg.engine.affliction.Affliction;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Private preimages for a single action. The original rolls and events remain in the audit log. */
record EncounterUndo(
    Table table,
    long secondsBefore,
    long secondsAfter,
    long clockVersionAfter,
    List<Change> changes,
    boolean publicChange,
    Map<UUID, String> privateChanges,
    List<Delta> clockChanges,
    List<UUID> groundedItems) {

  EncounterUndo {
    clockChanges = clockChanges == null ? List.of() : List.copyOf(clockChanges);
    groundedItems = groundedItems == null ? List.of() : List.copyOf(groundedItems);
  }

  boolean visible() {
    return publicChange || !privateChanges.isEmpty();
  }

  void restore(Context context) {
    if (secondsBefore != secondsAfter
        && (secondsAfter != context.seconds || clockVersionAfter != context.clockVersion)) {
      throw new CampaignException(Code.ENCOUNTER_VERSION_CONFLICT);
    }
    for (Change change : changes) {
      var actual = context.snapshot(change.id());
      if (change.after() != null && change.after().inventory() == null && actual != null)
        actual = actual.withoutInventory();
      if (!Objects.equals(change.after(), actual)) {
        throw new CampaignException(Code.ENCOUNTER_VERSION_CONFLICT);
      }
    }
    context.disableUndo();
    groundedItems.forEach(context::removeGroundItem);
    for (Change change : changes) {
      if (change.before() == null) context.remove(change.id());
    }
    for (Change change : changes) {
      var before = change.before();
      if (before == null) continue;
      if (change.after() == null) context.add(before.entry());
      else context.update(before.entry());
      if (change.after() == null) continue;
      var after = change.after();
      before
          .afflictions()
          .forEach(
              (id, affliction) -> {
                if (!affliction.equals(after.afflictions().get(id)))
                  context.affliction(change.id(), affliction);
              });
      if (before.entry().character() == null) continue;
      if (!before.vitals().equals(after.vitals()))
        context.vitals(context.creature(change.id()), before.vitals());
      if (before.inventory() != null && !before.inventory().equals(after.inventory()))
        context.restoreInventory(context.creature(change.id()), before.inventory());
      if (!before.equipment().equals(after.equipment()))
        context.restoreEquipment(context.creature(change.id()), before.equipment());
      var levels = new java.util.TreeSet<>(before.slots().keySet());
      levels.addAll(after.slots().keySet());
      for (int level : levels) {
        int used = before.slots().getOrDefault(level, 0);
        if (used != after.slots().getOrDefault(level, 0))
          context.spellSlot(context.creature(change.id()), level, used);
      }
      before
          .resources()
          .forEach(
              (key, used) -> {
                if (!Objects.equals(used, after.resources().get(key)))
                  context.resource(context.creature(change.id()), key, used);
              });
    }
    context.table = table;
    if (secondsBefore != secondsAfter) {
      context.restoreClockEffects(clockChanges);
      context.seconds = secondsBefore;
    }
  }

  static EncounterUndo of(
      Context context,
      Table before,
      long elapsed,
      Map<UUID, Snapshot> originals,
      boolean publicOutput,
      List<Delta> clockChanges) {
    var changes =
        originals.entrySet().stream()
            .map(
                entry ->
                    new Change(entry.getKey(), entry.getValue(), context.snapshot(entry.getKey())))
            .filter(change -> !Objects.equals(change.before(), change.after()))
            .toList();
    var privateChanges = new LinkedHashMap<UUID, String>();
    boolean visible =
        publicOutput
            || before.phase() != context.table.phase()
            || before.round() != context.table.round()
            || !Objects.equals(before.acting(), context.table.acting());
    for (var change : changes) {
      var first = change.before();
      var second = change.after();
      if (first == null || second == null) {
        visible |=
            first == null ? Encounters.present(second.entry()) : Encounters.present(first.entry());
        continue;
      }
      visible |=
          Encounters.present(first.entry()) != Encounters.present(second.entry())
              || !Objects.equals(first.entry().initiative(), second.entry().initiative())
              || first.entry().tactics().surprised() != second.entry().tactics().surprised()
              || !presentConditions(first).equals(presentConditions(second))
              || (first.owner() != null
                  && !first.vitals().health().equals(second.vitals().health()));
      if (first.owner() != null
          && (!first.resources().equals(second.resources())
              || !first.slots().equals(second.slots())
              || !first.afflictions().equals(second.afflictions())
              || !first.equipment().equals(second.equipment())
              || !Objects.equals(first.inventory(), second.inventory())
              || first.vitals().exhaustion() != second.vitals().exhaustion())) {
        privateChanges.put(first.owner(), first.name());
      }
    }
    return new EncounterUndo(
        before,
        elapsed,
        context.seconds,
        context.clockVersion + (elapsed == context.seconds ? 0 : 1),
        changes,
        visible,
        Map.copyOf(privateChanges),
        clockChanges,
        context.groundedItems);
  }

  private static java.util.Set<String> presentConditions(Snapshot snapshot) {
    var keys = new java.util.HashSet<>(snapshot.vitals().conditions());
    snapshot.vitals().effects().forEach(effect -> keys.add(effect.key()));
    snapshot.entry().tactics().conditions().forEach(effect -> keys.add(effect.key()));
    return keys;
  }

  record Change(UUID id, Snapshot before, Snapshot after) {}

  record Snapshot(
      Entry entry,
      String name,
      UUID owner,
      Vitals vitals,
      Map<String, Integer> resources,
      Map<UUID, String> equipment,
      Map<Integer, Integer> slots,
      Map<UUID, Affliction> afflictions,
      List<Item> inventory) {
    Snapshot withoutInventory() {
      return new Snapshot(
          entry, name, owner, vitals, resources, equipment, slots, afflictions, null);
    }

    Snapshot {
      slots = slots == null ? Map.of() : Map.copyOf(slots);
      afflictions = afflictions == null ? Map.of() : Map.copyOf(afflictions);
    }
  }
}
