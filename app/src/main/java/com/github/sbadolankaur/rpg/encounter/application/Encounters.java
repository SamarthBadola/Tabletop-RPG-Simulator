package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.asset.persistence.AssetStore;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.character.application.CharacterCatalog.Choice;
import com.github.sbadolankaur.rpg.character.application.Characters;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Condition;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Table;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Tactics;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Vitals;
import com.github.sbadolankaur.rpg.encounter.persistence.AfflictionStore;
import com.github.sbadolankaur.rpg.encounter.persistence.AfflictionStore.CureChoice;
import com.github.sbadolankaur.rpg.encounter.persistence.EncounterStore;
import com.github.sbadolankaur.rpg.encounter.persistence.HazardStore;
import com.github.sbadolankaur.rpg.engine.affliction.Breath;
import com.github.sbadolankaur.rpg.engine.combat.CombatConditions;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.DeathMode;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance.Boundary;
import com.github.sbadolankaur.rpg.engine.combat.Exhaustion;
import com.github.sbadolankaur.rpg.engine.combat.TurnBudget;
import com.github.sbadolankaur.rpg.engine.dice.RollMode;
import com.github.sbadolankaur.rpg.engine.monster.EncounterXp;
import com.github.sbadolankaur.rpg.engine.monster.MonsterSpawner;
import com.github.sbadolankaur.rpg.engine.monster.MonsterSpawner.HitPointMethod;
import com.github.sbadolankaur.rpg.engine.reaction.ReactionReplay.Point;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import com.github.sbadolankaur.rpg.platform.web.CreatureCards;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Encounters {
  static final Comparator<Entry> ORDER =
      Comparator.<Entry, Integer>comparing(
              Entry::initiative, Comparator.nullsLast(Comparator.reverseOrder()))
          .thenComparing(Entry::tie, Comparator.nullsLast(Comparator.naturalOrder()))
          .thenComparingInt(Entry::ordinal);
  private final Campaigns campaigns;
  private final Characters characters;
  private final EncounterCommands commands;
  private final EncounterStore store;
  private final CombatRoster roster;
  private final AfflictionStore afflictions;
  private final HazardStore hazards;
  private final AssetStore assets;

  Encounters(
      Campaigns campaigns,
      Characters characters,
      EncounterCommands commands,
      EncounterStore store,
      CombatRoster roster,
      AfflictionStore afflictions,
      HazardStore hazards,
      AssetStore assets) {
    this.campaigns = campaigns;
    this.characters = characters;
    this.commands = commands;
    this.store = store;
    this.roster = roster;
    this.afflictions = afflictions;
    this.hazards = hazards;
    this.assets = assets;
  }

  public List<Table> list(UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    return store.list(campaign);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public View view(UUID campaign, UUID id, UUID actor, long before, int limit) {
    campaigns.requireDm(campaign, actor);
    Table table = commands.require(campaign, id, false);
    var content = roster.content(campaign, actor);
    var entries = store.entries(id);
    var images = assets.encounterImages(campaign, id);
    var rows =
        entries.stream()
            .filter(Encounters::present)
            .sorted(ORDER)
            .map(
                entry -> {
                  var creature = roster.load(campaign, actor, entry, content);
                  return new Combatant(
                      entry.id(),
                      creature.name(),
                      entry.initiative(),
                      creature.vitals().health(),
                      entry.breath(),
                      entry.underwater(),
                      entry.lightOverride(),
                      creature.speed(),
                      creature.vitals().exhaustion(),
                      entry.tactics().stealth() == null
                          ? Set.of()
                          : entry.tactics().stealth().ties(),
                      entry.tactics().surprised(),
                      entry.tactics().deathSaveDue(),
                      creature.conditions().stream().sorted().toList(),
                      creature.attacks().stream()
                          .map(option -> new Choice(option.key(), option.label()))
                          .toList(),
                      creature.resources(),
                      creature.features(),
                      SpellConditions.canWake(creature)
                          || CombatPoisons.canShake(
                              creature, afflictions.forCombatant(entry.id()).values()),
                      SpellConditions.canEscapeWeb(creature),
                      creature.vitals().effects().stream()
                          .anyMatch(
                              effect ->
                                  effect.escape() != null && effect.escape().object() != null),
                      creature.conditions().stream()
                          .anyMatch(key -> key.startsWith(ThrownItems.FIRE_PREFIX)),
                      creature.vitals().effects().stream()
                          .anyMatch(ConditionInstance::concentrationRecord),
                      creature.vitals().effects().stream()
                          .filter(effect -> effect.spell() != null && effect.source() != null)
                          .collect(
                              Collectors.toMap(
                                  ConditionInstance::source,
                                  effect ->
                                      content
                                          .find("spell", effect.spell().key())
                                          .map(value -> value.name())
                                          .orElse(effect.spell().key()),
                                  (first, second) -> first,
                                  java.util.TreeMap::new))
                          .entrySet()
                          .stream()
                          .map(effect -> new Choice(effect.getKey().toString(), effect.getValue()))
                          .toList(),
                      entry.tactics().pendingSpells().stream()
                          .filter(spell -> !spell.held() && spell.dueRound() == table.round())
                          .map(
                              spell ->
                                  new Choice(
                                      spell.instance().toString(),
                                      content
                                          .find("spell", spell.cast().spellKey())
                                          .orElseThrow()
                                          .name()))
                          .toList(),
                      entry.tactics().pendingSpells().stream()
                          .filter(CombatSpellcasting.PendingSpell::held)
                          .map(
                              spell ->
                                  new Choice(
                                      spell.instance().toString(), spell.cast().readiedTrigger()))
                          .toList(),
                      entry.monster() == null
                          ? List.of()
                          : MonsterTraits.usableActions(
                              content.find("monster", entry.monster()).orElseThrow().fields(),
                              entry),
                      entry.state().form(),
                      entry.monster() == null
                          ? List.of()
                          : MonsterTraits.formKeys(
                              content.find("monster", entry.monster()).orElseThrow().fields()),
                      entry.state().legendaryPoints(),
                      !MonsterTraits.effects(content, entry, "sunlight_sensitivity").isEmpty(),
                      entry.state().inSunlight(),
                      entry.monster() != null,
                      images.get(entry.id()),
                      CreatureCards.state(
                          creature.vitals().health().current(),
                          creature.vitals().health().state() == CombatHealth.State.DEAD,
                          creature.conditions().contains("srd-5.1:unconscious")));
                })
            .toList();
    var players =
        table.phase() == Phase.FINISHED
            ? List.<Choice>of()
            : characters.list(campaign, actor).stream()
                .map(view -> new Choice(view.id().toString(), view.name()))
                .toList();
    var monsters =
        content.index().values().stream()
            .filter(definition -> definition.kind().equals("monster"))
            .map(definition -> new Choice(definition.key(), definition.name()))
            .distinct()
            .sorted(Comparator.comparing(Choice::label))
            .toList();
    if (before < 1 || limit < 1 || limit > 200) throw EncounterCommands.invalid();
    var events = store.log(id, actor, true, before, limit);
    long seconds = commands.gameSeconds(campaign);
    var afflictionRows =
        afflictions.inEncounter(id, null).stream()
            .collect(
                Collectors.groupingBy(
                    AfflictionStore.Active::target,
                    Collectors.mapping(AfflictionStore.Active::affliction, Collectors.toList())))
            .entrySet()
            .stream()
            .collect(
                Collectors.toUnmodifiableMap(
                    Map.Entry::getKey,
                    entry -> AfflictionSheets.project(content, seconds, entry.getValue())));
    return new View(
        table,
        rows,
        players,
        monsters,
        events,
        ties(
            entries.stream()
                .filter(
                    entry ->
                        rows.stream()
                            .noneMatch(
                                row ->
                                    row.id().equals(entry.id())
                                        && row.health().state() == State.DEAD))
                .toList(),
            table.mapId() == null || table.phase() == Phase.SETUP || table.phase() == Phase.FINISHED
                ? List.of()
                : MovingTraps.onMap(commands.mapContext(campaign, id, actor))),
        store.latestReversible(id).map(EncounterStore.Event::id).orElse(null),
        CombatStealth.suggestions(entries),
        conditionNames(content),
        table.phase() == Phase.FINISHED ? store.latestRecap(id).orElse(null) : null,
        afflictions.activeCures(id).stream().collect(Collectors.groupingBy(CureChoice::target)),
        table.inLair() && table.phase() == Phase.ACTIVE
            ? MonsterLairs.entries(content, entries, entry -> entry.npcVitals().health().state())
            : List.of(),
        hazards.forActiveScene(campaign).stream()
            .filter(instance -> instance.state().canFire())
            .flatMap(
                instance ->
                    content.find("hazard", instance.definitionKey()).stream()
                        .map(definition -> new Choice(instance.id().toString(), definition.name())))
            .toList(),
        CombatAfflictions.choices(content, "affliction"),
        CombatAfflictions.choices(content, "afflictionTable"),
        CombatAfflictions.choices(content, "poison"),
        afflictionRows,
        EncounterXp.total(
            entries.stream()
                .filter(Encounters::present)
                .filter(entry -> entry.monster() != null)
                .map(
                    entry ->
                        new EncounterXp.Participant(
                            ((Map<?, ?>)
                                    content
                                        .find("monster", entry.monster())
                                        .orElseThrow()
                                        .fields()
                                        .get("challenge"))
                                .get("cr"),
                            entry.state().created(),
                            false))
                .toList()));
  }

  @Transactional(readOnly = true)
  public String currentTurn(UUID campaign, UUID actor) {
    campaigns.requireDm(campaign, actor);
    return store.list(campaign).stream()
        .filter(table -> table.phase() == Phase.ACTIVE)
        .findFirst()
        .map(
            table ->
                table.lairTurn()
                    ? "Lair"
                    : store.entries(table.id()).stream()
                        .filter(entry -> entry.id().equals(table.acting()) && present(entry))
                        .findFirst()
                        .map(
                            entry ->
                                roster
                                    .load(campaign, actor, entry, roster.content(campaign, actor))
                                    .name())
                        .orElse(null))
        .orElse(null);
  }

  public List<PlayerEvent> visibleEvents(UUID campaign, UUID id, UUID reader) {
    campaigns.requireMember(campaign, reader);
    commands.require(campaign, id, false);
    return store.log(id, reader, false, Long.MAX_VALUE, 50).stream()
        .map(
            event ->
                new PlayerEvent(
                    event.type(),
                    event.payload().path("text").asString(),
                    event.gameSeconds(),
                    event.round()))
        .toList();
  }

  public Reply add(UUID campaign, UUID id, UUID actor, Envelope envelope, Join form) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "add-combatants",
        form,
        false,
        context -> {
          if ((form.character() == null) == (form.monster() == null)
              || form.count() < 1
              || form.count() > 20
              || form.character() != null && (form.count() != 1 || form.deathMode() != null))
            throw EncounterCommands.invalid();
          if (context.table.phase() == Phase.FINISHED || context.table.phase() == Phase.INITIATIVE)
            throw new CampaignException(Code.ENCOUNTER_STARTED);
          boolean active = context.table.phase() == Phase.ACTIVE;
          if (!form.caughtOffGuard().isEmpty()) {
            if (!active
                || new java.util.HashSet<>(form.caughtOffGuard()).size()
                    != form.caughtOffGuard().size()) throw EncounterCommands.invalid();
            context.preflight(List.of("midCombatSurprise"));
            if (!context.setting("midCombatSurprise", Boolean.class))
              throw EncounterCommands.invalid();
            for (UUID surprised : form.caughtOffGuard()) {
              var target = CombatActions.target(context, surprised).entry();
              context.update(target.tactics(target.tactics().surprise(true)));
            }
          }
          if (active
              && campaigns.requireDm(campaign, actor).sessionState()
                  != com.github.sbadolankaur.rpg.campaign.application.CampaignView.SessionState
                      .ACTIVE) throw new CampaignException(Code.SESSION_NOT_ACTIVE);
          if (!active
              && (form.fixed() != null || form.nextRound() || form.mode() != RollMode.NORMAL))
            throw EncounterCommands.invalid();
          if (context.entries.values().stream().filter(Encounters::present).count() + form.count()
              > 100) throw EncounterCommands.invalid();

          var conditions =
              form.condition() == null
                  ? List.<Condition>of()
                  : List.of(new Condition(conditionKey(context, form.condition()), null));
          int nextRound = active ? context.table.round() : 1;
          if (active && form.nextRound()) nextRound++;
          if (form.character() != null) characters.sheet(campaign, actor, form.character());
          var existing =
              form.character() == null
                  ? null
                  : context.entries.values().stream()
                      .filter(entry -> form.character().equals(entry.character()))
                      .findFirst()
                      .orElse(null);
          if (existing != null && present(existing)) throw EncounterCommands.invalid();

          Integer shared = null;
          if (active && form.monster() != null && form.count() > 1 && !form.created())
            context.preflight(List.of("groupInitiative"));
          if (form.created() && form.monster() == null) throw EncounterCommands.invalid();
          if (form.controller() != null
              && (!form.created() || !campaigns.isMember(campaign, form.controller())))
            throw EncounterCommands.invalid();
          // A group made at once rolls once and acts as one entry (RS-MON-039).
          boolean group =
              active
                  && form.monster() != null
                  && form.count() > 1
                  && (form.created() || context.setting("groupInitiative", Boolean.class));
          var monster =
              form.monster() == null ? null : roster.monster(context.content, form.monster());
          var added = new ArrayList<UUID>();
          for (int i = 0; i < form.count(); i++) {
            var tactics =
                Tactics.initial(nextRound, form.surprised(), conditions)
                    .deathMode(form.deathMode());
            if (existing != null) {
              context.update(
                  existing.tactics(tactics.retainLastTurn(existing.tactics().lastTurn())));
              if (active && existing.initiative() != null)
                scheduleArrival(context, existing.id(), form.nextRound());
              if (!form.hiddenFrom().isEmpty())
                CombatStealth.hide(
                    context, context.creature(existing.id()), form.hiddenFrom(), form.hiddenFrom());
              added.add(existing.id());
              continue;
            }
            UUID row = ServerIds.at(Instant.now());
            Vitals npc = null;
            if (monster != null) {
              var hp = monster.path("hp");
              var starting =
                  MonsterSpawner.hitPoints(
                      hp.path("average").asInt(),
                      hp.path("dice").asString(),
                      HitPointMethod.valueOf(context.setting("monsterHp", String.class)),
                      context.random());
              int maximum = starting.maximum();
              npc = new Vitals(CombatHealth.of(maximum, maximum, 0), null, Set.of());
              if (starting.roll() != null) context.dice("Monster hit points", row, starting.roll());
            }
            int ordinal =
                context.entries.values().stream().mapToInt(Entry::ordinal).max().orElse(0) + 1;
            var entry =
                new Entry(
                    row,
                    form.character(),
                    form.monster(),
                    ordinal,
                    null,
                    null,
                    tactics,
                    npc,
                    monster == null
                        ? null
                        : MonsterTraits.initial(
                                context
                                    .content
                                    .find("monster", form.monster())
                                    .orElseThrow()
                                    .fields())
                            .created(form.created(), form.controller()));
            context.add(entry);
            var creature = context.creature(row);
            if (active) {
              int initiative =
                  group && shared != null
                      ? shared
                      : form.fixed() == null
                          ? initiative(context, row, creature.initiative(), form.mode())
                          : form.fixed();
              if (group) shared = initiative;
              assignInitiative(context, entry, initiative);
              scheduleArrival(context, row, form.nextRound());
            }
            if (!form.hiddenFrom().isEmpty())
              CombatStealth.hide(
                  context, context.creature(row), form.hiddenFrom(), form.hiddenFrom());
            added.add(row);
          }
          context.dm("CombatantsAdded", Map.of("ids", added));
          context.result("combatantIds", added);
        });
  }

  static void scheduleArrival(Context context, UUID row, boolean nextRound) {
    var entry = context.entries.get(row);
    var current = context.entries.get(context.table.acting());
    boolean passed = current != null && ORDER.compare(entry, current) <= 0;
    int firstRound = context.table.round() + (nextRound || passed ? 1 : 0);
    context.update(entry.tactics(entry.tactics().assigned(firstRound)));
  }

  public Reply remove(UUID cp, UUID id, UUID actor, Envelope envelope, UUID combatant) {
    return commands.run(
        cp,
        id,
        actor,
        envelope,
        "remove-combatant",
        combatant,
        false,
        context -> resolveRemove(context, combatant));
  }

  static void resolveRemove(Context context, UUID combatant) {
    var entry = context.creature(combatant).entry();
    if (context.table.phase() == Phase.FINISHED || !present(entry))
      throw EncounterCommands.invalid();
    if (context.table.phase() == Phase.ACTIVE) context.requireActiveSession();
    if (context.table.phase() == Phase.SETUP) context.remove(combatant);
    else {
      CombatEffects.leaveEncounter(context, context.creature(combatant));
      var leaving = context.creature(combatant).entry();
      context.update(leaving.removed());
    }
    context.dm("CombatantRemoved", Map.of("combatantId", combatant));
    // Before the first turn nobody is acting, and removing a tied creature may be what ends the
    // tie.
    if (context.table.phase() == Phase.INITIATIVE && ties(context).isEmpty()) nextTurn(context);
    else if (combatant.equals(context.table.acting())) nextTurn(context);
  }

  public Reply start(UUID cp, UUID id, UUID actor, Envelope envelope, Set<UUID> surprised) {
    var chosen = surprised.stream().sorted().toList();
    return commands.run(
        cp, id, actor, envelope, "start", chosen, true, context -> resolveStart(context, chosen));
  }

  static void resolveStart(Context context, List<UUID> chosen) {
    if (context.table.phase() != Phase.SETUP) throw new CampaignException(Code.ENCOUNTER_STARTED);
    context.requireNoOtherRunningEncounter();
    context.joinQueuedCreatures();
    if (context.entries.size() < 2 || !context.entries.keySet().containsAll(chosen))
      throw EncounterCommands.invalid();
    if (context.entries.values().stream()
        .filter(row -> row.monster() != null)
        .collect(Collectors.groupingBy(Entry::monster, Collectors.counting()))
        .values()
        .stream()
        .anyMatch(count -> count > 1)) context.preflight(List.of("groupInitiative"));
    boolean grouped =
        context.entries.values().stream()
                .filter(e -> e.monster() != null)
                .collect(Collectors.groupingBy(Entry::monster, Collectors.counting()))
                .values()
                .stream()
                .anyMatch(count -> count > 1)
            && context.setting("groupInitiative", Boolean.class);
    Map<String, Integer> groupRolls = new HashMap<>();
    for (var entry : List.copyOf(context.entries.values())) {
      var creature = context.creature(entry.id());
      int rolled =
          grouped && entry.monster() != null
              ? groupRolls.computeIfAbsent(
                  entry.monster(),
                  key -> initiative(context, entry.id(), creature.initiative(), RollMode.NORMAL))
              : initiative(context, entry.id(), creature.initiative(), RollMode.NORMAL);
      var tactics =
          entry.tactics().surprise(entry.tactics().surprised() || chosen.contains(entry.id()));
      context.update(entry.initiative(rolled, null).tactics(tactics));
    }
    context.dm("InitiativeRolled", Map.of("combatants", context.entries.size()));
    context.table = context.table.position(Phase.INITIATIVE, 1, null, TurnBudget.start());
    if (ties(context).isEmpty()) nextTurn(context);
  }

  static int initiative(Context context, UUID id, int modifier, RollMode mode) {
    var penalties =
        CombatAfflictions.penalties(
            context,
            id,
            com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources.RollKind.INITIATIVE,
            com.github.sbadolankaur.rpg.engine.kernel.Ability.DEX);
    var creature = context.creature(id);
    if (!penalties.isEmpty() || MappedSight.fearSourceInLine(context, creature, false))
      mode = mode == RollMode.ADVANTAGE ? RollMode.NORMAL : RollMode.DISADVANTAGE;
    var roll = CombatRolls.d20("Initiative modifier", modifier, mode, context.random());
    context.dice("Initiative", id, roll);
    context.recharge(
        creature, com.github.sbadolankaur.rpg.engine.rest.RestResolver.Trigger.ROLL_INITIATIVE);
    return roll.total();
  }

  static void assignInitiative(Context context, Entry entry, int initiative) {
    for (var other : List.copyOf(context.entries.values())) {
      if (other.id().equals(entry.id()) || !present(other)) continue;
      if (Integer.valueOf(initiative).equals(other.initiative()))
        context.update(other.initiative(initiative, null));
    }
    context.update(entry.initiative(initiative, null));
  }

  public Reply ties(UUID cp, UUID id, UUID actor, Envelope envelope, Tie form) {
    return commands.run(
        cp,
        id,
        actor,
        envelope,
        "initiative-ties",
        form,
        true,
        context -> resolveTies(context, form));
  }

  static void resolveTies(Context context, Tie form) {
    var expected = ties(context);
    if (expected.isEmpty() || form.rollOff() == !form.order().isEmpty())
      throw EncounterCommands.invalid();
    List<UUID> order;
    if (form.rollOff()) {
      var rolled = new HashMap<UUID, Integer>();
      for (UUID combatant : expected) {
        var roll = CombatRolls.d20("Roll-off", 0, RollMode.NORMAL, context.random());
        context.dice("Initiative tie-break", combatant, roll);
        rolled.put(combatant, roll.total());
      }
      order =
          expected.stream()
              .sorted(
                  Comparator.<UUID>comparingInt(rolled::get)
                      .reversed()
                      .thenComparing(UUID::compareTo))
              .toList();
    } else {
      if (form.order().size() != expected.size()
          || !new HashSet<>(form.order()).containsAll(expected)) throw EncounterCommands.invalid();
      order = form.order();
    }
    for (int i = 0; i < order.size(); i++) {
      var entry = context.entries.get(order.get(i));
      if (entry != null) context.update(entry.initiative(entry.initiative(), i));
    }
    for (int i = 0; i < order.size(); i++) {
      var trap = context.traps().get(order.get(i));
      if (trap != null) MovingTraps.setTie(context, trap, i);
    }
    context.dm("InitiativeTiesResolved", Map.of("order", order));
    if (context.table.phase() == Phase.INITIATIVE && ties(context).isEmpty()) nextTurn(context);
  }

  public Reply lairAction(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, MonsterLairs.Use use) {
    return commands.run(
        campaign,
        encounter,
        actor,
        envelope,
        "lair-actions",
        use,
        true,
        context -> MonsterLairs.execute(context, use));
  }

  public Reply monsterAction(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, MonsterActions.Use use) {
    return commands.run(
        campaign, encounter, actor, envelope, "monster-actions", use, true, context -> {});
  }

  public enum BreathAction {
    HOLD,
    CHOKE,
    BREATHE
  }

  public record BreathChange(UUID targetId, BreathAction breath) {
    public BreathChange {
      if (targetId == null) throw CombatSpellcasting.invalid("targetId", "REQUIRED");
      if (breath == null) throw CombatSpellcasting.invalid("breath", "REQUIRED");
    }
  }

  public Reply changeBreath(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, BreathChange breath) {
    return commands.run(
        campaign,
        encounter,
        actor,
        envelope,
        "breath-changes",
        breath,
        true,
        context -> CombatEnvironment.changeBreath(context, breath));
  }

  public record UnderwaterChange(UUID targetId, boolean underwater) {
    public UnderwaterChange {
      if (targetId == null) throw CombatSpellcasting.invalid("targetId", "REQUIRED");
    }
  }

  public record LightOverride(
      UUID targetId, com.github.sbadolankaur.rpg.engine.light.LightLevel light) {
    public LightOverride {
      if (targetId == null) throw CombatSpellcasting.invalid("targetId", "REQUIRED");
    }
  }

  public record SightDecision(UUID viewerId, UUID targetId, String sight, Boolean tremorConfirmed) {
    public SightDecision {
      if (viewerId == null) throw CombatSpellcasting.invalid("viewerId", "REQUIRED");
      if (targetId == null) throw CombatSpellcasting.invalid("targetId", "REQUIRED");
      if (viewerId.equals(targetId)) throw CombatSpellcasting.invalid("targetId", "INCORRECT");
      if (sight == null && tremorConfirmed == null)
        throw CombatSpellcasting.invalid("sight", "REQUIRED");
      if (sight != null
          && !Set.of("AUTOMATIC", "SEEN", "SEEN_OBSCURED", "NOT_SEEN").contains(sight))
        throw CombatSpellcasting.invalid("sight", "INCORRECT");
    }
  }

  public Reply sightRuling(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, SightDecision input) {
    return commands.run(
        campaign,
        encounter,
        actor,
        envelope,
        "sight-rulings",
        input,
        true,
        context -> {
          if (!context.automaticSight() || context.table.phase() == Phase.FINISHED)
            throw CombatSpellcasting.invalid("sight", "INCORRECT");
          var viewer = placedForSight(context, input.viewerId(), "viewerId");
          var target = placedForSight(context, input.targetId(), "targetId");
          var previous = context.sight().ruling(context.creature(viewer.id()), target.id());
          if (previous == null)
            previous = new EncounterState.SightRuling(context.sight().sceneId, null, false);
          var sight =
              switch (input.sight()) {
                case null -> previous.override();
                case "AUTOMATIC" -> null;
                default ->
                    com.github.sbadolankaur.rpg.engine.vision.SightState.valueOf(input.sight());
              };
          boolean tremor =
              input.tremorConfirmed() == null
                  ? previous.tremorConfirmed()
                  : input.tremorConfirmed();
          if (Boolean.TRUE.equals(input.tremorConfirmed())
              && context.creature(viewer.id()).senses().tremorsenseFt() == 0)
            throw CombatSpellcasting.invalid("tremorConfirmed", "INCORRECT");
          var ruling = new EncounterState.SightRuling(context.sight().sceneId, sight, tremor);
          context.update(viewer.tactics(viewer.tactics().sightRuling(target.id(), ruling)));
          var result =
              Map.of(
                  "viewerId",
                  viewer.id(),
                  "targetId",
                  target.id(),
                  "ruling",
                  ruling,
                  "sight",
                  context
                      .sight()
                      .state(context.creature(viewer.id()), context.creature(target.id())),
                  "located",
                  context
                      .sight()
                      .locatedByTremor(
                          context.creature(viewer.id()), context.creature(target.id())));
          context.dm("SightRuled", result);
          result.forEach(context::result);
        });
  }

  private static Entry placedForSight(Context context, UUID id, String field) {
    var entry = context.entries.get(id);
    if (entry == null || !entry.present() || entry.position() == null)
      throw CombatSpellcasting.invalid(field, "INCORRECT");
    return entry;
  }

  public Reply lightOverride(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, LightOverride input) {
    return commands.run(
        campaign,
        encounter,
        actor,
        envelope,
        "light-overrides",
        input,
        false,
        context -> {
          if (context.table.phase() != Phase.ACTIVE)
            throw new CampaignException(Code.NOT_YOUR_TURN);
          var target = CombatActions.target(context, input.targetId());
          context.update(target.entry().lightOverride(input.light()));
          context.dm(
              "EncounterLightOverrideChanged",
              Map.of(
                  "combatantId",
                  input.targetId(),
                  "light",
                  input.light() == null ? "AMBIENT" : input.light().name()));
        });
  }

  public Reply underwater(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, UnderwaterChange input) {
    return commands.run(
        campaign,
        encounter,
        actor,
        envelope,
        "underwater-settings",
        input,
        false,
        context -> {
          if (context.table.phase() != Phase.ACTIVE)
            throw new CampaignException(Code.NOT_YOUR_TURN);
          var target = CombatActions.target(context, input.targetId());
          context.update(target.entry().underwater(input.underwater()));
          context.dm(
              "UnderwaterChanged",
              Map.of("combatantId", input.targetId(), "underwater", input.underwater()));
          context.result("underwater", input.underwater());
        });
  }

  public Reply changeAffliction(
      UUID campaign,
      UUID encounter,
      UUID actor,
      Envelope envelope,
      CombatAfflictions.Change input) {
    return commands.run(
        campaign,
        encounter,
        actor,
        envelope,
        "affliction-changes",
        input,
        false,
        context -> CombatAfflictions.change(context, input));
  }

  public Reply applyAffliction(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, CombatAfflictions.Start input) {
    return commands.run(
        campaign, encounter, actor, envelope, "afflictions", input, true, context -> {});
  }

  public Reply exposePoison(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, CombatPoisons.Exposure input) {
    return commands.run(
        campaign, encounter, actor, envelope, "poison-exposures", input, true, context -> {});
  }

  public Reply checkHazard(
      UUID campaign,
      UUID encounter,
      UUID actor,
      Envelope envelope,
      HazardInteractions.Check input) {
    return commands.run(
        campaign, encounter, actor, envelope, "hazard-checks", input, true, context -> {});
  }

  public Reply triggerHazard(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, HazardInput hazard) {
    return commands.run(
        campaign, encounter, actor, envelope, "hazard-triggers", hazard, true, context -> {});
  }

  public record HazardInput(
      UUID hazardId,
      List<UUID> targetIds,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_DEFAULT)
          Boolean confirmTrigger) {
    public HazardInput(UUID hazardId, List<UUID> targetIds) {
      this(hazardId, targetIds, false);
    }

    public HazardInput {
      confirmTrigger = Boolean.TRUE.equals(confirmTrigger);
      if (hazardId == null) throw CombatSpellcasting.invalid("hazardId", "REQUIRED");
      targetIds = List.copyOf(targetIds);
      if (targetIds.size() > 30 || new java.util.HashSet<>(targetIds).size() != targetIds.size()) {
        throw CombatSpellcasting.invalid("targetIds", "INCORRECT");
      }
    }
  }

  public Reply fall(UUID campaign, UUID encounter, UUID actor, Envelope envelope, FallInput fall) {
    return commands.run(campaign, encounter, actor, envelope, "falls", fall, true, context -> {});
  }

  public record FallInput(UUID targetId, Integer distanceFeet, Integer overrideDice) {
    public FallInput {
      if (targetId == null) throw CombatSpellcasting.invalid("targetId", "REQUIRED");
      if (distanceFeet == null) throw CombatSpellcasting.invalid("distanceFeet", "REQUIRED");
      if (distanceFeet < 0) throw CombatSpellcasting.invalid("distanceFeet", "OUT_OF_RANGE");
      if (overrideDice != null
          && (overrideDice < 0
              || overrideDice > com.github.sbadolankaur.rpg.engine.fall.FallRules.MAXIMUM_DICE)) {
        throw CombatSpellcasting.invalid("overrideDice", "OUT_OF_RANGE");
      }
    }
  }

  public record FormChange(UUID actorId, String form) {}

  public record Sunlight(
      UUID combatantId,
      boolean inSunlight,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          Boolean useMapLight) {}

  /**
   * A DM can override derived sunlight, or provide the flag independently of the map (RS-ENV-007).
   */
  public Reply sunlight(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, Sunlight setting) {
    return commands.run(
        campaign,
        encounter,
        actor,
        envelope,
        "sunlight",
        setting,
        false,
        context -> {
          var entry = context.entries.get(setting.combatantId());
          if (entry == null || entry.monster() == null || !present(entry))
            throw EncounterCommands.invalid();
          if (Boolean.TRUE.equals(setting.useMapLight())) {
            if (!context.mappedLightSourcesEnabled())
              throw CombatSpellcasting.invalid("useMapLight", "INCORRECT");
            context.update(entry.state(entry.state().sunlightFromMap()));
            context.dm("SunlightSet", Map.of("combatantId", entry.id(), "useMapLight", true));
          } else {
            context.update(entry.state(entry.state().inSunlight(setting.inSunlight())));
            context.dm(
                "SunlightSet",
                Map.of("combatantId", entry.id(), "inSunlight", setting.inSunlight()));
          }
        });
  }

  /** Changing form takes an action (RS-MON-024). Nothing else about the stat block is swapped. */
  public Reply formChange(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, FormChange change) {
    return commands.run(
        campaign,
        encounter,
        actor,
        envelope,
        "form-changes",
        change,
        true,
        context -> MonsterTraits.changeForm(context, change.actorId(), change.form()));
  }

  public Reply endTurn(UUID cp, UUID id, UUID actor, Envelope envelope, UUID combatant) {
    return commands.run(
        cp,
        id,
        actor,
        envelope,
        "end-turn",
        combatant,
        true,
        context -> resolveEndTurn(context, combatant));
  }

  static void resolveEndTurn(Context context, UUID combatant) {
    if (context.table.lairTurn() && combatant == null) {
      context.dm("LairTurnEnded", Map.of());
      nextTurn(context);
      return;
    }
    if (combatant == null) throw new CampaignException(Code.NOT_YOUR_TURN);
    var entry = context.acting(combatant).entry();
    if (!ties(context).isEmpty()) throw EncounterCommands.invalid();
    var current = context.creature(combatant);
    if (entry.tactics().deathSaveDue() && current.vitals().health().state() == State.DYING) {
      resolveDeathSave(context, current);
    }
    var updated = context.entries.get(combatant);
    context.update(updated.tactics(updated.tactics().end().deathSave(false)));
    SpellConditions.repeatAtEndOfTurn(context, combatant);
    CombatPoisons.repeatAtEndOfTurn(context, combatant);
    CombatSpellcasting.expireDelayed(context, combatant);
    CombatEffects.expire(context, combatant, Boundary.END);
    context.dm("TurnEnded", Map.of("combatantId", combatant));
    EncounterFalls.endTurn(context, combatant);
    LegendaryActions.afterTurnEnd(context, combatant);
    nextTurn(context);
  }

  public Reply endTrap(UUID campaign, UUID id, UUID actor, Envelope envelope, UUID hazardId) {
    return commands.run(
        campaign,
        id,
        actor,
        envelope,
        "trap-ends",
        java.util.Collections.singletonMap("hazardId", hazardId),
        true,
        context -> MovingTraps.end(context, hazardId));
  }

  public Reply deathSave(UUID cp, UUID id, UUID actor, Envelope envelope, UUID combatant) {
    return commands.run(
        cp,
        id,
        actor,
        envelope,
        "death-saves",
        combatant,
        true,
        context -> resolveExplicitDeathSave(context, combatant));
  }

  static void resolveExplicitDeathSave(Context context, UUID combatant) {
    var current = context.acting(combatant);
    if (!current.entry().tactics().deathSaveDue()
        || current.vitals().health().state() != State.DYING) throw EncounterCommands.invalid();
    resolveDeathSave(context, current);
  }

  public Reply finish(UUID cp, UUID id, UUID actor, Envelope envelope) {
    return commands.run(
        cp,
        id,
        actor,
        envelope,
        "end",
        Map.of(),
        false,
        context -> {
          if (context.table.phase() != Phase.ACTIVE) throw EncounterCommands.invalid();
          finish(context);
        });
  }

  static void finish(Context context) {
    for (var entry : List.copyOf(context.entries.values())) {
      SpellFocus.expireReadied(context, entry.id(), true);
      CombatEffects.leaveEncounter(context, context.creature(entry.id()));
      CombatStealth.clear(context, context.creature(entry.id()));
    }
    MovingTraps.leaveEncounter(context);
    context.table =
        context.table.position(Phase.FINISHED, context.table.round(), null, TurnBudget.start());
    var recap = context.recap();
    context.dm(
        "EncounterEnded",
        Map.of(
            "rounds",
            recap.rounds(),
            "fallen",
            recap.fallen(),
            "resourcesSpent",
            recap.resourcesSpent()));
    context.result("recap", recap);
  }

  static boolean present(Entry entry) {
    return entry.present();
  }

  private record InitiativeTie(UUID id, Integer index) {}

  /**
   * The ties still to break. A dead creature takes no turn, so it never needs a place in the order.
   */
  static List<UUID> ties(Context context) {
    var alive =
        context.entries.values().stream()
            .filter(Encounters::present)
            .filter(entry -> context.creature(entry.id()).vitals().health().state() != State.DEAD)
            .toList();
    return ties(alive, MovingTraps.onMap(context));
  }

  private static List<UUID> ties(Iterable<Entry> roster, List<HazardStore.Trap> traps) {
    Map<Integer, List<InitiativeTie>> groups = new java.util.TreeMap<>(Comparator.reverseOrder());
    for (var entry : roster) {
      if (present(entry) && entry.initiative() != null)
        groups
            .computeIfAbsent(entry.initiative(), number -> new ArrayList<>())
            .add(new InitiativeTie(entry.id(), entry.tie()));
    }
    for (var trap : traps) {
      var progress = trap.progress();
      groups
          .computeIfAbsent(progress.initiative(), number -> new ArrayList<>())
          .add(new InitiativeTie(trap.id(), progress.tie()));
    }
    return groups.values().stream()
        .filter(
            group -> group.size() > 1 && group.stream().anyMatch(entry -> entry.index() == null))
        .findFirst()
        .orElse(List.of())
        .stream()
        .map(InitiativeTie::id)
        .toList();
  }

  private static void nextTurn(Context context) {
    int round = context.table.round();
    long previous = context.seconds;
    Entry next;
    while (true) {
      var remaining =
          context.entries.values().stream()
              .filter(Encounters::present)
              .filter(entry -> context.creature(entry.id()).vitals().health().state() != State.DEAD)
              .sorted(ORDER)
              .toList();
      if (remaining.isEmpty()) {
        finish(context);
        return;
      }
      var possible = eligible(remaining, round);
      var trap = MovingTraps.next(context, round);
      boolean lair = MonsterLairs.due(context, remaining, possible, round);
      if (trap != null
          && (!lair || trap.progress().initiative() >= MonsterLairs.INITIATIVE)
          && (possible.isEmpty() || MovingTraps.before(trap, possible.getFirst()))) {
        if (round != context.table.round()) {
          context.table = context.table.position(Phase.INITIATIVE, round, null, TurnBudget.start());
          context.sweepRoundClock(previous);
          previous = context.seconds;
        }
        MovingTraps.turn(context, trap, round);
        continue;
      }
      if (lair) {
        MonsterLairs.start(context, round, previous);
        return;
      }
      if (!possible.isEmpty()) {
        next = possible.getFirst();
        break;
      }
      round++;
      long seconds = context.setting("roundAdvanceSeconds", Long.class);
      context.seconds = Math.addExact(context.seconds, seconds);
      context.dm("RoundEnded", Map.of("advanceSeconds", seconds));
    }
    context.update(next.tactics(next.tactics().start(round)));
    context.table = context.table.position(Phase.ACTIVE, round, next.id(), TurnBudget.start());
    context.sweepRoundClock(previous);
    SpellFocus.expireReadied(context, next.id(), false);
    CombatEffects.expire(context, next.id(), Boundary.START);
    context.dm("TurnStarted", Map.of("combatantId", next.id()));
    CombatEnvironment.startTurn(context, next.id());
    CombatPoisons.repeatAtStartOfTurn(context, next.id());
    ThrownItems.atTurnStart(context, next.id());
    SpellConditions.startTurn(context, next.id());
    MonsterTraits.startOfTurn(context, next.id());
    MappedHazards.startTurn(context, next.id());
    var creature = context.creature(next.id());
    if (creature.vitals().health().state() == State.DYING
        && !creature.entry().state().dyingByTrait()) {
      context.update(creature.entry().tactics(creature.entry().tactics().deathSave(true)));
    }
  }

  private static List<Entry> eligible(List<Entry> roster, int round) {
    return roster.stream()
        .filter(
            entry -> entry.tactics().firstRound() <= round && entry.tactics().lastTurn() < round)
        .toList();
  }

  static void resolveDeathSave(Context context, CombatRoster.Creature creature) {
    RollMode mode =
        Exhaustion.disadvantagesAttacksAndSaves(creature.vitals().exhaustion())
                || !CombatAfflictions.penalties(
                        context,
                        creature.entry().id(),
                        com.github.sbadolankaur.rpg.engine.kernel.AdvantageSources.RollKind
                            .DEATH_SAVE,
                        null)
                    .isEmpty()
            ? RollMode.DISADVANTAGE
            : RollMode.NORMAL;
    if (creature.vitals().inspiration() != null) context.preflight(List.of("rollDecisionInfo"));
    var roll = CombatRolls.d20("Death save", 0, mode, context.random());
    UUID id = creature.entry().id();
    context.dice("DeathSave", id, roll);
    roll =
        CombatFeatures.inspireRoll(
            context,
            creature,
            roll,
            Point.AFTER_SAVE_ROLL,
            roll.naturalD20() != 1 && (roll.naturalD20() == 20 || roll.total() >= 10));
    creature = context.creature(id);
    context.update(creature.entry().tactics(creature.entry().tactics().deathSave(false)));
    var after =
        context.health(
            creature, creature.vitals().health().deathSave(roll.naturalD20(), roll.total()));
    context.dm(
        "DeathSaveResolved",
        Map.of("combatantId", creature.entry().id(), "health", after.health()));
  }

  static String conditionKey(Context context, String key) {
    if (key == null
        || !CombatConditions.names().containsKey(key)
            && context.content.find("condition", key).isEmpty()) throw EncounterCommands.invalid();
    return key;
  }

  private static Map<String, String> conditionNames(
      com.github.sbadolankaur.rpg.engine.content.ContentSet content) {
    var names = new java.util.TreeMap<>(CombatConditions.names());
    content.index().values().stream()
        .filter(definition -> "condition".equals(definition.kind()))
        .forEach(definition -> names.put(definition.key(), definition.name()));
    return names;
  }

  public record Join(
      UUID character,
      String monster,
      int count,
      RollMode mode,
      Integer fixed,
      boolean nextRound,
      String condition,
      boolean surprised,
      DeathMode deathMode,
      List<UUID> hiddenFrom,
      List<UUID> caughtOffGuard,
      boolean created,
      UUID controller) {
    public Join(
        UUID character,
        String monster,
        int count,
        RollMode mode,
        Integer fixed,
        boolean nextRound,
        String condition,
        boolean surprised,
        DeathMode deathMode,
        List<UUID> hiddenFrom,
        List<UUID> caughtOffGuard) {
      this(
          character,
          monster,
          count,
          mode,
          fixed,
          nextRound,
          condition,
          surprised,
          deathMode,
          hiddenFrom,
          caughtOffGuard,
          false,
          null);
    }

    public Join {
      hiddenFrom = List.copyOf(hiddenFrom);
      caughtOffGuard = List.copyOf(caughtOffGuard);
    }
  }

  public record Tie(List<UUID> order, boolean rollOff) {
    public Tie {
      order = List.copyOf(order);
    }
  }

  public record View(
      Table table,
      List<Combatant> combatants,
      List<Choice> characters,
      List<Choice> monsters,
      List<EncounterStore.Event> events,
      List<UUID> tieIds,
      UUID reversible,
      Set<UUID> surpriseSuggestions,
      Map<String, String> conditionNames,
      Recap recap,
      Map<UUID, List<CureChoice>> cureChoices,
      List<MonsterLairs.Source> lairSources,
      List<Choice> readyHazards,
      List<Choice> afflictionDefinitions,
      List<Choice> afflictionTables,
      List<Choice> poisonDefinitions,
      Map<UUID, List<com.github.sbadolankaur.rpg.character.application.CharacterAfflictions.Line>>
          afflictions,
      long encounterXp) {
    public int lairOrderIndex() {
      if (lairSources.isEmpty() && !table.lairTurn()) return -1;
      return (int)
          combatants.stream()
              .takeWhile(
                  entry ->
                      entry.initiative() != null && entry.initiative() >= MonsterLairs.INITIATIVE)
              .count();
    }
  }

  public record Recap(int rounds, List<String> fallen, Map<String, Integer> resourcesSpent) {}

  public record Combatant(
      UUID id,
      String name,
      Integer initiative,
      CombatHealth health,
      Breath breath,
      boolean underwater,
      com.github.sbadolankaur.rpg.engine.light.LightLevel lightOverride,
      int speed,
      int exhaustion,
      Set<UUID> stealthTies,
      boolean surprised,
      boolean deathSaveDue,
      List<String> conditions,
      List<Choice> attacks,
      Map<String, Integer> resources,
      Set<String> features,
      boolean canWake,
      boolean webRestrained,
      boolean hasRestrainingObject,
      boolean burningFromItem,
      boolean concentrating,
      List<Choice> removableSpellEffects,
      List<Choice> delayedSpells,
      List<Choice> readiedSpells,
      List<String> monsterActions,
      String form,
      List<String> forms,
      int legendaryPoints,
      boolean sunlightSensitive,
      boolean inSunlight,
      boolean monster,
      String portraitAssetId,
      String cardState) {}

  public record PlayerEvent(String type, String text, long gameSeconds, int round) {}
}
