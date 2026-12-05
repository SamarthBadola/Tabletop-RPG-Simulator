package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.invalid;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.GroundItem;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item;
import com.github.sbadolankaur.rpg.encounter.application.CombatActions.LightAction;
import com.github.sbadolankaur.rpg.encounter.application.CombatActions.ObjectUse;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.equipment.ItemLight;
import com.github.sbadolankaur.rpg.engine.equipment.ItemLight.Facing;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape.Cone;
import com.github.sbadolankaur.rpg.engine.grid.AreaShape.Intersection;
import com.github.sbadolankaur.rpg.engine.grid.GridSpace;
import com.github.sbadolankaur.rpg.engine.light.SourcesAndZonesLight.Emitter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class ItemLighting {
  private ItemLighting() {}

  static void use(Context context, Creature creature, ObjectUse form) {
    if (!context.mappedLightSourcesEnabled()
        || creature.entry().position() == null
        || creature.entry().character() == null
        || form.groundAction() != null
        || form.equipmentSlot() != null
        || form.targetId() != null
        || form.distanceFeet() != null
        || Boolean.TRUE.equals(form.extinguish())) throw invalid("lightAction", "INCORRECT");
    if (form.itemId() == null) throw invalid("itemId", "REQUIRED");

    var inventory = context.inventory(creature);
    Item carried =
        inventory.stream().filter(item -> item.id().equals(form.itemId())).findFirst().orElse(null);
    GroundItem ground =
        carried == null
            ? context.mappedGroundItems().stream()
                .filter(item -> item.item().id().equals(form.itemId()))
                .findFirst()
                .orElse(null)
            : null;
    if (carried == null && ground == null) throw invalid("itemId", "INCORRECT");
    Item item = carried == null ? ground.item() : carried;
    if (item.container() != null || form.itemKey() != null && !item.key().equals(form.itemKey()))
      throw invalid("itemId", "INCORRECT");
    if (ground != null) MappedEncounters.requireGroundReach(context, creature, ground.position());

    var data = definition(context, item);
    var action = form.lightAction();
    if (!data.containsKey("burnSeconds")) throw invalid("itemId", "INCORRECT");
    boolean directed = "cone".equals(data.get("shape"));
    if (form.lightFacing() != null
        && (!directed || action != LightAction.LIGHT && action != LightAction.AIM))
      throw invalid("lightFacing", "INCORRECT");
    if (form.fuelItemId() != null && action != LightAction.LIGHT)
      throw invalid("fuelItemId", "INCORRECT");

    ItemLight state = item.light();
    if (action != LightAction.LIGHT && (state == null || !state.burning(context.seconds)))
      throw invalid("lightAction", "INCORRECT");

    Item fuel = null;
    ItemLight next;
    switch (action) {
      case LIGHT -> {
        if (state != null && state.burning(context.seconds))
          throw invalid("lightAction", "INCORRECT");
        if (directed && form.lightFacing() == null && (state == null || state.facing() == null))
          throw invalid("lightFacing", "REQUIRED");
        if (state == null) state = new ItemLight(null, 0, null, false);
        if (form.lightFacing() != null) state = state.facing(form.lightFacing());
        long seconds = state.fuelAt(context.seconds);
        String fuelKey = text(data, "fuelItem");
        if (!fuelKey.isEmpty() && seconds == 0) {
          if (form.fuelItemId() == null) throw invalid("fuelItemId", "REQUIRED");
          fuel =
              inventory.stream()
                  .filter(
                      candidate ->
                          candidate.id().equals(form.fuelItemId())
                              && !candidate.id().equals(item.id())
                              && candidate.key().equals(fuelKey)
                              && candidate.container() == null)
                  .findFirst()
                  .orElseThrow(() -> invalid("fuelItemId", "INCORRECT"));
        } else if (form.fuelItemId() != null) throw invalid("fuelItemId", "INCORRECT");
        if (seconds == 0 && item.light() != null && fuel == null)
          throw invalid("itemId", "INCORRECT");
        next = state.ignite(context.seconds, seconds == 0 ? number(data, "burnSeconds") : seconds);
      }
      case DOUSE -> next = state.douse(context.seconds);
      case AIM -> {
        if (!directed) throw invalid("lightAction", "INCORRECT");
        if (form.lightFacing() == null) throw invalid("lightFacing", "REQUIRED");
        next = state.facing(form.lightFacing());
      }
      case LOWER_HOOD, RAISE_HOOD -> {
        boolean lower = action == LightAction.LOWER_HOOD;
        if (!data.containsKey("hoodedDimFeet") || lower == state.hooded())
          throw invalid("lightAction", "INCORRECT");
        next = state.hooded(lower);
      }
      default -> throw new IllegalStateException("Unknown light action");
    }
    CombatActions.useObjectBudget(context, creature, form, true);
    if (fuel != null) context.consumeMaterial(creature, fuel);
    if (ground == null) {
      var lit = item.quantity(1).light(next);
      context.changeItem(creature, item, lit);
      if (item.quantity() > 1) context.addLightStackRemainder(creature, item);
    } else context.changeGroundLight(ground, next);
    var payload = new java.util.LinkedHashMap<String, Object>();
    payload.put("combatantId", creature.entry().id());
    payload.put("itemId", item.id());
    payload.put("action", action.name());
    if (fuel != null) payload.put("fuelItemId", fuel.id());
    context.dm("ItemLightChanged", payload);
  }

  static boolean controllable(Context context, Item item) {
    return definition(context, item).containsKey("burnSeconds");
  }

  static boolean emitting(Context context, Item item) {
    if (item.quantity() == 0 || item.container() != null) return false;
    var state = item.light();
    boolean lit = state == null ? item.lit() : state.burning(context.seconds);
    if (!lit) return false;
    var data = definition(context, item);
    return !data.isEmpty()
        && (!"cone".equals(data.get("shape")) || state != null && state.facing() != null);
  }

  private static Map<?, ?> definition(Context context, Item item) {
    return context
        .content
        .find("item", item.key())
        .map(definition -> object(definition.fields().get("emits")))
        .orElse(Map.of());
  }

  static List<Emitter> emitters(Context context) {
    if (!context.mappedLightSourcesEnabled()) return List.of();
    var sources = new ArrayList<Emitter>();
    for (var entry : context.entries.values()) {
      if (!entry.present() || entry.character() == null || entry.position() == null) continue;
      var creature = context.creature(entry.id());
      var footprint = MappedEncounters.space(creature, entry.position());
      for (var item : context.inventory(creature))
        if (emitting(context, item)) sources.add(emitter(context, item, footprint));
    }
    for (var ground : context.mappedGroundItems())
      if (emitting(context, ground.item()) && context.terrain().contains(ground.position()))
        sources.add(emitter(context, ground.item(), new GridSpace(ground.position(), 1)));
    return sources;
  }

  private static Emitter emitter(Context context, Item item, GridSpace footprint) {
    var data = definition(context, item);
    var state = item.light();
    boolean hooded = state != null && state.hooded();
    int bright = hooded ? 0 : number(data, "bright_ft");
    int dim = hooded ? number(data, "hoodedDimFeet") : number(data, "dim_ft");
    var cone = "cone".equals(data.get("shape")) ? cone(footprint, state.facing(), dim) : null;
    return new Emitter(footprint, bright, dim, Boolean.TRUE.equals(data.get("sunlight")), cone);
  }

  private static Cone cone(GridSpace footprint, Facing direction, int radius) {
    int x = edge(footprint.anchor().column(), footprint.span(), direction.dx());
    int y = edge(footprint.anchor().row(), footprint.span(), direction.dy());
    return new Cone(
        new Intersection(x, y),
        new Intersection(x + 2 * direction.dx(), y + 2 * direction.dy()),
        radius);
  }

  private static int edge(int start, int span, int direction) {
    return 2 * (start + (direction < 0 ? 0 : direction > 0 ? span : span / 2));
  }
}
