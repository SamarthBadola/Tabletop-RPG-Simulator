package com.github.sbadolankaur.rpg.platform.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.sbadolankaur.rpg.RpgApplication;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Audience;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Change;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Event;
import com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Kind;
import com.github.sbadolankaur.rpg.campaign.application.CampaignException;
import com.github.sbadolankaur.rpg.campaign.application.CampaignPlay;
import com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.SceneInput;
import com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.Transition;
import com.github.sbadolankaur.rpg.campaign.application.CampaignSettings;
import com.github.sbadolankaur.rpg.campaign.application.Campaigns;
import com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light;
import com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Presentation;
import com.github.sbadolankaur.rpg.campaign.persistence.ReactionStore;
import com.github.sbadolankaur.rpg.character.persistence.CharacterStore;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Entry;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.MonsterState;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Phase;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Tactics;
import com.github.sbadolankaur.rpg.encounter.application.EncounterState.Vitals;
import com.github.sbadolankaur.rpg.encounter.application.Encounters;
import com.github.sbadolankaur.rpg.encounter.application.SceneRolls;
import com.github.sbadolankaur.rpg.encounter.persistence.EncounterStore;
import com.github.sbadolankaur.rpg.engine.combat.BardicInspiration;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth;
import com.github.sbadolankaur.rpg.engine.combat.CombatHealth.State;
import com.github.sbadolankaur.rpg.engine.combat.ConditionInstance;
import com.github.sbadolankaur.rpg.engine.kernel.Ability;
import com.github.sbadolankaur.rpg.engine.kernel.DurationKind;
import com.github.sbadolankaur.rpg.identity.application.RegistrationService;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "features.player-live-view=true")
class LiveStreamsIT {
  private static final String PASSWORD = "Browser-test-pass-29";
  private static final String INSTANCE_KEY =
      HexFormat.of().formatHex(new SecureRandom().generateSeed(32));

  @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16.15");

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("app.instance-key", () -> INSTANCE_KEY);
  }

  @LocalServerPort private int port;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private Campaigns campaigns;

  @Autowired
  private com.github.sbadolankaur.rpg.campaign.application.CampaignExports archiveService;

  @Autowired private RegistrationService registration;
  @Autowired private CampaignCommands commands;
  @Autowired private LiveStreams streams;
  @Autowired private com.github.sbadolankaur.rpg.campaign.application.Invites invites;

  @Autowired
  private com.github.sbadolankaur.rpg.campaign.application.ReminderPreview reminderPreview;

  @Autowired private EncounterStore encounters;
  @Autowired private Encounters combat;
  @Autowired private CampaignPlay play;
  @Autowired private JsonMapper json;
  @Autowired private CharacterStore characters;
  @Autowired private SceneRolls sceneRolls;
  @Autowired private ReactionStore reactions;
  @Autowired private CampaignSettings settings;

  @Test
  @Timeout(50)
  void filtersChangesAndReloadsStateOnReconnect() throws Exception {
    try (var dm = register("streamdm");
        var player = register("streamplayer");
        var outsider = register("streamoutsider")) {
      UUID owner = userId("streamdm");
      UUID viewer = userId("streamplayer");
      UUID campaign = campaigns.create(owner, "Live table").id();
      jdbc.update(
          """
          INSERT INTO campaign_member (campaign_id,user_id,role,joined_at)
          VALUES (?,?,'PLAYER',now())
          """,
          campaign,
          viewer);
      String campaignPath = "/campaigns/" + campaign;
      String path = campaignPath + "/events";
      var rules =
          player.send(get(campaignPath + "/settings"), HttpResponse.BodyHandlers.ofString());
      assertThat(rules.statusCode()).isEqualTo(200);
      assertThat(rules.body())
          .contains("Campaign rules", "Diagonal distance")
          .doesNotContain("expectedVersion", "streamdm");
      var notFound = connect(outsider, path);
      assertThat(notFound.statusCode()).isEqualTo(404);
      try (var response = notFound.body()) {
        assertThat(new String(response.readAllBytes(), StandardCharsets.UTF_8))
            .contains("NOT_FOUND");
      }
      try (var dmConnection = body(connect(dm, path));
          var playerConnection = body(connect(player, path))) {
        assertThat(event(dmConnection)).contains("event:state", "\"campaignVersion\":0");
        assertThat(event(playerConnection))
            .contains("event:state", "\"encounterId\":null")
            .doesNotContain("Version");

        write(
            campaign,
            owner,
            List.of(new Event("SettingDecided", 0, Audience.DM, Map.of("text", "DM secret"))));
        assertThat(event(dmConnection))
            .contains("event:changed", "\"version\":1")
            .doesNotContain("DM secret");
        streams.heartbeat();
        assertThat(frame(playerConnection)).startsWith(":heartbeat");
        assertThat(frame(dmConnection)).startsWith(":heartbeat");

        write(
            campaign,
            owner,
            List.of(
                new Event(
                    "SettingDecided", 0, Audience.PLAYERS, Map.of(), userId("streamoutsider")),
                new Event("SettingDecided", 0, Audience.PLAYERS, Map.of(), viewer)));
        assertThat(event(playerConnection))
            .contains("event:changed", "\"scope\":\"campaign\"")
            .doesNotContain("version", "streamplayer");
        streams.heartbeat();
        assertThat(frame(playerConnection)).startsWith(":heartbeat");

        jdbc.update(
            "DELETE FROM campaign_member WHERE campaign_id = ? AND user_id = ?", campaign, viewer);
        streams.heartbeat();
        assertThat(playerConnection.readLine()).isNull();
      }
      write(campaign, owner, List.of(new Event("SettingDecided", 0, Audience.ALL, Map.of())));
      try (var reconnected = body(connect(dm, path))) {
        assertThat(event(reconnected)).contains("event:state", "\"campaignVersion\":3");
      }
    }
  }

  @Test
  @Timeout(50)
  void capsStreamsAcrossBrowserSessionsForOneUser() throws Exception {
    try (var dm = register("streamlimit");
        var secondSession = login("streamlimit")) {
      UUID owner = userId("streamlimit");
      String path = "/campaigns/" + campaigns.create(owner, "Stream limit").id() + "/events";
      List<BufferedReader> connections = new ArrayList<>();
      try {
        for (int i = 0; i < 5; i++) {
          var connection = body(connect(dm, path));
          connections.add(connection);
          assertThat(event(connection)).contains("event:state");
        }
        var refused = connect(secondSession, path);
        try (var response = refused.body()) {
          assertThat(refused.statusCode()).isEqualTo(429);
          assertThat(new String(response.readAllBytes(), StandardCharsets.UTF_8))
              .contains("RATE_LIMITED");
        }
      } finally {
        for (var connection : connections) connection.close();
      }
    }
  }

  @Test
  @Timeout(40)
  void projectsMonsterHealthForThePlayerWithoutRevealingHiddenCreatures() throws Exception {
    try (var dm = register("healthdm");
        var player = register("healthplayer");
        var otherPlayer = register("healthother")) {
      UUID owner = userId("healthdm");
      UUID viewer = userId("healthplayer");
      UUID campaign = campaigns.create(owner, "Health table").id();
      play.start(campaign, owner, key(campaign, owner));
      for (String username : List.of("healthplayer", "healthother")) {
        jdbc.update(
            """
            INSERT INTO campaign_member (campaign_id,user_id,role,joined_at)
            VALUES (?,?,'PLAYER',now())
            """,
            campaign,
            userId(username));
      }
      UUID encounter = UUID.randomUUID();
      encounters.create(campaign, encounter, "Test encounter", false, null);
      UUID observer = UUID.randomUUID();
      encounters.add(
          encounter,
          new Entry(
              observer,
              null,
              "srd-5.1:wolf",
              1,
              18,
              null,
              Tactics.initial(1, false, List.of()),
              new Vitals(CombatHealth.of(9, 11, 0), null, Set.of()),
              new MonsterState(null, 0, viewer, true, false, false, false, Map.of(), null)));
      UUID goblin = UUID.randomUUID();
      addMonster(encounter, goblin, "srd-5.1:goblin", 2, CombatHealth.of(3, 7, 40), 1);
      UUID troll = UUID.randomUUID();
      addMonster(
          encounter, troll, "srd-5.1:troll", 3, new CombatHealth(0, 84, 0, State.STABLE, 0, 0), 1);
      UUID zombie = UUID.randomUUID();
      addMonster(
          encounter, zombie, "srd-5.1:zombie", 4, new CombatHealth(0, 22, 0, State.DEAD, 0, 3), 1);
      UUID hidden = UUID.randomUUID();
      addMonster(encounter, hidden, "srd-5.1:orc", 5, CombatHealth.of(6, 15, 0), 1);
      jdbc.update(
          "UPDATE combatant SET tactics = tactics || CAST(? AS jsonb) WHERE id = ?",
          "{\"hidden\":true}",
          hidden);
      addMonster(
          encounter,
          UUID.randomUUID(),
          "srd-5.1:imp",
          6,
          CombatHealth.of(9, 10, 0),
          Integer.MAX_VALUE);
      jdbc.update(
          "UPDATE encounter SET state = 'ACTIVE', round = 1, acting_id = ? WHERE id = ?",
          observer,
          encounter);

      String path = "/campaigns/" + campaign + "/encounters/" + encounter;
      String page = html(player, path);
      assertThat(page)
          .contains(
              "It is your turn",
              "Wolf",
              "Wounded",
              "Unconscious",
              "Dead",
              "data-card-state=\"down\"",
              "data-card-state=\"dead\"")
          .doesNotContain("3 of 7", "84 HP", "22 HP", ">Orc<", ">Imp<", "notes", "expectedVersion");
      assertThat(page.indexOf("Goblin")).isLessThan(page.indexOf("Troll"));
      assertThat(html(otherPlayer, path)).doesNotContain("Goblin", "Troll", "Wounded", "Dead");
      assertThat(html(dm, path)).contains("Goblin", "Troll", "Orc");

      jdbc.update(
          "UPDATE combatant SET npc_vitals = CAST(? AS jsonb) WHERE id = ?",
          json.writeValueAsString(new Vitals(CombatHealth.of(3, 7, 40).heal(1), null, Set.of())),
          goblin);
      String healed = html(player, path);
      assertThat(healed).contains("Goblin", "Steady").doesNotContain("Wounded", "4 of 7");

      String events = "/campaigns/" + campaign + "/events";
      try (var seen = body(connect(player, events));
          var unseen = body(connect(otherPlayer, events))) {
        assertThat(event(seen)).contains("event:state");
        assertThat(event(unseen)).contains("event:state");
        var changed =
            post(
                dm,
                path + "/overrides",
                "kind=SET_HIT_POINTS&combatantId=" + goblin + "&amount=3&reason=Test",
                new Envelope(commands.newActionId(), 0));
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(303);
        assertThat(event(seen)).contains("event:changed").doesNotContain("Version");
        assertThat(html(player, path))
            .contains("Wounded", "The DM corrected Goblin")
            .doesNotContain("3 of 7", "Test");
        streams.heartbeat();
        assertThat(frame(unseen)).startsWith(":heartbeat");

        var quiet =
            post(
                dm,
                path + "/overrides",
                "kind=SET_HIT_POINTS&combatantId="
                    + hidden
                    + "&amount=2&reason=Hidden+test&visibility=quiet",
                new Envelope(commands.newActionId(), 1));
        assertThat(quiet.statusCode()).as(quiet.body()).isEqualTo(303);
        streams.heartbeat();
        assertThat(frame(seen)).startsWith(":heartbeat");
        assertThat(frame(unseen)).startsWith(":heartbeat");
        assertThat(html(player, path)).doesNotContain("Orc", "Hidden test");
      }
    }
  }

  @Test
  @Timeout(50)
  void plansARealRestWithTheInvitedOwnerBeforeApplyingExactlyOnce() throws Exception {
    try (var dm = register("restdm");
        var player = register("restplayer");
        var other = register("restother")) {
      UUID owner = userId("restdm");
      UUID viewer = userId("restplayer");
      UUID campaign = campaigns.create(owner, "Rest planning").id();
      for (String username : List.of("restplayer", "restother")) {
        jdbc.update(
            """
            INSERT INTO campaign_member (campaign_id,user_id,role,joined_at)
            VALUES (?,?,'PLAYER',now())
            """,
            campaign,
            userId(username));
      }
      play.start(campaign, owner, key(campaign, owner));
      UUID character = restCharacter(campaign, viewer);
      String base = "/campaigns/" + campaign;
      String rests = base + "/rests";
      String fields = "kind=short&durationMinutes=60&participantIds=" + character;
      String inbox = base + "/table";
      try (var invited = body(connect(player, base + "/events"));
          var uninvited = body(connect(other, base + "/events"))) {
        assertThat(event(invited)).contains("event:state");
        assertThat(event(uninvited)).contains("event:state");

        assertThat(post(dm, rests + "/previews", fields, key(campaign, owner)).body())
            .contains("Ask for plans", "Apply rest");
        var opened = post(dm, rests + "/openings", fields, key(campaign, owner));
        assertThat(opened.statusCode()).as(opened.body()).isEqualTo(200);
        assertThat(opened.body()).contains("0 of 1 replies received");
        assertThat(nextCampaignChange(invited)).doesNotContain("restId", "Rest Hero", "version");
        streams.heartbeat();
        assertThat(frame(uninvited)).startsWith(":heartbeat");
        String invitedPage = html(player, inbox);
        assertThat(invitedPage).contains("Rest Hero", "Waiting for your plan");
        assertThat(html(other, inbox)).doesNotContain("Rest Hero", "/plans");
        var restId =
            UUID.fromString(
                jdbc.queryForObject(
                    "SELECT body->>'id' FROM live_rest_plan WHERE campaign_id = ?",
                    String.class,
                    campaign));
        String planPath = rests + "/" + restId + "/plans";
        String choice = "characterId=" + character + "&spendCount=0";
        var oldReview = key(campaign, owner);
        assertThat(post(dm, rests, fields + "&restId=" + restId, oldReview).statusCode())
            .isEqualTo(422);
        assertThat(post(other, planPath, choice, key(campaign, owner)).statusCode()).isEqualTo(403);
        assertThat(
                post(player, planPath, choice + "&durationMinutes=1", key(campaign, owner))
                    .statusCode())
            .isEqualTo(400);
        var planned = post(player, planPath, choice, key(campaign, owner));
        assertThat(planned.statusCode()).isEqualTo(200);
        assertThat(planned.body()).contains("Plan sent", "value=\"0\"");
        assertThat(html(dm, rests + "/new")).contains("1 of 1 replies received", "Apply rest");
        assertThat(post(dm, rests, fields + "&restId=" + restId, oldReview).statusCode())
            .isEqualTo(409);
        assertThat(commands.readClock(campaign, owner).gameSeconds()).isZero();
        assertThat(
                jdbc.queryForObject(
                    "SELECT hp_current FROM player_character WHERE id = ?",
                    Integer.class,
                    character))
            .isEqualTo(5);

        var appliedKey = key(campaign, owner);
        var applied = post(dm, rests, fields + "&restId=" + restId, appliedKey);
        assertThat(applied.statusCode()).isEqualTo(200);
        assertThat(post(dm, rests, fields + "&restId=" + restId, appliedKey).statusCode())
            .isEqualTo(200);
        assertThat(commands.readClock(campaign, owner).gameSeconds()).isEqualTo(3600);
        assertThat(html(player, inbox)).contains("Rest complete", "5 of 10 HP");
        assertThat(
                jdbc.queryForObject(
                    "SELECT spent FROM pc_hit_dice WHERE player_character_id = ?",
                    Integer.class,
                    character))
            .isZero();

        assertThat(post(dm, rests + "/openings", fields, key(campaign, owner)).statusCode())
            .isEqualTo(200);
        var cancelled =
            jdbc.queryForObject(
                "SELECT body->>'id' FROM live_rest_plan WHERE campaign_id = ?",
                String.class,
                campaign);
        assertThat(
                post(dm, rests + "/" + cancelled + "/cancellations", "", key(campaign, owner))
                    .statusCode())
            .isEqualTo(200);
        assertThat(commands.readClock(campaign, owner).gameSeconds()).isEqualTo(3600);

        UUID camp = scene(campaign, owner, "Camp", null, null);
        UUID road = scene(campaign, owner, "Road", null, null);
        play.activateScene(campaign, owner, key(campaign, owner), camp);
        assertThat(post(dm, rests + "/openings", fields, key(campaign, owner)).statusCode())
            .isEqualTo(200);
        play.activateScene(campaign, owner, key(campaign, owner), camp);
        assertThat(html(player, inbox)).contains("Waiting for your plan");
        play.activateScene(campaign, owner, key(campaign, owner), road);
        assertThat(html(player, inbox)).contains("Rest complete", "5 of 10 HP");
        assertThat(commands.readClock(campaign, owner).gameSeconds()).isEqualTo(3600);
      }
    }
  }

  @Test
  @Timeout(100)
  void commitsARevealedHitDieOnceAfterReconnect() throws Exception {
    try (var dm = register("liverestowner");
        var player = register("liverestplayer");
        var other = register("liverestother")) {
      UUID owner = userId("liverestowner");
      UUID viewer = userId("liverestplayer");
      UUID campaign = campaigns.create(owner, "Live rest").id();
      join(campaign, viewer);
      join(campaign, userId("liverestother"));
      play.start(campaign, owner, key(campaign, owner));
      UUID character = restCharacter(campaign, viewer);
      jdbc.update("UPDATE pc_class SET level = 3 WHERE player_character_id = ?", character);
      for (int level : List.of(2, 3)) {
        jdbc.update(
            """
            INSERT INTO pc_class_level
               (player_character_id,class_key,class_level,character_level,raw_hit_points)
            VALUES (?,'srd-5.1:fighter',?,?,10)
            """,
            character,
            level,
            level);
      }

      String base = "/campaigns/" + campaign;
      UUID place =
          scene(
              campaign,
              owner,
              "Save point",
              "Private camp notes",
              new Presentation("Public camp", null));
      play.activateScene(campaign, owner, key(campaign, owner), place);
      String reminders = base + "/reminders";
      assertThat(
              post(dm, reminders, "trigger=rest&note=Check+the+fire", key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);
      UUID reminder =
          jdbc.queryForObject(
              "SELECT id FROM story_reminder WHERE campaign_id = ?", UUID.class, campaign);
      assertThat(
              post(
                      dm,
                      reminders + "/" + reminder + "/decisions",
                      "decision=later",
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);
      String rests = base + "/rests";
      String fields = "kind=short&durationMinutes=60&participantIds=" + character;
      assertThat(post(dm, rests + "/openings", fields, key(campaign, owner)).statusCode())
          .isEqualTo(200);
      String rest =
          jdbc.queryForObject(
              "SELECT body->>'id' FROM live_rest_plan WHERE campaign_id = ?",
              String.class,
              campaign);
      assertThat(
              post(
                      player,
                      rests + "/" + rest + "/plans",
                      "characterId=" + character + "&oneByOne=true",
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(200);
      var applyKey = key(campaign, owner);
      var applied = post(dm, rests, fields + "&restId=" + rest, applyKey);
      assertThat(applied.statusCode()).as(applied.body()).isEqualTo(200);
      assertThat(applied.body()).contains("Pending HP", "Finish for Rest Hero");
      var pendingPage = html(player, base + "/table");
      assertThat(pendingPage).contains("Roll 1 more Hit Die", "Constitution", "Pending HP");
      assertThat(html(other, base + "/table")).doesNotContain(rest, "Pending HP", "Stop here");
      String decision = input(pendingPage, "decisionId");
      assertThat(post(dm, rests, fields + "&restId=" + rest, applyKey).body()).contains(decision);
      assertThat(commands.readClock(campaign, owner).gameSeconds()).isZero();
      assertThat(
              jdbc.queryForObject(
                  "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, character))
          .isEqualTo(5);
      assertThatThrownBy(() -> write(campaign, owner, List.of()))
          .isInstanceOfSatisfying(
              CampaignException.class,
              failure -> assertThat(failure.code()).isEqualTo(CampaignException.Code.REST_PENDING));
      assertThat(
              post(dm, rests + "/" + rest + "/cancellations", "", key(campaign, owner))
                  .statusCode())
          .isEqualTo(409);

      assertPendingAfterRestart(base, decision);

      try (var reconnected = login("liverestplayer");
          var stream = body(connect(reconnected, base + "/events"))) {
        assertThat(event(stream)).contains("event:state").doesNotContain("Version", decision);
        assertThat(html(reconnected, base + "/table")).contains(decision);
        String actions = rests + "/" + rest + "/decisions";
        String choice = "characterId=" + character + "&decisionId=" + decision + "&decision=stop";
        assertThat(post(other, actions, choice, key(campaign, owner)).statusCode()).isEqualTo(403);
        String held =
            jdbc.queryForObject(
                "SELECT execution::text FROM live_rest_plan WHERE campaign_id = ?",
                String.class,
                campaign);
        String saves = base + "/checkpoints";
        assertThat(post(dm, saves, "label=While+resting", key(campaign, owner)).statusCode())
            .isEqualTo(303);
        UUID checkpoint =
            jdbc.queryForObject(
                "SELECT id FROM campaign_checkpoint WHERE campaign_id = ? AND slot = 1",
                UUID.class,
                campaign);
        var playerStop = key(campaign, owner);
        jdbc.execute(
            "ALTER TABLE player_rest_result ADD CONSTRAINT reject_live_result CHECK (character_id <> '"
                + character
                + "')");
        try {
          assertThat(post(reconnected, actions, choice, playerStop).statusCode()).isEqualTo(500);
        } finally {
          jdbc.execute("ALTER TABLE player_rest_result DROP CONSTRAINT reject_live_result");
        }
        assertThat(
                jdbc.queryForObject(
                    "SELECT execution::text FROM live_rest_plan WHERE campaign_id = ?",
                    String.class,
                    campaign))
            .isEqualTo(held);

        var rollKey = key(campaign, owner);
        var stopKey = key(campaign, owner);
        String roll = choice.replace("decision=stop", "decision=roll");
        String dmStop = choice + "&confirm=true";
        int rolled;
        try (var work = Executors.newVirtualThreadPerTaskExecutor()) {
          var ready = new java.util.concurrent.CyclicBarrier(2);
          var a =
              work.submit(
                  () -> {
                    ready.await(5, TimeUnit.SECONDS);
                    return post(reconnected, actions, roll, rollKey).statusCode();
                  });
          var b =
              work.submit(
                  () -> {
                    ready.await(5, TimeUnit.SECONDS);
                    return post(dm, actions, dmStop, stopKey).statusCode();
                  });
          rolled = a.get(10, TimeUnit.SECONDS);
          assertThat(List.of(rolled, b.get(10, TimeUnit.SECONDS)))
              .containsExactlyInAnyOrder(303, 409);
        }
        int spent = 1;
        if (rolled == 303) {
          String next = input(html(reconnected, base + "/table"), "decisionId");
          assertThat(next).isNotEqualTo(decision);
          var stop = key(campaign, owner);
          String finalChoice = choice.replace(decision, next);
          assertThat(post(reconnected, actions, finalChoice, stop).statusCode()).isEqualTo(303);
          assertThat(post(reconnected, actions, finalChoice, stop).statusCode()).isEqualTo(303);
          spent = 2;
        } else {
          assertThat(post(dm, actions, dmStop, stopKey).statusCode()).isEqualTo(303);
        }
        assertThat(html(reconnected, base + "/table"))
            .contains("Rest complete", "Constitution")
            .doesNotContain("Pending HP", "Stop here");
        assertThat(html(other, base + "/table")).doesNotContain("Rest complete", "Constitution");
        assertThat(commands.readClock(campaign, owner).gameSeconds()).isEqualTo(3600);
        assertThat(
                jdbc.queryForObject(
                    "SELECT spent FROM pc_hit_dice WHERE player_character_id = ?",
                    Integer.class,
                    character))
            .isEqualTo(spent);
        assertThat(
                post(
                        dm,
                        reminders + "/" + reminder + "/decisions",
                        "decision=dismiss",
                        key(campaign, owner))
                    .statusCode())
            .isEqualTo(303);
        UUID otherPlace = scene(campaign, owner, "Other room", null, null);
        play.activateScene(campaign, owner, key(campaign, owner), otherPlace);
        var stale = key(campaign, owner);
        assertThat(
                post(
                        dm,
                        saves + "/" + checkpoint + "/restorations",
                        "confirmName=Live+rest",
                        key(campaign, owner))
                    .statusCode())
            .isEqualTo(303);
        assertThat(
                jdbc.queryForObject(
                    "SELECT execution::text FROM live_rest_plan WHERE campaign_id = ?",
                    String.class,
                    campaign))
            .isEqualTo(held);
        assertThat(commands.readClock(campaign, owner).gameSeconds()).isZero();
        assertThat(html(reconnected, base + "/table")).contains(decision, "Pending HP");
        assertThat(html(other, base + "/table")).doesNotContain(decision, "Pending HP");
        assertThat(post(reconnected, actions, choice, stale).statusCode()).isEqualTo(409);
        assertPendingAfterRestart(base, decision);
        assertThat(
                jdbc.queryForObject(
                    "SELECT status FROM story_reminder WHERE campaign_id = ? AND id = ?",
                    String.class,
                    campaign,
                    reminder))
            .isEqualTo("LATER");
        assertThat(post(reconnected, actions, choice, key(campaign, owner)).statusCode())
            .isEqualTo(303);
        assertThat(commands.readClock(campaign, owner).gameSeconds()).isEqualTo(3600);
        assertThat(
                jdbc.queryForObject(
                    "SELECT spent FROM pc_hit_dice WHERE player_character_id = ?",
                    Integer.class,
                    character))
            .isEqualTo(1);
      }
    }
  }

  private void assertPendingAfterRestart(String base, String decision) throws Exception {
    int firstPort = port;
    try (var restarted =
        new SpringApplicationBuilder(RpgApplication.class)
            .run(
                "--server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--app.instance-key=" + INSTANCE_KEY,
                "--features.player-live-view=true")) {
      port = ((ServletWebServerApplicationContext) restarted).getWebServer().getPort();
      try (var player = login("liverestplayer");
          var other = login("liverestother")) {
        assertThat(html(player, base + "/table"))
            .contains(decision, "Pending HP", "Stop here", "Public camp")
            .doesNotContain("Private camp notes", "Check the fire");
        assertThat(html(other, base + "/table"))
            .doesNotContain(decision, "Pending HP", "Stop here");
      }
    } finally {
      port = firstPort;
    }
  }

  @Test
  @Timeout(50)
  void letsOnlyTheReactingPlayerAnswerAndReplayThePrompt() throws Exception {
    try (var dm = register("reactdm");
        var player = register("reactplayer");
        var other = register("reactother")) {
      UUID owner = userId("reactdm");
      UUID viewer = userId("reactplayer");
      UUID campaign = campaigns.create(owner, "Reactions").id();
      join(campaign, viewer);
      join(campaign, userId("reactother"));
      UUID character = restCharacter(campaign, viewer);
      play.start(campaign, owner, key(campaign, owner));
      UUID scene = scene(campaign, owner, "Public scene", "Private notes", null);
      characters.setBardicInspiration(character, new BardicInspiration(6, 600));
      String base = "/campaigns/" + campaign;
      try (var observing = body(connect(player, base + "/events"));
          var unrelated = body(connect(other, base + "/events"))) {
        assertThat(event(observing)).contains("event:state");
        assertThat(event(unrelated)).contains("event:state");
        sceneRolls.start(
            campaign,
            scene,
            owner,
            key(campaign, owner),
            new SceneRolls.Test(
                Ability.WIS, null, 30, false, List.of(character), null, null, null));
        var window = reactions.openWindows(campaign).getFirst();
        assertThat(nextCampaignChange(observing)).doesNotContain(window.id().toString(), "Version");
        streams.heartbeat();
        assertThat(frame(unrelated)).startsWith(":heartbeat");
        var page = html(player, base + "/table");
        assertThat(page)
            .contains("Bardic Inspiration", window.id().toString(), "Pass")
            .doesNotContain("Private notes", "settingsRead");
        assertThat(html(other, base + "/table")).doesNotContain(window.id().toString());
        var answer = base + "/reactions/" + window.id() + "/answers";
        var fields = "deciderId=" + character + "&choice=pass";
        var key = new Envelope(commands.newActionId(), window.version());
        assertThat(post(other, answer, fields, key).statusCode()).isEqualTo(403);
        assertThat(post(player, answer, fields, key).statusCode()).isEqualTo(303);
        assertThat(post(player, answer, fields, key).statusCode()).isEqualTo(303);
        assertThat(reactions.openWindows(campaign)).isEmpty();
        assertThat(html(player, base + "/table")).doesNotContain(window.id().toString());
      }
    }
  }

  @Test
  @Timeout(50)
  void keepsTheOriginalActionIdWhenUsingADefaultOnce() throws Exception {
    try (var dm = register("settingdm")) {
      UUID owner = userId("settingdm");
      UUID campaign = campaigns.create(owner, "Decision table").id();
      UUID character = restCharacter(campaign, owner);
      play.start(campaign, owner, key(campaign, owner));
      UUID scene = scene(campaign, owner, "Check scene", null, null);
      settings.mode(campaign, owner, key(campaign, owner), "ASK_AS_NEEDED");
      String base = "/campaigns/" + campaign;
      String route = base + "/scenes/" + scene + "/ability-checks";
      String fields = "ability=WIS&dc=20&subjectIds=" + character;
      var original = key(campaign, owner);
      var refused = post(dm, route, fields, original);
      assertThat(refused.statusCode()).as(refused.body()).isEqualTo(409);
      assertThat(refused.body()).contains("Use default this time", "Always use defaults");
      assertThat(input(refused.body(), "heldActionId")).isEqualTo(original.actionId().toString());
      var decision =
          new Envelope(
              UUID.fromString(input(refused.body(), "actionId")),
              Long.parseLong(input(refused.body(), "expectedVersion")));
      var accepted =
          post(
              dm,
              base + "/settings/autoOutcomeOnNat20Checks/decisions",
              "heldActionId=" + original.actionId() + "&mode=once",
              decision);
      assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(200);
      assertThat(accepted.body()).contains("Continue action");
      assertThat(input(accepted.body(), "actionId")).isEqualTo(original.actionId().toString());
      var resume =
          new Envelope(
              original.actionId(), Long.parseLong(input(accepted.body(), "expectedVersion")));
      assertThat(post(dm, route, fields, resume).statusCode()).isEqualTo(303);
      assertThat(post(dm, route, fields, resume).statusCode()).isEqualTo(303);
      assertThat(post(dm, route, fields, key(campaign, owner)).statusCode()).isEqualTo(409);
      assertThat(
              settings.panel(campaign, owner).rows().stream()
                  .filter(row -> row.definition().key().equals("autoOutcomeOnNat20Checks"))
                  .findFirst()
                  .orElseThrow()
                  .decidedBy())
          .isNull();
    }
  }

  @Test
  @Timeout(70)
  void measuresActionAndDeliveryLatencyAndClosesRevokedStreams() throws Exception {
    try (var dm = register("benchdm");
        var player = register("benchplayer")) {
      UUID owner = userId("benchdm");
      UUID viewer = userId("benchplayer");
      UUID campaign = campaigns.create(owner, "Live benchmark").id();
      play.start(campaign, owner, key(campaign, owner));
      String base = "/campaigns/" + campaign;
      var actionTimes = new ArrayList<Long>();
      var deliveryTimes = new ArrayList<Long>();
      streams.heartbeat();
      long baseline = streams.activeConnections(campaign);
      long peak = baseline;

      for (int run = 0; run < 5; run++) {
        join(campaign, viewer);
        try (var reader = body(connect(player, base + "/events"))) {
          assertThat(event(reader)).contains("event:state");
          peak = Math.max(peak, streams.activeConnections(campaign));
          assertThat(streams.activeConnections(campaign)).isEqualTo(baseline + 1);
          for (int i = 0; i < 7; i++) {
            long begin = System.nanoTime();
            play.advance(campaign, owner, key(campaign, owner), 1, CampaignPlay.ClockUnit.MINUTES);
            long committed = System.nanoTime();
            assertThat(event(reader)).contains("event:changed");
            long delivered = System.nanoTime();
            if (i >= 2) {
              actionTimes.add(committed - begin);
              deliveryTimes.add(delivered - begin);
            }
          }
          streams.heartbeat();
          assertThat(frame(reader)).startsWith(":heartbeat");
          jdbc.update(
              "DELETE FROM campaign_member WHERE campaign_id = ? AND user_id = ?",
              campaign,
              viewer);
          play.advance(campaign, owner, key(campaign, owner), 1, CampaignPlay.ClockUnit.MINUTES);
          assertThat(frame(reader)).isEmpty();
          assertThat(streams.activeConnections(campaign)).isEqualTo(baseline);
        }
      }
      double action = p95Millis(actionTimes);
      double delivery = p95Millis(deliveryTimes);
      System.out.printf(
          java.util.Locale.ROOT,
          "Step 16 p95 (%d samples): action %.2f ms, commit and delivery %.2f ms, streams %d/%d/%d%n",
          actionTimes.size(),
          action,
          delivery,
          baseline,
          peak,
          streams.activeConnections(campaign));
      assertThat(action).isLessThan(150);
    }
  }

  private static double p95Millis(List<Long> times) {
    var sorted = times.stream().sorted().toList();
    return sorted.get((int) Math.ceil(sorted.size() * 0.95) - 1) / 1_000_000d;
  }

  @Test
  @Timeout(60)
  void journalFiltersEntriesAndCursorAnchorsByAudience() throws Exception {
    try (var dm = register("journaldm");
        var first = register("journalfirst");
        var second = register("journalsecond")) {
      UUID owner = userId("journaldm");
      UUID campaign = campaigns.create(owner, "Journal table").id();
      UUID viewer = userId("journalfirst");
      join(campaign, viewer);
      join(campaign, userId("journalsecond"));
      String path = "/campaigns/" + campaign + "/journal";
      assertThat(
              post(first, path + "/entries", "kind=entry&title=Forged", key(campaign, owner))
                  .statusCode())
          .isEqualTo(403);
      assertThat(
              post(
                      dm,
                      path + "/entries",
                      "kind=entry&title=Hidden+map&body=Private+text",
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);
      assertThat(
              post(
                      dm,
                      path + "/entries",
                      "kind=quest&title=Find+the+gate&body=Follow+the+road&audience=named-players&gameTime=20&playerIds="
                          + viewer,
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);
      assertThat(
              post(
                      dm,
                      path + "/entries",
                      "kind=entry&title=Public+arrival&body="
                          + encode("<strong>Plain text</strong>")
                          + "&audience=all-players&gameTime=10",
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);

      String page = html(first, path);
      assertThat(page)
          .contains("Find the gate", "Quest open", "Public arrival", "&lt;strong&gt;Plain text")
          .doesNotContain(
              "Hidden map", "Private text", "<strong>Plain text</strong>", "Chosen players");
      assertThat(page.indexOf("Find the gate")).isLessThan(page.indexOf("Public arrival"));
      assertThat(html(second, path))
          .contains("Public arrival")
          .doesNotContain("Find the gate", "Hidden map");
      assertThat(html(dm, path))
          .contains("Hidden map", "Chosen players", "Private text", "Edit entry");
      UUID hidden =
          jdbc.queryForObject(
              "SELECT id FROM journal_entry WHERE campaign_id = ? AND title = ?",
              UUID.class,
              campaign,
              "Hidden map");
      assertThat(
              second
                  .send(get(path + "?before=" + hidden), HttpResponse.BodyHandlers.discarding())
                  .statusCode())
          .isEqualTo(400);
      UUID quest =
          jdbc.queryForObject(
              "SELECT id FROM journal_entry WHERE campaign_id = ? AND title = ?",
              UUID.class,
              campaign,
              "Find the gate");
      assertThat(html(first, path + "?before=" + quest))
          .contains("Public arrival")
          .doesNotContain("Find the gate");
      var edit = key(campaign, owner);
      String editUrl = path + "/entries/" + quest + "/edits";
      String editing = "kind=quest&title=Gate+found&status=done&audience=dm-only";
      assertThat(post(dm, editUrl, editing, edit).statusCode()).isEqualTo(303);
      assertThat(post(dm, editUrl, editing, edit).statusCode()).isEqualTo(303);
      assertThat(html(first, path)).doesNotContain("Find the gate", "Gate found");
      assertThat(html(dm, path)).contains("Gate found", "Quest done");
    }
  }

  @Test
  @Timeout(60)
  void heldCharactersTransferOnJoinAndOnlyTheDmCanDiscardThem() throws Exception {
    try (var dm = register("holddm");
        var joining = register("holdjoin");
        var other = register("holdother")) {
      UUID owner = userId("holddm");
      UUID viewer = userId("holdjoin");
      UUID campaign = campaigns.create(owner, "Held party").id();
      join(campaign, userId("holdother"));
      UUID character = restCharacter(campaign, owner);
      UUID discard = restCharacter(campaign, owner);
      jdbc.update(
          "UPDATE player_character SET name = 'Waiting Ranger', held_owner_username = 'holdjoin' WHERE id = ?",
          character);
      jdbc.update(
          "UPDATE player_character SET name = 'Other Ranger', held_owner_username = 'accountmissing' WHERE id = ?",
          discard);
      String base = "/campaigns/" + campaign;
      assertThat(html(dm, base + "/players"))
          .contains("Account missing", "Waiting Ranger", "holdjoin");
      String url = base + "/characters/" + discard + "/discards";
      assertThat(post(other, url, "confirmName=Other+Ranger", key(campaign, owner)).statusCode())
          .isEqualTo(403);
      assertThat(post(dm, url, "confirmName=Wrong", key(campaign, owner)).statusCode())
          .isEqualTo(400);
      assertThat(post(dm, url, "confirmName=Other+Ranger", key(campaign, owner)).statusCode())
          .isEqualTo(200);
      String code = invites.issue(campaign, owner, 1, 7);
      assertThat(invites.join(viewer, code)).isEqualTo(campaign);
      assertThat(
              jdbc.queryForObject(
                  "SELECT owner_id FROM player_character WHERE id = ?", UUID.class, character))
          .isEqualTo(viewer);
      assertThat(html(joining, base + "/characters")).contains("Waiting Ranger");
      assertThat(html(dm, base + "/players")).doesNotContain("Account missing", "Other Ranger");
      assertThat(
              jdbc.queryForObject(
                  """
          SELECT count(*) FROM campaign_event WHERE campaign_id = ?
            AND type IN ('HeldCharactersHandedOver', 'HeldCharacterDiscarded')
          """,
                  Integer.class,
                  campaign))
          .isEqualTo(2);
    }
  }

  @Test
  @Timeout(60)
  void manualCheckpointsAllocateTheLowestFreeSlotAndRequireTheCurrentSaveToReplace()
      throws Exception {
    try (var dm = register("slotdm");
        var otherSession = login("slotdm");
        var player = register("slotplayer");
        var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      UUID owner = userId("slotdm");
      UUID campaign = campaigns.create(owner, "Slot table").id();
      join(campaign, userId("slotplayer"));
      String path = "/campaigns/" + campaign + "/checkpoints";
      assertThat(player.send(get(path), HttpResponse.BodyHandlers.discarding()).statusCode())
          .isEqualTo(403);
      assertThat(post(player, path, "label=Forbidden", key(campaign, owner)).statusCode())
          .isEqualTo(403);
      assertThat(post(dm, path, "slot=0", key(campaign, owner)).statusCode()).isEqualTo(400);
      assertThat(post(dm, path, "slot=3&label=Third", key(campaign, owner)).statusCode())
          .isEqualTo(303);

      var firstKey = key(campaign, owner);
      var secondKey = key(campaign, owner);
      var ready = new CyclicBarrier(2);
      var one =
          executor.submit(
              () -> {
                ready.await(10, TimeUnit.SECONDS);
                return post(dm, path, "label=First+contender", firstKey).statusCode();
              });
      var two =
          executor.submit(
              () -> {
                ready.await(10, TimeUnit.SECONDS);
                return post(otherSession, path, "label=Second+contender", secondKey).statusCode();
              });
      assertThat(List.of(one.get(20, TimeUnit.SECONDS), two.get(20, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(303, 409);
      assertThat(post(dm, path, "label=Second+slot", key(campaign, owner)).statusCode())
          .isEqualTo(303);
      assertThat(
              jdbc.queryForList(
                  "SELECT slot FROM campaign_checkpoint WHERE campaign_id = ? ORDER BY slot",
                  Integer.class,
                  campaign))
          .containsExactly(1, 2, 3);
      for (int slot = 4; slot <= 10; slot++)
        assertThat(post(dm, path, "slot=" + slot, key(campaign, owner)).statusCode())
            .isEqualTo(303);

      var full = post(dm, path, "label=Full", key(campaign, owner));
      assertThat(full.statusCode()).isEqualTo(400);
      UUID current =
          jdbc.queryForObject(
              "SELECT id FROM campaign_checkpoint WHERE campaign_id = ? AND slot = 3",
              UUID.class,
              campaign);
      assertThat(post(dm, path, "slot=3&label=Implicit", key(campaign, owner)).statusCode())
          .isEqualTo(400);
      var replace = key(campaign, owner);
      String overwrite = "slot=3&label=Replacement&replaceCheckpointId=" + current;
      assertThat(post(dm, path, overwrite, replace).statusCode()).isEqualTo(303);
      assertThat(post(dm, path, overwrite, replace).statusCode()).isEqualTo(303);
      assertThat(post(dm, path, overwrite, key(campaign, owner)).statusCode()).isEqualTo(400);
      assertThat(
              jdbc.queryForObject(
                  "SELECT id FROM campaign_checkpoint WHERE campaign_id = ? AND slot = 3",
                  UUID.class,
                  campaign))
          .isNotEqualTo(current);
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM campaign_checkpoint WHERE campaign_id = ?",
                  Integer.class,
                  campaign))
          .isEqualTo(10);
      assertThat(html(dm, path))
          .contains("Slot 3", "Replacement")
          .doesNotContain(current.toString());
      for (int sessionNumber = 0; sessionNumber < 31; sessionNumber++) {
        var session = play.start(campaign, owner, key(campaign, owner));
        play.transition(
            campaign,
            owner,
            key(campaign, owner),
            UUID.fromString(session.data().path("sessionId").asString()),
            Transition.END);
      }
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM campaign_checkpoint WHERE campaign_id = ? AND slot IS NULL",
                  Integer.class,
                  campaign))
          .isEqualTo(30);
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM campaign_checkpoint WHERE campaign_id = ? AND slot IS NOT NULL",
                  Integer.class,
                  campaign))
          .isEqualTo(10);
    }
  }

  @Test
  @Timeout(60)
  void checkpointsRestoreCampaignStateWhilePreservingCurrentCharacterOwnership() throws Exception {
    try (var dm = register("checkpointdm");
        var player = register("checkpointplayer");
        var later = register("checkpointlater")) {
      UUID owner = userId("checkpointdm");
      UUID viewer = userId("checkpointplayer");
      UUID joinedLater = userId("checkpointlater");
      UUID campaign = campaigns.create(owner, "Checkpoint table").id();
      join(campaign, viewer);
      UUID character = restCharacter(campaign, viewer);
      var session = play.start(campaign, owner, key(campaign, owner));
      String path = "/campaigns/" + campaign + "/checkpoints";
      assertThat(post(dm, path, "label=Before+changes", key(campaign, owner)).statusCode())
          .isEqualTo(303);
      UUID save =
          jdbc.queryForObject(
              "SELECT id FROM campaign_checkpoint WHERE campaign_id = ? AND slot = 1",
              UUID.class,
              campaign);
      play.advance(campaign, owner, key(campaign, owner), 2, CampaignPlay.ClockUnit.MINUTES);
      join(campaign, joinedLater);
      jdbc.update(
          "UPDATE player_character SET hp_current = 7, owner_id = ? WHERE id = ?",
          joinedLater,
          character);
      play.transition(
          campaign,
          owner,
          key(campaign, owner),
          UUID.fromString(session.data().path("sessionId").asString()),
          Transition.END);
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM campaign_checkpoint WHERE campaign_id = ? AND reason = 'session-end'",
                  Integer.class,
                  campaign))
          .isEqualTo(1);
      var stale = key(campaign, owner);
      var restore = key(campaign, owner);
      String url = path + "/" + save + "/restorations";
      assertThat(post(player, url, "confirmName=Checkpoint+table", restore).statusCode())
          .isEqualTo(403);
      assertThat(post(dm, url, "confirmName=Wrong", restore).statusCode()).isEqualTo(400);
      assertThat(post(dm, url, "confirmName=Checkpoint+table", restore).statusCode())
          .isEqualTo(303);
      assertThat(post(dm, url, "confirmName=Checkpoint+table", restore).statusCode())
          .isEqualTo(303);
      assertThat(post(dm, path, "label=Stale", stale).statusCode()).isEqualTo(409);
      assertThat(commands.readClock(campaign, owner).version())
          .isGreaterThan(restore.expectedVersion());
      assertThat(commands.readClock(campaign, owner).gameSeconds()).isZero();
      assertThat(
              jdbc.queryForObject(
                  "SELECT owner_id FROM player_character WHERE id = ?", UUID.class, character))
          .isEqualTo(joinedLater);
      assertThat(
              jdbc.queryForObject(
                  "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, character))
          .isEqualTo(5);
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM campaign_checkpoint WHERE campaign_id = ? AND reason = 'before-restore'",
                  Integer.class,
                  campaign))
          .isEqualTo(1);
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM campaign_event WHERE campaign_id = ? AND type = 'CheckpointRestored'",
                  Integer.class,
                  campaign))
          .isEqualTo(1);
    }
  }

  @Test
  @Timeout(60)
  void reviewsJournalCandidatesAtomicallyAndSignalsOnlyTheSelectedAudience() throws Exception {
    try (var dm = register("candidatedm");
        var chosen = register("candidatechosen");
        var other = register("candidateother")) {
      UUID owner = userId("candidatedm");
      UUID viewer = userId("candidatechosen");
      UUID campaign = campaigns.create(owner, "Candidate table").id();
      UUID unrelatedCampaign = campaigns.create(owner, "Other table").id();
      join(campaign, viewer);
      join(campaign, userId("candidateother"));
      var session = play.start(campaign, owner, key(campaign, owner));
      write(
          campaign,
          owner,
          List.of(
              new Event(
                  "SceneSpellEvent",
                  123,
                  Audience.DM,
                  Map.of("eventType", "CreatureDied", "displayName", "Private mimic"))));
      String path = "/campaigns/" + campaign;
      String journal = path + "/journal";
      UUID death = journalCandidate(campaign, "SceneSpellEvent");
      UUID start = journalCandidate(campaign, "SessionStarted");
      String review = journal + "/candidates/" + death + "/decisions";
      assertThat(html(dm, journal))
          .contains("Pending journal candidates", "Creature death", "Session started");
      assertThat(html(chosen, journal))
          .doesNotContain(death.toString(), "Creature death", "Pending journal candidates");
      assertThat(post(chosen, review, "decision=keep", key(campaign, owner)).statusCode())
          .isEqualTo(403);
      assertThat(
              post(
                      dm,
                      "/campaigns/"
                          + unrelatedCampaign
                          + "/journal/candidates/"
                          + death
                          + "/decisions",
                      "decision=keep",
                      key(unrelatedCampaign, owner))
                  .statusCode())
          .isEqualTo(404);
      assertThat(post(dm, review, "", key(campaign, owner)).statusCode()).isEqualTo(400);
      assertThat(
              post(
                      dm,
                      review,
                      "decision=keep&audience=named-players&playerIds=" + owner,
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(400);

      try (var viewing = body(connect(chosen, path + "/events"));
          var bystander = body(connect(other, path + "/events"))) {
        assertThat(event(viewing)).contains("event:state");
        assertThat(event(bystander)).contains("event:state");
        String keep = "decision=keep&audience=named-players&playerIds=" + viewer;
        var action = key(campaign, owner);
        long sequence = death.getLeastSignificantBits();
        jdbc.execute(
            "ALTER TABLE journal_candidate_review ADD CONSTRAINT reject_candidate_test "
                + "CHECK (source_sequence <> "
                + sequence
                + ")");
        try {
          assertThat(post(dm, review, keep, action).statusCode()).isEqualTo(500);
        } finally {
          jdbc.execute(
              "ALTER TABLE journal_candidate_review DROP CONSTRAINT reject_candidate_test");
        }
        assertThat(html(chosen, journal)).doesNotContain("Creature death");
        streams.heartbeat();
        assertThat(frame(viewing)).startsWith(":heartbeat");
        assertThat(frame(bystander)).startsWith(":heartbeat");

        assertThat(post(dm, review, keep, action).statusCode()).isEqualTo(303);
        assertThat(event(viewing))
            .contains("event:changed")
            .doesNotContain(death.toString(), "Private mimic");
        assertThat(post(dm, review, keep, action).statusCode()).isEqualTo(303);
        streams.heartbeat();
        assertThat(frame(viewing)).startsWith(":heartbeat");
        assertThat(frame(bystander)).startsWith(":heartbeat");
      }

      assertThat(html(chosen, journal))
          .contains("A creature died during play.")
          .doesNotContain("Private mimic", death.toString());
      assertThat(html(other, journal)).doesNotContain("Creature death");
      assertThat(
              jdbc.queryForObject(
                  """
          SELECT e.game_time_seconds FROM journal_candidate_review r JOIN journal_entry e
            ON e.id = r.journal_entry_id
          WHERE r.campaign_id = ? AND r.source_sequence = ? AND r.decision = 'KEEP'
          """,
                  Long.class,
                  campaign,
                  death.getLeastSignificantBits()))
          .isEqualTo(123L);
      assertThat(post(dm, review, "decision=dismiss", key(campaign, owner)).statusCode())
          .isEqualTo(422);

      String close = journal + "/candidates/" + start + "/decisions";
      var action = key(campaign, owner);
      assertThat(post(dm, close, "decision=dismiss", action).statusCode()).isEqualTo(303);
      assertThat(post(dm, close, "decision=dismiss", action).statusCode()).isEqualTo(303);
      assertThat(html(dm, journal)).doesNotContain("Pending journal candidates", "Session started");
      assertThat(
              jdbc.queryForObject(
                  """
          SELECT journal_entry_id IS NULL FROM journal_candidate_review
          WHERE campaign_id = ? AND source_sequence = ? AND decision = 'DISMISS'
          """,
                  Boolean.class,
                  campaign,
                  start.getLeastSignificantBits()))
          .isTrue();
      assertThat(post(dm, close, "decision=keep", key(campaign, owner)).statusCode())
          .isEqualTo(422);

      play.transition(
          campaign,
          owner,
          key(campaign, owner),
          UUID.fromString(session.data().path("sessionId").asText()),
          Transition.END);
      String end =
          journal + "/candidates/" + journalCandidate(campaign, "SessionEnded") + "/decisions";
      assertThat(post(dm, end, "decision=keep", key(campaign, owner)).statusCode()).isEqualTo(303);
      assertThat(html(dm, journal)).contains("The group ended a session.");
      assertThat(html(chosen, journal)).doesNotContain("Session ended");
    }
  }

  @Test
  @Timeout(60)
  void concurrentCandidateDecisionsCommitOneTerminalResult() throws Exception {
    try (var dm = register("candidateracedm");
        var otherSession = login("candidateracedm");
        var player = register("candidateraceplayer");
        var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      UUID owner = userId("candidateracedm");
      UUID campaign = campaigns.create(owner, "Candidate race").id();
      join(campaign, userId("candidateraceplayer"));
      play.start(campaign, owner, key(campaign, owner));
      UUID candidate = journalCandidate(campaign, "SessionStarted");
      String journal = "/campaigns/" + campaign + "/journal";
      String review = journal + "/candidates/" + candidate + "/decisions";
      var keepKey = key(campaign, owner);
      var dismissKey = key(campaign, owner);
      var ready = new CyclicBarrier(2);
      var keep =
          executor.submit(
              () -> {
                ready.await(10, TimeUnit.SECONDS);
                return post(dm, review, "decision=keep", keepKey).statusCode();
              });
      var dismiss =
          executor.submit(
              () -> {
                ready.await(10, TimeUnit.SECONDS);
                return post(otherSession, review, "decision=dismiss", dismissKey).statusCode();
              });
      int kept = keep.get(20, TimeUnit.SECONDS);
      assertThat(List.of(kept, dismiss.get(20, TimeUnit.SECONDS)))
          .containsExactlyInAnyOrder(303, 409);
      assertThat(
              jdbc.queryForObject(
                  "SELECT decision FROM journal_candidate_review WHERE campaign_id = ?",
                  String.class,
                  campaign))
          .isEqualTo(kept == 303 ? "KEEP" : "DISMISS");
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM journal_entry WHERE campaign_id = ?",
                  Integer.class,
                  campaign))
          .isEqualTo(kept == 303 ? 1 : 0);
      assertThat(html(player, journal)).doesNotContain("Session started");
      assertThat(html(dm, journal)).doesNotContain("Pending journal candidates");
    }
  }

  private UUID journalCandidate(UUID campaign, String type) {
    return new UUID(
        0,
        jdbc.queryForObject(
            "SELECT log_sequence FROM campaign_event WHERE campaign_id = ? AND type = ?",
            Long.class,
            campaign,
            type));
  }

  @Test
  @Timeout(60)
  void previewsRestCrossingsAndRevealsOnlyThePublicTextOnce() throws Exception {
    try (var dm = register("reminderdm");
        var first = register("reminderfirst");
        var second = register("remindersecond")) {
      UUID owner = userId("reminderdm");
      UUID viewer = userId("reminderfirst");
      UUID campaign = campaigns.create(owner, "Watch table").id();
      join(campaign, viewer);
      join(campaign, userId("remindersecond"));
      play.start(campaign, owner, key(campaign, owner));
      UUID character = restCharacter(campaign, viewer);
      String path = "/campaigns/" + campaign;
      String reminders = path + "/reminders";
      assertThat(first.send(get(reminders), HttpResponse.BodyHandlers.discarding()).statusCode())
          .isEqualTo(403);
      assertThat(
              post(dm, reminders, "trigger=time&gameTime=0&note=At+the+start", key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);
      String rest = "kind=short&durationMinutes=60&participantIds=" + character;
      var beforeReminder = post(dm, path + "/rests/previews", rest, key(campaign, owner));
      assertThat(beforeReminder.statusCode()).isEqualTo(200);
      assertThat(beforeReminder.body()).doesNotContain("After 39 min");
      assertThat(
              post(
                      dm,
                      reminders,
                      "trigger=time&gameTime=2340&note=Private+watch+change"
                          + "&publicText=The+guard+has+changed&audience=named-players&playerIds="
                          + viewer,
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);
      assertThat(
              post(
                      dm,
                      reminders,
                      "trigger=time&gameTime=3600&note=At+the+end",
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);
      var entire = reminderPreview.crossings(campaign, owner, 0, 3600);
      assertThat(entire)
          .extracting(crossing -> crossing.note())
          .containsExactly("Private watch change", "At the end");
      var divided = new java.util.ArrayList<>(reminderPreview.crossings(campaign, owner, 0, 2340));
      divided.addAll(reminderPreview.crossings(campaign, owner, 2340, 3600));
      assertThat(divided)
          .extracting(crossing -> crossing.id())
          .containsExactlyElementsOf(entire.stream().map(crossing -> crossing.id()).toList());
      assertThat(reminderPreview.crossings(campaign, owner, 2340, 2340)).isEmpty();
      assertThat(
              post(
                      dm,
                      path + "/rests",
                      rest + "&spendCount[" + character + "]=1",
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(400);
      assertThat(
              jdbc.queryForObject(
                  "SELECT spent FROM pc_hit_dice WHERE player_character_id = ?",
                  Integer.class,
                  character))
          .isZero();
      var preview = post(dm, path + "/rests/previews", rest, key(campaign, owner));
      assertThat(preview.statusCode()).as(preview.body()).isEqualTo(200);
      assertThat(preview.body())
          .contains("After 39 min", "Private watch change", "At the end", "confirmWarnings")
          .doesNotContain("At the start");
      assertThat(post(dm, path + "/rests", rest, key(campaign, owner)).statusCode()).isEqualTo(400);
      assertThat(commands.readClock(campaign, owner).gameSeconds()).isZero();
      var interrupted =
          post(
              dm,
              path + "/rests",
              "kind=short&durationMinutes=39&interrupted=true&confirmWarnings=true&participantIds="
                  + character,
              key(campaign, owner));
      assertThat(interrupted.statusCode()).as(interrupted.body()).isEqualTo(200);
      assertThat(commands.readClock(campaign, owner).gameSeconds()).isEqualTo(2340);
      assertThat(
              jdbc.queryForObject(
                  "SELECT spent FROM pc_hit_dice WHERE player_character_id = ?",
                  Integer.class,
                  character))
          .isZero();
      assertThat(html(dm, reminders)).contains("Next reminder", "Private watch change");
      assertThat(html(dm, path)).contains("id=\"story-prompt\"", "Private watch change");
      assertThat(html(first, path + "/table"))
          .doesNotContain("story-prompt", "Private watch change");
      assertThat(html(first, path + "/journal"))
          .doesNotContain("Private watch change", "The guard has changed");
      UUID id =
          jdbc.queryForObject(
              "SELECT id FROM story_reminder WHERE campaign_id = ? AND game_time_seconds = 2340",
              UUID.class,
              campaign);
      String decide = reminders + "/" + id + "/decisions";
      assertThat(post(first, decide, "decision=reveal", key(campaign, owner)).statusCode())
          .isEqualTo(403);
      assertThat(post(dm, decide, "decision=later", key(campaign, owner)).statusCode())
          .isEqualTo(303);
      assertThat(html(dm, reminders))
          .contains("Private watch change")
          .doesNotContain("Next reminder");
      var action = key(campaign, owner);
      assertThat(post(dm, decide, "decision=reveal", action).statusCode()).isEqualTo(303);
      assertThat(post(dm, decide, "decision=reveal", action).statusCode()).isEqualTo(303);
      assertThat(post(dm, decide, "decision=reveal", key(campaign, owner)).statusCode())
          .isEqualTo(303);
      assertThat(html(first, path + "/journal"))
          .contains("The guard has changed")
          .doesNotContain("Private watch change");
      assertThat(html(second, path + "/journal"))
          .doesNotContain("The guard has changed", "Private watch change");
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM journal_entry WHERE campaign_id = ?", Long.class, campaign))
          .isEqualTo(1L);
      UUID end = entire.getLast().id();
      assertThat(
              post(
                      dm,
                      reminders + "/" + end + "/decisions",
                      "decision=dismiss",
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);
      UUID place = scene(campaign, owner, "Watch post", null, new Presentation("Waystation", null));
      assertThat(
              post(
                      dm,
                      reminders,
                      "trigger=arrival&note=Private+arrival&sceneId=" + place,
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);
      assertThat(
              post(
                      dm,
                      reminders,
                      "trigger=rest&note=Private+rest&sceneId=" + place,
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);
      assertThat(html(dm, path)).doesNotContain("Private arrival", "Private rest");
      assertThat(
              post(dm, path + "/scenes/" + place + "/activations", "", key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);
      assertThat(html(dm, path)).contains("Private arrival").doesNotContain("Private rest");
      UUID arrival =
          jdbc.queryForObject(
              "SELECT id FROM story_reminder WHERE campaign_id = ? AND trigger = 'ARRIVAL'",
              UUID.class,
              campaign);
      assertThat(
              post(
                      dm,
                      reminders + "/" + arrival + "/decisions",
                      "decision=dismiss",
                      key(campaign, owner))
                  .statusCode())
          .isEqualTo(303);
      assertThat(post(dm, path + "/rests", rest, key(campaign, owner)).statusCode()).isEqualTo(200);
      assertThat(commands.readClock(campaign, owner).gameSeconds()).isEqualTo(5940);
      assertThat(html(dm, path))
          .contains("Private rest")
          .doesNotContain("Private arrival", "At the end");
      assertThat(html(first, path + "/table"))
          .contains("Waystation")
          .doesNotContain("Private rest");
    }
  }

  @Test
  @Timeout(40)
  void manualExplorationCueDoesNotAdvanceTheClockOrStartAnEncounter() throws Exception {
    try (var dm = register("manualcuedm");
        var player = register("manualcueplayer")) {
      UUID owner = userId("manualcuedm");
      UUID campaign = campaigns.create(owner, "Cue table").id();
      join(campaign, userId("manualcueplayer"));
      play.start(campaign, owner, key(campaign, owner));
      UUID place = scene(campaign, owner, "Cue room", null, new Presentation("Room", null));
      play.activateScene(campaign, owner, key(campaign, owner), place);
      String path = "/campaigns/" + campaign;
      var created =
          post(
              dm,
              path + "/maps/blank-grids",
              "name=Cue+map&columns=8&rows=8",
              key(campaign, owner));
      assertThat(created.statusCode()).as(created.body()).isEqualTo(200);
      UUID map =
          jdbc.queryForObject(
              "SELECT id FROM battle_map WHERE campaign_id = ?", UUID.class, campaign);
      UUID encounter = commands.newActionId();
      encounters.create(campaign, encounter, "Cue encounter", false, null);
      jdbc.update(
          "UPDATE encounter SET scene_id = ?, map_id = ? WHERE id = ?", place, map, encounter);
      String preview = path + "/scenes?previewSceneId=" + place;
      assertThat(html(player, path + "/table"))
          .contains("Room")
          .doesNotContain("Hidden bell", "Private cue");
      try (var observing = body(connect(player, path + "/events"))) {
        assertThat(event(observing)).contains("event:state");
        var marked =
            post(
                dm,
                path + "/maps/" + map + "/triggers",
                "name=Hidden+bell&cells=1%2C0&note=Private+cue",
                key(campaign, owner));
        assertThat(marked.statusCode()).as(marked.body()).isEqualTo(200);
        assertThat(html(dm, preview)).contains("Hidden bell", "Private cue");
        assertThat(html(dm, preview)).contains("Hidden bell", "Private cue");
        streams.heartbeat();
        assertThat(frame(observing)).startsWith(":heartbeat");
      }
      assertThat(html(player, path + "/table"))
          .contains("Room")
          .doesNotContain("Hidden bell", "Private cue");
      assertThat(player.send(get(preview), HttpResponse.BodyHandlers.discarding()).statusCode())
          .isEqualTo(403);
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM map_trigger_use WHERE encounter_id = ?",
                  Integer.class,
                  encounter))
          .isZero();
      assertThat(
              jdbc.queryForObject(
                  "SELECT state FROM encounter WHERE id = ?", String.class, encounter))
          .isEqualTo("SETUP");
      assertThat(commands.readClock(campaign, owner).gameSeconds()).isZero();
    }
  }

  @Test
  @Timeout(90)
  void streamsLargeArchivesOnTheTwoAuthorizedRoutes(
      @org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
    try (var dm = register("largearchivedm");
        var player = register("largearchiveplayer")) {
      UUID owner = userId("largearchivedm");
      UUID campaign = campaigns.create(owner, "Large archive test").id();
      join(campaign, userId("largearchiveplayer"));
      String base = "/campaigns/" + campaign;
      String packs = base + "/packs";
      String form = html(dm, packs);
      var fields = Map.of("formToken", input(form, "formToken"), "_csrf", input(form, "_csrf"));

      var pack = dir.resolve("pack.zip");
      try (var zip = new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(pack))) {
        var sample = java.nio.file.Path.of("src/test/resources/content-fixtures/sample-v1");
        try (var contents = java.nio.file.Files.walk(sample)) {
          for (var file : contents.filter(java.nio.file.Files::isRegularFile).toList()) {
            zip.putNextEntry(
                new java.util.zip.ZipEntry(
                    sample.relativize(file).toString().replace((char) 92, '/')));
            java.nio.file.Files.copy(file, zip);
            zip.closeEntry();
          }
        }
        byte[] padding = new byte[64 * 1024];
        for (int entry = 0; entry < 304; entry++) stored(zip, "__MACOSX/" + entry, padding);
      }
      var installed = uploadArchive(dm, packs, fields, pack);
      assertThat(installed.statusCode()).as(installed.body()).isEqualTo(200);
      assertThat(installed.body()).contains("Example test pack");
      assertThat(
              jdbc.queryForObject(
                  """
          SELECT octet_length(bytes) FROM content_pack_archive a JOIN content_pack p ON p.id = a.pack_id
          WHERE p.pack_key = 'sample-pack'
          """,
                  Long.class))
          .isEqualTo(java.nio.file.Files.size(pack));

      var archive = dir.resolve("campaign.zip");
      try (var source = archiveService.create(campaign, owner);
          var original = new java.util.zip.ZipFile(source.path().toFile());
          var zip =
              new java.util.zip.ZipOutputStream(java.nio.file.Files.newOutputStream(archive))) {
        try (var manifest = original.getInputStream(original.getEntry("manifest.json"))) {
          stored(zip, "manifest.json", manifest.readAllBytes());
        }
        try (var state = original.getInputStream(original.getEntry("state.json"))) {
          byte[] document = state.readAllBytes();
          byte[] padded = java.util.Arrays.copyOf(document, 27 * 1024 * 1024);
          java.util.Arrays.fill(padded, document.length, padded.length, (byte) ' ');
          stored(zip, "state.json", padded);
        }
      }
      String importForm = html(dm, "/imports");
      var importFields =
          Map.of(
              "formToken",
              input(importForm, "formToken"),
              "_csrf",
              input(importForm, "_csrf"),
              "name",
              "Large archive imported");
      var preview = uploadArchive(dm, "/imports", importFields, archive);
      assertThat(preview.statusCode()).as(preview.body()).isEqualTo(200);
      assertThat(preview.body()).contains("Review import", "Large archive imported");
      var confirmation =
          Map.of(
              "formToken",
              input(preview.body(), "formToken"),
              "_csrf",
              input(preview.body(), "_csrf"),
              "name",
              "Large archive imported");
      assertThat(uploadArchive(dm, "/imports", confirmation, archive).statusCode()).isEqualTo(303);
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM campaign WHERE name = 'Large archive imported'",
                  Integer.class))
          .isEqualTo(1);

      assertThat(earlyArchiveResponse(player, packs, java.nio.file.Files.size(pack), null))
          .contains("403", "FORBIDDEN");
      var noCsrf =
          uploadArchive(
              dm, "/imports", Map.of("formToken", input(importForm, "formToken")), archive);
      assertThat(noCsrf.statusCode()).isEqualTo(403);
      assertThat(noCsrf.body()).contains("CSRF_INVALID");
      var wrongCsrf =
          uploadArchive(
              dm,
              "/imports",
              Map.of("formToken", input(importForm, "formToken"), "_csrf", "wrong"),
              archive);
      assertThat(wrongCsrf.statusCode()).isEqualTo(403);
      assertThat(wrongCsrf.body()).contains("CSRF_INVALID");
      assertThat(earlyArchiveResponse(dm, base + "/sounds", 27L * 1024 * 1024, fields.get("_csrf")))
          .contains("422", "ASSET_INVALID");
      assertThat(earlyArchiveResponse(dm, packs, 21L * 1024 * 1024, null))
          .contains("422", "CONTENT_INVALID");
      assertThat(earlyArchiveResponse(dm, "/imports", 257L * 1024 * 1024, null))
          .contains("422", "CONTENT_INVALID");

      var oversized = dir.resolve("oversized.zip");
      try (var file = new java.io.RandomAccessFile(oversized.toFile(), "rw")) {
        file.setLength(20L * 1024 * 1024 + 1);
      }
      var overFileLimit = uploadArchive(dm, packs, fields, oversized, false);
      assertThat(overFileLimit.statusCode()).as(overFileLimit.body()).isEqualTo(422);
      assertThat(overFileLimit.body()).contains("CONTENT_INVALID");

      // The successful pack upload and import preview already used two of the five attempts.
      for (int attempt = 0; attempt < 3; attempt++) {
        String next = html(dm, "/imports");
        var another =
            uploadArchive(
                dm,
                "/imports",
                Map.of("formToken", input(next, "formToken"), "_csrf", input(next, "_csrf")),
                archive);
        assertThat(another.statusCode()).as(another.body()).isEqualTo(200);
      }
      String packForm = html(dm, packs);
      var packLimited =
          uploadArchive(
              dm,
              packs,
              Map.of("formToken", input(packForm, "formToken"), "_csrf", input(packForm, "_csrf")),
              pack);
      assertThat(packLimited.statusCode()).isEqualTo(429);
      assertThat(packLimited.body()).contains("RATE_LIMITED");
      String next = html(dm, "/imports");
      var importLimited =
          uploadArchive(
              dm,
              "/imports",
              Map.of("formToken", input(next, "formToken"), "_csrf", input(next, "_csrf")),
              archive);
      assertThat(importLimited.statusCode()).isEqualTo(429);
      assertThat(importLimited.body()).contains("RATE_LIMITED");
    }
  }

  private static void stored(java.util.zip.ZipOutputStream zip, String name, byte[] bytes)
      throws java.io.IOException {
    var crc = new java.util.zip.CRC32();
    crc.update(bytes);
    var entry = new java.util.zip.ZipEntry(name);
    entry.setMethod(java.util.zip.ZipEntry.STORED);
    entry.setSize(bytes.length);
    entry.setCrc(crc.getValue());
    zip.putNextEntry(entry);
    zip.write(bytes);
    zip.closeEntry();
  }

  private HttpResponse<String> uploadArchive(
      HttpClient client, String path, Map<String, String> fields, java.nio.file.Path file)
      throws Exception {
    return uploadArchive(client, path, fields, file, true);
  }

  private HttpResponse<String> uploadArchive(
      HttpClient client,
      String path,
      Map<String, String> fields,
      java.nio.file.Path file,
      boolean declareLength)
      throws Exception {
    String boundary = "RpgArchiveTestBoundary";
    String start =
        "--"
            + boundary
            + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"archive.zip\"\r\n"
            + "Content-Type: application/zip\r\n\r\n";
    var end = new StringBuilder();
    fields.forEach(
        (field, value) ->
            end.append("\r\n--")
                .append(boundary)
                .append("\r\nContent-Disposition: form-data; name=\"")
                .append(field)
                .append("\"\r\n\r\n")
                .append(value));
    end.append("\r\n--").append(boundary).append("--\r\n");
    var request =
        HttpRequest.newBuilder(uri(path))
            .timeout(Duration.ofSeconds(30))
            .expectContinue(true)
            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
            .header("Accept", "text/html, application/problem+json");
    var body =
        HttpRequest.BodyPublishers.concat(
            HttpRequest.BodyPublishers.ofString(start),
            HttpRequest.BodyPublishers.ofFile(file),
            HttpRequest.BodyPublishers.ofString(end.toString()));
    var publisher = declareLength ? body : HttpRequest.BodyPublishers.fromPublisher(body);
    return client.send(request.POST(publisher).build(), HttpResponse.BodyHandlers.ofString());
  }

  private String earlyArchiveResponse(HttpClient client, String path, long length, String csrf)
      throws Exception {
    try (var socket = new java.net.Socket("127.0.0.1", port)) {
      socket.setSoTimeout(5_000);
      var headers =
          new StringBuilder()
              .append("POST ")
              .append(path)
              .append(" HTTP/1.1\r\n")
              .append("Host: 127.0.0.1:")
              .append(port)
              .append("\r\n")
              .append("Connection: close\r\nExpect: 100-continue\r\n")
              .append("Accept: application/problem+json\r\n")
              .append("Content-Type: multipart/form-data; boundary=RpgArchiveTestBoundary\r\n")
              .append("Content-Length: ")
              .append(length)
              .append("\r\n");
      if (csrf != null) headers.append("X-CSRF-TOKEN: ").append(csrf).append("\r\n");
      client
          .cookieHandler()
          .orElseThrow()
          .get(uri(path), Map.of())
          .forEach(
              (header, values) ->
                  headers
                      .append(header)
                      .append(": ")
                      .append(String.join("; ", values))
                      .append("\r\n"));
      socket
          .getOutputStream()
          .write(headers.append("\r\n").toString().getBytes(StandardCharsets.US_ASCII));
      var wire =
          new java.io.BufferedReader(
              new java.io.InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
      String status = wire.readLine();
      if (status != null && status.startsWith("HTTP/1.1 100")) {
        String header;
        do {
          header = wire.readLine();
        } while (header != null && !header.isEmpty());
        status = wire.readLine();
      }
      assertThat(status).startsWith("HTTP/1.1 ");
      return status + "\n" + String.join("\n", wire.lines().toList());
    }
  }

  private void join(UUID campaign, UUID player) {
    jdbc.update(
        """
        INSERT INTO campaign_member (campaign_id,user_id,role,joined_at)
        VALUES (?,?,'PLAYER',now())
        """,
        campaign,
        player);
  }

  private UUID restCharacter(UUID campaign, UUID owner) {
    UUID character = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO player_character (id,campaign_id,owner_id,name,species_key,fighting_style_key,hp_current)
        VALUES (?,?,?,'Rest Hero','srd-5.1:human','srd-5.1:defense',5)
        """,
        character,
        campaign,
        owner);
    for (String ability : List.of("STR", "DEX", "CON", "INT", "WIS", "CHA")) {
      jdbc.update(
          "INSERT INTO pc_ability (player_character_id,ability,score) VALUES (?,?,10)",
          character,
          ability);
    }
    jdbc.update(
        "INSERT INTO pc_class (player_character_id,class_key,level) VALUES (?,'srd-5.1:fighter',1)",
        character);
    jdbc.update(
        """
        INSERT INTO pc_class_level (player_character_id,class_key,class_level,character_level,raw_hit_points)
        VALUES (?,'srd-5.1:fighter',1,1,10)
        """,
        character);
    jdbc.update("INSERT INTO pc_hit_dice (player_character_id,die_size) VALUES (?,10)", character);
    return character;
  }

  private HttpResponse<String> post(HttpClient client, String path, String fields, Envelope key)
      throws Exception {
    String csrf = input(html(client, "/account"), "_csrf");
    String body =
        "actionId="
            + key.actionId()
            + "&expectedVersion="
            + key.expectedVersion()
            + "&_csrf="
            + encode(csrf)
            + (fields.isEmpty() ? "" : "&" + fields);
    return client.send(
        HttpRequest.newBuilder(uri(path))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("Accept", "text/html")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  @Timeout(50)
  void preservesTheActivePlaceThroughQuietCombatAndOffersTheLastPlacePrivately() throws Exception {
    try (var dm = register("placedm");
        var player = register("placeplayer")) {
      UUID owner = userId("placedm");
      UUID viewer = userId("placeplayer");
      UUID campaign = campaigns.create(owner, "Scene continuity").id();
      jdbc.update(
          """
          INSERT INTO campaign_member (campaign_id,user_id,role,joined_at)
          VALUES (?,?,'PLAYER',now())
          """,
          campaign,
          viewer);
      UUID session =
          UUID.fromString(
              play.start(campaign, owner, key(campaign, owner))
                  .data()
                  .path("sessionId")
                  .asString());
      UUID hall =
          scene(
              campaign,
              owner,
              "Private hall title",
              "Private hall note",
              new Presentation("Old Hall", "An echo in the hall."));
      UUID vault = scene(campaign, owner, "Private vault title", "Private vault note", null);
      String base = "/campaigns/" + campaign;
      String table = base + "/table";
      play.activateScene(campaign, owner, key(campaign, owner), hall);
      assertThat(html(player, table))
          .contains("Old Hall", "An echo in the hall.")
          .doesNotContain("Private hall");
      String previewPath = base + "/scenes?previewSceneId=" + vault;
      var beforePreview = commands.readClock(campaign, owner);
      try (var browsing = body(connect(player, base + "/events"))) {
        assertThat(event(browsing)).contains("event:state");
        assertThat(html(dm, previewPath)).contains("Private vault title", "Private vault note");
        assertThat(
                player.send(get(previewPath), HttpResponse.BodyHandlers.discarding()).statusCode())
            .isEqualTo(403);
        assertThat(commands.readClock(campaign, owner)).isEqualTo(beforePreview);
        streams.heartbeat();
        assertThat(frame(browsing)).startsWith(":heartbeat");

        UUID encounter = UUID.randomUUID();
        encounters.create(campaign, encounter, "Private encounter name", false, null);
        UUID wolf = UUID.randomUUID();
        UUID goblin = UUID.randomUUID();
        addMonster(encounter, wolf, "srd-5.1:wolf", 1, CombatHealth.of(11, 11, 0), 1);
        addMonster(encounter, goblin, "srd-5.1:goblin", 2, CombatHealth.of(7, 7, 0), 1);
        var started =
            combat.start(
                campaign, encounter, owner, new Envelope(commands.newActionId(), 0), Set.of());
        String activity = nextCampaignChange(browsing);
        assertThat(activity).doesNotContain("Private encounter name", "rounds", "version");
        assertThat(
                jdbc.queryForObject(
                    "SELECT scene_id FROM encounter WHERE id = ?", UUID.class, encounter))
            .isEqualTo(hall);
        assertThatThrownBy(() -> play.activateScene(campaign, owner, key(campaign, owner), vault))
            .isInstanceOfSatisfying(
                CampaignException.class,
                error ->
                    assertThat(error.code()).isEqualTo(CampaignException.Code.ENCOUNTER_ACTIVE));
        var current = encounters.find(campaign, encounter, false).orElseThrow();
        if (current.phase() == Phase.INITIATIVE) {
          started =
              combat.ties(
                  campaign,
                  encounter,
                  owner,
                  new Envelope(commands.newActionId(), started.version()),
                  new Encounters.Tie(List.of(wolf, goblin), false));
        }
        UUID surviving = restCharacter(campaign, viewer);
        UUID token = UUID.randomUUID();
        encounters.add(
            encounter,
            new Entry(
                token, surviving, null, 3, 25, null, Tactics.initial(1, false, List.of()), null));
        var timed =
            new ConditionInstance(
                "srd-5.1:poisoned",
                UUID.randomUUID(),
                ConditionInstance.End.turn(DurationKind.ROUNDS, current.round() + 2L, token));
        characters.setConditionEffects(surviving, List.of(timed));
        combat.finish(
            campaign, encounter, owner, new Envelope(commands.newActionId(), started.version()));
        assertThat(characters.combatMetadata(surviving).effects())
            .singleElement()
            .satisfies(
                effect -> assertThat(effect.end()).isEqualTo(ConditionInstance.End.clock(12)));
        assertThat(
                jdbc.queryForObject(
                    "SELECT hp_current FROM player_character WHERE id = ?",
                    Integer.class,
                    surviving))
            .isEqualTo(5);
        assertThat(html(dm, base + "/encounters/" + encounter))
            .contains("Encounter summary", "Back to table");
        assertThat(nextCampaignChange(browsing)).doesNotContain("fallen", "recap", "version");
        assertThat(html(player, table))
            .contains("Old Hall", "No encounter is running.")
            .doesNotContain("Private encounter name", "Turn order");
      }

      play.transition(campaign, owner, key(campaign, owner), session, Transition.END);
      play.start(campaign, owner, key(campaign, owner));
      assertThat(html(dm, table)).contains("Review last place Private hall title");
      assertThat(html(player, table))
          .doesNotContain("Old Hall", "Private hall title", "Review last place");
      play.activateScene(campaign, owner, key(campaign, owner), hall);
      assertThat(html(player, table)).contains("Old Hall");
      assertThat(commands.readClock(campaign, owner).gameSeconds()).isZero();
      play.activateScene(campaign, owner, key(campaign, owner), vault);
      var travel = key(campaign, owner);
      play.advance(campaign, owner, travel, 1, CampaignPlay.ClockUnit.MINUTES);
      play.advance(campaign, owner, travel, 1, CampaignPlay.ClockUnit.MINUTES);
      play.activateScene(campaign, owner, key(campaign, owner), hall);
      assertThat(commands.readClock(campaign, owner).gameSeconds()).isEqualTo(60);
      assertThat(html(player, table)).contains("Old Hall").doesNotContain("Private vault");
    }
  }

  private String nextCampaignChange(BufferedReader reader) throws Exception {
    for (int i = 0; i < 8; i++) {
      String next = event(reader);
      if (next.contains("\"scope\":\"campaign\"")) return next;
    }
    throw new AssertionError("Campaign activity did not reach the player");
  }

  private UUID scene(
      UUID campaign, UUID owner, String title, String note, Presentation presentation) {
    var saved =
        play.saveScene(
            campaign,
            owner,
            key(campaign, owner),
            null,
            new SceneInput(title, note, Light.BRIGHT),
            false,
            presentation);
    return UUID.fromString(saved.data().path("sceneId").asString());
  }

  private Envelope key(UUID campaign, UUID actor) {
    return new Envelope(commands.newActionId(), commands.readClock(campaign, actor).version());
  }

  private void addMonster(
      UUID encounter, UUID id, String key, int order, CombatHealth health, int firstRound) {
    encounters.add(
        encounter,
        new Entry(
            id,
            null,
            key,
            order,
            18 - order,
            null,
            Tactics.initial(firstRound, false, List.of()),
            new Vitals(health, null, Set.of())));
  }

  private String html(HttpClient client, String path) throws Exception {
    var response = client.send(get(path), HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(200);
    return response.body();
  }

  private void write(UUID campaign, UUID owner, List<Event> events) {
    commands.run(
        campaign,
        owner,
        new Envelope(commands.newActionId(), commands.readClock(campaign, owner).version()),
        Kind.SETTING_DECIDE,
        Map.of(),
        clock ->
            new Change(
                clock.gameSeconds(), null, Audience.DM, Map.of(), Map.of(), Map.of(), events));
  }

  private HttpClient register(String username) throws Exception {
    if (!registration.tryFirstAccount(username, null, PASSWORD)) {
      registration.registerInvited(username, null, PASSWORD);
    }
    return login(username);
  }

  private HttpClient login(String username) throws Exception {
    var client =
        HttpClient.newBuilder()
            .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    var form = client.send(get("/login"), HttpResponse.BodyHandlers.ofString());
    String payload =
        "username="
            + username
            + "&password="
            + encode(PASSWORD)
            + "&_csrf="
            + encode(input(form.body(), "_csrf"));
    var created =
        client.send(
            HttpRequest.newBuilder(uri("/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(payload))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(created.statusCode()).isEqualTo(303);
    return client;
  }

  private UUID userId(String username) {
    return jdbc.queryForObject("SELECT id FROM app_user WHERE username = ?", UUID.class, username);
  }

  private HttpResponse<InputStream> connect(HttpClient client, String path) throws Exception {
    return client.send(
        HttpRequest.newBuilder(uri(path))
            .timeout(Duration.ofSeconds(5))
            .header("Accept", "text/event-stream")
            .GET()
            .build(),
        HttpResponse.BodyHandlers.ofInputStream());
  }

  private HttpRequest get(String path) {
    return HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(5)).GET().build();
  }

  private URI uri(String path) {
    return URI.create("http://127.0.0.1:" + port + path);
  }

  private static BufferedReader body(HttpResponse<InputStream> response) {
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Content-Type"))
        .hasValueSatisfying(value -> assertThat(value).startsWith("text/event-stream"));
    return new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8));
  }

  private static String event(BufferedReader reader) throws Exception {
    String frame;
    do {
      frame = frame(reader);
    } while (frame.startsWith(":"));
    return frame;
  }

  private static String frame(BufferedReader reader) throws Exception {
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var pending =
          executor.submit(
              () -> {
                var frame = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null && !line.isEmpty()) {
                  frame.append(line).append('\n');
                }
                return frame.toString();
              });
      try {
        return pending.get(5, TimeUnit.SECONDS);
      } finally {
        pending.cancel(true);
      }
    }
  }

  private static String input(String body, String name) {
    var tags = Pattern.compile("<input\\b[^>]*>").matcher(body);
    while (tags.find()) {
      if (tags.group().contains("name=\"" + name + "\"")) {
        var value = Pattern.compile("value=\"([^\"]+)\"").matcher(tags.group());
        if (value.find()) return value.group(1);
      }
    }
    throw new AssertionError("Form input is missing: " + name);
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }
}
