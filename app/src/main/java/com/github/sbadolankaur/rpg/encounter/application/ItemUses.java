package com.github.sbadolankaur.rpg.encounter.application;

import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.object;
import static com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.text;

import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Item;
import com.github.sbadolankaur.rpg.encounter.application.CombatRoster.Creature;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.Context;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

final class ItemUses {
  private ItemUses() {}

  record Use(
      Item item,
      boolean consume,
      ItemCasts.Selection charged,
      String healing,
      boolean stabilizes,
      Map<?, ?> throwRule,
      UUID target) {
    boolean requiresAction() {
      return consume || charged != null;
    }
  }

  record EquipmentEdit(Item item, String slot, boolean action, String overrideNote) {}

  static EquipmentEdit equip(Context context, Creature actor, CombatActions.ObjectUse form) {
    var inventory = context.inventory(actor);
    var item =
        inventory.stream()
            .filter(row -> row.id().equals(form.itemId()))
            .findFirst()
            .orElseThrow(
                () ->
                    CombatSpellcasting.invalid(
                        "itemId", form.itemId() == null ? "REQUIRED" : "INCORRECT"));
    if (form.itemKey() != null && !form.itemKey().equals(item.key()))
      throw CombatSpellcasting.invalid("itemId", "INCORRECT");
    var definition = context.content.find("item", item.key()).orElseThrow().fields();
    if (item.container() != null) {
      if (!form.equipmentSlot().equals("CARRIED") || form.targetId() != null)
        throw CombatSpellcasting.invalid("equipmentSlot", "INCORRECT");
      context.requireCarryCapacity(actor, item);
      return new EquipmentEdit(item, null, true, null);
    }
    String slot = form.equipmentSlot().equals("CARRIED") ? null : form.equipmentSlot();
    var allowed =
        com.github.sbadolankaur.rpg.character.application.CharacterSheets.selectableSlots(
            definition);
    if (form.targetId() != null
        || java.util.Objects.equals(slot, item.slot())
        || slot != null && !allowed.contains(slot))
      throw CombatSpellcasting.invalid("equipmentSlot", "INCORRECT");
    boolean occupied =
        slot != null
            && inventory.stream()
                .anyMatch(
                    other ->
                        !other.id().equals(item.id())
                            && (slot.equals(other.slot())
                                || slot.equals("BOTH_HANDS") && ownsHand(other.slot())
                                || ownsHand(slot) && "BOTH_HANDS".equals(other.slot())));
    String overrideNote = null;
    if (occupied) {
      if (!com.github.sbadolankaur.rpg.character.application.CharacterSheets.wornSlot(slot)
          || form.note().isBlank()) throw CombatSpellcasting.invalid("equipmentSlot", "INCORRECT");
      overrideNote = form.note();
    }
    boolean armor = "armor".equals(definition.get("category"));
    if (armor
        && (!context.setting("armorChangeInEncounter", String.class).equals("DM_OVERRIDE")
            || form.note().isBlank()))
      throw new com.github.sbadolankaur.rpg.campaign.application.CampaignException(
          com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code.ENCOUNTER_ACTIVE);
    return new EquipmentEdit(
        item, slot, armor || "shield".equals(definition.get("category")), overrideNote);
  }

  private static boolean ownsHand(String slot) {
    return "MAIN_HAND".equals(slot) || "OFF_HAND".equals(slot) || "BOTH_HANDS".equals(slot);
  }

  static boolean toggleLight(Context context, Creature actor, CombatActions.ObjectUse form) {
    if (form.itemId() == null) return false;
    var item =
        context.inventory(actor).stream()
            .filter(row -> row.id().equals(form.itemId()))
            .findFirst()
            .orElse(null);
    if (item == null) return false;
    var definition = context.content.find("item", item.key()).orElseThrow();
    String damage = text(object(definition.fields().get("activation")), "igniteDamage");
    if (damage.isEmpty()) return false;
    if (!ownsHand(item.slot())
        || !actor.entry().character().equals(item.attunedTo())
        || form.itemKey() != null && !form.itemKey().equals(item.key())
        || form.targetId() != null
        || Boolean.TRUE.equals(form.hasteAction()))
      throw CombatSpellcasting.invalid("itemId", "INCORRECT");
    CombatActions.spend(context, com.github.sbadolankaur.rpg.engine.combat.TurnBudget::bonusAction);
    context.changeItem(actor, item, item.lit(!item.lit()));
    context.dm(
        "WeaponIgnitionChanged",
        Map.of("combatantId", actor.entry().id(), "itemId", item.id(), "lit", !item.lit()));
    return true;
  }

  static Use select(Context context, Creature actor, CombatActions.ObjectUse form) {
    var inventory = context.inventory(actor);
    Item item =
        form.itemId() == null
            ? null
            : inventory.stream()
                .filter(row -> row.id().equals(form.itemId()))
                .findFirst()
                .orElseThrow(() -> CombatSpellcasting.invalid("itemId", "INCORRECT"));
    String key = item == null ? form.itemKey() : item.key();
    if (item != null
        && (item.container() != null || form.itemKey() != null && !key.equals(form.itemKey())))
      throw CombatSpellcasting.invalid("itemId", "INCORRECT");
    if (key == null) {
      if (form.targetId() != null) throw CombatSpellcasting.invalid("targetId", "INCORRECT");
      return new Use(null, false, null, "", false, Map.of(), actor.entry().id());
    }
    var definition =
        context
            .content
            .find("item", key)
            .orElseThrow(() -> CombatSpellcasting.invalid("itemKey", "INCORRECT"));
    var activation = object(definition.fields().get("activation"));
    boolean consume = Boolean.TRUE.equals(activation.get("consumeUnit"));
    boolean charged = definition.fields().containsKey("charges");
    if ((consume || charged) && item == null)
      throw CombatSpellcasting.invalid("itemId", "REQUIRED");
    if (activation.get("spellKey") != null) throw CombatSpellcasting.invalid("itemId", "INCORRECT");
    String heal = text(activation, "heal");
    if (heal.isEmpty())
      heal =
          definition.fields().get("effects") instanceof java.util.List<?> effects
              ? effects.stream()
                  .map(effect -> object(effect))
                  .filter(effect -> "heal".equals(effect.get("type")))
                  .map(effect -> text(effect, "amount"))
                  .findFirst()
                  .orElse("")
              : "";
    boolean stabilizes = Boolean.TRUE.equals(activation.get("stabilizes"));
    var throwRule = ThrownItems.throwRule(definition.fields());
    if (!throwRule.isEmpty() && item == null)
      throw CombatSpellcasting.invalid("itemId", "REQUIRED");
    if (form.targetId() != null && heal.isEmpty() && !stabilizes && throwRule.isEmpty())
      throw CombatSpellcasting.invalid("targetId", "INCORRECT");
    UUID target = form.targetId() == null ? actor.entry().id() : form.targetId();
    if (stabilizes
        && CombatActions.target(context, target).vitals().health().state() != State.DYING)
      throw CombatSpellcasting.invalid("targetId", "INCORRECT");
    return new Use(
        item,
        consume,
        charged ? ItemCasts.charges(item, definition.fields(), 1) : null,
        heal,
        stabilizes,
        throwRule,
        target);
  }

  static boolean resolve(Context context, Creature actor, Use use) {
    if (!use.requiresAction()) return false;
    var target = CombatActions.target(context, use.target());
    var before = target.vitals().health();
    var event = new LinkedHashMap<String, Object>();
    event.put("combatantId", actor.entry().id());
    event.put("targetId", use.target());
    event.put("itemId", use.item().id());
    event.put("itemKey", use.item().key());
    if (use.charged() != null) {
      ItemCasts.spend(context, actor, use.charged());
    } else {
      context.consumeMaterial(actor, use.item());
      event.put("units", 1);
      context.dm("ItemConsumed", event);
    }
    if (use.stabilizes()) context.health(target, before.stabilize());
    if (!use.healing().isEmpty())
      CombatSpellcasting.heal(
          context,
          context.creature(use.target()),
          CombatSpellcasting.formula(
              context, "Item healing", actor.entry().id(), use.healing(), Map.of()));
    return true;
  }
}
