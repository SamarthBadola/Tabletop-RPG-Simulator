package com.github.sbadolankaur.rpg.engine.equipment;

import com.github.sbadolankaur.rpg.engine.dice.RandomSource;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.Map;

public final class ItemRecharge {
  private ItemRecharge() {}

  public static int atDawn(Map<?, ?> fields, int current, RandomSource dice) {
    var activation = SpellDefinition.object(fields.get("activation"));
    String formula = SpellDefinition.text(activation, "rechargeAtDawn");
    if (formula.isEmpty()) return current;
    var charges = SpellDefinition.object(fields.get("charges"));
    int maximum = Integer.parseInt(SpellDefinition.text(charges, "max"));
    if (current >= maximum) return current;
    return Charges.rechargeAtDawn(
            new Charges.State(current, maximum, false), new Charges.Rules(formula, 0, 0, 0), dice)
        .current();
  }
}
