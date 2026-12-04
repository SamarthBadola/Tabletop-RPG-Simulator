package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.FieldError;
import com.github.sbadolankaur.rpg.campaign.application.CampaignSettings;
import com.github.sbadolankaur.rpg.campaign.application.CampaignTimeEffects;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.SessionState;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.character.application.Characters;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.ClassLevel;
import com.github.sbadolankaur.rpg.character.persistence.SpellBooks;
import com.github.sbadolankaur.rpg.character.persistence.SpellBooks.Source;
import com.github.sbadolankaur.rpg.encounter.persistence.EncounterStore;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.spell.SlotPool;
import com.github.sbadolankaur.rpg.engine.spell.SpellBook;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition.ClassProfile;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CampaignSpellcasting {
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final CampaignTimeEffects time;
  private final EncounterStore encounters;
  private final CharacterStore characters;
  private final Characters sheets;
  private final SpellBooks books;
  private final CampaignSettings settings;

  CampaignSpellcasting(
      Campaigns campaigns,
      CampaignCommands commands,
      CampaignTimeEffects time,
      EncounterStore encounters,
      CharacterStore characters,
      Characters sheets,
      SpellBooks books,
      CampaignSettings settings) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.time = time;
    this.encounters = encounters;
    this.characters = characters;
    this.sheets = sheets;
    this.books = books;
    this.settings = settings;
  }

  @Transactional(readOnly = true)
  public Options options(UUID campaign, UUID actor, UUID character) {
    campaigns.requireDm(campaign, actor);
    var content = campaigns.contentFor(campaign, actor);
    var casters = casters(campaign, character, content);
    var selections = books.selections(character);
    var definitions =
        content.index().values().stream()
            .filter(value -> value.kind().equals("spell"))
            .map(SpellDefinition::new)
            .sorted(
                java.util.Comparator.comparingInt(SpellDefinition::level)
                    .thenComparing(SpellDefinition::name))
            .toList();
    var preparation =
        definitions.stream()
            .filter(
                spell ->
                    spell.level() > 0
                        && casters.stream()
                            .anyMatch(
                                caster ->
                                    caster.profile().prepared()
                                        && caster.slots().limits().containsKey(spell.level())
                                        && preparationKeys(caster, List.of(spell), selections)
                                            .contains(spell.key())))
            .map(
                spell ->
                    new Option(
                        spell,
                        selections.stream()
                            .anyMatch(
                                selection ->
                                    selection.spellKey().equals(spell.key())
                                        && selection.source() == Source.PREPARED)))
            .toList();
    var rituals =
        definitions.stream()
            .filter(
                spell ->
                    spell.ritual()
                        && casters.stream()
                            .anyMatch(
                                caster ->
                                    caster.profile().ritual()
                                        && onRitualList(caster, spell, selections)))
            .map(spell -> new Option(spell, false))
            .toList();
    var known =
        selections.stream()
            .filter(SpellBooks.Selection::castable)
            .map(SpellBooks.Selection::spellKey)
            .collect(Collectors.toSet());
    var longCasts =
        definitions.stream()
            .filter(spell -> longCasting(spell) && known.contains(spell.key()))
            .map(spell -> new Option(spell, false))
            .toList();
    var targets =
        characters.list(campaign, actor, true).stream()
            .map(characterRow -> new Target(characterRow.id(), characterRow.name()))
            .toList();
    var unidentified =
        targets.stream()
            .flatMap(
                target ->
                    equipmentOptions(content, target.id()).stream()
                        .filter(EquipmentOption::unidentified)
                        .map(item -> new Target(item.id(), target.name() + " — " + item.label())))
            .toList();
    return new Options(
        preparation,
        rituals,
        longCasts,
        targets,
        materialOptions(content, character),
        unidentified);
  }

  @Transactional(readOnly = true)
  public List<Target> encounterMaterials(UUID campaign, UUID dm, UUID encounter, UUID combatant) {
    campaigns.requireDm(campaign, dm);
    if (encounters.find(campaign, encounter, false).isEmpty())
      throw new CampaignException(Code.NOT_FOUND);
    return encounters.entries(encounter).stream()
        .filter(entry -> entry.id().equals(combatant))
        .filter(entry -> entry.character() != null)
        .findFirst()
        .map(entry -> materialOptions(campaigns.contentFor(campaign, dm), entry.character()))
        .orElse(List.of());
  }

  public List<EquipmentOption> encounterItems(
      UUID campaign, UUID dm, UUID encounter, UUID combatant) {
    campaigns.requireDm(campaign, dm);
    if (encounters.find(campaign, encounter, false).isEmpty())
      throw new CampaignException(Code.NOT_FOUND);
    return encounters.entries(encounter).stream()
        .filter(entry -> entry.id().equals(combatant) && entry.character() != null)
        .findFirst()
        .map(entry -> equipmentOptions(campaigns.contentFor(campaign, dm), entry.character()))
        .orElse(List.of());
  }

  List<EquipmentOption> equipmentOptions(ContentSet content, UUID character) {
    var fuelKeys =
        content.index().values().stream()
            .filter(definition -> definition.kind().equals("item"))
            .map(
                definition ->
                    SpellDefinition.text(
                        SpellDefinition.object(definition.fields().get("emits")), "fuelItem"))
            .filter(key -> !key.isEmpty())
            .collect(java.util.stream.Collectors.toSet());
    return characters.inventory(character).stream()
        .flatMap(
            item ->
                content.find("item", item.key()).stream()
                    .map(
                        definition -> {
                          var activation =
                              SpellDefinition.object(definition.fields().get("activation"));
                          return new EquipmentOption(
                              item.id(),
                              definition.name(),
                              item.slot(),
                              SpellDefinition.text(activation, "spellKey"),
                              !item.identified(),
                              item.container() == null
                                  && SpellDefinition.object(definition.fields().get("emits"))
                                      .containsKey("burnSeconds"),
                              item.container() == null && fuelKeys.contains(item.key()));
                        }))
        .toList();
  }

  List<Target> materialOptions(ContentSet content, UUID character) {
    var keys =
        content.index().values().stream()
            .filter(value -> value.kind().equals("spell"))
            .map(SpellDefinition::new)
            .map(spell -> SpellDefinition.object(spell.section("components").get("material")))
            .flatMap(material -> SpellRemedies.keys(material, "itemKeys").stream())
            .collect(Collectors.toSet());
    return characters.inventory(character).stream()
        .filter(stack -> keys.contains(stack.key()))
        .flatMap(
            stack ->
                content.find("item", stack.key()).stream()
                    .map(item -> new Target(stack.id(), item.name() + " × " + stack.quantity())))
        .toList();
  }

  @Transactional(readOnly = true)
  public List<Option> castOptions(UUID campaign, UUID dm, UUID encounter, UUID combatant) {
    campaigns.requireDm(campaign, dm);
    encounters
        .find(campaign, encounter, false)
        .orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
    var character =
        encounters.entries(encounter).stream()
            .filter(entry -> entry.id().equals(combatant))
            .findFirst()
            .orElseThrow(() -> new CampaignException(Code.NOT_FOUND))
            .character();
    if (character == null) return List.of();
    return castOptions(campaigns.contentFor(campaign, dm), character, false);
  }

  List<Option> castOptions(ContentSet content, UUID character, boolean scene) {
    var conditions =
        characters.combatMetadata(character).effects().stream()
            .map(ConditionInstance::key)
            .collect(java.util.stream.Collectors.toSet());
    return books.selections(character).stream()
        .filter(SpellBooks.Selection::castable)
        .map(SpellBooks.Selection::spellKey)
        .distinct()
        .flatMap(key -> SpellDefinition.find(content, key).stream())
        .filter(spell -> CombatSpellcasting.speechPermits(conditions, spell.verbal()))
        .filter(
            spell ->
                List.of("action", "bonus_action").contains(spell.castingKind())
                    || scene && longCasting(spell))
        .sorted(
            java.util.Comparator.comparingInt(SpellDefinition::level)
                .thenComparing(SpellDefinition::name))
        .map(spell -> new Option(spell, false))
        .toList();
  }

  public Reply prepare(
      UUID campaign,
      UUID actor,
      UUID character,
      Envelope envelope,
      List<String> spellKeys,
      boolean waiveTime) {
    if (spellKeys.size() > 30) throw invalid("spellKeys", "OUT_OF_RANGE");
    var selection = spellKeys.stream().sorted().toList();
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.PREPARE_SPELLS,
        new Prepare(character, selection, waiveTime),
        clock -> {
          requireOutsideEncounter(campaign, actor);
          ContentSet content = campaigns.contentFor(campaign, actor);
          var all =
              casters(campaign, character, content).stream()
                  .filter(caster -> caster.profile().prepared())
                  .toList();
          var definitions =
              selection.stream().map(key -> requiredSpell(content, key, "spellKeys")).toList();
          var saved = books.selections(character);
          var caster =
              all.stream()
                  .filter(
                      candidate ->
                          definitions.stream()
                              .allMatch(
                                  spell ->
                                      preparationKeys(candidate, List.of(spell), saved)
                                              .contains(spell.key())
                                          || alwaysPrepared(candidate, saved)
                                              .contains(spell.key())))
                  .findFirst()
                  .orElseThrow(() -> invalid("spellKeys", "INCORRECT"));
          int ability =
              sheets
                  .sheet(campaign, actor, character)
                  .abilities()
                  .get(caster.profile().ability())
                  .modifier();
          int limit =
              SpellBook.preparationLimit(
                  caster.level().level(), ability, caster.profile().halfCaster());
          Long rest = characters.lastLongRest(character);
          SpellBook.Preparation plan;
          try {
            plan =
                SpellBook.prepare(
                    definitions.stream().map(SpellDefinition::entry).toList(),
                    preparationKeys(caster, definitions, saved),
                    alwaysPrepared(caster, saved),
                    limit,
                    caster.slots(),
                    rest,
                    books.preparedAfterRest(character, caster.level().key()),
                    waiveTime);
          } catch (SpellBook.Rejected rejected) {
            if (rejected.reason() == SpellBook.Refusal.ALREADY_PREPARED)
              throw CampaignException.ruleRefusal(new FieldError("spellKeys", "INCORRECT"));
            throw invalid("spellKeys", rejected.reason().name());
          }
          var advance = time.advance(campaign, actor, clock.gameSeconds(), plan.seconds());
          books.prepare(character, caster.level().key(), plan.spellKeys(), rest);
          var payload =
              Map.of(
                  "characterId",
                  character,
                  "classKey",
                  caster.level().key(),
                  "spellKeys",
                  plan.spellKeys(),
                  "timeSpentSeconds",
                  plan.seconds());
          return new Change(
              advance.gameSeconds(),
              "SpellsPrepared",
              Audience.DM,
              payload,
              payload,
              advance.settingsRead(),
              advance.events());
        });
  }

  public Reply castOutside(UUID campaign, UUID actor, Envelope envelope, OutsideCast request) {
    return outsideCast(campaign, actor, envelope, request);
  }

  private Reply outsideCast(UUID campaign, UUID actor, Envelope envelope, OutsideCast request) {
    UUID character = request.character();
    var targets = request.targets();
    if (targets.size() > 30) throw invalid("targetIds", "OUT_OF_RANGE");
    if (Set.copyOf(targets).size() != targets.size()) throw invalid("targetIds", "INCORRECT");
    return commands.run(
        campaign,
        actor,
        envelope,
        request.ritual() ? Kind.RITUAL_CAST : Kind.TIMED_SPELL_CAST,
        request,
        clock -> {
          requireOutsideEncounter(campaign, actor);
          var content = campaigns.contentFor(campaign, actor);
          var spell = requiredSpell(content, request.spellKey(), "spellKey");
          if (request.ritual() ? !spell.ritual() : !longCasting(spell))
            throw invalid("spellKey", "INCORRECT");
          int slot = request.slot() == null ? spell.level() : request.slot();
          var selections = books.selections(character);
          var caster =
              casters(campaign, character, content).stream()
                  .filter(
                      candidate ->
                          request.ritual()
                              ? candidate.profile().ritual()
                                  && onRitualList(candidate, spell, selections)
                              : knows(candidate, spell, selections))
                  .findFirst()
                  .orElseThrow(() -> invalid("spellKey", "INCORRECT"));
          if (!request.ritual() && !caster.slots().canSpend(spell.level(), slot))
            throw invalid("slotLevel", "OUT_OF_RANGE");
          for (var target : targets)
            if (characters.find(campaign, target).isEmpty())
              throw invalid("targetIds", "INCORRECT");

          validateOutsideTargets(campaign, spell, request, clock.gameSeconds());
          ItemIdentification.validate(spell, request.identifyItemId(), request.targets());
          if (request.identifyItemId() != null
              && !characters.hasUnidentifiedItem(campaign, request.identifyItemId()))
            throw ItemIdentification.invalid();
          var state = characters.read(characters.find(campaign, character).orElseThrow());
          var conditions = new java.util.HashSet<>(state.conditions());
          state.combat().effects().stream()
              .filter(
                  effect ->
                      !effect
                          .end()
                          .expired(clock.gameSeconds(), 0, null, ConditionInstance.Boundary.CLOCK))
              .forEach(effect -> conditions.add(effect.key()));
          String enforcement =
              settings.effective(campaign, actor).get("componentEnforcement", String.class);
          if (!CombatRoster.proficientArmor(state, content))
            throw new CampaignException(Code.CAST_ARMOR_NOT_PROFICIENT);
          var material =
              SpellMaterials.select(content, state.inventory(), spell, request.materialItemId());
          if (!CombatSpellcasting.componentsAvailable(
              enforcement,
              conditions,
              state.inventory(),
              spell,
              caster.level().key(),
              material.item())) throw new CampaignException(Code.CAST_COMPONENTS_MISSING);

          long elapsed =
              request.ritual()
                  ? SpellBook.ritual(true, true, spell.castingSeconds(), request.interrupted())
                      .seconds()
                  : spell.castingSeconds();
          var previousFocus =
              state.combat().effects().stream()
                  .filter(SpellFocus::isMarker)
                  .filter(
                      effect ->
                          effect.end().seconds() == null
                              || effect.end().seconds() > clock.gameSeconds())
                  .findFirst();
          previousFocus.ifPresent(
              effect -> expireFocus(campaign, actor, effect.source(), clock.gameSeconds()));
          var advance = time.advance(campaign, actor, clock.gameSeconds(), elapsed);
          ConditionInstance nextFocus = null;
          if (!request.interrupted()) {
            if (spell.concentration()) {
              nextFocus =
                  SpellFocus.marker(
                      character, spell, slot, advance.gameSeconds(), envelope.actionId());
              var effects =
                  new java.util.ArrayList<>(characters.combatMetadata(character).effects());
              effects.add(nextFocus);
              characters.setConditionEffects(character, effects);
            }
            if (!request.ritual() && slot > 0)
              characters.spellSlot(
                  character, slot, caster.slots().spend(spell.level(), slot).used().get(slot));
            if (request.identifyItemId() != null)
              characters.setIdentified(request.identifyItemId(), true);
            if (material.consumed())
              characters.inventoryQuantity(
                  character, material.item(), material.item().quantity() - 1);
          }
          var payload = new java.util.LinkedHashMap<String, Object>();
          payload.put("characterId", character);
          payload.put("classKey", caster.level().key());
          payload.put("spellKey", spell.key());
          payload.put("targetIds", targets);
          payload.put("interrupted", request.interrupted());
          payload.put("timeSpentSeconds", elapsed);
          if (nextFocus != null) payload.put("concentrationEndsAt", nextFocus.end().seconds());
          previousFocus.ifPresent(
              effect ->
                  payload.put(
                      "concentrationEnded", effect.key().substring("concentration:".length())));
          if (!request.ritual()) payload.put("slotLevel", slot);
          if (request.conditionKey() != null) payload.put("conditionKey", request.conditionKey());
          if (request.effectId() != null) payload.put("effectId", request.effectId());
          if (material.untracked()) payload.put("material", "Material was not tracked");
          else if (material.item() != null) payload.put("materialItemId", material.item().id());
          if (!request.interrupted()) {
            if (request.identifyItemId() != null)
              payload.put("identifiedItemId", request.identifyItemId());
            else payload.put("manualEffectText", spell.definition().fields().get("text"));
          }
          var events = new java.util.ArrayList<>(advance.events());
          if (!request.interrupted() && material.consumed())
            events.add(
                new CampaignCommands.Event(
                    "SpellMaterialConsumed",
                    advance.gameSeconds(),
                    Audience.DM,
                    material.event(character)));
          if (!request.interrupted() && request.identifyItemId() != null)
            events.add(
                new CampaignCommands.Event(
                    "ItemIdentified",
                    advance.gameSeconds(),
                    Audience.DM,
                    Map.of("itemId", request.identifyItemId(), "casterId", character)));
          String event =
              request.ritual()
                  ? (request.interrupted() ? "RitualInterrupted" : "RitualCast")
                  : (request.interrupted() ? "TimedSpellInterrupted" : "TimedSpellCast");
          events.add(
              new CampaignCommands.Event(event, advance.gameSeconds(), Audience.DM, payload));
          return new Change(
              advance.gameSeconds(),
              null,
              Audience.DM,
              Map.of(),
              payload,
              withEnforcement(advance.settingsRead(), enforcement),
              events);
        });
  }

  private void validateOutsideTargets(
      UUID campaign, SpellDefinition spell, OutsideCast cast, long now) {
    if (cast.targetPoint() != null) throw invalid("targetPoint", "INCORRECT");
    if (!cast.targets().containsAll(cast.distances().keySet()))
      throw invalid("targetDistanceFeet", "INCORRECT");
    if (!cast.targets().containsAll(cast.cover().keySet()))
      throw invalid("targetCover", "INCORRECT");
    if (cast.distances().values().stream()
        .anyMatch(
            distance ->
                distance < 0
                    || distance > 1000
                    || (spell.rangeFeet() != 0 || !spell.area()) && distance > spell.rangeFeet()))
      throw invalid("targetDistanceFeet", "OUT_OF_RANGE");
    if (!spell.area()
        && cast.cover()
            .containsValue(com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover.TOTAL))
      throw new CampaignException(Code.CAST_NO_CLEAR_PATH);
    var choice = SpellRemedies.choice(CombatSpellcasting.sections(spell, "effects"));
    SpellRemedies.requireChoice(choice, cast.conditionKey(), cast.effectId());
    if (choice.isEmpty()) return;
    if (cast.targets().size() != 1) throw invalid("targetIds", "OUT_OF_RANGE");
    var subject =
        characters.read(characters.find(campaign, cast.targets().getFirst()).orElseThrow());
    var active =
        subject.combat().effects().stream()
            .filter(effect -> !effect.end().expired(now, 0, null, ConditionInstance.Boundary.CLOCK))
            .toList();
    if (cast.conditionKey() != null
        && !subject.conditions().contains(cast.conditionKey())
        && active.stream().noneMatch(effect -> effect.key().equals(cast.conditionKey())))
      throw invalid("conditionKey", "INCORRECT");
    if (cast.effectId() != null
        && active.stream().noneMatch(effect -> cast.effectId().equals(effect.source())))
      throw invalid("effectId", "INCORRECT");
  }

  private void expireFocus(UUID campaign, UUID dm, UUID source, long now) {
    for (var character : characters.list(campaign, dm, true)) {
      var before = characters.combatMetadata(character.id()).effects();
      if (before.stream().noneMatch(effect -> source.equals(effect.source()))) continue;
      // Let the clock resolver expire every linked effect, including its derived hit points.
      var after =
          before.stream()
              .map(
                  effect ->
                      source.equals(effect.source())
                          ? effect.until(ConditionInstance.End.clock(now))
                          : effect)
              .toList();
      characters.setConditionEffects(character.id(), after);
    }
  }

  private static boolean knows(
      Caster caster, SpellDefinition spell, List<SpellBooks.Selection> selections) {
    return selections.stream()
        .anyMatch(
            selection ->
                selection.castable()
                    && selection.classKey().equals(caster.level().key())
                    && selection.spellKey().equals(spell.key()));
  }

  private static Map<String, Object> withEnforcement(
      Map<String, Object> existing, String enforcement) {
    var reads = new java.util.LinkedHashMap<>(existing);
    reads.put("componentEnforcement", enforcement);
    return reads;
  }

  private List<Caster> casters(UUID campaign, UUID character, ContentSet content) {
    var header =
        characters
            .find(campaign, character)
            .orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
    var state = characters.read(header);
    var slotsSpent = characters.spentSlots(character);
    return state.classes().stream()
        .flatMap(
            level ->
                SpellDefinition.profile(content, level.key()).stream()
                    .flatMap(
                        profile ->
                            SlotPool.forClass(content, level.key(), level.level(), slotsSpent)
                                .stream()
                                .map(slots -> new Caster(level, profile, slots))))
        .toList();
  }

  private static Set<String> preparationKeys(
      Caster caster, List<SpellDefinition> spells, List<SpellBooks.Selection> stored) {
    if (!caster.profile().halfCaster()) return keys(caster, stored, Source.SPELLBOOK);
    return spells.stream()
        .filter(spell -> spell.classes().contains(caster.level().key()))
        .map(SpellDefinition::key)
        .collect(Collectors.toUnmodifiableSet());
  }

  private static Set<String> alwaysPrepared(Caster caster, List<SpellBooks.Selection> stored) {
    return keys(caster, stored, Source.ALWAYS_PREPARED);
  }

  private static boolean onRitualList(
      Caster caster, SpellDefinition spell, List<SpellBooks.Selection> selections) {
    Source source = caster.profile().prepared() ? Source.SPELLBOOK : Source.KNOWN;
    return keys(caster, selections, source).contains(spell.key());
  }

  private static Set<String> keys(
      Caster caster, List<SpellBooks.Selection> selections, Source source) {
    return selections.stream()
        .filter(value -> value.classKey().equals(caster.level().key()) && value.source() == source)
        .map(SpellBooks.Selection::spellKey)
        .collect(Collectors.toUnmodifiableSet());
  }

  private void requireOutsideEncounter(UUID campaign, UUID actor) {
    if (encounters.hasRunning(campaign)) throw new CampaignException(Code.ENCOUNTER_ACTIVE);
    if (campaigns.requireDm(campaign, actor).sessionState() != SessionState.ACTIVE)
      throw new CampaignException(Code.SESSION_NOT_ACTIVE);
  }

  private static SpellDefinition requiredSpell(ContentSet content, String key, String field) {
    return SpellDefinition.find(content, key).orElseThrow(() -> invalid(field, "INCORRECT"));
  }

  private static CampaignException invalid(String field, String code) {
    return new CampaignException(new FieldError(field, code));
  }

  static boolean longCasting(SpellDefinition spell) {
    return spell.castingKind().equals("minutes") || spell.castingKind().equals("hours");
  }

  public record EquipmentOption(
      UUID id,
      String label,
      String slot,
      String spellKey,
      boolean unidentified,
      boolean lightSource,
      boolean lightFuel) {}

  public record Target(UUID id, String name) {}

  public record Options(
      List<Option> preparation,
      List<Option> rituals,
      List<Option> longCasts,
      List<Target> targets,
      List<Target> materials,
      List<Target> unidentified) {}

  public record Option(String key, String name, int level, boolean selected, boolean objectAnchor) {
    Option(SpellDefinition spell, boolean selected) {
      this(
          spell.key(),
          spell.name(),
          spell.level(),
          selected,
          spell.zoneAnchor() != SpellDefinition.ZoneAnchor.NONE);
    }
  }

  private record Caster(ClassLevel level, ClassProfile profile, SlotPool slots) {}

  private record Prepare(UUID character, List<String> spellKeys, boolean waiveTime) {}

  public record OutsideCast(
      UUID character,
      String spellKey,
      List<UUID> targets,
      boolean interrupted,
      Integer slot,
      boolean ritual,
      String conditionKey,
      UUID effectId,
      UUID materialItemId,
      String targetPoint,
      Map<UUID, Integer> distances,
      Map<UUID, com.github.sbadolankaur.rpg.engine.combat.CombatRolls.Cover> cover,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          UUID identifyItemId) {
    public OutsideCast {
      targets = List.copyOf(targets);
      distances = java.util.Collections.unmodifiableMap(new java.util.TreeMap<>(distances));
      cover = java.util.Collections.unmodifiableMap(new java.util.TreeMap<>(cover));
    }
  }
}
