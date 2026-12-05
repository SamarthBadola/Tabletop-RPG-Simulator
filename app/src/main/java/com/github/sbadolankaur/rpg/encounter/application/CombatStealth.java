package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.invalid;

import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Stealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls;
import com.github.sbadolankaur.rpg.engine.dice.RollResult;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.CheckRules;
import com.github.sbadolankaur.rpg.engine.vision.SightPerception;
import com.github.sbadolankaur.rpg.engine.vision.SightState;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

final class CombatStealth {
  private CombatStealth() {}

  static List<UUID> checkedObserverIds(UUID actor, List<UUID> observers) {
    if (actor == null) throw CombatSpellcasting.invalid("actorId", "REQUIRED");
    if (observers == null || observers.isEmpty())
      throw CombatSpellcasting.invalid("observerIds", "REQUIRED");
    if (observers.size() > 30
        || new HashSet<>(observers).size() != observers.size()
        || observers.contains(actor)) throw CombatSpellcasting.invalid("observerIds", "INCORRECT");
    return observers.stream().sorted().toList();
  }

  static void requireObservers(Context context, List<UUID> observers) {
    if (!observers.stream().allMatch(context.entries::containsKey))
      throw CombatSpellcasting.invalid("observerIds", "INCORRECT");
  }

  static void hideFrom(Context context, Creature hider, List<UUID> observers) {
    if (hider.incapacitated()) throw invalid();
    var roll = rollHide(context, hider);
    UUID actor = hider.entry().id();
    var hidden = new TreeSet<UUID>();
    var noticed = new TreeSet<UUID>();
    var ties = new TreeSet<UUID>();
    for (UUID observerId : observers) {
      var observer = context.creature(observerId);
      var sight = context.automaticSight() ? context.sight().state(observer, hider) : null;
      var mode = CombatActions.checkSources(context, observer, "perception", Ability.WIS).mode();
      int passive = CheckRules.passive(observer.passivePerceptionBonus(), mode);
      if (sight == SightState.SEEN_OBSCURED) passive -= SightPerception.PASSIVE_REDUCTION;
      if (sight == SightState.SEEN || roll.total() < passive) noticed.add(observerId);
      else if (roll.total() == passive) ties.add(observerId);
      else hidden.add(observerId);
    }
    var attempt = new Stealth(roll.total(), hidden, noticed, ties, Set.copyOf(observers));
    context.update(hider.entry().tactics(hider.entry().tactics().stealth(attempt)));
    context.dice("Hide", actor, roll);
    record(context, hider.entry(), attempt, "HideResolved");
    tellOwner(context, hider, attempt.hiddenFrom().size());
  }

  static void rule(Context context, Creature hider, List<UUID> observers, boolean isHidden) {
    var tactics = hider.entry().tactics();
    var prior = tactics.stealth();
    var hidden = prior == null ? new HashSet<UUID>() : new HashSet<>(prior.hiddenFrom());
    if (prior == null && tactics.hidden()) {
      context.entries.values().stream()
          .filter(Encounters::present)
          .map(Entry::id)
          .filter(id -> !id.equals(hider.entry().id()))
          .forEach(hidden::add);
    }
    var noticed = prior == null ? new HashSet<UUID>() : new HashSet<>(prior.noticedBy());
    var ties = prior == null ? new HashSet<UUID>() : new HashSet<>(prior.ties());
    var opponents = prior == null ? new HashSet<UUID>() : new HashSet<>(prior.opponents());
    for (UUID observer : observers) {
      hidden.remove(observer);
      noticed.remove(observer);
      ties.remove(observer);
      (isHidden ? hidden : noticed).add(observer);
    }
    opponents.addAll(observers);
    var result =
        new Stealth(prior == null ? null : prior.total(), hidden, noticed, ties, opponents);
    context.update(hider.entry().tactics(hider.entry().tactics().stealth(result)));
    record(context, hider.entry(), result, "HidingRuled");
    tellOwner(context, hider, hidden.size());
  }

  static void clear(Context context, Creature hider) {
    var tactics = hider.entry().tactics();
    if (tactics.stealth() == null && !tactics.hidden()) return;
    context.update(hider.entry().tactics(tactics.stealth(null)));
    if (tactics.hidden()) tellOwner(context, hider, 0);
  }

  private static void tellOwner(Context context, Creature hider, int observers) {
    if (hider.entry().character() == null || hider.owner() == null) return;
    context.tell(
        "OwnHidingChanged",
        hider.owner(),
        observers == 0
            ? hider.name() + " is no longer hidden."
            : hider.name() + " is hidden from " + observers + " creature(s).");
  }

  private static RollResult rollHide(Context context, Creature hider) {
    return CombatRolls.d20(
        "Stealth",
        hider.skills().getOrDefault("stealth", hider.abilities().get(Ability.DEX)),
        CombatActions.checkSources(context, hider, "stealth", Ability.DEX).mode(),
        context.random());
  }

  static void hide(Context context, Creature hider, List<UUID> obscured, List<UUID> opponents) {
    UUID id = hider.entry().id();
    if (hider.incapacitated()
        || obscured.contains(id)
        || new HashSet<>(obscured).size() != obscured.size()) throw invalid();

    var observers =
        context.entries.values().stream()
            .filter(Encounters::present)
            .filter(entry -> !entry.id().equals(id))
            .map(entry -> context.creature(entry.id()))
            .filter(observer -> !observer.incapacitated())
            .toList();
    var eligible = observers.stream().map(observer -> observer.entry().id()).toList();
    if (!eligible.containsAll(obscured) || !eligible.containsAll(opponents)) throw invalid();

    var roll = rollHide(context, hider);
    var hidden = new TreeSet<UUID>();
    var ties = new TreeSet<UUID>();
    var noticed = new TreeSet<UUID>();
    for (Creature observer : observers) {
      UUID observerId = observer.entry().id();
      boolean clearlySeen =
          MappedEncounters.clearlySees(context, observer, hider, obscured.contains(observerId));
      var light =
          SightPerception.of(
              context.sightObscurement(observerId, id), true, SightPerception.DmModifier.NONE);
      var sources = CombatActions.checkSources(context, observer, "perception", Ability.WIS);
      int passive =
          CheckRules.passive(
              observer.passivePerceptionBonus(),
              CombatActions.withLightPenalty(sources, light).mode());
      if (clearlySeen || passive > roll.total()) noticed.add(observerId);
      else if (passive == roll.total()) ties.add(observerId);
      else hidden.add(observerId);
    }
    var attempt = new Stealth(roll.total(), hidden, noticed, ties, new HashSet<>(opponents));
    context.update(hider.entry().tactics(hider.entry().tactics().stealth(attempt)));
    context.dice("Hide", id, roll);
    record(context, hider.entry(), attempt, "HideResolved");
  }

  static void resolveTies(Context context, Creature hider, List<UUID> noticed) {
    var entry = hider.entry();
    var attempt = entry.tactics().stealth();
    if (!Encounters.present(entry)
        || attempt == null
        || attempt.ties().isEmpty()
        || !attempt.ties().containsAll(noticed)
        || new HashSet<>(noticed).size() != noticed.size()) throw invalid();
    var hidden = new TreeSet<>(attempt.hiddenFrom());
    var seen = new TreeSet<>(attempt.noticedBy());
    for (UUID observer : attempt.ties()) {
      if (noticed.contains(observer)) {
        seen.add(observer);
        hidden.remove(observer);
      } else hidden.add(observer);
    }
    var decided = new Stealth(attempt.total(), hidden, seen, Set.of(), attempt.opponents());
    context.update(entry.tactics(entry.tactics().stealth(decided)));
    record(context, entry, decided, "StealthTiesResolved");
  }

  static boolean search(
      Context context, Creature subject, Creature observer, int perception, Boolean noticedOnTie) {
    var entry = subject.entry();
    var attempt = entry.tactics().stealth();
    if (attempt == null
        || attempt.total() == null
        || !attempt.hiddenFrom().contains(observer.entry().id())) throw invalid();
    if (perception == attempt.total() && noticedOnTie == null) {
      var ties = new TreeSet<>(attempt.ties());
      ties.add(observer.entry().id());
      var pending =
          new Stealth(
              attempt.total(),
              attempt.hiddenFrom(),
              attempt.noticedBy(),
              ties,
              attempt.opponents());
      context.update(entry.tactics(entry.tactics().stealth(pending)));
      record(context, entry, pending, "SearchTie");
      return false;
    }
    boolean detected =
        perception > attempt.total()
            || perception == attempt.total() && Boolean.TRUE.equals(noticedOnTie);
    if (detected)
      context.update(
          entry.tactics(entry.tactics().stealth(attempt.detectedBy(observer.entry().id()))));
    context.dm(
        "SearchResolved",
        Map.of("hiderId", entry.id(), "observerId", observer.entry().id(), "detected", detected));
    return detected;
  }

  static Set<UUID> suggestions(Iterable<Entry> entries) {
    var hidden = new TreeSet<UUID>();
    var noticed = new TreeSet<UUID>();
    for (var entry : entries) {
      var attempt = entry.tactics().stealth();
      if (!Encounters.present(entry) || attempt == null) continue;
      for (UUID observer : attempt.opponents()) {
        if (attempt.hiddenFrom().contains(observer)) hidden.add(observer);
        if (attempt.noticedBy().contains(observer) || attempt.ties().contains(observer))
          noticed.add(observer);
      }
    }
    hidden.removeAll(noticed);
    return hidden;
  }

  private static void record(Context context, Entry entry, Stealth attempt, String type) {
    var observers = new java.util.TreeMap<UUID, String>();
    attempt.noticedBy().forEach(observer -> observers.put(observer, "NOTICED"));
    attempt.hiddenFrom().forEach(observer -> observers.put(observer, "HIDDEN"));
    attempt.ties().forEach(observer -> observers.put(observer, "TIE"));
    var payload =
        Map.of("combatantId", entry.id(), "stealth", attempt, "observerResults", observers);
    context.dm(type, payload);
    context.result("stealth", attempt);
    context.result("observerResults", observers);
    if (context.table.phase() == EncounterState.Phase.SETUP)
      context.result("suggestedSurprisedIds", suggestions(context.entries.values()));
  }
}
