package com.github.sbadolankaur.rpg.character.web;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.character.application.Characters.Creation;
import com.github.sbadolankaur.rpg.character.application.Characters.Step;
import com.github.sbadolankaur.rpg.character.application.Characters.Wizard;

/**
 * Plain-language reasons for a refused character creation step, and the step whose page the person
 * has to correct. The wizard shows the reason above the same step with their choices still filled
 * in, so a wrong pick costs one correction instead of a new character.
 */
final class CreationMessages {
  static final String GENERIC =
      "One of your choices was not accepted. Check this step and try again.";

  private CreationMessages() {}

  /** The step that owns a form field. A refusal found late still sends the person to that step. */
  static Step stepOf(String field, Step current) {
    if (field == null) return current;
    return switch (field) {
      case "speciesKey" -> Step.SPECIES;
      case "classKey", "fightingStyleKey" -> Step.CLASS;
      case "abilityMethod", "abilityScores" -> Step.ABILITIES;
      case "backgroundKey",
          "skillChoices",
          "skillReplacements",
          "expertiseChoices",
          "languageChoices" ->
          Step.BACKGROUND;
      case "equipmentChoices" -> Step.EQUIPMENT;
      case "name", "cantripKeys", "learnedSpellKeys", "preparedSpellKeys" -> Step.REVIEW;
      default -> current;
    };
  }

  static String of(FieldError error, Wizard wizard, Creation form) {
    if (error == null) return GENERIC;
    boolean count = "OUT_OF_RANGE".equals(error.code());
    boolean missing = "REQUIRED".equals(error.code());
    return switch (error.field()) {
      case "fightingStyleKey" ->
          missing
              ? "Choose a fighting style for this class."
              : "That fighting style is not available for this class.";
      case "abilityMethod" -> "The way ability scores are set has changed. Enter the scores again.";
      case "abilityScores" -> abilityScores(wizard);
      case "skillChoices" ->
          count
              ? "Choose exactly " + number(wizard.skillCount(), "class skill") + "."
              : "Choose each class skill once, from the list shown.";
      case "skillReplacements" ->
          count
              ? "Replace one skill for each class skill your background already gives you."
              : "A replacement skill must be one you do not already have.";
      case "expertiseChoices" ->
          "Choose two skills you are trained in, or one trained skill and thieves' tools.";
      case "languageChoices" -> languages(error, wizard, form);
      case "equipmentChoices" ->
          count || missing
              ? "Choose one option in every equipment group, or choose starting gold and leave the"
                  + " groups blank."
              : "One of the equipment choices does not belong to this class. Choose again.";
      case "name" ->
          missing
              ? "Enter a name for your character."
              : "Use a name of 80 characters or fewer, without control characters.";
      case "preparedSpellKeys" ->
          count
              ? "Prepare no more than " + number(wizard.preparedLimit(), "spell") + "."
              : "Prepare only spells you added to the spellbook, each once.";
      case "cantripKeys", "learnedSpellKeys" ->
          count
              ? "Choose the number of cantrips and spells shown."
              : "One of the chosen spells is not available to this class.";
      default -> GENERIC;
    };
  }

  private static String abilityScores(Wizard wizard) {
    String method = wizard.method().name();
    return switch (method) {
      case "STANDARD_ARRAY" -> "Use each of the scores 15, 14, 13, 12, 10 and 8 once.";
      case "POINT_BUY" -> "Spend no more than 27 points, with every score between 8 and 15.";
      default -> "Assign each of your rolled scores once.";
    };
  }

  private static String languages(FieldError error, Wizard wizard, Creation form) {
    if (!"OUT_OF_RANGE".equals(error.code())) return "Choose each language once.";
    int fromBackground =
        form.backgroundKey() == null
            ? 0
            : wizard.backgroundLanguages().getOrDefault(form.backgroundKey(), 0);
    int total = wizard.speciesLanguages() + fromBackground;
    return total == 0
        ? "Your species and background give you no language to choose. Clear the languages."
        : "Choose exactly "
            + number(total, "language")
            + ": "
            + wizard.speciesLanguages()
            + " from your species and "
            + fromBackground
            + " from your background.";
  }

  private static String number(int count, String noun) {
    return count + " " + noun + (count == 1 ? "" : "s");
  }
}
