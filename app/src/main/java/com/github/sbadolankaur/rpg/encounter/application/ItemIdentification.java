package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class ItemIdentification {
  private ItemIdentification() {}

  static void validate(SpellDefinition spell, UUID item, List<UUID> creatureTargets) {
    boolean identifies =
        CombatSpellcasting.sections(spell, "effects").stream()
            .anyMatch(effect -> "identify".equals(effect.get("type")));
    if (item == null) {
      if (identifies) throw CombatSpellcasting.invalid("identifyItemId", "REQUIRED");
      return;
    }
    if (!identifies || !creatureTargets.isEmpty()) throw invalid();
  }

  static Selection select(Context context, UUID item) {
    if (item == null) return null;
    return context.entries.values().stream()
        .filter(entry -> entry.character() != null && Encounters.present(entry))
        .map(entry -> context.creature(entry.id()))
        .flatMap(
            creature ->
                context.inventory(creature).stream()
                    .filter(row -> row.id().equals(item) && !row.identified())
                    .map(row -> new Selection(creature, row)))
        .findFirst()
        .orElseThrow(ItemIdentification::invalid);
  }

  static void reveal(Context context, Selection selection) {
    context.changeItem(selection.owner(), selection.item(), selection.item().identifiedItem());
    context.dm(
        "ItemIdentified",
        Map.of(
            "itemId", selection.item().id(), "characterId", selection.owner().entry().character()));
    context.result("identifiedItemId", selection.item().id());
  }

  static RuntimeException invalid() {
    return CombatSpellcasting.invalid("identifyItemId", "INCORRECT");
  }

  record Selection(Creature owner, Item item) {}
}
