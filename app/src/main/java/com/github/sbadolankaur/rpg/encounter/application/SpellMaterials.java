package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;

import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class SpellMaterials {
  private SpellMaterials() {}

  static Selection select(
      ContentSet content, List<Item> inventory, SpellDefinition spell, UUID id) {
    var material = object(spell.section("components").get("material"));
    int cost = number(material, "cost");
    if (id == null) return new Selection(null, false, cost > 0);
    if (cost <= 0) throw CombatSpellcasting.invalid("materialItemId", "INCORRECT");
    var keys = material.get("itemKeys") instanceof List<?> listed ? listed : List.of();
    var stack =
        inventory.stream()
            .filter(
                item ->
                    item.id().equals(id)
                        && item.quantity() > 0
                        && item.container() == null
                        && keys.contains(item.key()))
            .findFirst()
            .orElseThrow(() -> CombatSpellcasting.invalid("materialItemId", "INCORRECT"));
    int value =
        content.find("item", stack.key()).map(item -> number(item.fields(), "cost")).orElse(0);
    if (value < cost) throw CombatSpellcasting.invalid("materialItemId", "INCORRECT");
    return new Selection(stack, Boolean.TRUE.equals(material.get("consumed")), false);
  }

  record Selection(Item item, boolean consumed, boolean untracked) {
    Map<String, Object> event(UUID caster) {
      return Map.of(
          "casterId", caster, "materialItemId", item.id(), "itemKey", item.key(), "quantity", 1);
    }
  }
}
