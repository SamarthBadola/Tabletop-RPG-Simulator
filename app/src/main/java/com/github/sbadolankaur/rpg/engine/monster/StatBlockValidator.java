package com.github.sbadolankaur.rpg.engine.monster;

import com.github.sbadolankaur.rpg.engine.dice.DiceExpression;
import com.github.sbadolankaur.rpg.engine.dice.DiceExpression.DiceGroup;
import com.github.sbadolankaur.rpg.engine.dice.DiceExpression.FixedValue;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The consistency checks a stat block must pass (RS-MON-003 to RS-MON-005, E-116). A seeded pack
 * fails on a finding and homebrew only warns.
 */
public final class StatBlockValidator {
  public record Finding(String pointer, String message) {}

  private static final Map<String, Integer> HIT_DIE =
      Map.of("tiny", 4, "small", 6, "medium", 8, "large", 10, "huge", 12, "gargantuan", 20);
  private static final Map<String, String> SKILL_ABILITY =
      Map.ofEntries(
          Map.entry("acrobatics", "dex"),
          Map.entry("animal_handling", "wis"),
          Map.entry("arcana", "int"),
          Map.entry("athletics", "str"),
          Map.entry("deception", "cha"),
          Map.entry("history", "int"),
          Map.entry("insight", "wis"),
          Map.entry("intimidation", "cha"),
          Map.entry("investigation", "int"),
          Map.entry("medicine", "wis"),
          Map.entry("nature", "int"),
          Map.entry("perception", "wis"),
          Map.entry("performance", "cha"),
          Map.entry("persuasion", "cha"),
          Map.entry("religion", "int"),
          Map.entry("sleight_of_hand", "dex"),
          Map.entry("stealth", "dex"),
          Map.entry("survival", "wis"));
  private static final List<String> ACTION_LISTS =
      List.of("traits", "actions", "bonusActions", "reactions");

  /**
   * Printed values of the SRD 5.1 that break its own rule. They are kept as printed, and nothing
   * else in the shipped pack may deviate.
   */
  public static final Set<String> SRD_PRINTED_DEVIATIONS =
      Set.of(
          "srd-5.1:night-hag/skills/deception",
          "srd-5.1:night-hag/skills/insight",
          "srd-5.1:night-hag/skills/perception",
          "srd-5.1:night-hag/skills/stealth",
          "srd-5.1:half-red-dragon-veteran/skills/athletics",
          "srd-5.1:half-red-dragon-veteran/skills/perception",
          "srd-5.1:lich/skills/arcana",
          "srd-5.1:priest/skills/religion",
          "srd-5.1:lemure/actions/0/attack/bonus",
          "srd-5.1:iron-golem/actions/1/attack/bonus",
          "srd-5.1:iron-golem/actions/2/attack/bonus");

  private StatBlockValidator() {}

  public static List<Finding> check(Map<?, ?> block) {
    var findings = new ArrayList<Finding>();
    var abilities = map(block.get("abilities"));
    int proficiency = ChallengeRating.proficiencyBonus(map(block.get("challenge")).get("cr"));
    hitPoints(block, abilities, findings);
    challenge(block, findings);
    for (var save : map(block.get("saves")).entrySet()) {
      if (!allowed(number(save.getValue()), mod(abilities, "" + save.getKey()), proficiency))
        findings.add(
            new Finding(
                "/saves/" + save.getKey(),
                "The save bonus does not match the ability and proficiency"));
    }
    for (var skill : map(block.get("skills")).entrySet()) {
      String ability = SKILL_ABILITY.get("" + skill.getKey());
      if (ability == null
          || !allowed(number(skill.getValue()), mod(abilities, ability), proficiency))
        findings.add(
            new Finding(
                "/skills/" + skill.getKey(),
                "The skill bonus does not match the ability and proficiency"));
    }
    for (String list : ACTION_LISTS) attacks(block, list, abilities, proficiency, findings);
    var legendary = map(block.get("legendaryActions"));
    if (legendary.get("entries") instanceof List<?> entries)
      attackList("/legendaryActions/entries", entries, abilities, proficiency, findings);
    return findings;
  }

  private static void attacks(
      Map<?, ?> block, String list, Map<?, ?> abilities, int proficiency, List<Finding> findings) {
    if (block.get(list) instanceof List<?> entries)
      attackList("/" + list, entries, abilities, proficiency, findings);
  }

  private static void attackList(
      String path, List<?> entries, Map<?, ?> abilities, int proficiency, List<Finding> findings) {
    for (int i = 0; i < entries.size(); i++) {
      var attack = map(map(entries.get(i)).get("attack"));
      if (!(attack.get("bonus") instanceof String bonus) || !bonus.matches("[+-]?\\d{1,3}"))
        continue;
      int value = Integer.parseInt(bonus.startsWith("+") ? bonus.substring(1) : bonus);
      boolean fits =
          abilities.keySet().stream()
              .anyMatch(ability -> allowed(value, mod(abilities, "" + ability), proficiency));
      if (!fits)
        findings.add(
            new Finding(
                path + "/" + i + "/attack/bonus",
                "The attack bonus does not match an ability and proficiency"));
    }
  }

  private static void hitPoints(Map<?, ?> block, Map<?, ?> abilities, List<Finding> findings) {
    var hp = map(block.get("hp"));
    int expectedDie = HIT_DIE.getOrDefault("" + block.get("size"), 0);
    int con = mod(abilities, "con");
    try {
      long twiceMean = 0;
      long fixed = 0;
      long count = 0;
      boolean ordinary = true;
      for (var term : DiceExpression.parse("" + hp.get("dice")).terms()) {
        switch (term) {
          case DiceGroup die -> {
            ordinary &=
                die.sign() == 1
                    && die.size() == expectedDie
                    && die.selection() == DiceExpression.Selection.NONE
                    && die.rerollAtOrBelow() == null
                    && die.floorAtLeast() == null;
            twiceMean += (long) die.sign() * die.count() * (die.size() + 1);
            count += die.count();
          }
          case FixedValue value -> fixed += (long) value.sign() * value.value();
        }
      }
      if (!ordinary || count < 1 || fixed != count * con)
        findings.add(
            new Finding("/hp/dice", "Hit dice must match size and the Constitution modifier"));
      if (Math.floorDiv(twiceMean + 2 * fixed, 2) != number(hp.get("average")))
        findings.add(
            new Finding(
                "/hp/average", "Printed hit points do not match the rounded-down dice average"));
    } catch (IllegalArgumentException invalid) {
      findings.add(new Finding("/hp/dice", "Expected fixed hit dice and a Constitution modifier"));
    }
  }

  private static void challenge(Map<?, ?> block, List<Finding> findings) {
    var challenge = map(block.get("challenge"));
    Object rating = challenge.get("cr");
    if (!ChallengeRating.xpMatches(rating, number(challenge.get("xp"))))
      findings.add(new Finding("/challenge/xp", "XP does not match the challenge rating"));
    if (number(challenge.get("proficiencyBonus")) != ChallengeRating.proficiencyBonus(rating))
      findings.add(
          new Finding(
              "/challenge/proficiencyBonus", "Proficiency does not match the challenge rating"));
  }

  /** A bonus is the modifier, plus the proficiency bonus once or twice (expertise). */
  private static boolean allowed(long bonus, int modifier, int proficiency) {
    return bonus == modifier
        || bonus == modifier + proficiency
        || bonus == modifier + 2L * proficiency;
  }

  private static int mod(Map<?, ?> abilities, String ability) {
    return Math.floorDiv((int) number(abilities.get(ability)) - 10, 2);
  }

  private static long number(Object value) {
    return value instanceof Number number ? number.longValue() : Long.MIN_VALUE;
  }

  private static Map<?, ?> map(Object value) {
    return value instanceof Map<?, ?> map ? map : Map.of();
  }
}
