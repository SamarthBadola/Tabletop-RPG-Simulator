# Progress Tracker

> **Canonical tracker:** [Tabletop RPG Simulator Decision Log and Progress Tracker v1.35](Tabletop%20RPG%20Simulator%20Decision%20Log%20and%20Progress%20Tracker.md). This file is retained as a quick progress mirror for compatibility with existing repository checks. Record authoritative milestone/status changes in the consolidated tracker and keep this summary aligned.

Last reconciled for implementation status: 2026-11-22, after Step 2 PR #27 merged and its GitHub CI run passed.

## Current milestone: Step 3 — kernel and architecture tests

Step 1 was accepted on 2026-10-12 after the project owner reported that the source-built Compose stack started successfully on a laptop, PostgreSQL became healthy, and first-account registration and sign-in succeeded. All five CI jobs passed on [PR #12 run](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/actions/runs/38260399502) and [post-merge `main` run](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/actions/runs/38260733720). The initial full image build took approximately 197.8 seconds; see the build-performance follow-up below.

### Completed repository bootstrap and governance

- [x] Read the AI build brief and architecture v4.
- [x] Define the monorepo structure and repository hygiene conventions.
- [x] Add \`.gitignore\`, \`.gitattributes\`, \`.editorconfig\`, contribution/security guidance, PR template, decision log, progress tracker, and governance guide.
- [x] Add bootstrap CI with \`repo-hygiene\` and \`secrets\`.
- [x] Verify bootstrap CI on PRs and `main`.
- [x] Confirm GitHub Actions uses read-only repository permissions for CI.
- [x] Add weekly Dependabot checks for GitHub Actions.
- [x] Record repository identity, Maven coordinates, Java package and selected baseline versions.
- [x] Select Apache-2.0 for project-owned code/documentation.
- [x] Record SRD 5.1 attribution in \`README.md\` and \`NOTICE\`.
- [x] Add \`.github/CODEOWNERS\`, DCO guidance and \`.github/dco.yml\`.
- [x] Verify the DCO App check passed on PR #4.
- [x] Confirm \`main-quality-gates\`, \`main-review-policy\`, and \`main-update-access\` are Active.
- [x] Record live ruleset configuration and remaining cleanup in \`docs/REPOSITORY-GOVERNANCE.md\`.
- [x] Remove the deletion and non-fast-forward rules from \`main-review-policy\`; the live ruleset now contains only the pull-request/review policy.
- [ ] Behaviorally verify direct-push rejection, normal-contributor review enforcement, and that an administrator cannot bypass the quality gates.
- [x] Close ADR-009 as promote under DEC-154. Release tags promote the SHA-tagged images verified on main.

### Step 1 — walking skeleton

The implementation is merged on `main`. The project owner reported that the laptop startup test succeeded: the source-built app image built, the PostgreSQL container became healthy, the application started, and first-account registration and sign-in succeeded.

- [x] Create the Maven project with fixed coordinates and the Maven Wrapper configuration.
- [x] Create the Spring Boot app, login/registration controllers, and health/readiness configuration.
- [x] Add a PostgreSQL schema migration and Flyway configuration.
- [x] Implement serialized first-account registration: only the first account becomes the instance administrator; later public registration is closed pending invites.
- [x] Implement BCrypt password storage, validation, Spring Security form login, CSRF, session-cookie settings, restrictive CSP, and basic bounded login throttling.
- [x] Add the application container image and Compose configuration with private PostgreSQL and a named database volume.
- [x] Add a secret-generating environment initializer and a clean-stack smoke script.
- [x] Add unit tests and Testcontainers-backed integration tests for registration, login, CSRF, readiness, and login throttling.
- [x] Add CI jobs for formatting/unit tests, PostgreSQL integration tests, secret scanning, repository checks, and source-built Compose smoke on pull requests and branch pushes.
- [x] Update README local startup steps and document module setup.
- [x] Verify \`spotless:check test\` and \`verify -Pintegration\` pass in GitHub Actions on PR run #40 and post-merge run #41.
- [x] Verify the Compose smoke job passes on PR run #40 and post-merge `main` run #41.
- [x] Verify the active \`main-quality-gates\` ruleset requires \`repo-hygiene\`, \`secrets\`, \`DCO\`, \`unit\`, \`integration\`, and \`compose-smoke\`.
- [x] Run the laptop source-build Compose startup, confirm PostgreSQL healthy and the application started, and verify first-account registration and sign-in (project-owner report, 2026-10-12).
- [x] Record the local acceptance result in the README, progress tracker and AI handoff.

### Step 2 — dice engine (complete; PR #27 merged)

Implemented the pure-JDK dice engine in the existing `app` Maven module, including the parser, seeded and secure random sources, immutable roll terms/results, composition plans, critical modes, `replaceD20`, and the D-16 `criticalNotApplied` marker. Step 2 stops at producing `RollResult`; it adds no combat adjudication, event writing, logging, or probability-distribution previews. The D-16 contract is in Ruleset Specification 1.3 and Decision Log DEC-109.

- [x] Implement the label-free `DiceExpression` parser, canonicalization, validity checks, stable errors and expression limits.
- [x] Implement `RandomSource`, immutable die/term/result records, `RollPlan`, plan-wide limits, critical-doubling modes and `replaceD20` semantics, including the D-16 runtime REJECT marker.
- [x] Add the specified `ForcedDice` worked examples and assert all forced faces are consumed.
- [x] Add parser/property and distribution tests, exhaustive differential checks, immutable collection and concurrency tests, locale checks, strict compilation, forbidden-API checks, and the Step 2 mutation gate.
- [x] Verify all GitHub CI jobs on PR #27 run 122; the PR was merged into `main` on 2026-11-22.

### Step 3 — kernel and architecture tests

- [x] Implement the Step 3 kernel types, modifier precedence and breakdown, exact ratio arithmetic, and absolute duration ends.
- [x] Add ArchUnit rules and verify that all five checks reject deliberate violations.
- [x] Cover Part A kernel examples for abilities, proficiency, d20 tests, advantage, checks, saves, levels, modifiers and time.
- [x] Complete pull request checks and owner review. Merged in [PR #31](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/pull/31).

### Step 4 — campaign, session, and access

- [x] Add the campaign, membership, invite, session, scene, clock, audience, action and settings migrations. Verify a fresh database and an upgrade from V1.
- [x] Configure Argon2id for all accounts and verify 10 to 128 Unicode characters at registration. Demo accounts with earlier BCrypt hashes need to be reseeded.
- [x] Create and list campaigns, assign DM membership to the creator, initialize the clock, and verify that a nonmember sees a 404. A repeated creation form returns the original campaign.
- [x] Implement campaign-bound invites and invite-only registration, with one-time code display, keyed hashes, use and expiry limits, and throttling.
- [x] Implement the setup wizard and House rules, plus versioned session, scene, and clock commands. Setup opens Players without issuing a code. Players can see shared events and their eligible events.
- [x] Verify invite enforcement, cross-campaign isolation, and paused-session rejection. Add settings, replay, and browser session verification.
- [x] Owner review and merge in [PR #32](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/pull/32).

### Step 5 — content-pack skeleton

- [x] Add the four content storage tables and verify their guards on PostgreSQL.
- [x] Implement the nine-stage validation pipeline, generated vocabulary, conformance tests for all 17 kinds, immutable campaign content sets and attribution page.
- [x] Seed Prone at version 0.1.0 and verify its Creative Commons source span, the empty-pack refusal and the startup hash guard. The full SRD build comes later.
- [x] Apply the owner’s optional poison text decision. The player view reveals the name and any text only once applied to a creature the player controls.
- [x] Owner reviewed and merged [PR #33](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/pull/33).

### Step 6 — Fighter creation and leveling

- Build the six-step creation and four-step level-up flows with Fighter levels 1 through 5, Fighting Style and Champion choices, and a sheet derived from character inputs and pinned content.
- Keep the SRD 5.1 seed at 0.2.0 for new campaigns. Existing campaigns retain their installed version until the DM confirms a reviewed upgrade.
- Keep combat and Two-Weapon Fighting damage resolution in Step 7.
- [x] Owner reviewed and merged [PR #34](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/pull/34).

### Step 7 — combat core

- Add the DM encounter builder, initiative and reinforcements, turn actions, attacks, cover, health and death saves.
- Persist encounter commands, original dice and audience-filtered events in one transaction. Undo restores the latest command's previous state while keeping its original dice and audit entries. The encounter ends with a DM recap of rounds, creatures that fell and resources spent.
- Track each condition source and absolute expiry, apply cumulative exhaustion, and let the DM choose each NPC's death mode. Compare Stealth with each observer's passive Perception, let the DM settle ties, and use the result to suggest surprise.
- The demo accepts manual cover per target on Dexterity saves through optional `cover[<combatant UUID>]` fields (RS-COV-002). The approved UX/API specification does not yet name a field for save cover. The demo also supplies visibility context for Hide and source and duration fields for condition corrections.
- Resolve off-hand damage using the chosen Fighting Style. Under D-16, persist the term mark with the dice and warn after the transaction commits.
- PostgreSQL acceptance tests cover the scripted fight, replay and audience filtering, simultaneous submissions, timed conditions and undo, and worked encounter examples. Reaction resolution follows in Step 8, rest events in Step 9, the full NPC roster in Step 12, and grid movement in Step 14.
- [ ] Owner review and merge.

**Implementation checkpoint note.** This progress section records status as of 2026-11-14. Since then, the approved specifications for later steps were added; follow the current AI Build Brief for the implementation sequence and stop points. This documentation sync does not verify later implementation work. Do not invent D&D rules from memory.

## Step 9 rest implementation

The DM rest form uses the existing preview and submit routes. It accepts the E-160 choices for interruption, food and drink, Hit Dice recovery, Arcane Recovery, and Song of Rest. RS-RST-004 sets the recovery allowance at half the total Hit Dice, rounded down, with a minimum of one. E-26 controls how both spent Hit Dice and the Song of Rest die are taken. A long rest clears concentration only when it grants long rest benefits.

The bundled SRD 5.1 pack is version 0.3.1. It includes the short-rest recharge for Channel Divinity. Existing campaigns can review and apply the usual pack upgrade.

E-33 clock expiries are ordered by deadline, then by the persisted creation order of each condition, Bardic Inspiration die, or stable recovery timer. Rests, manual advances, and completed combat rounds use that ordering before dawn recharge. Older timers without a creation order retain a deterministic fallback when their deadlines tie.

The Compose smoke test exercises both rest kinds and verifies Hit Dice, hit points, and the elapsed clock. The PostgreSQL suite exercises the transactional rest and session resume paths. Player rest plans remain part of Step 16.

## Step 10 spell implementation

The spell rules share spent-slot state with Divine Smite and rests. SRD pack 0.4.1 adds Wizard through level five, all 268 SRD 5.1 spell definitions through spell level six, and five reference-only classes. Class references remain validated at import. Character creation and advancement accept playable classes, with a direct refusal for reference-only class keys. Campaigns pinned to an earlier pack retain their installed rules until the DM upgrades them.

The DM supplies unmapped area targets and can enter distance and cover per target. An area spell rolls damage once and resolves an independent save for each target. Counterspell uses the existing reaction window and leaves unmapped range confirmation to the DM. Map placement, line of effect, and automatic area membership come in Step 14. The character spellbook offers preparation, rituals, and longer timed casts. A ritual advances the clock by its casting time plus ten minutes. An interrupted ritual applies no effects. A timed cast spends a slot only when it completes.

The cast form accepts an ailment for Lesser Restoration and an effect ID for Dispel Magic. A priced component can list acceptable item keys. The DM can name one carried stack by materialItemId. The cast checks its key, value and quantity. Omitted stacks are recorded as untracked. Haste adds an explicit action choice for the five eligible forms. The turn budget tracks that action separately. Player proposals follow the later player-proposal milestone.

Sculpt Spells records the visible targets chosen on the cast form. Their saves succeed automatically, and protected targets take no damage from the spell's save-for-half effect. For an unmapped ranged spell attack, the DM can indicate an adjacent hostile using the same convention as a ranged weapon attack. Invisibility remains in effect until the attack or cast resolves.

Tier 1 damage and healing rolls appear in the combat log. The DM can apply a roll to each selected target once, with an optional reduction for the adjudicated outcome. Damage uses the combat damage pipeline, including concentration. Tier 0 casts place the spell text in the DM log. Completing a concentration ritual starts its duration at completion. Starting another long cast ends the old concentration even if the new casting is interrupted.

A readied spell names its trigger and targets when cast. The cast spends its slot and requires concentration while held. The DM confirms the trigger, and the existing reaction flow releases the spell. A spell delayed by Slow can be completed by spending an action on the next turn. The original slot stands if the spell is released, lost, or left incomplete.

Revivify belongs to the curated list and remains linked to Cleric and Paladin. Cleric is reference-only and Paladin gains third-level slots after the current level-five cap. The Revivify encounter test supplies a third-level slot in a fixture to verify range, material and revival rules independently of the later class levels.

Ruleset WE-5 and its test use legal d8 faces of 8, 7, 5, 4 and 3, preserving the pool of 27. Preparation is a separate campaign command after a completed long rest. The area cast uses one shared damage roll and a separate save per creature.

The DM casts spells at POST ~/scenes/{sceneId}/spells with the campaign version and a required casterId. Scenes share the slot pool, targeting and reaction replay. There is no turn budget, bonus-action restriction or Haste token in a scene. Casts advance the clock by their casting time only when the spell takes longer than one action. Before scene membership is modeled, the DM passes for any eligible Counterspell candidate who is absent, out of range or out of sight. Scene effects that end on a turn boundary use a six-second clock deadline. Only eligible owners receive Counterspell alerts, as controlled by counterspellInfo.

The Step 10 acceptance tests cover both casting orders under all four bonus-action rules. They run WE-1 with a grid projection supplied as the DM's target selection and WE-4 with two damage instances in one encounter command. The tests also check Counterspell priority and undecided settings during replay, ritual eligibility and encounter refusals, and Haste token spending, renewal and removal. An explicit `hasteAction=false` spends the regular action.

## Step 11 equipment implementation

The equipment branch follows the Step 10 spellbook migration. Item instances and coin denominations use V22 and V23. V24 adds ammunition recovery, container and ignition state, and the encounter ground location. The expanded SRD equipment catalog uses pack 0.5.1. Campaigns pinned to earlier versions keep their installed definitions.

The character inventory shows the five coin denominations and uses the campaign command envelope for payments, attunement and DM identification. Unidentified items show their plain name to players and omit attunement controls and concealed attack details. The underlying item still contributes to rules resolution. The DM can search the campaign’s installed items from the rules reference. In encounters, the selected inventory stack pays a charge or unit when used. Wand casts also work from a scene. The DM can recover ammunition per stack after an encounter. Identify reveals a selected unidentified item in a scene or ritual, and a completed short rest reveals one selected item per participant. A thrown item is recorded on the encounter ground. Coordinates and grid-based pickup belong to the map step.

## Frontend from the Figma designs, Steps 1 to 12 (on `feat/frontend-figma-steps-1-12`)

The real frontend of section 5.7 of the Build Brief now exists in `app/src/main/resources/templates/` and `static/`, written from the Figma file "TTRPG DM Tool: UX screens (draft)", page "v2 Material 3". The owner asked for it directly, so this branch edits the area that the Brief reserves for Claude.

Built: the two colour schemes of 4.11 as CSS custom properties (Teal dark and Sky light, chosen by `prefers-color-scheme`, with a Dark, Light or System choice in the account menu), the Material 3 type scale in Roboto, and our own component CSS (buttons, outlined fields with the notched label, choice cards and chips, cards, tables, tags, banners, hit point meters, avatars, tabs and the step indicator). Roboto (OFL) and htmx 2.0.11 (0BSD) are served from the application, because the content security policy forbids anything else and a LAN game night may have no internet. Both themes were scanned with axe (WCAG 2.2 AA and best practice) on 18 pages and are clean, and 7 pages are clean at 390 px.

Screens: SCR-ACC-001, 002 and 004 (sign in, register, join), SCR-ACC-005 (help and attribution), SCR-DM-001 to 004 and 006 (campaigns, setup wizard, home, players and invites, house rules), SCR-DM-005 (content packs, upgrade review), SCR-DM-007 to 009, 012 and 013 (party, encounters, the encounter builder and add or remove a combatant, rests), SCR-DM-010 and 011 (the combat table and the reaction window, without the map), SCR-DM-014 (scenes, without the light parts of Step 13), SCR-DM-016 (rules reference with stat blocks and monster images), SCR-PLY-001 to 005 (my campaigns, characters, sheet, creation, level up) and the character spell page. Each template keeps the view name, the fragment names (`demo-players :: invites`, `demo-encounter :: turn-order` and the rest), the form field names and the model names that the controllers use, so no controller changed. The `demo-*` view names stay, because renaming a view is a Java change.

Added outside the templates: a `viewerName` model attribute for the account menu (`ShellModelAdvice`), a `monster` flag on the `Combatant` view model (a character is a circle and a monster a rounded square), and `/js`, `/fonts` and `/vendor` as public static paths, because the sign-in page needs its font and script before anyone is signed in.

Not built, and why: the map region of SCR-DM-010 and the grid parts of SCR-DM-021 (Step 14); the light and hazard parts of SCR-DM-014 and SCR-DM-010 (Step 13); SCR-ADM-001 and 002 (Step 15); SCR-ACC-003, the account page, has no route yet, so the theme choice sits in the account menu; every milestone B screen (Steps 16 to 18). Where a frame and the specification differ the specification wins (4.12): the "Confirm password" field of the register frame is not built because the registration form has no such field, and the category list of the House rules frame needs a group on each setting definition, so the settings show as one list. The Copy buttons of the invite code and the join address need a script and are not built. The combat table still lists every command form of the demo, folded into one row each; the compact action chips of the frame are a later design pass.

## Character creation wizard fixes (on `fix/character-creation-wizard`)

A screen recording of the deployed `main` showed three faults in the new character wizard. All three were reproduced in a browser first. Each of the five classes was driven through the real pages.

- **Every class except Fighter failed at the equipment step.** Bard, Paladin, Rogue and Wizard have a fixed last kit group. The page showed it as a choice, and `CharacterCreation.starter` refused the choice. The page now shows the group as "Included with your class". The server also accepts the key, so an older page or a client that still sends it works. Casters then need their cantrips and spells at review, which the page already asks for.
- **A wrong choice ended on a dead end.** The wizard now returns the same step with status 422, a message that says what to fix (for example "Choose exactly 3 languages: 1 from your species and 2 from your background") and every other choice still filled in. A Back button on steps 2 to 6 keeps all choices. Refusals carry the field name for class skills, languages, replacements, expertise, ability scores, fighting style, equipment and name, so the message and the step follow the field. The generic error page also offers "Go back and try again".
- **The skills and languages step spilled over.** `fieldset.group` removed the padding of `.card`, so legends sat on the top edge and checkboxes touched the left edge of the tinted block. Lists now use a column grid, labels read "Sleight of hand" instead of `sleight_of_hand`, each list says how many to choose, and the optional skill replacement is folded away.

Also fixed from the same recording: the fighting style field showed for every class and offered "None", which a Fighter cannot use. It shows only for a class that takes a style. A style left over from an earlier class pick no longer blocks a class without one. The error page shows the person's initials instead of "Me".

Why the tests missed it: the integration tests created every non-Fighter class with the starting-gold shortcut, which skips the kit groups. `everyBundledClassCompletesTheEquipmentStepWithItsRealStartingKit` and `aWrongChoiceBringsTheSameStepBackWithTheReasonAndTheOtherChoices` now cover the real kit, the retry, Back and the stale style, and both fail on the old source.

Not changed: the level-up wizard still ends on the general error page for a wrong choice, now with a go-back button. It can get the same step-level retry in a later change. The Rogue expertise list still shows every skill, because the trained skills are known only after the step is sent.

## Step 12 monsters implementation (merged, PR #54)

Pack 0.6.0 carries 317 SRD 5.1 stat blocks (monsters, miscellaneous creatures and nonplayer characters) generated by `deploy/scripts/build_srd_monsters.py` from the Creative Commons SRD 5.1 PDF. `--check` compares the committed definitions with the PDF, and T-62 runs `StatBlockValidator` over every definition. The SRD prints eleven bonuses that break its own rule; they stay as printed (DEC-130).

Done and tested on PostgreSQL with the shipped stat blocks: spawning with average or rolled hit points; the zero-hit-point hook with Undead Fortitude and troll Regeneration (T-64 to T-66); the giant spider poison rider (T-67); Recharge rolls at START_OF_OWN_TURN (T-68) including a restart between spending and recharging; legendary actions at the ON_TURN_END window, their points and refill, with the window surviving a restart and resolving from the cold instance (T-69); lair actions (T-70); Legendary Resistance including an automatic failure with the setting on and off (T-71; the uses reset when a monster spawns because monsters take no long rest); Multiattack with replacements, Life Drain and the hit point maximum reduction (T-79); Pack Tactics, Martial Advantage, Surprise Attack, Rampage, the swarm's reduced bite and its refusal to regain hit points, shapechanger forms, sunlight sensitivity set by the DM, keen senses, Nimble Escape, exhaustion immunity, the rust monster's corrosion and the mimic's Adhesive grapple (T-72 to T-76); the mage's spellcasting through Part E with its own slots (RS-MON-011); created creatures, Find Familiar and Animate Dead as tier 2 `create_creature` spells (queued from a scene, V30) and the encounter XP total (T-77, T-78); monster image upload, serving and removal with the WebP codec (API-AST-001 to 003, SEC-013).

Decisions DEC-130 through DEC-136 and DEC-140 record the Step 12 choices taken on the owner's delegation. The grid adjacency function of RS-MON-018 is built (`engine.grid.Adjacency`) but nothing calls it until Step 14 supplies a map, so the DM confirms with `allyNearTarget` meanwhile.

Closed in a second pass: the PostgreSQL restart test for the zero-hit-point hook (T-64), which restarts after a troll falls to 0 and a zombie stays up, and regenerates the troll from the cold instance; the created-creature cleanup of RS-MON-040 (a familiar vanishes at 0 hit points, a creature tied to a concentration leaves when it ends, Animate Dead's 24-hour control expires and the creature stays); the spider's web object (armor class, hit points, vulnerability and immunities, destroyed with the `web-strikes` command) and the escape check; the Adhesive escape with disadvantage; rust destroying metal ammunition so it cannot be recovered after the fight; and a thrown metal weapon that hits a rust monster, which corrodes where it lands or is destroyed at its limit, with undo giving it back.

Not done, and listed so the owner can decide: swarm space sharing and grid movement (Step 14 supplies the grid); the grid adjacency check for Pack Tactics and Martial Advantage, which is built (`engine.grid.Adjacency`) and unused until a map exists; a shipped concentration spell that creates creatures, because Conjure Animals and the other group summons stay at their Part E tier (RS-MON-042), so the concentration tie is covered by a test that writes the tie directly rather than by a shipped spell.


## Step 13 environment

The DM can set scene light and encounter overrides, record cover, calculate falls, and run hazards, breath, poison exposures, and afflictions without a map. The player views project only the environment information their audience may see. PostgreSQL stores hazard state, affliction sources and choices, and absolute onset, expiry and repeat deadlines.

The SRD pack includes the sample traps, poisons, the three diseases and madness tables. Authored rules cover the madness toggle and condition choice, the damage-triggered paralysis cure, poison onset and repeats, and staged disease progression (E-172 to E-175). The long-term madness Confusion row shows the DM instruction in version 1. Pale Tincture's healing restriction also stays in the DM's instructions.

The PostgreSQL acceptance tests exercise the scene and encounter commands, idempotent replay, restart recovery, rest and clock integration, and audience filtering. The pure Java package boundary is checked by T-100. Grid-dependent rules follow in Step 14.

## Step 14 grid and movement

[PR #61](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/pull/61) implements blank 5-foot grids, token placement, movement with the Java pathfinder, per-step reach, mapped spells and hazards, and independent map layers for terrain, structures, cover and fog. Light and darkness can follow a carried or grounded item. Mapped spell attacks and area saves record computed cover or the DM's ruling.

With automatic sight enabled, thin fog lightly obscures and dense fog blocks sight without granting cover. The DM can persist a directional sight ruling until the scene changes, and can confirm that tremorsense locates a target within range. Location does not satisfy a sight requirement. Hide uses the named observers and keeps its state private.

The full-screen map and image import are Step 18. T-98's live update and export checks follow their respective surfaces.

## Step 15 pathfinder and version 1 release

The application can use the C++ service for mapped moves and reach. A pathfinder call runs outside the encounter write transaction. The write command checks the version and revalidates the route. A paused move stores its path for reaction replay. The Java engine handles outages and movement rules the v1 wire format cannot represent.

The optional Compose profile keeps the C++ service on the internal network. The public /health route reports readiness without installation details and is used by the deployment smoke test. The Java client records call duration, fallback, contract violations and circuit state. The shared corpus runs against the Java reference and the built C++ service in pull requests.

DEC-154 publishes both GHCR images for each verified push to main, then smokes the pushed commit images. Publication and its pathfinder verification run independently for each main SHA. The pathfinder compile uses the last commit that changed its source, so app-only pushes reuse the C++ build layers and publish both image tags with the new main SHA. Release dry runs cover the app-only case, missing images, off-main commits, red CI, and digest and platform checks.

The account and administrator screens cover sign-in sessions, password changes, temporary resets and installation status. The deployment guide covers first installation, LAN access, backups, restoring named volumes, administrator recovery and rollback. The rules reference, campaign log, pack detail and encounter map read fill the gaps found in the Milestone A route audit. Pack review and upgrade in Milestone A apply to the bundled SRD. Upload and pack enable, disable and delete arrive in Milestone B.

The Compose smoke test starts with a fresh database, registers an administrator, plays through character setup and rests, and checks mapped movement using both engines. It checks the C++ request trace, stops the C++ container, and confirms that another move and application readiness succeed during the outage. The first versioned GitHub Release follows successful CI and image publication on main.

### Milestone A immersion backend (DEC-158 and DEC-159)

- Portraits use the existing image inspector, shared upload counter and asset route. The owner can save or replace one portrait. The owner or DM can remove it. The creation review accepts an optional multipart `file` in the existing create command. The same transaction creates the character and sets its portrait.
- The portrait routes return `#portrait`. The model is `portrait.image` (assetId, widthPx and heightPx), `portrait.canUpload` and `portrait.canRemove` on an authorized sheet. Character sheets, lists, party summaries, encounter rows and map tokens project `portraitAssetId` and `cardState` for the existing viewer. A null state means an ordinary card.
- `@combatLog.effect(event)` reads the existing audience-filtered log entry and returns kind, amount, target and critical. The encounter model exposes `effectsEnabled`. The existing account preferences route accepts `effects=true|false`; omission leaves the saved choice.
- The demo wiring examples (`templates-demo`, `static-demo`) were replaced by the real frontend, described below. The closing screens are design work, and the full-screen map, audio and trigger cells come in Milestone B.
- From the repository root, `node app/src/test/browser/immersion-effects.mjs <chromium-executable>` checks the effects script with the production content security policy, preferences and reduced motion.

### Milestone A immersion frontend (DEC-158 and DEC-159, on `feat/immersion-frontend`)

Figma first: the frames SCR-IMM-001 to 003 (the card in five sizes, unconscious and dead), the sheet with its portrait field and refusal, the combat effects frames and the account Effects setting were the target.

- **One card.** `fragments/card` draws the face (portrait, or the initials) and the outlined Unconscious or Dead word. It is used by the party cards and My characters, the party on the campaign home, the turn order, the sheet hero (which becomes the pinned header on a phone) and the level-up header. A card that is down loses its picture strength, but initials lose their colour instead, so the contrast stays above 4.5:1. The name and numbers beside it are not touched.
- **Map tokens** are drawn on the canvas, so `battle-map.js` draws the portrait or the initials (two tokens with the same initials read G1 and G2), muted when down, and the list under the map says the state in words. A layer of anchors over the canvas is placed with the style property, never a style attribute.
- **Portraits.** The sheet has a Portrait panel for the owner (Save or Replace, Remove) and a Remove button for the DM. The routes answer with the panel and swap the hero out of band, so every card on the page changes at once. A refusal is said beside the field, for a script and for a plain post. The creation review has an optional file field and the same refusal, with the other choices kept.
- **Effects.** `effects.js` draws one effect for each new log entry: a number rising from the target's row and map token, Critical beside a critical hit, Miss for a miss. A command is a plain post that comes back as a new page, so the tab remembers the last sequence it drew for each encounter and draws what is newer, for two minutes at most. Replaced effects for one target, at most five targets at once, reduced motion fades in place. The account page has the Effects choice.
- Found on the way and fixed: the encounter page returned 500 before a session started (the Start session notice needed a model value only other pages have, now with an integration test), and the result line under a command could show "Cover applied" instead of who was hit (`CombatLogText.latest` now keeps the sentences first).

Two back-end edge cases found in the same walkthrough are fixed on `fix/initiative-and-dead-state`:

- **Stuck Initiative phase.** Removing a creature that was in an unresolved tie never started the first turn, because nobody is acting before it. The encounter stayed in the Initiative phase with no turn and no End encounter button. Removing a combatant now starts the first turn once no tie is left. A dead creature also no longer takes part in a tie or the first turn.
- **Dead with hit points.** The DM's hit point edit left the old death saves on the character, so three old failures showed Dead beside 5 hit points, and the next drop to 0 killed the character at once. Setting hit points above 0 now clears the death saves and the stable recovery clock, and a card says Dead only at 0 hit points. A character can still be Unconscious while they have hit points.

## Frontend v1 completion (on `feat/frontend-v1-ui`, from `feat/step15-release`)

Figma first, then the code. The file "TTRPG DM Tool: UX screens (draft)" already had a frame for each of the 39 screens, in the dark and Sky themes. The audit found these gaps against the product, and the file now has them: the Step navigation button component (Teal and Sky) placed on every step of the setup wizard, character creation and level up (24 frames); setup steps 2, 4, 5 and 6, because only steps 1 and 3 were drawn; the creation step with a refused choice and the same step reached by going back, with Next enabled; and the Request not completed page. The Index page lists every new frame and explains the arrows.

Code:

- **Step arrows** in the three wizards, one fragment (`fragments/shell :: step-nav`). Creation and level up track the furthest step reached in a hidden field, and keep every answer in hidden fields, so Previous, Next and Back lose nothing. Level up also gets the retry of the creation wizard (a refused step returns as the same step with a message), and its hit point, ability and acknowledgement answers are now kept. Enter presses a hidden Next, not the first arrow.
- **Setup wizard**: Back, the arrows, six steps (the page said five while the server ran six, so the last step read `Step 6 of 5`), plain-question titles from the Figma frames, and Finish setup on the last step. Moving is a version-checked command, `CampaignSettings.setupMove`.
- **Battle map** (Step 14): the map was still the demo form. The grid now follows the theme tokens (it was always light), characters are circles and monsters rounded squares (`Token.monster`), the grid lines draw (a script error on `reach` stopped them), clicking a square fills the coordinate field used last, and the controls are outlined fields in tonal panels with a key.
- **Smaller gaps**: Copy buttons for the join address and invite code, which fall back to selecting the text over plain HTTP; the inventory rows on the sheet that squeezed item names.

## Milestone A walkthrough (DEC-156)

A fresh installation was driven as a DM, in a browser, from the first registration to a finished encounter and a rest, then every page was crawled on a phone and a desktop in both themes with an accessibility scan and checks for overflow, squeezed text, clipped text and small targets. The walkthrough found these, and they are fixed.

- **Invite creation** returned a bare fragment as a whole page: no styles, no navigation. A plain post now gets the full page, and the form swaps the section in place when htmx runs.
- **Raw values**: timestamps (six screens), event type names and game seconds (the log, Since last time, the combat log), content keys such as `srd-5.1:prone`, and a double-encoded middle dot on four pages. `When` and `Words` write them as words, with tests.
- **House rules** were one 6,600 px page. They sit under seven headings with a jump bar that shows how many settings still need a decision (`SettingGroups`, with a test that every setting has a heading).
- **Combat workspace**: two columns until the screen has room for three; commands as chips that open in place (this closes the compact action chips item); the rare environment tools folded away; the Encounters rail item highlighted; a plain-word combat log; a status line that reads the result of the last command (`CombatLogText`, tested); a dying creature's turn says so and puts Death save first; target distance and cover appear only for a ticked target; a notice with Start session when no session is running.
- **Wizard review**: says how many spells may be prepared (the refusal asked for a count the page never showed).
- **Account and administration pages** were unstyled browser controls. They use the design system, a user agent reads as `Chrome on Linux`, and the users table becomes one block per row on a phone.
- **Smaller**: two `h1` elements on the setup page, a Spells tab that gave a player a 403, long unbroken text widening the help page, link targets 16 to 20 px high, friendly 404 and 500 pages.
- **The scheduled-task error in the integration logs** was Spring Session's cleanup job in a cached test context whose database container had already stopped. It never happened in a running application. Those contexts now close with their container.

Not done, so the owner can decide: the Confirm password field (the registration form has none, the specification wins, and WCAG 3.3.7 argues against re-entry); the Rogue expertise list still shows every skill; the 400 and 405 pages are still Spring's fallback (404 and 500 are ours); a refused combat command shows a full page, not a message beside the command; the creature picker is a 300-entry list; milestone B screens; the Figma file does not yet show the House rules groups, the chip layout, the result line or the account page as built.

## CI status

The active \`.github/workflows/ci.yml\` defines \`repo-hygiene\`, \`unit\`, \`integration\`, \`secrets\`, and \`compose-smoke\`. All five jobs passed on [PR #12 run](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/actions/runs/38260399502) and [post-merge run on `main`](https://github.com/SamarthBadola/Tabletop-RPG-Simulator/actions/runs/38260733720). Compose smoke runs on pull requests and branch pushes after integration tests; it is not main-only. The live \`main-quality-gates\` ruleset requires all five jobs plus \`DCO\`.

The `/deploy` Dependabot entry uses the \`docker-compose\` ecosystem and ignores PostgreSQL semver-major updates to preserve the PostgreSQL 16 baseline. PR #11's PostgreSQL 18.6 proposal was closed after its Compose smoke test failed on the changed volume layout.

## Build-performance follow-up

The first laptop source-build startup took approximately **197.8 seconds** for the initial image build. This is a single cold-build observation and includes image/dependency downloads; it is not a measured compiler-only duration.

- [ ] Record separate cold-build and warm-rebuild timings with the same checkout and Docker environment.
- [ ] Inspect BuildKit output to distinguish base-image pulls, Maven dependency resolution, compilation/package time, and image export.
- [ ] Evaluate Maven dependency/cache layering and Docker/BuildKit cache reuse without sacrificing reproducibility or clean-clone builds.
- [ ] Record image size and time-to-healthy/startup as separate metrics.
- [ ] Re-measure after the dice engine and future service/ruleset layers are introduced, then implement only optimizations supported by the measurements.

Treat this as a tracked quality improvement before the full stack grows substantially; it does not invalidate the accepted Step 1.

## Working agreement

1. Read \`docs/AI-HANDOFF.md\`, this tracker, \`docs/DECISION-LOG.md\`, \`docs/REPOSITORY-GOVERNANCE.md\`, the current build brief and Architecture v5.17 before coding.
2. Work one focused PR at a time from a short-lived branch. Use Conventional Commits and do not push directly to `main`.
3. Keep code efficient and simple. Prefer clear names over redundant comments; document public contracts and non-obvious constraints only.
4. Define observable done-when criteria, run the relevant tests, report actual outcomes, and update docs in the same PR.
5. Never claim a test passed unless the corresponding job actually passed.
