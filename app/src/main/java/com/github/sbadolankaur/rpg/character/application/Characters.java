package com.github.sbadolankaur.rpg.character.application;

import com.github.sbadolankaur.rpg.asset.application.CharacterPortraits;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Reply;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code;
import com.github.sbadolankaur.rpg.campaign.application.CampaignSettings;
import com.github.sbadolankaur.rpg.campaign.application.CampaignTimeEffects;
import com.github.sbadolankaur.rpg.campaign.application.CampaignView.Role;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.persistence.ReactionStore;
import com.github.sbadolankaur.rpg.character.application.CharacterCatalog.Choice;
import com.github.sbadolankaur.rpg.character.application.CharacterCreation.EquipmentGroup;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.ClassLevel;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.Header;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore.State;
import com.github.sbadolankaur.rpg.character.persistence.SpellBooks;
import com.github.sbadolankaur.rpg.engine.character.AbilityGeneration;
import com.github.sbadolankaur.rpg.engine.character.CharacterRules;
import com.github.sbadolankaur.rpg.engine.content.ContentExpression;
import com.github.sbadolankaur.rpg.engine.content.ContentSet;
import com.github.sbadolankaur.rpg.engine.dice.DiceExpression;
import com.github.sbadolankaur.rpg.engine.equipment.AttunedItem;
import com.github.sbadolankaur.rpg.engine.equipment.Attunement;
import com.github.sbadolankaur.rpg.engine.equipment.AttunementException;
import com.github.sbadolankaur.rpg.engine.equipment.CurrencyLedger;
import com.github.sbadolankaur.rpg.engine.equipment.Denomination;
import com.github.sbadolankaur.rpg.engine.equipment.InsufficientFundsException;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.AbilityScores;
import com.github.sbadolankaur.rpg.engine.kernel.HitPointRules;
import com.github.sbadolankaur.rpg.engine.kernel.SettingsView;
import com.github.sbadolankaur.rpg.engine.spell.SpellBook;
import com.github.sbadolankaur.rpg.engine.spell.SpellDefinition;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Characters {
  private static final int FIGHTER_SCOPE_LIMIT = 5;
  private final Campaigns campaigns;
  private final CampaignCommands commands;
  private final CampaignSettings settings;
  private final CharacterStore store;
  private final SpellBooks books;
  private final ReactionStore reactions;
  private final CampaignTimeEffects time;
  private final CharacterAfflictions afflictions;
  private final CharacterPortraits portraits;
  private final SecureRandom random = new SecureRandom();

  Characters(
      Campaigns campaigns,
      CampaignCommands commands,
      CampaignSettings settings,
      CharacterStore store,
      ReactionStore reactions,
      SpellBooks books,
      CharacterAfflictions afflictions,
      CharacterPortraits portraits,
      @org.springframework.context.annotation.Lazy CampaignTimeEffects time) {
    this.campaigns = campaigns;
    this.commands = commands;
    this.settings = settings;
    this.store = store;
    this.books = books;
    this.reactions = reactions;
    this.time = time;
    this.afflictions = afflictions;
    this.portraits = portraits;
  }

  @Transactional(readOnly = true)
  public List<CharacterSheets.View> list(UUID campaign, UUID actor) {
    boolean dm = campaigns.requireMember(campaign, actor).role() == Role.DM;
    var catalog = catalog(campaign, actor);
    var effective = settings.effective(campaign, actor);
    return list(campaign, actor, dm, catalog, effective);
  }

  @Transactional(readOnly = true)
  public List<CharacterSheets.View> combatSheets(
      UUID campaign,
      UUID dm,
      ContentSet pinned,
      SettingsView effective,
      java.util.Set<UUID> exclude) {
    campaigns.requireDm(campaign, dm);
    var catalog = new CharacterCatalog(pinned);
    return store.list(campaign, dm, true).stream()
        .filter(header -> !exclude.contains(header.id()))
        .map(header -> CharacterSheets.derive(store.read(header), catalog, effective, true))
        .toList();
  }

  @Transactional(readOnly = true)
  public List<CharacterSheets.View> clockSheets(UUID campaign, UUID member) {
    campaigns.requireMember(campaign, member);
    return list(
        campaign, member, true, catalog(campaign, member), settings.effective(campaign, member));
  }

  private List<CharacterSheets.View> list(
      UUID campaign, UUID actor, boolean dm, CharacterCatalog catalog, SettingsView effective) {
    return store.list(campaign, actor, dm).stream()
        .map(header -> CharacterSheets.derive(store.read(header), catalog, effective, dm))
        .toList();
  }

  @Transactional(readOnly = true)
  public CharacterSheets.View sheet(UUID campaign, UUID actor, UUID id) {
    var access = access(campaign, actor, id);
    return CharacterSheets.derive(
        store.read(access.character()),
        catalog(campaign, actor),
        settings.effective(campaign, actor),
        access.dm());
  }

  @Transactional(readOnly = true)
  public List<CharacterAfflictions.Line> afflictions(UUID campaign, UUID actor, UUID character) {
    boolean dm = access(campaign, actor, character).dm();
    return afflictions.forCharacter(
        campaign,
        character,
        campaigns.contentFor(campaign, actor),
        commands.readClock(campaign, actor).gameSeconds(),
        dm);
  }

  @Transactional(readOnly = true)
  public CharacterSheets.View combatSheet(
      UUID campaign, UUID actor, UUID id, ContentSet content, SettingsView effective) {
    var access = access(campaign, actor, id);
    return CharacterSheets.derive(
        store.read(access.character()), new CharacterCatalog(content), effective, access.dm());
  }

  @Transactional(readOnly = true)
  public Wizard wizard(UUID campaign, UUID actor, Creation form) {
    boolean dm = campaigns.requireMember(campaign, actor).role() == Role.DM;
    var catalog = catalog(campaign, actor);
    var effective = settings.effective(campaign, actor);
    var rolled = store.rolled(campaign, actor);
    AbilityGeneration method =
        rolled.map(CharacterStore.Rolled::method).orElseGet(() -> generation(effective));
    return new Wizard(
        catalog.choices("species"),
        catalog.choices("class"),
        catalog.choices("background"),
        form.classKey() == null
            ? catalog.styles("srd-5.1:fighter")
            : startingStyles(catalog, form.classKey()),
        form.classKey() == null
            ? List.of()
            : catalog
                .require("class", form.classKey())
                .object("proficiencies")
                .object("skillChoice")
                .strings("from"),
        form.classKey() == null ? List.of() : CharacterCreation.equipment(catalog, form.classKey()),
        form.classKey() != null && catalog.require("class", form.classKey()).has("startingGold"),
        method,
        rolled.map(CharacterStore.Rolled::values).orElseGet(List::of),
        dm,
        CharacterSheets.SKILLS.keySet().stream().sorted().toList(),
        "srd-5.1:rogue".equals(form.classKey()),
        CharacterSpellChoices.options(catalog.content(), form.classKey(), 1, List.of()),
        form.classKey() == null
            ? 0
            : catalog
                .require("class", form.classKey())
                .object("proficiencies")
                .object("skillChoice")
                .number("count"),
        form.speciesKey() == null ? 0 : speciesLanguages(catalog, form.speciesKey()),
        backgroundLanguages(catalog),
        styledClasses(catalog),
        preparedLimit(catalog, form));
  }

  /**
   * How many of the first spells may be prepared, so the page can say it before the person picks.
   */
  private static int preparedLimit(CharacterCatalog catalog, Creation form) {
    try {
      var options = CharacterSpellChoices.options(catalog.content(), form.classKey(), 1, List.of());
      if (!options.initialPreparation()) return 0;
      var scores =
          CharacterRules.scores(
              CharacterCreation.allocate(form.abilityScores()),
              catalog.speciesBonuses(form.speciesKey()),
              Map.of(),
              30);
      int modifier =
          SpellDefinition.profile(catalog.content(), form.classKey())
              .map(profile -> Math.floorDiv(scores.score(profile.ability()) - 10, 2))
              .orElse(0);
      return SpellBook.preparationLimit(1, modifier, false);
    } catch (RuntimeException notChosenYet) {
      return 0;
    }
  }

  private static int speciesLanguages(CharacterCatalog catalog, String species) {
    return catalog
        .optional("ruleTable", species + "-languages")
        .map(table -> table.rows("rows").getFirst().number("count"))
        .orElse(0);
  }

  private static Map<String, Integer> backgroundLanguages(CharacterCatalog catalog) {
    var counts = new LinkedHashMap<String, Integer>();
    for (var background : catalog.choices("background")) {
      counts.put(
          background.key(),
          catalog.require("background", background.key()).rows("languages").stream()
              .mapToInt(row -> row.number("count"))
              .sum());
    }
    return Collections.unmodifiableMap(counts);
  }

  private static Set<String> styledClasses(CharacterCatalog catalog) {
    var keys = new LinkedHashSet<String>();
    for (var choice : catalog.choices("class")) {
      if (!startingStyles(catalog, choice.key()).isEmpty()) keys.add(choice.key());
    }
    return Collections.unmodifiableSet(keys);
  }

  public void validateCreation(UUID campaign, UUID actor, Creation form, Step through) {
    var role = campaigns.requireMember(campaign, actor).role();
    validate(
        catalog(campaign, actor),
        settings.effective(campaign, actor),
        campaign,
        actor,
        role,
        form,
        through);
  }

  public Reply roll(UUID campaign, UUID actor, Envelope envelope, Creation form) {
    campaigns.requireMember(campaign, actor);
    return commands.runForMember(
        campaign,
        actor,
        envelope,
        Kind.CHARACTER_ROLL,
        form.abilityMethod(),
        clock -> {
          if (form.abilityMethod() == null || !form.abilityMethod().rolled())
            throw incorrectAbilityMethod();
          var existing = store.rolled(campaign, actor);
          var effective = settings.effective(campaign, actor);
          if (existing.isPresent()) {
            if (existing.get().method() != form.abilityMethod()) throw incorrectAbilityMethod();
            return Change.unchanged(clock, Map.of("scores", existing.get().values()));
          }
          if (generation(effective) != form.abilityMethod()) throw incorrectAbilityMethod();
          var rolled = form.abilityMethod().roll(random::nextInt);
          store.rememberRoll(campaign, actor, form.abilityMethod(), rolled.scores());
          return Change.at(
                  clock,
                  "AbilityScoresRolled",
                  Audience.DM,
                  Map.of(
                      "player",
                      actor,
                      "method",
                      form.abilityMethod(),
                      "terms",
                      rolled.terms(),
                      "scores",
                      rolled.scores()),
                  Map.of("scores", rolled.scores()))
              .withSettingsRead(
                  Map.of(
                      "abilityScoreGenerationMethod",
                      effective.value("abilityScoreGenerationMethod")));
        });
  }

  public Reply create(UUID campaign, UUID actor, Envelope envelope, Creation form) {
    return create(campaign, actor, envelope, form, null);
  }

  public Reply create(
      UUID campaign, UUID actor, Envelope envelope, Creation form, byte[] portrait) {
    Object body =
        portrait == null
            ? form
            : Map.of("choices", form, "portraitHash", CharacterPortraits.requestHash(portrait));
    return commands.runForMember(
        campaign,
        actor,
        envelope,
        Kind.CHARACTER_CREATE,
        body,
        clock -> {
          var role = campaigns.requireMember(campaign, actor).role();
          var catalog = catalog(campaign, actor);
          var effective = settings.effective(campaign, actor);
          validate(catalog, effective, campaign, actor, role, form, Step.REVIEW);
          var base = CharacterCreation.allocate(form.abilityScores());
          var scores =
              CharacterRules.scores(base, catalog.speciesBonuses(form.speciesKey()), Map.of(), 30);
          int die = catalog.require("class", form.classKey()).number("hitDie");
          int hp = CharacterRules.maximumHp(scores, List.of(die));
          var proficiencies = proficiencies(catalog, form, effective);
          var starter =
              CharacterCreation.starter(
                  catalog, form.classKey(), form.backgroundKey(), form.equipmentChoices());
          var gold =
              starter.goldDice() == null
                  ? null
                  : DiceExpression.parse(starter.goldDice()).roll(random::nextInt);
          long copper =
              starter.backgroundCopper()
                  + (gold == null
                      ? 0L
                      : Math.multiplyExact((long) gold.total(), 100L * starter.goldMultiplier()));
          UUID id = ServerIds.at(Instant.now());
          var header =
              new Header(
                  id,
                  campaign,
                  actor,
                  name(form.name()),
                  form.speciesKey(),
                  form.backgroundKey(),
                  form.fightingStyleKey(),
                  hp,
                  0,
                  CharacterStore.Coins.fromCopper(copper),
                  0,
                  null);
          store.create(
              header,
              form.classKey(),
              die,
              base,
              proficiencies,
              inventory(catalog, starter.items()),
              catalog.resources(form.classKey(), 1));
          var options =
              CharacterSpellChoices.options(catalog.content(), form.classKey(), 1, List.of());
          int castingModifier =
              SpellDefinition.profile(catalog.content(), form.classKey())
                  .map(profile -> Math.floorDiv(scores.score(profile.ability()) - 10, 2))
                  .orElse(0);
          for (var spell :
              CharacterSpellChoices.validate(
                  form.classKey(), options, form.spells(), castingModifier)) books.add(id, spell);
          if (portrait != null) portraits.attachNew(campaign, actor, id, portrait);
          if (form.abilityMethod().rolled()) store.consumeRoll(campaign, actor);
          return Change.at(
                  clock,
                  "CharacterCreated",
                  Audience.DM,
                  Map.of(
                      "characterId",
                      id,
                      "choices",
                      form,
                      "startingCopper",
                      copper,
                      "startingGoldDice",
                      gold == null ? List.of() : gold.terms()),
                  Map.of("characterId", id))
              .withSettingsRead(
                  Map.of(
                      "abilityScoreGenerationMethod",
                      effective.value("abilityScoreGenerationMethod"),
                      "duplicateProficiencyReplacement",
                      effective.value("duplicateProficiencyReplacement")));
        });
  }

  private static List<CharacterStore.Item> inventory(
      CharacterCatalog catalog, Map<String, Integer> items) {
    var rows = new ArrayList<CharacterStore.Item>();
    items.forEach(
        (key, quantity) -> {
          String category = catalog.require("item", key).text("category");
          if (category.equals("weapon") || category.equals("armor") || category.equals("shield")) {
            for (int i = 0; i < quantity; i++) {
              rows.add(new CharacterStore.Item(ServerIds.at(Instant.now()), key, 1, null));
            }
          } else {
            rows.add(new CharacterStore.Item(ServerIds.at(Instant.now()), key, quantity, null));
          }
        });
    return List.copyOf(rows);
  }

  private void validate(
      CharacterCatalog catalog,
      SettingsView effective,
      UUID campaign,
      UUID actor,
      Role role,
      Creation form,
      Step through) {
    catalog.require("species", form.speciesKey());
    if (through.ordinal() >= Step.CLASS.ordinal()) {
      catalog.require("class", form.classKey());
      var styles = startingStyles(catalog, form.classKey());
      if (styles.isEmpty()
          ? form.fightingStyleKey() != null
          : styles.stream().noneMatch(choice -> choice.key().equals(form.fightingStyleKey())))
        throw new CampaignException(
            new CampaignException.FieldError(
                "fightingStyleKey", form.fightingStyleKey() == null ? "REQUIRED" : "INCORRECT"));
    }
    if (through.ordinal() >= Step.ABILITIES.ordinal()) {
      var set = store.rolled(campaign, actor);
      var method = set.map(CharacterStore.Rolled::method).orElseGet(() -> generation(effective));
      if (form.abilityMethod() != method) throw incorrectAbilityMethod();
      try {
        method.validate(
            form.abilityScores(),
            set.map(CharacterStore.Rolled::values).orElseGet(List::of),
            role == Role.DM);
      } catch (IllegalArgumentException invalid) {
        throw new CampaignException(new CampaignException.FieldError("abilityScores", "INCORRECT"));
      }
    }
    if (through.ordinal() >= Step.BACKGROUND.ordinal()) proficiencies(catalog, form, effective);
    if (through.ordinal() >= Step.EQUIPMENT.ordinal()) {
      CharacterCreation.starter(
          catalog, form.classKey(), form.backgroundKey(), form.equipmentChoices());
    }
    if (through == Step.REVIEW) name(form.name());
  }

  private static List<Choice> startingStyles(CharacterCatalog catalog, String classKey) {
    return catalog.level(classKey, 1).strings("grants").contains("fighting_style")
            || "srd-5.1:fighter".equals(classKey)
        ? catalog.styles(classKey)
        : List.of();
  }

  private static List<CharacterStore.Proficiency> proficiencies(
      CharacterCatalog catalog, Creation form, SettingsView effective) {
    var source =
        CharacterCreation.proficiencies(
            catalog,
            form.speciesKey(),
            form.classKey(),
            form.backgroundKey(),
            form.skillChoices(),
            form.languageChoices(),
            effective.get("duplicateProficiencyReplacement", String.class));
    var trained =
        CharacterCreation.replacements(
            source, form.skillChoices(), form.skillReplacements(), form.classKey());
    var additions = new ArrayList<>(trained);
    additions.addAll(
        expertise(
            trained,
            form.expertiseChoices(),
            "srd-5.1:rogue".equals(form.classKey()) ? 2 : 0,
            form.classKey(),
            true));
    return List.copyOf(additions);
  }

  private static List<CharacterStore.Proficiency> expertise(
      List<CharacterStore.Proficiency> trained,
      List<String> choices,
      int count,
      String source,
      boolean tools) {
    if (choices.size() != count
        || new HashSet<>(choices).size() != count
        || choices.stream()
            .anyMatch(
                key ->
                    trained.stream()
                        .noneMatch(
                            entry ->
                                entry.key().equals(key)
                                    && ("skill".equals(entry.kind())
                                        || tools
                                            && "tool".equals(entry.kind())
                                            && "thieves_tools".equals(key)))))
      throw new CampaignException(
          new CampaignException.FieldError(
              "expertiseChoices", choices.size() != count ? "OUT_OF_RANGE" : "INCORRECT"));
    return choices.stream()
        .map(key -> new CharacterStore.Proficiency("expertise", key, source))
        .toList();
  }

  public Reply grant(UUID campaign, UUID actor, UUID id, Envelope envelope, String classKey) {
    campaigns.requireDm(campaign, actor);
    access(campaign, actor, id);
    return commands.run(
        campaign,
        actor,
        envelope,
        Kind.CHARACTER_LEVEL_GRANT,
        new Target(id, classKey),
        clock -> {
          var state = state(campaign, actor, id);
          requireUnfrozen(campaign, id);
          var selected = selectedClass(state, classKey);
          catalog(campaign, actor).level(selected.key(), selected.level() + 1);
          if (state.rawHealth().size() >= FIGHTER_SCOPE_LIMIT) throw invalid();
          if (state.grantedClass() != null) {
            if (!state.grantedClass().equals(selected.key())) throw invalid();
            return Change.unchanged(clock, Map.of("characterId", id));
          }
          store.grant(id, selected.key(), actor);
          return Change.at(
              clock,
              "CharacterLevelGranted",
              Audience.DM,
              Map.of("characterId", id, "classKey", selected.key()),
              Map.of("characterId", id));
        });
  }

  @Transactional(readOnly = true)
  public LevelPlan levelPlan(UUID campaign, UUID actor, UUID id, Advancement request) {
    var state = state(campaign, actor, id);
    return plan(state, catalog(campaign, actor), settings.effective(campaign, actor), request);
  }

  public Reply advance(UUID campaign, UUID actor, UUID id, Envelope envelope, Advancement form) {
    access(campaign, actor, id);
    return commands.runForMember(
        campaign,
        actor,
        envelope,
        Kind.CHARACTER_LEVEL_UP,
        new LevelAction(id, form),
        clock -> {
          var state = state(campaign, actor, id);
          requireUnfrozen(campaign, id);
          if (store.inActiveEncounter(id)) throw new CampaignException(Code.ENCOUNTER_ACTIVE);
          var catalog = catalog(campaign, actor);
          var effective = settings.effective(campaign, actor);
          var plan = plan(state, catalog, effective, form);
          if (!plan.granted()) throw invalid();
          var previous = selectedClass(state, form.classKey());
          String subclass = plan.subclassRequired() ? form.subclassKey() : previous.subclass();
          if (plan.subclassRequired()
              && plan.subclasses().stream().noneMatch(choice -> choice.key().equals(subclass)))
            throw invalid();
          if (!plan.subclassRequired()
              && form.subclassKey() != null
              && !Objects.equals(subclass, form.subclassKey())) throw invalid();

          if (plan.styles().isEmpty()
              ? form.fightingStyleKey() != null
              : plan.styles().stream()
                  .noneMatch(choice -> choice.key().equals(form.fightingStyleKey())))
            throw invalid();
          boolean lore = plan.level() == 3 && "srd-5.1:college-of-lore".equals(subclass);
          if (form.bonusSkills().size() != (lore ? 3 : 0)
              || new HashSet<>(form.bonusSkills()).size() != form.bonusSkills().size()
              || !plan.newSkills().containsAll(form.bonusSkills())) throw invalid();
          var additions = new ArrayList<CharacterStore.Proficiency>();
          form.bonusSkills()
              .forEach(
                  key -> additions.add(new CharacterStore.Proficiency("skill", key, subclass)));
          var eligible = new ArrayList<>(state.proficiencies());
          eligible.addAll(additions);
          additions.addAll(
              expertise(
                  eligible,
                  form.expertiseChoices(),
                  plan.expertiseRequired() ? 2 : 0,
                  previous.key(),
                  false));

          if (!plan.hpMethods().contains(form.hitPointMethod())) throw invalid();
          if (plan.improvementRequired()
              && (form.improvements().isEmpty() == (form.featKey() == null))) throw invalid();
          if (!plan.improvementRequired()
              && (!form.improvements().isEmpty() || form.featKey() != null)) throw invalid();
          if (plan.losses().values().stream().anyMatch(loss -> loss.lost() > 0)
              && !form.acknowledgeLoss()) throw invalid();
          if (form.featKey() != null
              && plan.feats().stream().noneMatch(choice -> choice.key().equals(form.featKey())))
            throw invalid();

          int die = catalog.require("class", previous.key()).number("hitDie");
          var hpRoll =
              form.hitPointMethod().equals("roll")
                  ? DiceExpression.parse("1d" + die).roll(random::nextInt)
                  : null;
          int raw = hpRoll == null ? die / 2 + 1 : hpRoll.total();
          var oldScores = CharacterSheets.scores(state, catalog);
          var newScores = oldScores;
          var improved = new EnumMap<Ability, Integer>(Ability.class);
          for (var change : plan.losses().entrySet()) {
            if (change.getValue().applied() > 0) {
              newScores = newScores.withImprovement(change.getKey(), change.getValue().applied());
              improved.put(change.getKey(), change.getValue().applied());
            }
          }
          var rawHealth = new ArrayList<>(state.rawHealth());
          rawHealth.add(raw);
          int oldMax =
              com.github.sbadolankaur.rpg.engine.combat.Exhaustion.maximumHp(
                  CharacterRules.maximumHp(oldScores, state.rawHealth()),
                  state.combat().exhaustion());
          int newMax =
              com.github.sbadolankaur.rpg.engine.combat.Exhaustion.maximumHp(
                  CharacterRules.maximumHp(newScores, rawHealth), state.combat().exhaustion());
          int hp = HitPointRules.afterMaximumChange(state.header().hp(), oldMax, newMax);
          store.advance(
              id,
              new ClassLevel(previous.key(), subclass, plan.level()),
              rawHealth.size(),
              raw,
              hp,
              improved,
              form.featKey(),
              catalog.resources(previous.key(), plan.level(), subclass));
          if (form.fightingStyleKey() != null) store.fightingStyle(id, form.fightingStyleKey());
          store.addProficiencies(id, additions);
          if (subclass != null) {
            for (var row : catalog.require("subclass", subclass).rows("alwaysPrepared")) {
              if (row.number("level") <= plan.level())
                for (var key : row.strings("spellKeys"))
                  books.add(
                      id,
                      new SpellBooks.Selection(
                          previous.key(), key, SpellBooks.Source.ALWAYS_PREPARED));
            }
          }
          for (var spell :
              CharacterSpellChoices.validate(previous.key(), plan.spells(), form.spells(), 0))
            books.add(id, spell);
          return Change.at(
                  clock,
                  "CharacterLeveledUp",
                  Audience.DM,
                  Map.of(
                      "characterId",
                      id,
                      "level",
                      plan.level(),
                      "rawHitPoints",
                      raw,
                      "choices",
                      form,
                      "hitDie",
                      hpRoll == null ? List.of() : hpRoll.terms()),
                  Map.of("characterId", id))
              .withSettingsRead(
                  Map.of(
                      "hitPointMethod",
                      effective.value("hitPointMethod"),
                      "feats.enabled",
                      effective.value("feats.enabled")));
        });
  }

  private LevelPlan plan(
      State state, CharacterCatalog catalog, SettingsView effective, Advancement form) {
    if (form.classKey() != null) catalog.require("class", form.classKey());
    ClassLevel current = selectedClass(state, form.classKey());
    int next = current.level() + 1;
    var row = catalog.level(current.key(), next);
    if (state.rawHealth().size() >= FIGHTER_SCOPE_LIMIT) throw invalid();
    var grants = row.strings("grants");
    var scores = CharacterSheets.scores(state, catalog);
    Map<Ability, AbilityScores.ImprovementPreview> losses;
    try {
      losses =
          form.improvements().isEmpty()
              ? Map.of()
              : CharacterRules.improvements(scores, form.improvements());
    } catch (IllegalArgumentException error) {
      throw invalid();
    }
    List<String> methods =
        switch (effective.get("hitPointMethod", String.class)) {
          case "FIXED" -> List.of("average");
          case "ROLLED" -> List.of("roll");
          default -> List.of("average", "roll");
        };
    List<Choice> feats =
        grants.contains("asi") && effective.get("feats.enabled", Boolean.class)
            ? catalog.choices("feat").stream()
                .filter(choice -> !state.feats().contains(choice.key()))
                .filter(choice -> prerequisite(catalog, choice.key(), scores))
                .toList()
            : List.of();
    return new LevelPlan(
        current.key(),
        next,
        current.key().equals(state.grantedClass()),
        grants.contains("subclass"),
        grants.contains("asi"),
        catalog.subclasses(current.key()),
        row.strings("features").stream().map(key -> catalog.choice("feature", key)).toList(),
        methods,
        feats,
        losses,
        grants.contains("fighting_style") ? catalog.styles(current.key()) : List.of(),
        row.strings("features").contains("srd-5.1:bard-expertise"),
        state.proficiencies().stream()
            .filter(entry -> "skill".equals(entry.kind()))
            .map(entry -> entry.key())
            .distinct()
            .sorted()
            .toList(),
        CharacterSheets.SKILLS.keySet().stream()
            .filter(
                key ->
                    state.proficiencies().stream()
                        .noneMatch(
                            entry -> "skill".equals(entry.kind()) && key.equals(entry.key())))
            .sorted()
            .toList(),
        CharacterSpellChoices.options(
            catalog.content(), current.key(), next, books.selections(state.header().id())));
  }

  private static boolean prerequisite(CharacterCatalog catalog, String feat, AbilityScores scores) {
    String rule = catalog.require("feat", feat).text("prerequisite");
    if (rule.isBlank()) return true;
    var types = new java.util.HashMap<String, ContentExpression.Type>();
    var values = new java.util.HashMap<String, Object>();
    for (var ability : Ability.values()) {
      String key = "score:" + ability.name().toLowerCase(java.util.Locale.ROOT);
      types.put(key, ContentExpression.Type.INT);
      values.put(key, (long) scores.score(ability));
    }
    return Boolean.TRUE.equals(ContentExpression.parse(rule, types).evaluate(values, bound -> 0));
  }

  private static ClassLevel selectedClass(State state, String classKey) {
    if (classKey == null && state.classes().size() == 1) return state.classes().getFirst();
    return state.classes().stream()
        .filter(level -> level.key().equals(classKey))
        .findFirst()
        .orElseThrow(
            () ->
                new CampaignException(
                    new CampaignException.FieldError("classKey", "UNKNOWN_VALUE")));
  }

  public void requireCarryCapacity(
      UUID campaign, UUID actor, UUID character, String itemKey, int quantity) {
    var rights = access(campaign, actor, character);
    requireCarryCapacity(
        store.read(rights.character()),
        catalog(campaign, actor),
        settings.effective(campaign, actor),
        itemKey,
        quantity);
  }

  private static void requireCarryCapacity(
      State state, CharacterCatalog catalog, SettingsView effective, String itemKey, int quantity) {
    if ("OFF".equals(effective.get("encumbranceRule", String.class))) return;
    var load =
        CharacterSheets.encumbrance(
            state, catalog, effective, CharacterSheets.scores(state, catalog).score(Ability.STR));
    long weight =
        load.totalWeight() + (long) quantity * catalog.require("item", itemKey).number("weight");
    if (weight > load.capacity()) {
      throw CampaignException.ruleRefusal(
          new CampaignException.FieldError("itemId", "OUT_OF_RANGE"),
          Map.of("weight", weight, "limit", load.capacity()));
    }
  }

  public Reply edit(UUID campaign, UUID actor, UUID id, Envelope envelope, Edit form) {
    access(campaign, actor, id);
    return commands.runForMember(
        campaign,
        actor,
        envelope,
        Kind.CHARACTER_EDIT,
        new EditAction(id, form),
        clock -> {
          var rights = access(campaign, actor, id);
          requireUnfrozen(campaign, id);
          var state = store.read(rights.character());
          var catalog = catalog(campaign, actor);
          if (form.section() == null) throw invalid();
          if (store.inActiveEncounter(id) && !form.section().equals("details")) {
            throw new CampaignException(Code.ENCOUNTER_ACTIVE);
          }
          String overrideNote = form.slotOverrideNote();
          if (overrideNote != null) {
            requireDm(rights);
            if (!"inventory".equals(form.section())
                || overrideNote.isBlank()
                || overrideNote.length() > 200)
              throw new CampaignException(
                  new CampaignException.FieldError("slotOverrideNote", "INCORRECT"));
          }
          long elapsed = 0;
          switch (form.section()) {
            case "details" -> store.rename(id, name(form.name()));
            case "inventory" -> {
              var overrides = validateEquipment(state, catalog, form.equipment(), overrideNote);
              elapsed = armorChangeSeconds(state, catalog, form.equipment());
              store.equip(id, form.equipment(), overrides);
            }
            case "container" -> {
              var item = heldItem(state, form.itemId());
              if (form.containerId() != null) {
                var container = heldItem(state, form.containerId());
                var bag = catalog.require("item", container.key()).object("container");
                if (item.id().equals(container.id())
                    || container.quantity() != 1
                    || container.container() != null
                    || !bag.has("capacity")
                    || catalog.require("item", item.key()).has("container"))
                  throw new CampaignException(
                      new CampaignException.FieldError("containerId", "INCORRECT"));
                long carried =
                    state.inventory().stream()
                        .filter(
                            child ->
                                container.id().equals(child.container())
                                    && !item.id().equals(child.id()))
                        .mapToLong(
                            child ->
                                (long) child.quantity()
                                    * catalog.require("item", child.key()).number("weight"))
                        .sum();
                long total =
                    carried
                        + (long) item.quantity()
                            * catalog.require("item", item.key()).number("weight");
                if (total > bag.number("capacity"))
                  throw CampaignException.ruleRefusal(
                      new CampaignException.FieldError("containerId", "OUT_OF_RANGE"));
              } else if (item.container() == null) {
                throw new CampaignException(
                    new CampaignException.FieldError("itemId", "INCORRECT"));
              }
              if (form.containerId() == null)
                requireCarryCapacity(
                    state,
                    catalog,
                    settings.effective(campaign, actor),
                    item.key(),
                    item.quantity());
              store.saveInventoryItem(id, item.storedIn(form.containerId()));
            }
            case "attune" -> {
              var item = heldItem(state, form.itemId());
              if (!catalog.require("item", item.key()).flag("requiresAttunement")) throw invalid();
              var attuned =
                  state.inventory().stream()
                      .filter(row -> id.equals(row.attunedTo()))
                      .map(row -> new AttunedItem(row.id().toString(), row.key()))
                      .toList();
              boolean alive = state.header().hp() > 0 || state.combat().failures() < 3;
              try {
                elapsed =
                    Attunement.attune(
                            new Attunement.Snapshot(id.toString(), alive, false, attuned),
                            new Attunement.Candidate(
                                item.id().toString(),
                                item.key(),
                                item.attunedTo() == null ? null : item.attunedTo().toString(),
                                true))
                        .clockAdvanceSeconds();
              } catch (AttunementException refused) {
                throw invalid();
              }
              store.setAttunedTo(item.id(), id);
            }
            case "unattune" -> {
              var item = heldItem(state, form.itemId());
              if (!id.equals(item.attunedTo())) throw invalid();
              elapsed = Attunement.ATTUNE_SECONDS;
              store.setAttunedTo(item.id(), null);
            }
            case "identify" -> {
              requireDm(rights);
              store.setIdentified(heldItem(state, form.itemId()).id(), true);
            }
            case "pay" -> {
              if (form.cost() == null || form.cost() < 1) throw invalid();
              var held = store.coins(id);
              var ledger =
                  CurrencyLedger.of(
                      Map.of(
                          Denomination.CP, held.copper(),
                          Denomination.SP, held.silver(),
                          Denomination.EP, held.electrum(),
                          Denomination.GP, held.gold(),
                          Denomination.PP, held.platinum()));
              try {
                var after = ledger.pay(form.cost(), form.useElectrum()).ledger();
                store.saveCoins(
                    id,
                    new CharacterStore.Coins(
                        after.count(Denomination.CP),
                        after.count(Denomination.SP),
                        after.count(Denomination.EP),
                        after.count(Denomination.GP),
                        after.count(Denomination.PP)));
              } catch (InsufficientFundsException refused) {
                throw invalid();
              }
            }
            case "resources" -> {
              if (form.used() == null
                  || form.used() < 0
                  || form.used() > 1
                  || state.resources().stream()
                      .noneMatch(resource -> resource.key().equals(form.resourceKey())))
                throw invalid();
              store.resource(id, form.resourceKey(), form.used());
            }
            case "hit-points" -> {
              requireDm(rights);
              int maximum =
                  com.github.sbadolankaur.rpg.engine.combat.Exhaustion.maximumHp(
                      CharacterRules.maximumHp(
                          CharacterSheets.scores(state, catalog), state.rawHealth()),
                      state.combat().exhaustion());
              if (form.currentHp() == null
                  || form.temporaryHp() == null
                  || form.currentHp() < 0
                  || form.temporaryHp() < 0
                  || form.currentHp() > maximum) throw invalid();
              store.hitPoints(id, form.currentHp(), form.temporaryHp());
            }
            case "conditions" -> {
              requireDm(rights);
              catalog.require("condition", form.conditionKey());
              store.condition(id, form.conditionKey(), form.addCondition());
            }
            case "ability-scores" -> {
              requireDm(rights);
              var allocated = CharacterCreation.allocate(form.abilityScores());
              int oldMaximum =
                  com.github.sbadolankaur.rpg.engine.combat.Exhaustion.maximumHp(
                      CharacterRules.maximumHp(
                          CharacterSheets.scores(state, catalog), state.rawHealth()),
                      state.combat().exhaustion());
              AbilityScores updated;
              try {
                updated =
                    CharacterRules.scores(
                        allocated,
                        catalog.speciesBonuses(state.header().species()),
                        state.improvements(),
                        30);
              } catch (IllegalArgumentException error) {
                throw invalid();
              }
              int maximum =
                  com.github.sbadolankaur.rpg.engine.combat.Exhaustion.maximumHp(
                      CharacterRules.maximumHp(updated, state.rawHealth()),
                      state.combat().exhaustion());
              store.updateAbilities(id, allocated);
              store.hitPoints(
                  id,
                  HitPointRules.afterMaximumChange(state.header().hp(), oldMaximum, maximum),
                  state.header().temporaryHp());
            }
            default -> throw invalid();
          }
          if (List.of("inventory", "attune", "unattune").contains(form.section())
              && state.header().hp() > 0) {
            int oldMaximum =
                CharacterRules.maximumHp(CharacterSheets.scores(state, catalog), state.rawHealth());
            var current = store.read(rights.character());
            int nextMaximum =
                CharacterRules.maximumHp(
                    CharacterSheets.scores(current, catalog), current.rawHealth());
            if (oldMaximum != nextMaximum)
              store.hitPoints(
                  id,
                  HitPointRules.afterMaximumChange(state.header().hp(), oldMaximum, nextMaximum),
                  state.header().temporaryHp());
          }
          var advance =
              elapsed == 0
                  ? Change.unchanged(clock, Map.of())
                  : time.advance(campaign, actor, clock.gameSeconds(), elapsed);
          return new Change(
              advance.gameSeconds(),
              "CharacterEdited",
              Audience.DM,
              Map.of("characterId", id, "edit", form),
              Map.of("characterId", id),
              advance.settingsRead(),
              advance.events());
        });
  }

  private static CharacterStore.Item heldItem(State state, UUID itemId) {
    if (itemId == null) throw invalid();
    return state.inventory().stream()
        .filter(row -> row.id().equals(itemId))
        .findFirst()
        .orElseThrow(Characters::invalid);
  }

  private static int armorChangeSeconds(
      State state, CharacterCatalog catalog, Map<UUID, String> slots) {
    int seconds = 0;
    for (var item : state.inventory()) {
      boolean worn = "ARMOR".equals(item.slot());
      boolean changing = "ARMOR".equals(slots.get(item.id())) != worn;
      if (!changing) continue;
      String dexterity = catalog.require("item", item.key()).object("armorData").text("dexterity");
      seconds +=
          switch (dexterity) {
            case "none" -> worn ? 300 : 600;
            case "capped" -> worn ? 60 : 300;
            default -> 60;
          };
    }
    return seconds;
  }

  private static Map<UUID, String> validateEquipment(
      State state, CharacterCatalog catalog, Map<UUID, String> slots, String overrideNote) {
    var occupied = new HashSet<String>();
    var overrides = new LinkedHashMap<UUID, String>();
    int matched = 0;
    for (var item : state.inventory()) {
      String slot = slots.get(item.id());
      if (slot == null) continue;
      matched++;
      var definition = catalog.require("item", item.key());
      if (item.container() != null || !CharacterSheets.selectableSlots(definition).contains(slot))
        throw new CampaignException(new CampaignException.FieldError("equipment", "INCORRECT"));
      if (slot.equals(item.slot()) && item.slotOverrideNote() != null) {
        overrides.put(item.id(), item.slotOverrideNote());
      } else if (!occupied.add(slot)) {
        if (overrideNote == null || !CharacterSheets.wornSlot(slot))
          throw new CampaignException(new CampaignException.FieldError("equipment", "INCORRECT"));
        overrides.put(item.id(), overrideNote);
      }
    }
    if (matched != slots.size()
        || occupied.contains("BOTH_HANDS")
            && (occupied.contains("MAIN_HAND") || occupied.contains("OFF_HAND"))) throw invalid();
    return overrides;
  }

  private static CampaignException incorrectAbilityMethod() {
    return new CampaignException(new CampaignException.FieldError("abilityMethod", "INCORRECT"));
  }

  private static void requireDm(Access rights) {
    if (!rights.dm()) throw new CampaignException(Code.FORBIDDEN);
  }

  private Access access(UUID campaign, UUID actor, UUID id) {
    var role = campaigns.requireMember(campaign, actor).role();
    Header character =
        store.find(campaign, id).orElseThrow(() -> new CampaignException(Code.NOT_FOUND));
    if (role != Role.DM && !actor.equals(character.owner()))
      throw new CampaignException(Code.FORBIDDEN);
    return new Access(character, role == Role.DM);
  }

  private State state(UUID campaign, UUID actor, UUID id) {
    return store.read(access(campaign, actor, id).character());
  }

  private void requireUnfrozen(UUID campaign, UUID id) {
    if (reactions.protectsCharacter(campaign, id))
      throw new CampaignException(Code.REACTION_PENDING);
  }

  private CharacterCatalog catalog(UUID campaign, UUID actor) {
    return new CharacterCatalog(campaigns.contentFor(campaign, actor));
  }

  private static AbilityGeneration generation(SettingsView settings) {
    return AbilityGeneration.valueOf(settings.get("abilityScoreGenerationMethod", String.class));
  }

  private static String name(String text) {
    if (text == null || text.isBlank())
      throw new CampaignException(new CampaignException.FieldError("name", "REQUIRED"));
    String stripped = text.strip();
    if (stripped.codePointCount(0, stripped.length()) > 80
        || stripped
            .codePoints()
            .anyMatch(
                code ->
                    Character.isISOControl(code) || Character.getType(code) == Character.FORMAT))
      throw new CampaignException(new CampaignException.FieldError("name", "INCORRECT"));
    return stripped;
  }

  private static CampaignException invalid() {
    return new CampaignException(Code.VALIDATION_FAILED);
  }

  private record Access(Header character, boolean dm) {}

  private record Target(UUID id, String classKey) {}

  private record LevelAction(UUID id, Advancement input) {}

  private record EditAction(UUID id, Edit input) {}

  public enum Step {
    SPECIES,
    CLASS,
    ABILITIES,
    BACKGROUND,
    EQUIPMENT,
    REVIEW
  }

  public record Creation(
      String speciesKey,
      String classKey,
      String fightingStyleKey,
      AbilityGeneration abilityMethod,
      List<Integer> abilityScores,
      String backgroundKey,
      List<String> skillChoices,
      List<String> skillReplacements,
      List<String> languageChoices,
      List<String> equipmentChoices,
      String name,
      List<String> expertiseChoices,
      CharacterSpellChoices.Form spells) {

    /** The same choices with another fighting style, or none, for a class that takes no style. */
    public Creation withFightingStyle(String key) {
      return new Creation(
          speciesKey,
          classKey,
          key,
          abilityMethod,
          abilityScores,
          backgroundKey,
          skillChoices,
          skillReplacements,
          languageChoices,
          equipmentChoices,
          name,
          expertiseChoices,
          spells);
    }
  }

  public record Wizard(
      List<Choice> species,
      List<Choice> classes,
      List<Choice> backgrounds,
      List<Choice> styles,
      List<String> skills,
      List<EquipmentGroup> equipment,
      boolean gold,
      AbilityGeneration method,
      List<Integer> rolled,
      boolean dm,
      List<String> replacements,
      boolean rogueExpertise,
      CharacterSpellChoices.Options spells,
      int skillCount,
      int speciesLanguages,
      Map<String, Integer> backgroundLanguages,
      Set<String> styledClasses,
      int preparedLimit) {}

  public record Advancement(
      String classKey,
      String subclassKey,
      String hitPointMethod,
      Map<Ability, Integer> improvements,
      String featKey,
      boolean acknowledgeLoss,
      String fightingStyleKey,
      List<String> expertiseChoices,
      List<String> bonusSkills,
      CharacterSpellChoices.Form spells) {}

  public record LevelPlan(
      String classKey,
      int level,
      boolean granted,
      boolean subclassRequired,
      boolean improvementRequired,
      List<Choice> subclasses,
      List<Choice> features,
      List<String> hpMethods,
      List<Choice> feats,
      Map<Ability, AbilityScores.ImprovementPreview> losses,
      List<Choice> styles,
      boolean expertiseRequired,
      List<String> trainedSkills,
      List<String> newSkills,
      CharacterSpellChoices.Options spells) {}

  public record Edit(
      String section,
      String name,
      Integer currentHp,
      Integer temporaryHp,
      Map<UUID, String> equipment,
      List<Integer> abilityScores,
      String conditionKey,
      boolean addCondition,
      String resourceKey,
      Integer used,
      UUID itemId,
      Integer cost,
      boolean useElectrum,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          UUID containerId,
      @com.fasterxml.jackson.annotation.JsonInclude(
              com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
          String slotOverrideNote) {}
}
