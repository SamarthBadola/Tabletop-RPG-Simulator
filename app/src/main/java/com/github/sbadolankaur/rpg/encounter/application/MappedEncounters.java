package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.asset.persistence.AssetStore;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.encounter.persistence.BattleMapStore;
import com.github.sbadolankaur.rpg.engine.combat.CombatConditions;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover;
import com.github.sbadolankaur.rpg.engine.equipment.CreatureSize;
import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.DistanceMetric;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import com.github.sbadolankaur.rpg.engine.grid.JavaPathfinder;
import com.github.sbadolankaur.rpg.engine.grid.MovementCostMap;
import com.github.sbadolankaur.rpg.engine.grid.geometry.CoverCalculator;
import com.github.sbadolankaur.rpg.engine.grid.geometry.Lattice;
import com.github.sbadolankaur.rpg.engine.grid.geometry.LineOfSight;
import com.github.sbadolankaur.rpg.engine.vision.SightState;
import com.github.sbadolankaur.rpg.platform.web.CreatureCards;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MappedEncounters {
  private final EncounterCommands commands;
  private final BattleMapStore maps;
  private final BattleMaps battleMaps;
  private final CppPathfinderClient pathfinder;
  private final AssetStore assets;

  MappedEncounters(
      EncounterCommands commands,
      BattleMapStore maps,
      BattleMaps battleMaps,
      CppPathfinderClient pathfinder,
      AssetStore assets) {
    this.commands = commands;
    this.maps = maps;
    this.battleMaps = battleMaps;
    this.pathfinder = pathfinder;
    this.assets = assets;
  }

  public record Assignment(UUID mapId) {}

  public record Placement(UUID combatantId, Cell cell) {
    public Placement {
      if (combatantId == null) throw CombatSpellcasting.invalid("combatantId", "REQUIRED");
    }
  }

  public record Move(UUID actorId, Cell destination) {
    public Move {
      if (actorId == null) throw CombatSpellcasting.invalid("actorId", "REQUIRED");
      if (destination == null) throw CombatSpellcasting.invalid("destination", "REQUIRED");
    }
  }

  public record Token(
      UUID combatantId,
      String name,
      Cell position,
      int span,
      boolean monster,
      String portraitAssetId,
      String cardState) {}

  public record GroundToken(UUID itemId, String name, Cell position, boolean lightSource) {}

  public record TrapToken(
      UUID hazardId,
      String name,
      String text,
      Cell position,
      int span,
      int initiative,
      int orderIndex) {}

  public record MapView(
      BattleMaps.View map,
      List<Token> tokens,
      List<GroundToken> groundItems,
      boolean itemLighting,
      List<TrapToken> traps) {}

  public record Preview(
      List<Cell> path,
      int costFeet,
      int costScaled,
      boolean withinMovement,
      boolean difficultTerrain,
      List<Token> opportunityAttackers) {}

  public Reply assign(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, Assignment input) {
    return commands.run(
        campaign,
        encounter,
        actor,
        envelope,
        "map-assignments",
        input,
        false,
        context -> {
          setup(context);
          if (input.mapId() != null && maps.ready(campaign, input.mapId()).isEmpty())
            throw CombatSpellcasting.invalid("mapId", "UNKNOWN_VALUE");
          int cleared = 0;
          if (!java.util.Objects.equals(input.mapId(), context.table.mapId())) {
            context.table = context.table.map(input.mapId());
            for (var entry : List.copyOf(context.entries.values())) {
              if (entry.position() == null) continue;
              context.update(entry.position(null));
              cleared++;
            }
          }
          context.disableUndo();
          context.result("placementsCleared", cleared);
          context.dm("EncounterMapAssigned", Map.of("placementsCleared", cleared));
        });
  }

  public Reply place(
      UUID campaign, UUID encounter, UUID actor, Envelope envelope, Placement input) {
    return commands.run(
        campaign,
        encounter,
        actor,
        envelope,
        "token-placements",
        input,
        false,
        context -> {
          setup(context);
          requireMap(context);
          var entry = context.entries.get(input.combatantId());
          if (entry == null || !entry.present())
            throw CombatSpellcasting.invalid("combatantId", "INCORRECT");
          if (input.cell() != null) {
            var terrain = context.terrain();
            if (!terrain.contains(input.cell()))
              throw new CampaignException(Code.PLACEMENT_INVALID);
            var space =
                new GridSpace(input.cell(), GridSpace.spanOf(size(context.creature(entry.id()))));
            var occupied = occupants(context, entry.id());
            if (space.cells().stream()
                .anyMatch(
                    cell ->
                        !terrain.contains(cell)
                            || terrain.multiplier(cell) == 0
                            || occupied.stream().anyMatch(other -> other.contains(cell))))
              throw new CampaignException(Code.PLACEMENT_INVALID);
          }
          context.update(entry.position(input.cell()));
          context.disableUndo();
          context.dm(
              input.cell() == null ? "MapTokenRemoved" : "MapTokenPlaced",
              input.cell() == null
                  ? Map.of("combatantId", entry.id())
                  : Map.of("combatantId", entry.id(), "cell", input.cell()));
        });
  }

  record PreparedRoute(JavaPathfinder.Query query, JavaPathfinder.PathResult result) {}

  public Reply move(UUID campaign, UUID encounter, UUID actor, Envelope envelope, Move input) {
    PreparedRoute prepared = null;
    if (pathfinder.remoteEnabled()) {
      var query = commands.prepareMappedMove(campaign, encounter, actor, envelope, input);
      if (query != null && pathfinder.accepts(query) && query.grid().contains(input.destination()))
        prepared = new PreparedRoute(query, pathfinder.findPath(query, input.destination()));
    }
    return commands.runMappedMove(campaign, encounter, actor, envelope, input, prepared);
  }

  public JavaPathfinder.ReachResult reachable(
      UUID campaign, UUID encounter, UUID actor, UUID mover) {
    return pathfinder.reach(commands.mapReachQuery(campaign, encounter, actor, mover));
  }

  @Transactional(readOnly = true)
  public MapView view(UUID campaign, UUID encounter, UUID actor) {
    var context = commands.mapContext(campaign, encounter, actor);
    if (context.table.mapId() == null) return null;
    var images = assets.encounterImages(campaign, encounter);
    return new MapView(
        battleMaps.view(campaign, actor, context.table.mapId()),
        context.entries.values().stream()
            .filter(entry -> entry.present() && entry.position() != null)
            .map(entry -> token(context.creature(entry.id()), images.get(entry.id())))
            .toList(),
        context.mappedGroundItems().stream()
            .map(
                ground ->
                    new GroundToken(
                        ground.item().id(),
                        context
                            .content
                            .find("item", ground.item().key())
                            .map(definition -> definition.name())
                            .orElse(ground.item().key()),
                        ground.position(),
                        ItemLighting.controllable(context, ground.item())))
            .toList(),
        context.mappedLightSourcesEnabled(),
        trapTokens(context));
  }

  static List<TrapToken> trapTokens(Context context) {
    return MovingTraps.onMap(context).stream()
        .map(
            trap -> {
              var definition = context.content.find("hazard", trap.definitionKey()).orElseThrow();
              var progress = trap.progress();
              var move =
                  com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object(
                      definition.fields().get("move"));
              int span = ((Number) move.get("sizeFt")).intValue() / DistanceMetric.FEET_PER_SQUARE;
              int order =
                  (int)
                      context.entries.values().stream()
                          .filter(Encounters::present)
                          .filter(
                              entry ->
                                  entry.initiative() != null && !MovingTraps.before(trap, entry))
                          .count();
              return new TrapToken(
                  trap.id(),
                  definition.name(),
                  String.valueOf(definition.fields().get("text")),
                  progress.position(),
                  span,
                  progress.initiative(),
                  order);
            })
        .toList();
  }

  static JavaPathfinder.Query reachQuery(Context context, UUID key) {
    var mover = context.acting(key);
    return query(context, mover, context.table.budget().movementRemainingScaled(mover.speed()));
  }

  static JavaPathfinder.Query moveQuery(Context context, Move move) {
    var mover = context.canAct(move.actorId());
    if (!Encounters.ties(context).isEmpty()) throw EncounterCommands.invalid();
    return query(context, mover, context.table.budget().movementRemainingScaled(mover.speed()));
  }

  static Preview preview(Context context, Move request) {
    var mover = context.acting(request.actorId());
    var available =
        query(context, mover, context.table.budget().movementRemainingScaled(mover.speed()));
    if (!available.grid().contains(request.destination()))
      throw new CampaignException(Code.INVALID_PATH);
    var result = JavaPathfinder.findPath(available, request.destination());
    boolean within = result.found();
    if (!within) {
      var wider = available.withBudget(JavaPathfinder.MAX_BUDGET);
      result = JavaPathfinder.findPath(wider, request.destination());
    }
    if (!result.found()) throw new CampaignException(Code.INVALID_PATH);
    var path = result.path();
    var reactors = new LinkedHashMap<UUID, Token>();
    for (int i = 1; i < path.size(); i++) {
      exits(context, mover, path.get(i - 1), path.get(i))
          .keySet()
          .forEach(id -> reactors.putIfAbsent(id, token(context.creature(id))));
    }
    boolean difficult =
        path.stream()
            .skip(1)
            .anyMatch(
                cell ->
                    available.grid().multiplier(cell)
                        > (mover.conditions().contains(CombatConditions.PRONE) ? 2 : 1));
    return new Preview(
        path,
        roundedFeet(result.cost()),
        result.cost(),
        within,
        difficult,
        List.copyOf(reactors.values()));
  }

  static void resolveMove(Context context, Move request, List<Cell> recordedPath) {
    var query = moveQuery(context, request);
    if (!query.grid().contains(request.destination()))
      throw new CampaignException(Code.INVALID_PATH);
    var path = recordedPath;
    if (path == null) {
      var prepared = context.preparedRoute;
      var result =
          prepared != null && prepared.query().equals(query)
              ? prepared.result()
              : JavaPathfinder.findPath(query, request.destination());
      if (!result.found()) throw new CampaignException(Code.INVALID_PATH);
      path = result.path();
    }
    if (!request.destination().equals(path.getLast()))
      throw new CampaignException(Code.INVALID_PATH);
    JavaPathfinder.validate(query, path);
    context.mappedPath = path;
    var completed = new ArrayList<Cell>();
    completed.add(query.start());
    int spent = 0;
    for (int i = 1; i < path.size(); i++) {
      Cell previous = completed.getLast();
      Cell next = path.get(i);
      boolean diagonal = previous.column() != next.column() && previous.row() != next.row();
      int parity = context.table.budget().diagonalParity();
      int cost = query.metric().stepCost(diagonal, parity) * query.grid().multiplier(next);
      var current = context.creature(request.actorId());
      if (approachesFear(context, current, previous, next, query.metric())) break;
      if (!context.table.budget().disengaged()) {
        var reactors = exits(context, current, previous, next);
        CombatActions.mappedOpportunityWindow(context, request.actorId(), reactors, cost);
      }
      current = context.creature(request.actorId());
      if (!canMove(context, current, cost)
          || approachesFear(context, current, previous, next, query.metric())) break;
      int nextParity = query.metric().nextParity(diagonal, parity);
      int currentSpeed = current.speed();
      CombatActions.spend(context, budget -> budget.moveScaled(cost, currentSpeed, nextParity));
      context.update(current.entry().position(next));
      completed.add(next);
      context.triggerSteps.add(
          new MapTriggers.Step(current.name(), previous, next, GridSpace.spanOf(size(current))));
      spent += cost;
      if (MappedHazards.entered(context, request.actorId(), previous, next)) {
        var after = context.creature(request.actorId());
        if (!canMove(context, after, 0)
            || after.speed() != currentSpeed
            || after.conditions().contains(CombatConditions.PRONE)
                != current.conditions().contains(CombatConditions.PRONE)
            || context.activeFall(request.actorId()) != null) break;
      }
    }
    boolean interrupted = completed.size() != path.size();
    var movement =
        Map.of(
            "actorId",
            request.actorId(),
            "path",
            completed,
            "destination",
            completed.getLast(),
            "costScaled",
            spent,
            "movementSpent",
            roundedFeet(spent));
    context.result("action", "move");
    context.result("outcome", interrupted ? "interrupted" : "moved");
    context.result("movement", movement);
    context.dm(interrupted ? "MovementInterrupted" : "MovementResolved", movement);
  }

  static boolean canMove(Context context, Creature mover, int cost) {
    return mover.vitals().health().current() > 0
        && !mover.incapacitated()
        && cost <= context.table.budget().movementRemainingScaled(mover.speed());
  }

  private static Map<UUID, Set<String>> exits(Context context, Creature mover, Cell from, Cell to) {
    if (context.table.budget().disengaged()) return Map.of();
    var before = space(mover, from);
    var after = space(mover, to);
    var result = new LinkedHashMap<UUID, Set<String>>();
    var metric = metric(context);
    for (var entry : context.entries.values()) {
      if (!entry.present() || entry.position() == null || entry.id().equals(mover.entry().id()))
        continue;
      var reactor = context.creature(entry.id());
      if (!hostile(context, reactor, mover)) continue;
      var threat = space(reactor, entry.position());
      if (!canSee(context, reactor, mover, before)) continue;
      var inside = threat.distanceFt(before, metric);
      var outside = threat.distanceFt(after, metric);
      var weapons =
          CombatActions.opportunityWeapons(reactor, mover, true).stream()
              .filter(
                  weapon ->
                      inside.compareTo(BigDecimal.valueOf(weapon.longRange())) <= 0
                          && outside.compareTo(BigDecimal.valueOf(weapon.longRange())) > 0)
              .map(CombatRoster.AttackOption::key)
              .collect(Collectors.toSet());
      if (!weapons.isEmpty()) result.put(entry.id(), weapons);
    }
    return result;
  }

  static int distance(Context context, Creature source, Creature target) {
    if (source.entry().position() == null || target.entry().position() == null)
      throw new CampaignException(Code.INVALID_TARGET);
    return space(source, source.entry().position())
        .distanceFt(space(target, target.entry().position()), metric(context))
        .setScale(0, RoundingMode.CEILING)
        .intValueExact();
  }

  static boolean inRange(Context context, Creature source, Creature target, int feet) {
    return context.geometry == EncounterGeometry.UNMAPPED
        || source.entry().position() != null
            && target.entry().position() != null
            && distance(context, source, target) <= feet;
  }

  static void requireGroundReach(Context context, Creature actor, Cell square) {
    var position = space(actor, actor.entry().position());
    var item = new GridSpace(square, 1);
    if (position
            .distanceFt(item, metric(context))
            .compareTo(java.math.BigDecimal.valueOf(DistanceMetric.FEET_PER_SQUARE))
        > 0) throw new CampaignException(Code.TARGET_OUT_OF_RANGE);
  }

  static boolean canSee(Context context, Creature viewer, Creature target) {
    return canSee(
        context, viewer, target, target.entry().tactics().hiddenFrom(viewer.entry().id()));
  }

  static boolean canSee(Context context, Creature viewer, Creature target, boolean obscured) {
    var position = target.entry().position();
    return canSee(
        context, viewer, target, position == null ? null : space(target, position), obscured);
  }

  private static boolean canSee(
      Context context, Creature viewer, Creature target, GridSpace targetSpace) {
    return canSee(
        context,
        viewer,
        target,
        targetSpace,
        target.entry().tactics().hiddenFrom(viewer.entry().id()));
  }

  private static boolean canSee(
      Context context, Creature viewer, Creature target, GridSpace targetSpace, boolean obscured) {
    if (context.geometry == EncounterGeometry.UNMAPPED)
      return CombatConditions.canSee(viewer.conditions(), target.conditions(), obscured);
    if (viewer.entry().position() == null || targetSpace == null || obscured) return false;
    if (context.automaticSight())
      return context.sight().state(viewer, target, targetSpace).canSee();
    return CombatConditions.canSee(viewer.conditions(), target.conditions(), false)
        && visible(context, space(viewer, viewer.entry().position()), targetSpace);
  }

  static boolean clearlySees(Context context, Creature viewer, Creature target, boolean obscured) {
    if (obscured) return false;
    return context.automaticSight()
        ? context.sight().state(viewer, target) == SightState.SEEN
        : canSee(context, viewer, target, false);
  }

  static boolean threatened(Context context, Creature target) {
    return context.entries.values().stream()
        .filter(Encounters::present)
        .filter(entry -> !entry.id().equals(target.entry().id()) && entry.position() != null)
        .map(entry -> context.creature(entry.id()))
        .anyMatch(
            other ->
                !other.incapacitated()
                    && hostile(context, target, other)
                    && inRange(context, other, target, DistanceMetric.FEET_PER_SQUARE)
                    && canSee(context, other, target));
  }

  static boolean allyNearTarget(Context context, Creature attacker, Creature target) {
    return allies(context, attacker, target)
        .anyMatch(ally -> inRange(context, ally, target, DistanceMetric.FEET_PER_SQUARE));
  }

  static boolean flanks(Context context, Creature attacker, Creature target) {
    if (context.geometry != EncounterGeometry.MAPPED
        || attacker.incapacitated()
        || !canSee(context, attacker, target)
        || !"ADVANTAGE".equals(context.setting("flanking", String.class))) return false;
    var attackerSpace = space(attacker, attacker.entry().position());
    var targetSpace = space(target, target.entry().position());
    return allies(context, attacker, target)
        .filter(ally -> canSee(context, ally, target))
        .filter(
            ally -> {
              int distance = distance(context, ally, target);
              return ally.attacks().stream()
                  .anyMatch(
                      attack ->
                          !attack.ranged() && !attack.offHand() && attack.longRange() >= distance);
            })
        .anyMatch(
            ally ->
                onOppositeSides(attackerSpace, space(ally, ally.entry().position()), targetSpace));
  }

  private static java.util.stream.Stream<Creature> allies(
      Context context, Creature attacker, Creature target) {
    if (context.geometry != EncounterGeometry.MAPPED
        || target.entry().position() == null
        || !hostile(context, attacker, target)) return java.util.stream.Stream.empty();
    return context.entries.values().stream()
        .filter(Encounters::present)
        .filter(
            entry ->
                entry.position() != null
                    && !entry.id().equals(attacker.entry().id())
                    && !entry.id().equals(target.entry().id()))
        .map(entry -> context.creature(entry.id()))
        .filter(ally -> !ally.incapacitated() && !hostile(context, attacker, ally));
  }

  private static boolean onOppositeSides(GridSpace attacker, GridSpace ally, GridSpace target) {
    return attacker.cells().stream()
        .filter(cell -> !target.contains(cell))
        .map(cell -> Lattice.center(new GridSpace(cell, 1)))
        .anyMatch(
            start ->
                ally.cells().stream()
                    .filter(cell -> !target.contains(cell))
                    .map(cell -> Lattice.center(new GridSpace(cell, 1)))
                    .anyMatch(
                        end ->
                            Lattice.crossesInterior(
                                start, end, (x, y) -> target.contains(new Cell(x, y)))));
  }

  static CoverCalculator.CellCover terrainCover(Context context) {
    return context.mapSquareTraits()::cover;
  }

  static Cover cover(Context context, Creature source, Creature target) {
    return assessCover(context, source, target).degree();
  }

  static CoverCalculator.Assessment assessCover(Context context, Creature source, Creature target) {
    var occupants =
        context.entries.values().stream()
            .filter(
                entry ->
                    entry.present()
                        && entry.position() != null
                        && !entry.id().equals(source.entry().id())
                        && !entry.id().equals(target.entry().id()))
            .map(entry -> space(context.creature(entry.id()), entry.position()))
            .toList();
    return CoverCalculator.assess(
        space(source, source.entry().position()),
        space(target, target.entry().position()),
        terrainCover(context),
        occupants,
        centers(context));
  }

  private static boolean visible(Context context, GridSpace source, GridSpace target) {
    return LineOfSight.exists(
        source, target, context.mapSquareTraits()::blocksSight, centers(context));
  }

  static boolean centers(Context context) {
    return "CENTERS".equals(context.setting("coverMethod", String.class));
  }

  static DistanceMetric metric(Context context) {
    return DistanceMetric.valueOf(context.setting("distanceMetric", String.class));
  }

  private static boolean hostile(Context context, Creature first, Creature second) {
    return party(context, first) != party(context, second);
  }

  private static boolean party(Context context, Creature creature) {
    if (creature.entry().character() != null) return true;
    UUID controller = creature.entry().state().controller();
    return controller != null
        && context.entries.values().stream()
            .filter(entry -> entry.character() != null)
            .map(entry -> context.creature(entry.id()).owner())
            .anyMatch(controller::equals);
  }

  private static JavaPathfinder.Query query(Context context, Creature mover, int budget) {
    requireMap(context);
    var position = mover.entry().position();
    if (position == null) throw new CampaignException(Code.INVALID_PATH);
    var occupants =
        context.entries.values().stream()
            .filter(
                entry ->
                    entry.present()
                        && entry.position() != null
                        && !entry.id().equals(mover.entry().id()))
            .map(entry -> context.creature(entry.id()))
            .filter(other -> other.vitals().health().state() != State.DEAD)
            .map(
                other ->
                    new MovementCostMap.Occupant(
                        space(other, other.entry().position()),
                        size(other),
                        hostile(context, mover, other),
                        swarm(context, other)))
            .toList();
    var costs =
        MovementCostMap.build(
            context.terrain(),
            size(mover),
            swarm(context, mover),
            mover.conditions().contains(CombatConditions.PRONE),
            false,
            occupants);
    var metric = metric(context);
    var query =
        costs.query(
            position,
            metric,
            context.setting("diagonalCornerCutting", Boolean.class),
            context.table.budget().diagonalParity(),
            Math.min(budget, JavaPathfinder.MAX_BUDGET));
    var fears = positionedFearSources(context, mover);
    if (fears.isEmpty()) return query;
    int span = GridSpace.spanOf(size(mover));
    return query.withStepRule((from, to) -> !approaches(fears, span, from, to, metric));
  }

  private static boolean approachesFear(
      Context context, Creature mover, Cell from, Cell to, DistanceMetric metric) {
    return approaches(
        positionedFearSources(context, mover), GridSpace.spanOf(size(mover)), from, to, metric);
  }

  private static List<GridSpace> positionedFearSources(Context context, Creature mover) {
    if (!mover.conditions().contains("srd-5.1:frightened")) return List.of();
    return MappedSight.fearSources(mover).stream()
        .filter(java.util.Objects::nonNull)
        .map(context.entries::get)
        .filter(java.util.Objects::nonNull)
        .filter(Encounters::present)
        .filter(entry -> entry.position() != null)
        .map(entry -> space(context.creature(entry.id()), entry.position()))
        .toList();
  }

  private static boolean approaches(
      List<GridSpace> fears, int span, Cell from, Cell to, DistanceMetric metric) {
    if (fears.isEmpty()) return false;
    var previous = new GridSpace(from, span);
    var next = new GridSpace(to, span);
    return fears.stream()
        .anyMatch(
            source ->
                next.distanceFt(source, metric).compareTo(previous.distanceFt(source, metric)) < 0);
  }

  private static boolean swarm(Context context, Creature creature) {
    return creature.entry().monster() != null
        && !MonsterTraits.effects(context, creature.entry(), "swarm").isEmpty();
  }

  static List<GridSpace> occupants(Context context, UUID except) {
    return context.entries.values().stream()
        .filter(entry -> entry.present() && entry.position() != null && !entry.id().equals(except))
        .map(entry -> space(context.creature(entry.id()), entry.position()))
        .toList();
  }

  private static CreatureSize size(Creature creature) {
    return CreatureSize.valueOf(creature.size().toUpperCase(Locale.ROOT));
  }

  static GridSpace space(Creature creature, Cell position) {
    return new GridSpace(position, GridSpace.spanOf(size(creature)));
  }

  private static Token token(Creature creature) {
    return token(creature, null);
  }

  private static Token token(Creature creature, String portraitAssetId) {
    var health = creature.vitals().health();
    return new Token(
        creature.entry().id(),
        creature.name(),
        creature.entry().position(),
        GridSpace.spanOf(size(creature)),
        creature.entry().monster() != null,
        portraitAssetId,
        CreatureCards.state(
            health.current(),
            health.state() == State.DEAD,
            creature.conditions().contains("srd-5.1:unconscious")));
  }

  private static int roundedFeet(int scaled) {
    return Math.ceilDiv(scaled, DistanceMetric.COST_PER_FOOT);
  }

  private static void setup(Context context) {
    if (context.table.phase() != Phase.SETUP) throw new CampaignException(Code.ENCOUNTER_STARTED);
  }

  private static void requireMap(Context context) {
    if (context.table.mapId() == null) throw new CampaignException(Code.INVALID_PATH);
  }
}
