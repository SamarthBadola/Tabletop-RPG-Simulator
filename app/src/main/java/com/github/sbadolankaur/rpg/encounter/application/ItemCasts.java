package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.number;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.content.ContentExpression;
import com.github.sbadolankaur.rpg.engine.equipment.Charges;
import com.github.sbadolankaur.rpg.engine.kernel.ProficiencyBonus;
import com.github.sbadolankaur.rpg.engine.spell.SlotPool;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.LinkedHashMap;
import java.util.Map;

final class ItemCasts {
  private ItemCasts() {}

  record Selection(Item item, Charges.State charges, Charges.Rules rules, int cost) {}

  static Selection select(
      Context context,
      Creature caster,
      CombatSpellcasting.Cast request,
      SpellDefinition spell,
      int slot) {
    if (request.itemId() == null) return null;
    if (request.materialItemId() != null)
      throw CombatSpellcasting.invalid("materialItemId", "INCORRECT");
    var item =
        context.inventory(caster).stream()
            .filter(stack -> stack.id().equals(request.itemId()))
            .filter(
                stack ->
                    java.util.List.of("MAIN_HAND", "OFF_HAND", "BOTH_HANDS")
                        .contains(java.util.Objects.toString(stack.slot(), "")))
            .findFirst()
            .orElseThrow(() -> CombatSpellcasting.invalid("itemId", "INCORRECT"));
    var definition =
        context
            .content
            .find("item", item.key())
            .orElseThrow(() -> CombatSpellcasting.invalid("itemId", "INCORRECT"));
    var data = object(definition.fields().get("activation"));
    if (!spell.key().equals(text(data, "spellKey")) || item.quantity() != 1)
      throw CombatSpellcasting.invalid("itemId", "INCORRECT");
    return charges(item, definition.fields(), slot);
  }

  static Selection charges(Item item, Map<?, ?> fields, int level) {
    var data = object(fields.get("activation"));
    var chargeData = object(fields.get("charges"));
    var destroy = object(data.get("destroyOnEmpty"));
    int maximum = formula(text(chargeData, "max"), Map.of());
    String costRule = text(data, "chargeCost");
    int cost = costRule.isEmpty() ? 1 : formula(costRule, Map.of("slot_level", (long) level));
    if (cost < 1) throw CombatSpellcasting.invalid("itemId", "INCORRECT");
    int current = item.charges() == null ? maximum : item.charges();
    if (current < cost)
      throw CampaignException.ruleRefusal(
          new CampaignException.FieldError("itemId", "OUT_OF_RANGE"));
    return new Selection(
        item,
        new Charges.State(current, maximum, false),
        new Charges.Rules(null, 0, number(destroy, "die"), number(destroy, "face")),
        cost);
  }

  private static int formula(String source, Map<String, Object> variables) {
    var types = new java.util.HashMap<String, ContentExpression.Type>();
    variables.keySet().forEach(name -> types.put(name, ContentExpression.Type.INT));
    return Math.toIntExact(
        (Long)
            ContentExpression.parse(source, types)
                .evaluate(
                    variables,
                    bound -> {
                      throw new IllegalArgumentException("Item charge costs cannot roll dice");
                    }));
  }

  static CombatSpellcasting.Caster profile(Creature caster) {
    int level =
        Math.max(1, caster.classLevels().values().stream().mapToInt(Integer::intValue).sum());
    return new CombatSpellcasting.Caster(
        "item", new SlotPool(Map.of(), Map.of()), level, 0, ProficiencyBonus.forLevel(level));
  }

  static void spend(Context context, Creature caster, Selection use) {
    var result = Charges.spend(use.charges(), use.cost(), use.rules(), context.random());
    var next =
        result.destroyedNow()
            ? use.item().quantity(0)
            : use.item().charges(result.state().current());
    context.changeItem(caster, use.item(), next);
    var event = new LinkedHashMap<String, Object>();
    event.put("combatantId", caster.entry().id());
    event.put("itemId", use.item().id());
    event.put("itemKey", use.item().key());
    event.put("spent", use.cost());
    event.put("remaining", result.state().current());
    event.put("destroyed", result.destroyedNow());
    if (result.destroyRoll() != null) event.put("destroyRoll", result.destroyRoll());
    context.dm("ItemChargeSpent", event);
  }
}
