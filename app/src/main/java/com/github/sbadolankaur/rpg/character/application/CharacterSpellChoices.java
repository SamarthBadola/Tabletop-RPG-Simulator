package com.github.sbadolankaur.rpg.character.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.character.persistence.SpellBooks.Selection;
import com.github.sbadolankaur.rpg.character.persistence.SpellBooks.Source;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.spell.SlotPool;
import com.github.sbadolankaur.rpg.engine.spell.SpellBook;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

public final class CharacterSpellChoices {
  private CharacterSpellChoices() {}

  static Options options(ContentSet content, String classKey, int level, List<Selection> current) {
    if (classKey == null) return Options.EMPTY;
    var caster = SpellDefinition.profile(content, classKey).orElse(null);
    if (caster == null || caster.halfCaster()) return Options.EMPTY;
    var slots = SlotPool.forClass(content, classKey, level, Map.of()).orElse(null);
    if (slots == null) return Options.EMPTY;
    var selected = new HashSet<String>();
    current.stream()
        .filter(selection -> selection.classKey().equals(classKey))
        .forEach(selection -> selected.add(selection.spellKey()));
    var spells =
        content.index().values().stream()
            .filter(definition -> definition.kind().equals("spell"))
            .map(SpellDefinition::new)
            .filter(spell -> spell.classes().contains(classKey))
            .filter(spell -> !selected.contains(spell.key()))
            .sorted(
                Comparator.comparingInt(SpellDefinition::level)
                    .thenComparing(SpellDefinition::name))
            .toList();
    // Characters pinned to the pre-spell pack retain the same creation and advancement forms.
    if (spells.isEmpty()) return Options.EMPTY;
    int cantrips =
        switch (level) {
          case 1 -> caster.prepared() ? 3 : 2;
          case 4 -> 1;
          default -> 0;
        };
    int learned = caster.prepared() ? (level == 1 ? 6 : 2) : (level == 1 ? 4 : 1);
    return new Options(
        spells.stream().filter(spell -> spell.level() == 0).map(Choice::of).toList(),
        spells.stream()
            .filter(spell -> slots.limits().containsKey(spell.level()))
            .map(Choice::of)
            .toList(),
        cantrips,
        learned,
        caster.prepared() && level == 1,
        caster.prepared());
  }

  static List<Selection> validate(String classKey, Options options, Form form, int ability) {
    List<String> cantrips = form.cantripKeys();
    List<String> learned = form.learnedSpellKeys();
    List<String> prepared = form.preparedSpellKeys();
    check(cantrips, options.cantrips(), options.cantripCount(), "cantripKeys");
    check(learned, options.leveled(), options.learnedCount(), "learnedSpellKeys");
    int limit = options.initialPreparation() ? SpellBook.preparationLimit(1, ability, false) : 0;
    if (prepared.size() > limit) throw invalid("preparedSpellKeys", "OUT_OF_RANGE");
    if (new HashSet<>(prepared).size() != prepared.size() || !learned.containsAll(prepared))
      throw invalid("preparedSpellKeys", "INCORRECT");
    var selections = new ArrayList<Selection>();
    cantrips.forEach(key -> selections.add(new Selection(classKey, key, Source.KNOWN)));
    Source learnedSource = options.spellbook() ? Source.SPELLBOOK : Source.KNOWN;
    learned.forEach(key -> selections.add(new Selection(classKey, key, learnedSource)));
    prepared.forEach(key -> selections.add(new Selection(classKey, key, Source.PREPARED)));
    return List.copyOf(selections);
  }

  private static void check(List<String> keys, List<Choice> eligible, int count, String field) {
    if (keys.size() != count) throw invalid(field, "OUT_OF_RANGE");
    if (new HashSet<>(keys).size() != keys.size()
        || keys.stream()
            .anyMatch(key -> eligible.stream().noneMatch(spell -> spell.key().equals(key))))
      throw invalid(field, "INCORRECT");
  }

  private static CampaignException invalid(String field, String code) {
    return new CampaignException(new FieldError(field, code));
  }

  public record Form(
      List<String> cantripKeys, List<String> learnedSpellKeys, List<String> preparedSpellKeys) {
    public Form {
      cantripKeys = List.copyOf(cantripKeys);
      learnedSpellKeys = List.copyOf(learnedSpellKeys);
      preparedSpellKeys = List.copyOf(preparedSpellKeys);
    }

    public static final Form EMPTY = new Form(List.of(), List.of(), List.of());
  }

  public record Choice(String key, String name, int level) {
    static Choice of(SpellDefinition spell) {
      return new Choice(spell.key(), spell.name(), spell.level());
    }
  }

  public record Options(
      List<Choice> cantrips,
      List<Choice> leveled,
      int cantripCount,
      int learnedCount,
      boolean initialPreparation,
      boolean spellbook) {
    static final Options EMPTY = new Options(List.of(), List.of(), 0, 0, false, false);
  }
}
