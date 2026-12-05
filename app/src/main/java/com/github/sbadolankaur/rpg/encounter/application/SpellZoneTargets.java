package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.invalid;

import com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.Cast;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.ZoneAnchor;

final class SpellZoneTargets {
  private SpellZoneTargets() {}

  static void validate(Context context, Cast cast, SpellDefinition spell) {
    boolean mapped = context.geometry == EncounterGeometry.MAPPED;
    var anchor = spell.zoneAnchor();
    var item = cast.zoneItemId();
    if (item == null) {
      if (anchor == ZoneAnchor.ITEM_REQUIRED) throw invalid("zoneItemId", "REQUIRED");
      if (anchor == ZoneAnchor.POINT_OR_ITEM && mapped && cast.targetPoint() == null)
        throw invalid("targetPoint", "REQUIRED");
      return;
    }
    if (anchor == ZoneAnchor.NONE || cast.targetPoint() != null)
      throw invalid("zoneItemId", "INCORRECT");
    if (cast.directionPoint() != null) throw invalid("directionPoint", "INCORRECT");
    if (cast.cubeCorner() != null) throw invalid("cubeCorner", "INCORRECT");
    if (!cast.targetIds().isEmpty()) throw invalid("targetIds", "INCORRECT");
    var caster = context.creature(cast.actor());
    if (context.inventory(caster).stream().anyMatch(stack -> item.equals(stack.id()))) return;
    if (mapped
        && context.mappedGroundItems().stream()
            .anyMatch(
                ground ->
                    item.equals(ground.item().id())
                        && context.terrain().contains(ground.position()))) return;
    throw invalid("zoneItemId", "INCORRECT");
  }
}
