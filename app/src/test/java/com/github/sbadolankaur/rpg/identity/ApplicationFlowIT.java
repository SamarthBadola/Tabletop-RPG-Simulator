package com.github.sbadolankaur.rpg.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import com.github.sbadolankaur.rpg.RpgApplication;
import com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.ClockUnit;
import com.github.sbadolankaur.rpg.content.BundledPacksFixture;
import com.github.sbadolankaur.rpg.content.ContentPack;
import com.github.sbadolankaur.rpg.content.ContentPacks;
import com.github.sbadolankaur.rpg.content.ContentPacks.UpgradeReview;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.AnswerKind;
import com.github.sbadolankaur.rpg.encounter.application.EncounterCommands.ReactionAnswer;
import com.github.sbadolankaur.rpg.encounter.application.EncounterDice;
import com.github.sbadolankaur.rpg.encounter.application.SpellDamageFixture;
import com.github.sbadolankaur.rpg.identity.web.RegistrationForm;
import com.github.sbadolankaur.rpg.platform.ServerIds;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

@Testcontainers
@SpringBootTest(classes = RpgApplication.class, properties = "app.jdbc-sessions=false")
@AutoConfigureMockMvc(print = org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint.NONE)
class ApplicationFlowIT {
  private static final String PASSWORD = "Walking-Skeleton-Pass-27!";
  private static final String INSTANCE_KEY =
      HexFormat.of().formatHex(new SecureRandom().generateSeed(32));

  @Container
  static final PostgreSQLContainer POSTGRES =
      new PostgreSQLContainer(DockerImageName.parse("postgres:16.15"))
          .withDatabaseName("rpg")
          .withUsername("rpg")
          .withPassword("test-container-password");

  @DynamicPropertySource
  static void databaseProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("app.instance-key", () -> INSTANCE_KEY);
    registry.add("app.asset-dir", () -> ASSETS.toString());
  }

  private static final java.nio.file.Path ASSETS = temporaryAssetDirectory();

  private static java.nio.file.Path temporaryAssetDirectory() {
    try {
      return java.nio.file.Files.createTempDirectory("rpg-assets");
    } catch (java.io.IOException failure) {
      throw new java.io.UncheckedIOException(failure);
    }
  }

  @Autowired private MockMvc mockMvc;
  @Autowired private com.github.sbadolankaur.rpg.campaign.application.Invites invites;
  @Autowired private com.github.sbadolankaur.rpg.campaign.application.CampaignAmbience ambience;

  @Autowired private EncounterCommands combatCommands;

  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private com.github.sbadolankaur.rpg.identity.persistence.AppUserRepository users;

  @Autowired private com.github.sbadolankaur.rpg.rest.application.CampaignRests campaignRests;

  @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
  private com.github.sbadolankaur.rpg.campaign.persistence.CommandStore commandStore;

  @Autowired private PasswordEncoder passwordEncoder;

  @Autowired private ContentPacks contentPacks;
  @Autowired private com.github.sbadolankaur.rpg.campaign.persistence.ReactionStore reactions;

  @Autowired private com.github.sbadolankaur.rpg.content.PackLoader packLoader;
  @Autowired private com.github.sbadolankaur.rpg.campaign.application.CampaignPlay play;
  @Autowired private com.github.sbadolankaur.rpg.campaign.application.CampaignImports imports;
  @Autowired private com.github.sbadolankaur.rpg.encounter.application.Encounters encounters;

  @org.springframework.test.context.bean.override.mockito.MockitoBean
  private com.github.sbadolankaur.rpg.encounter.application.EncounterDice combatDice;

  @Autowired private com.github.sbadolankaur.rpg.campaign.application.Campaigns campaigns;
  @Autowired private com.github.sbadolankaur.rpg.campaign.application.CampaignCommands commands;
  @Autowired private com.github.sbadolankaur.rpg.campaign.application.CampaignSettings settings;

  @org.junit.jupiter.api.AfterEach
  void removeTemporaryCampaignPacks() {
    jdbcTemplate.update(
        """
        DELETE FROM campaign_checkpoint WHERE (campaign_id, id) IN (
          SELECT cp.campaign_id, cp.checkpoint_id FROM campaign_checkpoint_pack cp
          JOIN content_pack p ON p.id = cp.pack_id
          WHERE p.pack_key = 'srd-5.1' AND p.version IN ('99.8.0','99.10.0','99.14.0')
        )
        """);
    jdbcTemplate.update(
        """
        DELETE FROM campaign_pack WHERE pack_id IN (
            SELECT id FROM content_pack WHERE pack_key = 'srd-5.1' AND version IN ('99.8.0','99.10.0','99.14.0'))
        """);
    jdbcTemplate.update(
        "DELETE FROM content_pack WHERE pack_key = 'srd-5.1' AND version IN ('99.8.0','99.10.0','99.14.0')");
  }

  @BeforeEach
  void resetRegistrationState() {
    jdbcTemplate.update("DELETE FROM form_token");
    jdbcTemplate.update("DELETE FROM campaign");
    // Pack deletion cascades to its immutable definitions and dependency rows.
    int removed;
    do {
      removed =
          jdbcTemplate.update(
              """
          DELETE FROM content_pack p WHERE p.loaded_by IS NOT NULL
            AND NOT EXISTS (
              SELECT 1 FROM content_pack_dependency d WHERE d.dependency_id = p.id
            )
          """);
    } while (removed != 0);
    jdbcTemplate.update("DELETE FROM app_user");
    jdbcTemplate.update("UPDATE instance_state SET initialized = FALSE WHERE id = 1");
  }

  @Test
  void campaignLogAndContentReferenceGiveEachAudienceOnlyItsOwnView() throws Exception {
    UUID dm = characterAccount("audit-keeper", true);
    UUID player = characterAccount("audit-player", false);
    UUID campaign = campaigns.create(dm, "Audit table").id();
    joinFixture(campaign, player);
    String base = "/campaigns/" + campaign;

    play.start(campaign, dm, combatCampaignEnvelope(campaign, dm));
    play.advance(
        campaign,
        dm,
        combatCampaignEnvelope(campaign, dm),
        1,
        com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.ClockUnit.MINUTES);
    long newest =
        jdbcTemplate.queryForObject(
            "SELECT max(log_sequence) FROM campaign_event WHERE campaign_id = ?",
            Long.class,
            campaign);
    mockMvc
        .perform(get(base + "/log").with(user("audit-keeper")).param("limit", "1"))
        .andExpect(status().isOk())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("data-event=\"ClockAdvanced\"")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Older events")));
    mockMvc
        .perform(
            get(base + "/log").with(user("audit-keeper")).param("before", Long.toString(newest)))
        .andExpect(status().isOk())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("data-event=\"SessionStarted\"")))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("data-event=\"ClockAdvanced\""))));
    mockMvc
        .perform(get(base + "/log").with(user("audit-player")))
        .andExpect(status().isForbidden());

    mockMvc
        .perform(
            get(base + "/content/spells")
                .with(user("audit-player"))
                .param("q", "Fireball")
                .param("level", "3"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("1 results")));
    mockMvc
        .perform(get(base + "/content/spells/srd-5.1:fireball").with(user("audit-player")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.containsString("System Reference Document 5.1")));
    mockMvc
        .perform(get(base + "/content/monsters/srd-5.1:goblin").with(user("audit-player")))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get(base + "/content/monsters/srd-5.1:goblin").with(user("audit-keeper")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Armor class")));

    UUID pack =
        jdbcTemplate.queryForObject(
            "SELECT pack_id FROM campaign_pack WHERE campaign_id = ?", UUID.class, campaign);
    mockMvc
        .perform(
            get(base + "/packs/" + pack).with(user("audit-keeper")).header("HX-Request", "true"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"pack-detail\"")));
    for (String action : List.of("enable", "disable", "delete")) {
      mockMvc
          .perform(
              post(base + "/packs/" + pack + "/reviews")
                  .with(user("audit-keeper"))
                  .with(csrf())
                  .param("action", action))
          .andExpect(status().isOk())
          .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"pack-review\"")));
      mockMvc
          .perform(
              post(base + "/packs/" + pack + "/reviews")
                  .with(user("audit-player"))
                  .with(csrf())
                  .param("action", action))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void shortAndLongRestsPersistOnceAndReadEachHitDieMethodOnlyForHealing() throws Exception {
    UUID dm = characterAccount("rest-dm", true);
    UUID player = characterAccount("rest-player", false);
    UUID campaign = campaigns.create(dm, "Rest table").id();
    joinFixture(campaign, player);
    String base = "/campaigns/" + campaign;
    String rests = base + "/rests";
    UUID fighter = createCombatFighter(base + "/characters", campaign, player, "rest-player");
    jdbcTemplate.update("UPDATE player_character SET hp_current = 1 WHERE id = ?", fighter);
    jdbcTemplate.update(
        "UPDATE pc_resource SET used = 1 WHERE player_character_id = ? AND resource_key = ?",
        fighter,
        "srd-5.1:second-wind-uses");
    play.start(campaign, dm, combatCampaignEnvelope(campaign, dm));
    settings.decide(campaign, dm, combatCampaignEnvelope(campaign, dm), "hitDiceMethod", "FIXED");
    mockMvc.perform(get(rests + "/new").with(user("rest-dm"))).andExpect(status().isOk());
    mockMvc
        .perform(get(rests + "/new").with(user("rest-player")))
        .andExpect(status().isForbidden());
    long before = commands.readClock(campaign, dm).version();
    String spend = "spendCount[" + fighter + "]";
    mockMvc
        .perform(
            post(rests + "/previews")
                .with(user("rest-dm"))
                .with(csrf())
                .param("kind", "short")
                .param("durationMinutes", "60")
                .param("participantIds", fighter.toString())
                .param(spend, "1"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("1 Hit Dice available")));
    assertThat(commands.readClock(campaign, dm).version()).isEqualTo(before);
    var action = commands.newActionId();
    for (int attempt = 0; attempt < 2; attempt++) {
      mockMvc
          .perform(
              post(rests)
                  .with(user("rest-dm"))
                  .with(csrf())
                  .param("kind", "short")
                  .param("durationMinutes", "60")
                  .param("participantIds", fighter.toString())
                  .param(spend, "1")
                  .param("expectedVersion", String.valueOf(before))
                  .param("actionId", action.toString()))
          .andExpect(status().isOk())
          .andExpect(content().string(org.hamcrest.Matchers.containsString("HitDieSpent")));
    }
    mockMvc
        .perform(
            post(rests)
                .with(user("rest-dm"))
                .with(csrf())
                .accept("application/problem+json")
                .param("kind", "short")
                .param("durationMinutes", "61")
                .param("participantIds", fighter.toString())
                .param(spend, "1")
                .param("expectedVersion", String.valueOf(before))
                .param("actionId", action.toString()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_CONFLICT"));
    assertThat(commands.readClock(campaign, dm).gameSeconds()).isEqualTo(3600);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, fighter))
        .isEqualTo(10);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT used FROM pc_resource WHERE player_character_id = ? AND resource_key = 'srd-5.1:second-wind-uses'",
                Integer.class,
                fighter))
        .isZero();
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT type FROM campaign_event WHERE action_id = ? ORDER BY seq",
                String.class,
                action))
        .containsExactly(
            "RestStarted",
            "ClockAdvanced",
            "HitDieSpent",
            "HpRegained",
            "ResourceRecharged",
            "RestCompleted");
    org.mockito.Mockito.verifyNoInteractions(combatDice);

    jdbcTemplate.update(
        "UPDATE player_character SET exhaustion = 1, hp_temp = 5 WHERE id = ?", fighter);
    mockMvc
        .perform(
            post(rests + "/previews")
                .with(user("rest-dm"))
                .with(csrf())
                .param("kind", "long")
                .param("durationMinutes", "480")
                .param("participantIds", fighter.toString()))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.containsString("Recover up to 1 spent Hit Dice")));
    mockMvc
        .perform(
            action(rests, "rest-dm", campaign, dm)
                .param("kind", "long")
                .param("durationMinutes", "480")
                .param("participantIds", fighter.toString())
                .param("ateAndDrank[" + fighter + "]", "no"))
        .andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT hp_current, hp_temp, exhaustion, last_long_rest_end_seconds FROM player_character WHERE id = ?",
                fighter))
        .containsEntry("hp_current", 13L)
        .containsEntry("hp_temp", 0L)
        .containsEntry("exhaustion", 1L)
        .containsEntry("last_long_rest_end_seconds", 32400L);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT spent FROM pc_hit_dice WHERE player_character_id = ?",
                Integer.class,
                fighter))
        .isZero();
    mockMvc
        .perform(
            action(rests, "rest-dm", campaign, dm)
                .accept("application/problem+json")
                .param("kind", "long")
                .param("durationMinutes", "480")
                .param("participantIds", fighter.toString()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("confirmWarnings"));
    assertThat(commands.readClock(campaign, dm).gameSeconds()).isEqualTo(32400);
    mockMvc
        .perform(
            action(rests, "rest-dm", campaign, dm)
                .param("kind", "long")
                .param("durationMinutes", "480")
                .param("participantIds", fighter.toString())
                .param("confirmWarnings", "true"))
        .andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT last_long_rest_end_seconds FROM player_character WHERE id = ?",
                Long.class,
                fighter))
        .isEqualTo(32400);
    mockMvc
        .perform(get(base).with(user("rest-player")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("long_rest_no_benefit"))));
  }

  @Test
  void seededShortRestsProduceTheSameOrderedAudit() throws Exception {
    UUID dm = characterAccount("rest-replay", true);
    var logs = new java.util.ArrayList<java.util.List<String>>();
    for (int attempt = 0; attempt < 2; attempt++) {
      UUID campaign = campaigns.create(dm, "Seeded table " + attempt).id();
      String base = "/campaigns/" + campaign;
      UUID fighter = createCombatFighter(base + "/characters", campaign, dm, "rest-replay");
      jdbcTemplate.update("UPDATE player_character SET hp_current = 1 WHERE id = ?", fighter);
      play.start(campaign, dm, combatCampaignEnvelope(campaign, dm));
      settings.decide(
          campaign, dm, combatCampaignEnvelope(campaign, dm), "hitDiceMethod", "ROLLED");

      var random = new java.util.SplittableRandom(105);
      org.mockito.Mockito.doAnswer(call -> random.nextInt(call.getArgument(0, Integer.class)))
          .when(combatDice)
          .nextInt(org.mockito.ArgumentMatchers.anyInt());
      var envelope = combatCampaignEnvelope(campaign, dm);
      mockMvc
          .perform(
              post(base + "/rests")
                  .with(user("rest-replay"))
                  .with(csrf())
                  .param("kind", "short")
                  .param("durationMinutes", "60")
                  .param("participantIds", fighter.toString())
                  .param("spendCount[" + fighter + "]", "1")
                  .param("expectedVersion", String.valueOf(envelope.expectedVersion()))
                  .param("actionId", envelope.actionId().toString()))
          .andExpect(status().isOk());
      logs.add(
          jdbcTemplate.queryForList(
              """
          SELECT jsonb_build_array(type, game_time_seconds, audience, payload - 'characterId')::text
          FROM campaign_event WHERE action_id = ? ORDER BY seq
          """,
              String.class,
              envelope.actionId()));
    }
    assertThat(logs.getFirst())
        .hasSize(5)
        .anyMatch(event -> event.contains("HitDieSpent") && event.contains("rolled"));
    assertThat(logs.getLast()).containsExactlyElementsOf(logs.getFirst());
  }

  @Test
  void restTransactionRollsBackAndConcurrentSubmissionsCheckTheVersion() throws Exception {
    UUID dm = characterAccount("rest-tx", true);
    UUID campaign = campaigns.create(dm, "Rest transaction").id();
    String base = "/campaigns/" + campaign;
    UUID fighter = createCombatFighter(base + "/characters", campaign, dm, "rest-tx");
    jdbcTemplate.update("UPDATE player_character SET hp_current = 1 WHERE id = ?", fighter);
    play.start(campaign, dm, combatCampaignEnvelope(campaign, dm));
    settings.decide(campaign, dm, combatCampaignEnvelope(campaign, dm), "hitDiceMethod", "FIXED");
    var input =
        new com.github.sbadolankaur.rpg.rest.application.RestInput(
            com.github.sbadolankaur.rpg.engine.rest.RestResolver.Kind.SHORT,
            60,
            java.util.List.of(fighter),
            java.util.Map.of(fighter, 1),
            java.util.Map.of(),
            false,
            java.util.Map.of(),
            java.util.Map.of(),
            java.util.Map.of(),
            java.util.List.of(),
            java.util.List.of(),
            java.util.Map.of());
    var envelope = combatCampaignEnvelope(campaign, dm);
    long nextVersion = envelope.expectedVersion() + 1;
    org.mockito.Mockito.doAnswer(
            call -> {
              call.callRealMethod();
              throw new IllegalStateException("After the clock write");
            })
        .when(commandStore)
        .updateClock(campaign, 0, 3600, nextVersion);
    assertThatThrownBy(() -> campaignRests.submit(campaign, dm, envelope, input, false))
        .hasRootCauseInstanceOf(IllegalStateException.class)
        .hasRootCauseMessage("After the clock write");
    assertThat(commands.readClock(campaign, dm).gameSeconds()).isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign_event WHERE action_id = ?",
                Integer.class,
                envelope.actionId()))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign_action WHERE action_id = ?",
                Integer.class,
                envelope.actionId()))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, fighter))
        .isOne();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT spent FROM pc_hit_dice WHERE player_character_id = ?",
                Integer.class,
                fighter))
        .isZero();
    org.mockito.Mockito.doCallRealMethod()
        .when(commandStore)
        .updateClock(campaign, 0, 3600, nextVersion);

    try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
      var barrier = new java.util.concurrent.CyclicBarrier(2);
      java.util.concurrent.Callable<String> submit =
          () -> {
            var attempt = combatCampaignEnvelope(campaign, dm);
            barrier.await(10, java.util.concurrent.TimeUnit.SECONDS);
            try {
              campaignRests.submit(campaign, dm, attempt, input, false);
              return "complete";
            } catch (com.github.sbadolankaur.rpg.campaign.application.CampaignException failure) {
              return failure.code().name();
            }
          };
      var first = pool.submit(submit);
      var second = pool.submit(submit);
      assertThat(java.util.List.of(first.get(), second.get()))
          .containsExactlyInAnyOrder("complete", "CAMPAIGN_VERSION_CONFLICT");
    }
    assertThat(commands.readClock(campaign, dm).gameSeconds()).isEqualTo(3600);
  }

  @Test
  void resumeReadsTheSameMidEncounterStateFromPostgresAfterRestart() throws Exception {
    var bout = combatFixture(false);
    mockMvc
        .perform(
            action(
                    "/campaigns/" + bout.campaign() + "/rests",
                    "combat-dm",
                    bout.campaign(),
                    bout.dm())
                .param("kind", "long")
                .param("durationMinutes", "480")
                .param("participantIds", bout.left().toString()))
        .andExpect(status().isOk());
    org.mockito.Mockito.when(combatDice.nextInt(20)).thenReturn(18, 8);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            conditionCorrection(
                    bout, bout.first(), "srd-5.1:blinded", bout.second(), "add-condition")
                .param("durationKind", "clock")
                .param("durationAmount", "600"))
        .andExpect(status().isSeeOther());
    String persistedEffect = conditionEffects(bout.left());
    assertThat(persistedEffect).contains("creationOrder", "\"seconds\": 29400");
    var before = encounters.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 10);
    var paused = play.workspace(bout.campaign(), bout.dm());
    UUID sessionId = paused.session().id();
    play.transition(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        sessionId,
        com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.Transition.PAUSE);
    try (var restarted = restartWithDice(new EncounterDice())) {
      var resumedPlay =
          restarted.getBean(com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.class);
      var resumedCommands =
          restarted.getBean(
              com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.class);
      var resumedEncounters =
          restarted.getBean(com.github.sbadolankaur.rpg.encounter.application.Encounters.class);
      assertThat(resumedPlay.workspace(bout.campaign(), bout.dm()).session().state().name())
          .isEqualTo("PAUSED");
      var envelope =
          new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
              resumedCommands.newActionId(),
              resumedCommands.readClock(bout.campaign(), bout.dm()).version());
      resumedPlay.transition(
          bout.campaign(),
          bout.dm(),
          envelope,
          sessionId,
          com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.Transition.RESUME);
      var after = resumedEncounters.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 10);
      assertThat(after.table()).isEqualTo(before.table());
      assertThat(after.combatants()).isEqualTo(before.combatants());
      assertThat(conditionEffects(bout.left())).isEqualTo(persistedEffect);
      assertThat(resumedPlay.workspace(bout.campaign(), bout.dm()).recap())
          .isEqualTo(paused.recap());
      assertThat(resumedCommands.readClock(bout.campaign(), bout.dm()).gameSeconds())
          .isEqualTo(28800);
      assertThat(
              restarted
                  .getBean(com.github.sbadolankaur.rpg.character.persistence.CharacterStore.class)
                  .lastLongRest(bout.left()))
          .isEqualTo(28800);
    }
  }

  @Test
  void restsExpireEqualDeadlinesInPersistedCreationOrderBeforeDawn() throws Exception {
    var bout = combatFixture(false);
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "dawnTime",
        "08:05");
    UUID right =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    org.mockito.Mockito.when(combatDice.nextInt(20)).thenReturn(18, 8);
    submitBout(bout, "/start");
    for (UUID target : java.util.List.of(bout.second(), bout.first())) {
      mockMvc
          .perform(
              conditionCorrection(bout, target, "srd-5.1:blinded", target, "add-condition")
                  .param("durationKind", "clock")
                  .param("durationAmount", "360"))
          .andExpect(status().isSeeOther());
    }
    submitBout(bout, "/end");
    var json = tools.jackson.databind.json.JsonMapper.builder().build();
    long rightOrder = json.readTree(conditionEffects(right)).get(0).path("creationOrder").asLong();
    long leftOrder =
        json.readTree(conditionEffects(bout.left())).get(0).path("creationOrder").asLong();
    assertThat(rightOrder).isPositive().isLessThan(leftOrder);

    var envelope = combatCampaignEnvelope(bout.campaign(), bout.dm());
    mockMvc
        .perform(
            post("/campaigns/" + bout.campaign() + "/rests")
                .with(user("combat-dm"))
                .with(csrf())
                .param("kind", "short")
                .param("durationMinutes", "60")
                .param("participantIds", bout.left().toString())
                .param("expectedVersion", String.valueOf(envelope.expectedVersion()))
                .param("actionId", envelope.actionId().toString()))
        .andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT type || COALESCE(':' || (payload ->> 'characterId'), '')
        FROM campaign_event WHERE action_id = ? ORDER BY seq
        """,
                String.class,
                envelope.actionId()))
        .containsExactly(
            "RestStarted",
            "ClockAdvanced",
            "EffectExpired:" + right,
            "EffectExpired:" + bout.left(),
            "DawnReached",
            "RestCompleted");
    assertThat(conditionEffects(right)).isEqualTo("[]");
    assertThat(conditionEffects(bout.left())).isEqualTo("[]");
  }

  @Test
  void rolledMonsterHitPointsAreIndependentAuditedAndIdempotent() throws Exception {
    var bout = combatFixture(true);
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "monsterHp",
        "ROLLED");
    forceCombatDice(1, 6);
    var add =
        combatAction(bout.url() + "/combatants", bout.id())
            .param("monsterKey", "step7-test:training-creature")
            .param("count", "2");
    mockMvc.perform(add).andExpect(status().isSeeOther());
    mockMvc.perform(add).andExpect(status().isSeeOther());

    var fight = encounters.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50);
    assertThat(
            fight.combatants().stream()
                .filter(creature -> creature.name().startsWith("Training creature"))
                .map(creature -> creature.health().maximum()))
        .containsExactlyInAnyOrder(1, 6);
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->'roll'->>'total')::integer FROM combat_event
        WHERE encounter_id = ? AND type = 'DiceRolled' AND payload->>'purpose' = 'Monster hit points'
        ORDER BY seq
        """,
                Integer.class,
                bout.id()))
        .containsExactly(1, 6);
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(2)).nextInt(8);
  }

  @Test
  void averageMonsterHitPointsDoNotRollDice() throws Exception {
    var bout = combatFixture(true);
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("monsterKey", "step7-test:training-creature"))
        .andExpect(status().isSeeOther());
    var fight = encounters.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50);
    assertThat(
            fight.combatants().stream()
                .filter(creature -> creature.name().startsWith("Training creature"))
                .map(creature -> creature.health().maximum()))
        .containsExactly(4);
    org.mockito.Mockito.verifyNoInteractions(combatDice);
  }

  @Test
  void aLairOptionLosesInitiativeTiesAndUsesItsSaveAndEffectsOncePerRound() throws Exception {
    var bout = combatFixture(true, true);
    UUID source = addLairMonster(bout, "step7-test:lair-sentinel");
    forceCombatDice(18, 12, 8, 1, 4, 1, 4);
    submitBout(bout, "/start");
    var first = lairView(bout);
    assertThat(first.table().acting()).isEqualTo(bout.first());
    assertThat(first.lairOrderIndex()).isEqualTo(1);
    mockMvc
        .perform(get(bout.url()).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("id=\"lair-order-entry\"")));
    assertThat(
            first.combatants().stream()
                .filter(row -> row.id().equals(bout.first()))
                .findFirst()
                .orElseThrow()
                .initiative())
        .isEqualTo(20);
    mockMvc
        .perform(lairUse(bout, source, "Tremor").accept("application/problem+json"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("NOT_YOUR_TURN"));
    endFixtureTurn(bout);
    var lair = lairView(bout);
    assertThat(lair.table().lairTurn()).isTrue();
    assertThat(lair.combatants()).hasSize(3);
    assertThat(lair.lairSources()).hasSize(1);
    mockMvc
        .perform(lairUse(bout, source, "Absent").accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("optionName"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));

    int beforeHp = fighterHp(bout.left());
    var use = lairUse(bout, source, "Tremor");
    mockMvc.perform(use).andExpect(status().isSeeOther());
    mockMvc.perform(use).andExpect(status().isSeeOther());
    assertThat(fighterHp(bout.left())).isEqualTo(beforeHp - 4);
    assertThat(lairView(bout).table().budget()).isEqualTo(lair.table().budget());
    mockMvc.perform(lairUse(bout, source, "Rumble")).andExpect(status().isUnprocessableContent());
    try (var restarted = restartWithDice(org.mockito.Mockito.mock(EncounterDice.class))) {
      var service =
          restarted.getBean(com.github.sbadolankaur.rpg.encounter.application.Encounters.class);
      var useFromRestart =
          new com.github.sbadolankaur.rpg.encounter.application.MonsterLairs.Use(
              source, "Rumble", List.of(bout.first()));
      var envelope =
          new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
              commands.newActionId(), lairView(bout).table().version());
      assertThatThrownBy(
              () ->
                  service.lairAction(
                      bout.campaign(), bout.id(), bout.dm(), envelope, useFromRestart))
          .isInstanceOfSatisfying(
              com.github.sbadolankaur.rpg.campaign.application.CampaignException.class,
              failure -> assertThat(failure.ruleRefusal()).isTrue());
    }
    advanceToNextLair(bout);
    mockMvc.perform(lairUse(bout, source, "Tremor")).andExpect(status().isUnprocessableContent());
    advanceToNextLair(bout);
    mockMvc.perform(lairUse(bout, source, "Tremor")).andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT round FROM combat_event WHERE encounter_id = ? AND type = 'lair_action_used' ORDER BY seq",
                Integer.class,
                bout.id()))
        .containsExactly(1, 3);
    assertThat(fighterHp(bout.left())).isEqualTo(beforeHp - 8);
  }

  @Test
  void textOnlyLairsOfferOneManualTurn() throws Exception {
    var bout = combatFixture(true, true);
    UUID source = addLairMonster(bout, "step7-test:text-lair-sentinel");
    forceCombatDice(18, 12, 8);
    submitBout(bout, "/start");
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().lairTurn()).isTrue();
    assertThat(lairView(bout).lairSources().getFirst().options()).isEmpty();
    mockMvc
        .perform(get(bout.url()).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.containsString(
                        "Resolve this by hand, then end the LAIR turn.")));
    mockMvc
        .perform(lairUse(bout, source, "Tremor").accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("creatureId"));
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().acting()).isEqualTo(bout.second());
  }

  @Test
  void anEncounterOutsideALairHasNoLairTurn() throws Exception {
    var bout = combatFixture(true);
    addLairMonster(bout, "step7-test:lair-sentinel");
    forceCombatDice(18, 12, 8);
    submitBout(bout, "/start");
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().acting()).isEqualTo(bout.second());
    assertThat(lairView(bout).table().lairTurn()).isFalse();
  }

  @Test
  void aSurprisedLairSourceWaitsUntilItsFirstTurnEnds() throws Exception {
    var bout = combatFixture(true, true);
    UUID source = addLairMonster(bout, "step7-test:lair-sentinel");
    forceCombatDice(18, 12, 8);
    mockMvc
        .perform(
            combatAction(bout.url() + "/start", bout.id()).param("surprisedIds", source.toString()))
        .andExpect(status().isSeeOther());
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().acting()).isEqualTo(bout.second());
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().acting()).isEqualTo(source);
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().acting()).isEqualTo(bout.first());
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().lairTurn()).isTrue();
  }

  @Test
  void aDeadLairSourceLeavesNoLairTurn() throws Exception {
    var bout = combatFixture(true, true);
    UUID source = addLairMonster(bout, "step7-test:lair-sentinel");
    forceCombatDice(18, 12, 8, 20);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatCorrection(bout.url(), bout.id(), source, 1, "players", "Prepare lethal hit"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatStrike(
                bout.url(),
                commands.newActionId(),
                combatVersion(bout.id()),
                bout.first(),
                source,
                "unarmed"))
        .andExpect(status().isOk());
    assertThat(lairView(bout).lairSources()).isEmpty();
    assertThat(lairView(bout).lairOrderIndex()).isEqualTo(-1);
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().acting()).isEqualTo(bout.second());
  }

  private UUID addLairMonster(CombatFixture bout, String key) throws Exception {
    mockMvc
        .perform(combatAction(bout.url() + "/combatants", bout.id()).param("monsterKey", key))
        .andExpect(status().isSeeOther());
    return jdbcTemplate.queryForObject(
        "SELECT id FROM combatant WHERE encounter_id = ? AND monster_key = ?",
        UUID.class,
        bout.id(),
        key);
  }

  private com.github.sbadolankaur.rpg.encounter.application.Encounters.View lairView(
      CombatFixture bout) {
    return encounters.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50);
  }

  private MockHttpServletRequestBuilder lairUse(CombatFixture bout, UUID source, String option) {
    return combatAction(bout.url() + "/lair-actions", bout.id())
        .param("creatureId", source.toString())
        .param("optionName", option)
        .param("targetIds", bout.first().toString());
  }

  private void endFixtureTurn(CombatFixture bout) throws Exception {
    var actor = lairView(bout).table().acting();
    var form = combatAction(bout.url() + "/end-turn", bout.id());
    if (actor != null) form.param("actorId", actor.toString());
    mockMvc.perform(form).andExpect(status().isSeeOther());
  }

  private void advanceToNextLair(CombatFixture bout) throws Exception {
    for (int i = 0; i < 4; i++) endFixtureTurn(bout);
    assertThat(lairView(bout).table().lairTurn()).isTrue();
  }

  private int fighterHp(UUID character) {
    return jdbcTemplate.queryForObject(
        "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, character);
  }

  @Test
  void manualClockExpiresNpcAndPlayerEffectsInTheSameOrderDuringCombat() throws Exception {
    var bout = combatFixture(true);
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("monsterKey", "step7-test:training-creature"))
        .andExpect(status().isSeeOther());
    UUID npc =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE encounter_id = ? AND character_id IS NULL",
            UUID.class,
            bout.id());
    org.mockito.Mockito.when(combatDice.nextInt(20)).thenReturn(18, 11, 4);
    submitBout(bout, "/start");
    for (UUID target : java.util.List.of(npc, bout.first())) {
      mockMvc
          .perform(
              conditionCorrection(bout, target, "srd-5.1:blinded", target, "add-condition")
                  .param("durationKind", "clock")
                  .param("durationAmount", "60"))
          .andExpect(status().isSeeOther());
    }
    String campaign = "/campaigns/" + bout.campaign();
    mockMvc
        .perform(
            action(campaign + "/rests", "combat-dm", bout.campaign(), bout.dm())
                .accept("application/problem+json")
                .param("kind", "short")
                .param("durationMinutes", "60")
                .param("participantIds", bout.left().toString()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ENCOUNTER_ACTIVE"));

    var envelope = combatCampaignEnvelope(bout.campaign(), bout.dm());
    long combatVersion = combatVersion(bout.id());
    play.advance(bout.campaign(), bout.dm(), envelope, 1, ClockUnit.MINUTES);
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT COALESCE(payload ->> 'combatantId', payload ->> 'characterId') FROM campaign_event
        WHERE action_id = ? AND type = 'EffectExpired' ORDER BY seq
        """,
                String.class,
                envelope.actionId()))
        .containsExactly(npc.toString(), bout.left().toString());
    assertThat(conditionEffects(bout.left())).isEqualTo("[]");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT (npc_vitals -> 'effects')::text FROM combatant WHERE id = ?",
                String.class,
                npc))
        .isEqualTo("[]");
    assertThat(combatVersion(bout.id())).isEqualTo(combatVersion + 1);
  }

  @Test
  void advancingAndUndoingACombatRoundExpiresAndRestoresAnOffRosterEffect() throws Exception {
    var bout = combatFixture(false);
    UUID outside =
        createCombatFighter(
            "/campaigns/" + bout.campaign() + "/characters",
            bout.campaign(),
            bout.dm(),
            "combat-dm");
    jdbcTemplate.update(
        """
        UPDATE player_character SET condition_effects = CAST(? AS jsonb) WHERE id = ?
        """,
        """
        [{"key":"srd-5.1:blinded","end":{"kind":"CLOCK","seconds":6},"creationOrder":1}]
        """,
        outside);
    jdbcTemplate.update(
        """
        UPDATE player_character SET condition_effects = CAST(? AS jsonb) WHERE id = ?
        """,
        """
        [{"key":"srd-5.1:deafened","end":{"kind":"CLOCK","seconds":6},"creationOrder":2}]
        """,
        bout.left());
    org.mockito.Mockito.when(combatDice.nextInt(20)).thenReturn(18, 8);
    submitBout(bout, "/start");
    for (UUID actor : java.util.List.of(bout.first(), bout.second())) {
      mockMvc
          .perform(
              combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", actor.toString()))
          .andExpect(status().isSeeOther());
    }
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(6);
    assertThat(conditionEffects(outside)).isEqualTo("[]");
    assertThat(conditionEffects(bout.left())).isEqualTo("[]");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT type FROM combat_event WHERE encounter_id = ?
          AND type IN ('EffectExpired','ConditionsExpired') ORDER BY seq
        """,
                String.class,
                bout.id()))
        .containsExactly("EffectExpired", "ConditionsExpired");
    UUID latest =
        encounters.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50).reversible();
    mockMvc
        .perform(
            combatAction(bout.url() + "/overrides", bout.id())
                .param("kind", "undo-last")
                .param("entryId", latest.toString())
                .param("reason", "Replay the turn"))
        .andExpect(status().isSeeOther());
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isZero();
    assertThat(conditionEffects(outside)).contains("srd-5.1:blinded", "\"creationOrder\": 1");
    assertThat(conditionEffects(bout.left())).contains("srd-5.1:deafened", "\"creationOrder\": 2");
  }

  @Test
  void fighterCreationLevelingAndAccessFollowTheStepSixContract() throws Exception {
    UUID dm = characterAccount("dm-one", true);
    UUID owner = characterAccount("player-one", false);
    UUID peer = characterAccount("player-two", false);
    UUID campaign = campaigns.create(dm, "Fighter table").id();
    joinFixture(campaign, owner, peer);
    String collection = "/campaigns/" + campaign + "/characters";
    mockMvc
        .perform(get(collection + "/new").with(user("player-one")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Human")));
    for (String stage :
        java.util.List.of("species", "class", "abilities", "background", "equipment")) {
      mockMvc.perform(fighterForm(collection, "player-one", stage)).andExpect(status().isOk());
    }
    UUID createId = commands.newActionId();
    long before = commands.readClock(campaign, owner).version();
    var created =
        mockMvc
            .perform(
                fighterForm(collection, "player-one", "review")
                    .param("actionId", createId.toString())
                    .param("expectedVersion", String.valueOf(before)))
            .andExpect(status().isSeeOther())
            .andReturn();
    String sheet = created.getResponse().getRedirectedUrl();
    UUID character = jdbcTemplate.queryForObject("SELECT id FROM player_character", UUID.class);
    assertThat(sheet).isEqualTo(collection + "/" + character);
    mockMvc
        .perform(
            fighterForm(collection, "player-one", "review")
                .param("actionId", createId.toString())
                .param("expectedVersion", String.valueOf(before)))
        .andExpect(status().isSeeOther())
        .andExpect(redirectedUrl(sheet));
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM player_character", Integer.class))
        .isEqualTo(1);
    mockMvc
        .perform(get(sheet).with(user("player-one")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("13 / 13")));
    mockMvc.perform(get(sheet).with(user("player-two"))).andExpect(status().isForbidden());
    mockMvc
        .perform(post(sheet + "/edits").with(user("player-two")).with(csrf()))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(get(collection).with(user("player-two")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Mira"))));
    UUID other = campaigns.create(dm, "Separate table").id();
    joinFixture(other, peer);
    mockMvc
        .perform(get("/campaigns/" + other + "/characters/" + character).with(user("player-two")))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(
            action(sheet + "/edits", "dm-one", campaign, dm)
                .param("section", "details")
                .param("name", "Mira the Fighter"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            action(sheet + "/edits", "dm-one", campaign, dm)
                .param("section", "ability-scores")
                .param("abilityScores", "18", "13", "15", "8", "12", "10"))
        .andExpect(status().isSeeOther());

    UUID armor = inventory(character, "srd-5.1:chain-mail");
    UUID shield = inventory(character, "srd-5.1:shield");
    UUID sword = inventory(character, "srd-5.1:longsword");
    mockMvc
        .perform(
            action(sheet + "/edits", "player-one", campaign, owner)
                .param("section", "inventory")
                .param("equipment", armor + "=ARMOR", shield + "=OFF_HAND", sword + "=MAIN_HAND"))
        .andExpect(status().isSeeOther());
    for (int level = 2; level <= 5; level++) {
      mockMvc
          .perform(action(sheet + "/level-grants", "dm-one", campaign, dm))
          .andExpect(status().isSeeOther());
      mockMvc
          .perform(get(sheet + "/level-ups").with(user("player-one")))
          .andExpect(status().isOk());
      if (level == 4) {
        mockMvc
            .perform(levelAction(sheet, campaign, owner, 4, "ability-scores", false))
            .andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("1 points lost")));
        mockMvc
            .perform(levelAction(sheet, campaign, owner, 4, "review", false))
            .andExpect(status().isBadRequest());
      }
      mockMvc
          .perform(levelAction(sheet, campaign, owner, level, "review", true))
          .andExpect(status().isSeeOther());
    }
    mockMvc
        .perform(get(sheet).with(user("player-one")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Champion")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("49 / 49")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("0 / 5 d10")))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.containsString(
                        "8 to hit, 1d8+5 slashing, critical on 19+")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Extra Attack")));
    assertThat(jdbcTemplate.queryForObject("SELECT level FROM pc_class", Integer.class))
        .isEqualTo(5);
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pc_resource", Integer.class))
        .isEqualTo(2);
  }

  @Test
  void installedCampaignStaysPinnedUntilTheDmConfirmsAReviewedUpgrade() throws Exception {
    UUID dm = characterAccount("upgrade-dm", true);
    UUID player = characterAccount("upgrade-player", false);
    UUID campaign = campaigns.create(dm, "Existing table").id();
    joinFixture(campaign, player);
    var previous = BundledPacksFixture.stepFive();
    contentPacks.seed(previous);
    UUID pack =
        jdbcTemplate.queryForObject(
            "SELECT id FROM content_pack WHERE hash = ?", UUID.class, previous.hash());
    jdbcTemplate.update(
        "UPDATE campaign_pack SET pack_id = ? WHERE campaign_id = ?", pack, campaign);

    String packs = "/campaigns/" + campaign + "/packs";
    String review = packs + "/" + pack + "/reviews";
    String apply = packs + "/" + pack + "/upgrades";
    mockMvc.perform(get(packs).with(user("upgrade-player"))).andExpect(status().isForbidden());
    mockMvc
        .perform(get(packs).with(user("upgrade-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Review upgrade")));
    assertThat(contentPacks.open(campaign).find("class", "srd-5.1:fighter")).isEmpty();
    mockMvc
        .perform(fighterForm("/campaigns/" + campaign + "/characters", "upgrade-player", "species"))
        .andExpect(status().isUnprocessableContent());

    long version = commands.readClock(campaign, dm).version();
    var result =
        mockMvc
            .perform(
                post(review)
                    .with(user("upgrade-dm"))
                    .with(csrf())
                    .header("HX-Request", "true")
                    .param("action", "upgrade")
                    .param("targetVersion", "0.14.1"))
            .andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("Confirm upgrade")))
            .andReturn();
    var preview = (UpgradeReview) result.getModelAndView().getModel().get("review");
    assertThat(preview.groups()).isEmpty();
    assertThat(commands.readClock(campaign, dm).version()).isEqualTo(version);
    mockMvc
        .perform(
            action(apply, "upgrade-player", campaign, player)
                .param("targetVersion", "0.14.1")
                .param("reviewHash", preview.hash()))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            action(apply, "upgrade-dm", campaign, dm)
                .param("targetVersion", "0.14.1")
                .param("reviewHash", "expired-review"))
        .andExpect(status().isConflict());
    assertThat(contentPacks.open(campaign).find("class", "srd-5.1:fighter")).isEmpty();
    mockMvc
        .perform(
            action(apply, "upgrade-dm", campaign, dm)
                .param("targetVersion", "0.14.1")
                .param("reviewHash", preview.hash()))
        .andExpect(status().isSeeOther())
        .andExpect(redirectedUrl(packs));
    assertThat(contentPacks.open(campaign).find("class", "srd-5.1:fighter")).isPresent();
    assertThat(commands.readClock(campaign, dm).version()).isEqualTo(version + 1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign_event WHERE type = 'ContentPackUpgraded'",
                Integer.class))
        .isEqualTo(1);
  }

  @Test
  void rolledAbilityScoresAreRetainedAcrossRequestsAndConsumedAtCreation() throws Exception {
    UUID dm = characterAccount("rolling-dm", true);
    UUID owner = characterAccount("player-one", false);
    UUID campaign = campaigns.create(dm, "Rolled table").id();
    joinFixture(campaign, owner);
    settings.decide(
        campaign,
        dm,
        new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
            commands.newActionId(), commands.readClock(campaign, dm).version()),
        "abilityScoreGenerationMethod",
        "ROLL_3D6");
    String collection = "/campaigns/" + campaign + "/characters";
    for (int attempt = 0; attempt < 2; attempt++) {
      mockMvc
          .perform(
              action(collection, "player-one", campaign, owner)
                  .param("step", "abilities")
                  .param("rollSet", "true")
                  .param("speciesKey", "srd-5.1:human")
                  .param("classKey", "srd-5.1:fighter")
                  .param("fightingStyleKey", "srd-5.1:defense")
                  .param("abilityMethod", "ROLL_3D6"))
          .andExpect(status().isOk());
    }
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign_event WHERE type = 'AbilityScoresRolled'",
                Integer.class))
        .isEqualTo(1);
    mockMvc
        .perform(
            action(collection, "player-one", campaign, owner)
                .param("step", "abilities")
                .param("rollSet", "true")
                .param("speciesKey", "srd-5.1:human")
                .param("classKey", "srd-5.1:fighter")
                .param("fightingStyleKey", "srd-5.1:defense")
                .param("abilityMethod", "ROLL_4D6_DROP_LOWEST")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("abilityMethod"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));

    String scores =
        jdbcTemplate.queryForObject("SELECT values_json::text FROM rolled_set", String.class);
    String[] split = scores.substring(1, scores.length() - 1).split(", ");
    mockMvc
        .perform(
            action(collection, "player-one", campaign, owner)
                .param("step", "review")
                .param("speciesKey", "srd-5.1:human")
                .param("classKey", "srd-5.1:fighter")
                .param("fightingStyleKey", "srd-5.1:two-weapon-fighting")
                .param("abilityMethod", "ROLL_3D6")
                .param("abilityScores", split)
                .param("skillChoices", "athletics", "perception")
                .param("languageChoices", "elvish")
                .param("equipmentChoices", "srd-5.1:starting-gold")
                .param("name", "Rolled Fighter"))
        .andExpect(status().isSeeOther());
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM rolled_set", Integer.class))
        .isZero();
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM inventory_item", Integer.class))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                """
                SELECT copper + silver * 10 + electrum * 50 + gold * 100 + platinum * 1000
                FROM player_character
                """,
                Integer.class))
        .isBetween(5000, 20000);
  }

  @Test
  void fighterCanTakeGrapplerAtLevelFourAndHoldTwoCopiesOfTheSameWeapon() throws Exception {
    UUID dm = characterAccount("feat-dm", true);
    UUID owner = characterAccount("feat-player", false);
    UUID campaign = campaigns.create(dm, "Feat table").id();
    joinFixture(campaign, owner);
    String collection = "/campaigns/" + campaign + "/characters";
    var created =
        mockMvc
            .perform(
                action(collection, "feat-player", campaign, owner)
                    .param("step", "review")
                    .param("speciesKey", "srd-5.1:human")
                    .param("classKey", "srd-5.1:fighter")
                    .param("fightingStyleKey", "srd-5.1:two-weapon-fighting")
                    .param("abilityMethod", "STANDARD_ARRAY")
                    .param("abilityScores", "12", "14", "15", "8", "13", "10")
                    .param("skillChoices", "athletics", "perception")
                    .param("languageChoices", "elvish")
                    .param(
                        "equipmentChoices",
                        "srd-5.1:fighter-kit-0-0",
                        "srd-5.1:fighter-kit-1-0",
                        "srd-5.1:fighter-kit-2-1",
                        "srd-5.1:fighter-kit-3-0")
                    .param("name", "Ari"))
            .andExpect(status().isSeeOther())
            .andReturn();
    String sheet = created.getResponse().getRedirectedUrl();
    var axes =
        jdbcTemplate.queryForList(
            "SELECT id FROM inventory_item WHERE item_key = 'srd-5.1:handaxe' ORDER BY id",
            UUID.class);
    assertThat(axes).hasSize(2);
    mockMvc
        .perform(
            action(sheet + "/edits", "feat-player", campaign, owner)
                .param("section", "inventory")
                .param("equipment", axes.get(0) + "=MAIN_HAND", axes.get(1) + "=OFF_HAND"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(get(sheet).with(user("feat-player")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Two-Weapon Fighting")));
    for (int tier = 2; tier <= 4; tier++) {
      mockMvc
          .perform(action(sheet + "/level-grants", "feat-dm", campaign, dm))
          .andExpect(status().isSeeOther());
      var level =
          action(sheet + "/level-ups", "feat-player", campaign, owner)
              .param("step", "review")
              .param("hitPointMethod", "average");
      if (tier == 3) level.param("subclassKey", "srd-5.1:champion");
      if (tier == 4) level.param("featKey", "srd-5.1:grappler");
      mockMvc.perform(level).andExpect(status().isSeeOther());
    }
    mockMvc
        .perform(get(sheet).with(user("feat-player")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Grappler")));
    assertThat(jdbcTemplate.queryForObject("SELECT feat_key FROM pc_asi", String.class))
        .isEqualTo("srd-5.1:grappler");
  }

  @Test
  void scriptedFightReplaysOriginalDiceAndKeepsDmAuditDetailsPrivate() throws Exception {
    UUID dm = characterAccount("combat-dm", true);
    UUID first = characterAccount("combat-first", false);
    UUID second = characterAccount("combat-second", false);
    UUID campaign = campaigns.create(dm, "Combat table").id();
    joinFixture(campaign, first, second);
    String collection = "/campaigns/" + campaign + "/encounters";
    String characters = "/campaigns/" + campaign + "/characters";
    UUID left = createCombatFighter(characters, campaign, first, "combat-first");
    UUID right = createCombatFighter(characters, campaign, second, "combat-second");
    var testPack =
        packLoader.loadFolder(
            java.nio.file.Path.of("src/test/resources/content-fixtures/step7-combat"),
            java.util.List.of());
    contentPacks.seed(testPack);
    jdbcTemplate.update(
        """
        INSERT INTO campaign_pack(campaign_id, pack_id, pack_key, position)
        SELECT ?, id, pack_key, 1 FROM content_pack WHERE hash = ?
        """,
        campaign,
        testPack.hash());
    settings.decide(
        campaign, dm, combatCampaignEnvelope(campaign, dm), "criticalDiceMode", "REJECT");
    play.start(campaign, dm, combatCampaignEnvelope(campaign, dm));

    mockMvc.perform(get(collection).with(user("combat-dm"))).andExpect(status().isOk());
    var created =
        mockMvc
            .perform(action(collection, "combat-dm", campaign, dm).param("name", "Practice bout"))
            .andExpect(status().isSeeOther())
            .andReturn();
    String url = created.getResponse().getRedirectedUrl();
    UUID encounter = UUID.fromString(url.substring(url.lastIndexOf('/') + 1));
    mockMvc
        .perform(get(url).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Training creature")));
    mockMvc.perform(get(url).with(user("combat-first"))).andExpect(status().isForbidden());
    for (UUID character : java.util.List.of(left, right)) {
      mockMvc
          .perform(
              combatAction(url + "/combatants", encounter)
                  .param("characterId", character.toString()))
          .andExpect(status().isSeeOther());
    }
    mockMvc
        .perform(
            combatAction(url + "/combatants", encounter)
                .param("monsterKey", "step7-test:training-creature"))
        .andExpect(status().isSeeOther());
    UUID leftEntry =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE character_id = ?", UUID.class, left);
    UUID rightEntry =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE character_id = ?", UUID.class, right);
    UUID goblin =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE monster_key IS NOT NULL", UUID.class);
    var faces = new java.util.ArrayDeque<>(java.util.List.of(18, 10, 13, 20, 20, 1, 4, 20));
    org.mockito.Mockito.when(combatDice.nextInt(org.mockito.ArgumentMatchers.anyInt()))
        .thenAnswer(
            invocation -> {
              int face = faces.removeFirst();
              assertThat(face).isBetween(1, invocation.getArgument(0, Integer.class));
              return face - 1;
            });
    mockMvc.perform(combatAction(url + "/start", encounter)).andExpect(status().isSeeOther());
    assertThat(jdbcTemplate.queryForObject("SELECT acting_id FROM encounter", UUID.class))
        .isEqualTo(leftEntry);
    mockMvc
        .perform(get(url).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Unarmed strike")));

    mockMvc
        .perform(
            get(url + "/overrides/new")
                .with(user("combat-dm"))
                .header("HX-Request", "true")
                .param("kind", "set-hit-points")
                .param("combatantId", leftEntry.toString()))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("override-panel")));
    mockMvc
        .perform(
            combatCorrection(url, encounter, leftEntry, 12, "quiet", "Private correction reason"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("visibility"));
    mockMvc
        .perform(
            combatAction(url + "/overrides", encounter)
                .header("HX-Request", "true")
                .param("kind", "set-hit-points")
                .param("combatantId", leftEntry.toString())
                .param("reason", "Retain the proposed reason")
                .param("amount", "12")
                .param("visibility", "quiet"))
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.containsString(
                        "A player can now see this value, so the correction will be shown to them.")))
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("Retain the proposed reason")));
    mockMvc
        .perform(
            combatCorrection(url, encounter, leftEntry, 12, "players", "Private correction reason"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(combatCorrection(url, encounter, goblin, 4, "quiet", "Hidden creature HP reason"))
        .andExpect(status().isSeeOther());
    assertThat(encounters.visibleEvents(campaign, encounter, first))
        .hasSize(1)
        .allSatisfy(
            event ->
                assertThat(event.text())
                    .contains("12 of 13")
                    .doesNotContain("Private correction reason"));
    assertThat(encounters.visibleEvents(campaign, encounter, second))
        .singleElement()
        .satisfies(
            event ->
                assertThat(event.text())
                    .contains("12 of 13")
                    .doesNotContain("Private correction reason", "Hidden creature HP reason"));

    UUID attackId = commands.newActionId();
    long version = combatVersion(encounter);
    var hit =
        mockMvc
            .perform(combatStrike(url, attackId, version, leftEntry, goblin, "unarmed"))
            .andExpect(status().isOk())
            .andReturn();
    var replay =
        mockMvc
            .perform(combatStrike(url, attackId, version, leftEntry, goblin, "unarmed"))
            .andExpect(status().isOk())
            .andReturn();
    assertThat(replay.getModelAndView().getModel().get("replay")).isEqualTo(true);
    assertThat(replay.getModelAndView().getModel().get("result"))
        .isEqualTo(hit.getModelAndView().getModel().get("result"));
    mockMvc
        .perform(
            combatStrike(url, commands.newActionId(), version, leftEntry, goblin, "unarmed")
                .accept("application/problem+json"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ENCOUNTER_VERSION_CONFLICT"));
    mockMvc
        .perform(
            combatStrike(url, attackId, version, leftEntry, rightEntry, "unarmed")
                .accept("application/problem+json"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_CONFLICT"));
    mockMvc
        .perform(combatAction(url + "/end-turn", encounter).param("actorId", leftEntry.toString()))
        .andExpect(status().isSeeOther());
    assertThat(jdbcTemplate.queryForObject("SELECT acting_id FROM encounter", UUID.class))
        .isEqualTo(goblin);
    mockMvc
        .perform(
            combatStrike(
                url,
                commands.newActionId(),
                combatVersion(encounter),
                goblin,
                leftEntry,
                "step7-test:training-creature-attack-0"))
        .andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM combat_event
        WHERE audience = 'DM' AND type = 'DiceRolled'
        AND payload @? '$.roll.terms[*] ? (@.critical_not_applied == true)'
        """,
                Integer.class))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, left))
        .isEqualTo(8);
    UUID attackEvent =
        jdbcTemplate.queryForObject(
            """
        SELECT id FROM combat_event WHERE encounter_id = ? AND type = 'AttackResolved' ORDER BY seq DESC LIMIT 1
        """,
            UUID.class,
            encounter);
    mockMvc
        .perform(
            combatAction(url + "/overrides", encounter)
                .param("kind", "undo-last")
                .param("entryId", attackEvent.toString())
                .param("reason", "Corrected target"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, left))
        .isEqualTo(12);
    mockMvc
        .perform(get(url + "/log").with(user("combat-dm")).header("HX-Request", "true"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Undone")));
    assertThat(encounters.visibleEvents(campaign, encounter, first).getFirst().text())
        .contains("undid the last attack")
        .doesNotContain("Corrected target");
    mockMvc
        .perform(combatAction(url + "/end-turn", encounter).param("actorId", goblin.toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatStrike(
                url,
                commands.newActionId(),
                combatVersion(encounter),
                rightEntry,
                goblin,
                "unarmed"))
        .andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT npc_vitals->'health'->>'state' FROM combatant WHERE id = ?",
                String.class,
                goblin))
        .isEqualTo("DEAD");
    mockMvc
        .perform(
            combatAction(url + "/overrides", encounter)
                .param("kind", "add-condition")
                .param("combatantId", rightEntry.toString())
                .param("conditionKey", "srd-5.1:deafened")
                .param("reason", "Condition remains after the fight"))
        .andExpect(status().isSeeOther());
    mockMvc.perform(combatAction(url + "/end", encounter)).andExpect(status().isSeeOther());
    assertThat(jdbcTemplate.queryForObject("SELECT state FROM encounter", String.class))
        .isEqualTo("FINISHED");
    assertThat(faces).isEmpty();
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM pc_condition WHERE player_character_id = ? AND condition_key = 'srd-5.1:deafened'
        """,
                Integer.class,
                right))
        .isEqualTo(1);
    assertThat(encounters.visibleEvents(campaign, encounter, first))
        .allSatisfy(
            event ->
                assertThat(event.text())
                    .doesNotContain("critical_not_applied", "Training creature", "reason"));
  }

  @Test
  void initiativeTiesReinforcementsSurpriseAndDeathSavesRespectTurnOrder() throws Exception {
    UUID dm = characterAccount("combat-dm", true);
    UUID first = characterAccount("initiative-first", false);
    UUID second = characterAccount("initiative-second", false);
    UUID campaign = campaigns.create(dm, "Initiative table").id();
    joinFixture(campaign, first, second);
    String characters = "/campaigns/" + campaign + "/characters";
    UUID left = createCombatFighter(characters, campaign, first, "initiative-first");
    UUID right = createCombatFighter(characters, campaign, second, "initiative-second");
    UUID arrival = createCombatFighter(characters, campaign, first, "initiative-first");
    play.start(campaign, dm, combatCampaignEnvelope(campaign, dm));
    var created =
        mockMvc
            .perform(
                action("/campaigns/" + campaign + "/encounters", "combat-dm", campaign, dm)
                    .param("name", "Initiative practice"))
            .andExpect(status().isSeeOther())
            .andReturn();
    String url = created.getResponse().getRedirectedUrl();
    UUID encounter = UUID.fromString(url.substring(url.lastIndexOf('/') + 1));
    for (UUID character : java.util.List.of(left, right)) {
      mockMvc
          .perform(
              combatAction(url + "/combatants", encounter)
                  .param("characterId", character.toString()))
          .andExpect(status().isSeeOther());
    }
    UUID firstEntry =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE character_id = ?", UUID.class, left);
    UUID secondEntry =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE character_id = ?", UUID.class, right);
    org.mockito.Mockito.when(combatDice.nextInt(20)).thenReturn(9, 9, 16, 19);
    mockMvc
        .perform(
            combatAction(url + "/start", encounter).param("surprisedIds", secondEntry.toString()))
        .andExpect(status().isSeeOther());
    assertThat(jdbcTemplate.queryForObject("SELECT state FROM encounter", String.class))
        .isEqualTo("INITIATIVE");
    mockMvc
        .perform(
            combatAction(url + "/initiative-ties", encounter)
                .param("order", firstEntry.toString(), secondEntry.toString()))
        .andExpect(status().isSeeOther());
    assertThat(jdbcTemplate.queryForObject("SELECT acting_id FROM encounter", UUID.class))
        .isEqualTo(firstEntry);

    mockMvc
        .perform(
            combatAction(url + "/combatants", encounter)
                .param("characterId", arrival.toString())
                .param("fixedInitiative", "14")
                .param("obscuredFromIds", secondEntry.toString()))
        .andExpect(status().isSeeOther());
    UUID lateEntry =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE character_id = ?", UUID.class, arrival);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT tactics->>'firstRound' FROM combatant WHERE id = ?",
                String.class,
                lateEntry))
        .isEqualTo("2");
    mockMvc
        .perform(
            combatCorrection(url, encounter, secondEntry, 0, "players", "Set up a dying combatant"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(combatAction(url + "/end-turn", encounter).param("actorId", firstEntry.toString()))
        .andExpect(status().isSeeOther());
    assertThat(jdbcTemplate.queryForObject("SELECT acting_id FROM encounter", UUID.class))
        .isEqualTo(secondEntry);
    mockMvc
        .perform(
            combatAction(url + "/death-saves", encounter).param("actorId", secondEntry.toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, right))
        .isEqualTo(1);
    mockMvc
        .perform(
            combatAction(url + "/dashes", encounter)
                .param("actorId", secondEntry.toString())
                .accept("application/problem+json"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("NO_ACTIONS_LEFT"));
    mockMvc
        .perform(
            combatAction(url + "/end-turn", encounter).param("actorId", secondEntry.toString()))
        .andExpect(status().isSeeOther());
    assertThat(jdbcTemplate.queryForObject("SELECT acting_id FROM encounter", UUID.class))
        .isEqualTo(lateEntry);
    assertThat(commands.readClock(campaign, dm).gameSeconds()).isEqualTo(6);
    UUID lastEvent =
        jdbcTemplate.queryForObject(
            """
        SELECT id FROM combat_event WHERE encounter_id = ? AND audience = 'DM' ORDER BY seq DESC LIMIT 1
        """,
            UUID.class,
            encounter);
    mockMvc
        .perform(
            combatAction(url + "/overrides", encounter)
                .param("kind", "undo-last")
                .param("entryId", lastEvent.toString())
                .param("reason", "Restore the previous turn"))
        .andExpect(status().isSeeOther());
    assertThat(jdbcTemplate.queryForObject("SELECT acting_id FROM encounter", UUID.class))
        .isEqualTo(secondEntry);
    assertThat(commands.readClock(campaign, dm).gameSeconds()).isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT tactics->'stealth'->'hiddenFrom' FROM combatant WHERE id = ?",
                String.class,
                lateEntry))
        .contains(secondEntry.toString());
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(4)).nextInt(20);
  }

  @Test
  void combatConditionsKeepSourcesExpireAndSurviveUndo() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(18, 11, 8, 18, 5);
    submitBout(bout, "/start");
    var first = bout.first();
    var second = bout.second();
    var poison = "srd-5.1:poisoned";

    mockMvc
        .perform(
            conditionCorrection(bout, first, poison, second, "add-condition")
                .param("durationKind", "until-turn-end")
                .param("durationCreatureId", first.toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            conditionCorrection(bout, first, poison, first, "add-condition")
                .param("durationKind", "clock")
                .param("durationAmount", "12"))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(bout.left())).contains("UNTIL_TURN_END", "CLOCK");

    mockMvc
        .perform(
            combatAction(bout.url() + "/overrides", bout.id())
                .param("kind", "set-exhaustion")
                .param("combatantId", first.toString())
                .param("amount", "4")
                .param("reason", "Apply four levels"))
        .andExpect(status().isSeeOther());
    var owner =
        encounters
            .view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50)
            .combatants()
            .getFirst();
    assertThat(owner.health().current()).isEqualTo(6);
    assertThat(owner.health().maximum()).isEqualTo(6);
    assertThat(owner.speed()).isEqualTo(15);

    mockMvc
        .perform(
            combatAction(bout.url() + "/saving-throws", bout.id())
                .param("actorId", first.toString())
                .param("targetIds", second.toString())
                .param("ability", "dexterity")
                .param("dc", "12")
                .param("cover[" + second + "]", "total")
                .accept("application/problem+json"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("TOTAL_COVER"));
    var coverSaves =
        result(
                mockMvc
                    .perform(
                        combatAction(bout.url() + "/saving-throws", bout.id())
                            .header("HX-Request", "true")
                            .param("actorId", first.toString())
                            .param("ability", "dexterity")
                            .param("dc", "12")
                            .param("targetIds", first.toString(), second.toString())
                            .param("cover[" + first + "]", "half")
                            .param("cover[" + second + "]", "three-quarters"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("outcomes");
    assertThat(coverSaves.get(0).path("roll").path("naturalD20").asInt()).isEqualTo(8);
    assertThat(coverSaves.get(0).path("roll").path("total").asInt()).isEqualTo(12);
    assertThat(coverSaves.get(1).path("roll").path("total").asInt()).isEqualTo(12);
    assertThat(coverSaves.get(0).path("success").asBoolean()).isTrue();
    assertThat(coverSaves.get(1).path("success").asBoolean()).isTrue();

    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", first.toString()))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(bout.left())).contains("CLOCK").doesNotContain("UNTIL_TURN_END");
    mockMvc
        .perform(conditionCorrection(bout, first, poison, first, "remove-condition"))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(bout.left())).isEqualTo("[]");

    mockMvc
        .perform(
            conditionCorrection(bout, first, poison, second, "add-condition")
                .param("durationKind", "rounds")
                .param("durationAmount", "2"))
        .andExpect(status().isSeeOther());
    submitBout(bout, "/end");
    mockMvc
        .perform(get(bout.url()).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Encounter summary")));
    assertThat(conditionEffects(bout.left())).contains("CLOCK", "\"seconds\": 12");
    UUID latest =
        encounters.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50).reversible();
    mockMvc
        .perform(
            combatAction(bout.url() + "/overrides", bout.id())
                .param("kind", "undo-last")
                .param("entryId", latest.toString())
                .param("reason", "Reopen the encounter"))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(bout.left())).contains("ROUNDS", "\"round\": 3");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT acting_id FROM encounter WHERE id = ?", UUID.class, bout.id()))
        .isEqualTo(second);
  }

  @Test
  void stealthTiesSuggestSurpriseAndAnNpcCanUsePlayerDeathSaves() throws Exception {
    var bout = combatFixture(true);
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("monsterKey", "step7-test:training-creature")
                .param("deathMode", "player"))
        .andExpect(status().isSeeOther());
    UUID monster =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE encounter_id = ? AND monster_key IS NOT NULL",
            UUID.class,
            bout.id());
    var first = bout.first().toString();
    var second = bout.second().toString();
    forceCombatDice(11, 18, 7, 12, 7, 14, 20);
    var hide =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/hides", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", first)
                        .param("observerIds", second, monster.toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(hide.path("stealth").path("total").asInt()).isEqualTo(13);
    assertThat(hide.path("stealth").path("ties").get(0).asString()).isEqualTo(second);
    assertThat(hide.path("suggestedSurprisedIds").get(0).asString()).isEqualTo(monster.toString());
    var resolved =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/stealth-ties", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", first))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(resolved.path("suggestedSurprisedIds").size()).isEqualTo(2);

    mockMvc
        .perform(combatAction(bout.url() + "/start", bout.id()).param("surprisedIds", second))
        .andExpect(status().isSeeOther());
    var current = encounters.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50);
    assertThat(current.combatants().stream().filter(row -> row.surprised()).map(row -> row.id()))
        .containsExactly(bout.second());
    mockMvc
        .perform(combatCorrection(bout.url(), bout.id(), monster, 3, "quiet", "Set up the blow"))
        .andExpect(status().isSeeOther());
    var strike =
        result(
            mockMvc
                .perform(
                    combatStrike(
                        bout.url(),
                        commands.newActionId(),
                        combatVersion(bout.id()),
                        bout.first(),
                        monster,
                        "unarmed"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(strike.path("attack").path("roll").path("naturalD20").asInt()).isEqualTo(14);
    assertThat(strike.path("hitPointsAfter").path("state").asString()).isEqualTo("DYING");
    mockMvc
        .perform(combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", first))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/death-saves", bout.id())
                .param("actorId", monster.toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT npc_vitals->'health'->>'current' FROM combatant WHERE id = ?",
                String.class,
                monster))
        .isEqualTo("1");
  }

  @Test
  void grappleTiesFailAndAnIncapacitatedTargetRequiresNoDice() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(18, 11, 10, 10);
    submitBout(bout, "/start");
    assertThat(grapple(bout).path("success").asBoolean()).isFalse();
    var last =
        encounters.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50).reversible();
    mockMvc
        .perform(
            combatAction(bout.url() + "/overrides", bout.id())
                .param("kind", "undo-last")
                .param("entryId", last.toString())
                .param("reason", "Restore action"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            conditionCorrection(
                bout, bout.second(), "srd-5.1:incapacitated", bout.first(), "add-condition"))
        .andExpect(status().isSeeOther());
    assertThat(grapple(bout).path("success").asBoolean()).isTrue();
    assertThat(
            encounters
                .view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50)
                .combatants()
                .getLast()
                .speed())
        .isZero();
    mockMvc
        .perform(
            combatAction(bout.url() + "/grapple-releases", bout.id())
                .param("actorId", bout.first().toString())
                .param("targetId", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            encounters
                .view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50)
                .combatants()
                .getLast()
                .conditions())
        .containsExactly("srd-5.1:incapacitated");
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(4)).nextInt(20);
  }

  @Test
  void aTimedAfflictionSurvivesRestartAndExpiresAtItsOwnClockTime() throws Exception {
    var bout = combatFixture(true);
    forceCombatDice(19, 8, 18, 2);
    submitBout(bout, "/start");
    var saved =
        combatAction(bout.url() + "/afflictions", bout.id())
            .header("HX-Request", "true")
            .param("targetId", bout.first().toString())
            .param("definitionKey", "step7-test:practice-paralysis")
            .param("source", "Practice hazard")
            .param("saveAbility", "wis")
            .param("saveDc", "12")
            .param("durationSeconds", "5");
    var noEffect = result(mockMvc.perform(saved).andExpect(status().isOk()).andReturn());
    assertThat(noEffect.path("affliction").path("applied").asBoolean()).isFalse();

    var failed =
        combatAction(bout.url() + "/afflictions", bout.id())
            .header("HX-Request", "true")
            .param("targetId", bout.first().toString())
            .param("definitionKey", "step7-test:practice-paralysis")
            .param("source", "Practice hazard")
            .param("saveAbility", "wis")
            .param("saveDc", "12")
            .param("durationSeconds", "5");
    var started =
        result(mockMvc.perform(failed).andExpect(status().isOk()).andReturn()).path("affliction");
    assertThat(started.path("applied").asBoolean()).isTrue();
    UUID instance = UUID.fromString(started.path("afflictionId").asString());
    mockMvc.perform(failed).andExpect(status().isOk());
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM affliction", Integer.class))
        .isOne();
    assertThat(lairView(bout).combatants().getFirst().conditions()).contains("srd-5.1:paralyzed");
    try (var restarted = restartWithDice(new EncounterDice())) {
      var db = restarted.getBean(org.springframework.jdbc.core.simple.JdbcClient.class);
      assertThat(
              db.sql("SELECT state FROM affliction WHERE id = ?")
                  .param(instance)
                  .query(String.class)
                  .single())
          .isEqualTo("ACTIVE");
    }

    endFixtureTurn(bout);
    endFixtureTurn(bout);
    assertThat(lairView(bout).combatants().getFirst().conditions())
        .doesNotContain("srd-5.1:paralyzed");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT end_reason FROM affliction WHERE id = ?", String.class, instance))
        .isEqualTo("EXPIRED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT ended_at_clock FROM affliction WHERE id = ?", Long.class, instance))
        .isEqualTo(5L);
  }

  @Test
  void underwaterArrowsBeyondNormalRangeMissWithoutARollAndStillSpendAmmunition() throws Exception {
    var bout = combatFixture(false);
    jdbcTemplate.update(
        """
        UPDATE inventory_item SET equipment_slot = NULL WHERE player_character_id = ?
        """,
        bout.left());
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:shortbow', 1, 'BOTH_HANDS')",
        UUID.randomUUID(),
        bout.left());
    UUID arrows = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:arrows', 2, NULL)", arrows, bout.left());
    forceCombatDice(19, 8);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/underwater-settings", bout.id())
                .param("targetId", bout.first().toString())
                .param("underwater", "true"))
        .andExpect(status().isSeeOther());
    var shot =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/attacks", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("targetId", bout.second().toString())
                        .param("attackKey", "srd-5.1:shortbow")
                        .param("distanceFeet", "100"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(shot.path("hit").asBoolean()).isFalse();
    assertThat(shot.path("missReason").asString()).isEqualTo("UNDERWATER_RANGE");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT quantity FROM inventory_item WHERE id = ?", Integer.class, arrows))
        .isOne();
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(2)).nextInt(20);
  }

  @Test
  void underwaterMeleeUsesWeaponExceptionsAndImmersedCreaturesResistFire() throws Exception {
    var bout = combatFixture(true);
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "step7-test:fire-plume"))
        .andExpect(status().isSeeOther());
    UUID plume =
        jdbcTemplate.queryForObject(
            "SELECT id FROM hazard_instance WHERE definition_key = 'step7-test:fire-plume'",
            UUID.class);
    jdbcTemplate.update(
        """
        UPDATE inventory_item SET equipment_slot = NULL
        WHERE player_character_id = ? AND equipment_slot IN ('MAIN_HAND', 'BOTH_HANDS')
        """,
        bout.left());
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:longsword', 1, 'MAIN_HAND')",
        UUID.randomUUID(),
        bout.left());
    forceCombatDice(19, 8, 18, 3, 18, 4, 8);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/underwater-settings", bout.id())
                .param("targetId", bout.first().toString())
                .param("underwater", "true"))
        .andExpect(status().isSeeOther());
    var longsword = underwaterMelee(bout, "longsword");
    assertThat(longsword.path("attack").path("roll").path("mode").asString())
        .isEqualTo("DISADVANTAGE");
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    jdbcTemplate.update(
        """
        UPDATE inventory_item SET equipment_slot = NULL
        WHERE player_character_id = ? AND equipment_slot = 'MAIN_HAND'
        """,
        bout.left());
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:dagger', 1, 'MAIN_HAND')",
        UUID.randomUUID(),
        bout.left());
    var dagger = underwaterMelee(bout, "dagger");
    assertThat(dagger.path("attack").path("roll").path("mode").asString()).isEqualTo("NORMAL");
    int before = fighterHp(bout.left());
    mockMvc
        .perform(
            combatAction(bout.url() + "/hazard-triggers", bout.id())
                .param("hazardId", plume.toString())
                .param("targetIds", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(fighterHp(bout.left())).isEqualTo(before - 4);
  }

  private tools.jackson.databind.JsonNode underwaterMelee(CombatFixture bout, String weapon)
      throws Exception {
    return result(
        mockMvc
            .perform(
                combatAction(bout.url() + "/attacks", bout.id())
                    .header("HX-Request", "true")
                    .param("actorId", bout.first().toString())
                    .param("targetId", bout.second().toString())
                    .param("attackKey", "srd-5.1:" + weapon)
                    .param("distanceFeet", "5"))
            .andExpect(status().isOk())
            .andReturn());
  }

  @Test
  void anAuthoredAfflictionPenalizesOnlyTheNamedChecksAndShowsItsFlagToTheOwner() throws Exception {
    var bout = combatFixture(true);
    forceCombatDice(19, 8, 15, 3, 14, 2, 11, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/afflictions", bout.id())
                .param("targetId", bout.first().toString())
                .param("definitionKey", "step7-test:practice-paranoia")
                .param("source", "Practice chamber")
                .param("durationSeconds", "5"))
        .andExpect(status().isSeeOther());
    String path = "/campaigns/" + bout.campaign() + "/characters/" + bout.left();
    String flag = "Feels watched even when alone.";
    for (var viewer : List.of("combat-one", "combat-dm")) {
      mockMvc
          .perform(get(path).with(user(viewer)))
          .andExpect(status().isOk())
          .andExpect(content().string(org.hamcrest.Matchers.containsString(flag)))
          .andExpect(content().string(org.hamcrest.Matchers.containsString("5 seconds left")));
    }
    mockMvc
        .perform(get(path).with(user("combat-two")))
        .andExpect(status().isForbidden())
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(flag))));
    assertThat(afflictionCheck(bout, "wis")).isEqualTo("DISADVANTAGE");
    assertThat(afflictionCheck(bout, "cha")).isEqualTo("DISADVANTAGE");
    assertThat(afflictionCheck(bout, "dex")).isEqualTo("NORMAL");
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    assertThat(afflictionCheck(bout, "wis")).isEqualTo("NORMAL");
  }

  private String afflictionCheck(CombatFixture bout, String ability) throws Exception {
    var check =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/ability-checks", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("subjectIds", bout.first().toString())
                        .param("ability", ability))
                .andExpect(status().isOk())
                .andReturn());
    return check.path("outcomes").get(0).path("roll").path("mode").asString();
  }

  @Test
  void anAuthoredDamageTriggerEndsOnlyItsParalysisAndOnlyAfterItsPredicatePasses()
      throws Exception {
    var bout = combatFixture(true);
    forceCombatDice(19, 8, 1, 3);
    submitBout(bout, "/start");
    var applied =
        result(
                mockMvc
                    .perform(
                        combatAction(bout.url() + "/afflictions", bout.id())
                            .header("HX-Request", "true")
                            .param("targetId", bout.first().toString())
                            .param("definitionKey", "step7-test:practice-paralysis")
                            .param("source", "Practice chamber")
                            .param("durationSeconds", "20"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("affliction");
    UUID id = UUID.fromString(applied.path("afflictionId").asString());
    mockMvc
        .perform(
            combatAction(bout.url() + "/falls", bout.id())
                .param("targetId", bout.first().toString())
                .param("distanceFeet", "10"))
        .andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:paralyzed");
    mockMvc
        .perform(
            combatAction(bout.url() + "/falls", bout.id())
                .param("targetId", bout.first().toString())
                .param("distanceFeet", "10"))
        .andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).conditions()).doesNotContain("srd-5.1:paralyzed");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT end_reason FROM affliction WHERE id = ?", String.class, id))
        .isEqualTo("DAMAGED");
  }

  @Test
  void aMadnessTableRollRecordsTheRowAndItsDurationAndReplaysWithoutRolling() throws Exception {
    var bout = combatFixture(true);
    forceCombatDice(19, 8, 77, 3);
    submitBout(bout, "/start");
    var start =
        combatAction(bout.url() + "/afflictions", bout.id())
            .header("HX-Request", "true")
            .param("targetId", bout.first().toString())
            .param("tableKey", "step7-test:practice-madness")
            .param("source", "Practice chamber");
    var rolled =
        result(mockMvc.perform(start).andExpect(status().isOk()).andReturn()).path("affliction");
    assertThat(rolled.path("d100").asInt()).isEqualTo(77);
    assertThat(rolled.path("definitionKey").asString()).isEqualTo("step7-test:practice-paranoia");
    UUID affliction = UUID.fromString(rolled.path("afflictionId").asString());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT ends_at_clock FROM affliction WHERE id = ?", Long.class, affliction))
        .isEqualTo(180L);
    assertThat(
            result(mockMvc.perform(start).andExpect(status().isOk()).andReturn())
                .path("affliction"))
        .isEqualTo(rolled);
    org.mockito.Mockito.verify(combatDice).nextInt(100);
    org.mockito.Mockito.verify(combatDice).nextInt(10);
  }

  @Test
  void weightedMadnessConditionsUseTheTwentyFiveBoundaryAndPersistTheRoll() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 25, 26);
    submitBout(bout, "/start");
    var first = srdAffliction(bout, "madness-long-sense-loss");
    var blinded =
        result(mockMvc.perform(first).andExpect(status().isOk()).andReturn()).path("affliction");
    assertThat(blinded.path("chosenCondition").asString()).isEqualTo("srd-5.1:blinded");
    UUID blindId = UUID.fromString(blinded.path("afflictionId").asString());
    assertThat(
            result(mockMvc.perform(first).andExpect(status().isOk()).andReturn())
                .path("affliction"))
        .isEqualTo(blinded);
    var deafened =
        result(
                mockMvc
                    .perform(srdAffliction(bout, "madness-long-sense-loss"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("affliction");
    UUID deafId = UUID.fromString(deafened.path("afflictionId").asString());
    assertThat(deafened.path("chosenCondition").asString()).isEqualTo("srd-5.1:deafened");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT condition_roll FROM affliction WHERE id = ?", Integer.class, blindId))
        .isEqualTo(25);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT condition_roll FROM affliction WHERE id = ?", Integer.class, deafId))
        .isEqualTo(26);
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(2)).nextInt(100);
    mockMvc.perform(afflictionChange(bout, blindId, "END")).andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).conditions())
        .contains("srd-5.1:deafened")
        .doesNotContain("srd-5.1:blinded");
  }

  @Test
  void onlyTheDmCanSwitchLuckyCharmDisadvantageAndConfusionRemainsAFlag() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 13, 15, 7, 14, 1);
    submitBout(bout, "/start");
    var charm =
        result(
                mockMvc
                    .perform(
                        srdAffliction(bout, "madness-long-lucky-charm")
                            .param("note", "Anchor: the silver ring"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("affliction");
    assertThat(charm.path("toggleOn").asBoolean()).isFalse();
    UUID charmId = UUID.fromString(charm.path("afflictionId").asString());
    assertThat(afflictionCheck(bout, "wis")).isEqualTo("NORMAL");
    mockMvc
        .perform(afflictionChange(bout, charmId, "ENABLE_TOGGLE").with(user("combat-one")))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(afflictionChange(bout, charmId, "ENABLE_TOGGLE"))
        .andExpect(status().isSeeOther());
    assertThat(afflictionCheck(bout, "wis")).isEqualTo("DISADVANTAGE");
    mockMvc
        .perform(afflictionChange(bout, charmId, "DISABLE_TOGGLE"))
        .andExpect(status().isSeeOther());
    assertThat(afflictionCheck(bout, "wis")).isEqualTo("NORMAL");
    mockMvc.perform(srdAffliction(bout, "madness-long-confusion")).andExpect(status().isOk());
    String path = "/campaigns/" + bout.campaign() + "/characters/" + bout.left();
    mockMvc
        .perform(get(path).with(user("combat-one")))
        .andExpect(status().isOk())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("Anchor: the silver ring")))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.containsString(
                        "Whenever this creature takes damage, it must succeed on a DC 15 Wisdom saving throw")));
    mockMvc
        .perform(
            combatAction(bout.url() + "/falls", bout.id())
                .param("targetId", bout.first().toString())
                .param("distanceFeet", "10"))
        .andExpect(status().isSeeOther());
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(6)).nextInt(20);
    assertThat(combatant(bout, bout.first()).conditions())
        .noneMatch(condition -> condition.contains("confusion"));
  }

  private MockHttpServletRequestBuilder srdAffliction(CombatFixture bout, String key) {
    return combatAction(bout.url() + "/afflictions", bout.id())
        .header("HX-Request", "true")
        .param("targetId", bout.first().toString())
        .param("definitionKey", "srd-5.1:" + key)
        .param("source", "Madness test")
        .param("durationSeconds", "300");
  }

  private MockHttpServletRequestBuilder afflictionChange(
      CombatFixture bout, UUID id, String action) {
    return combatAction(bout.url() + "/affliction-changes", bout.id())
        .param("targetId", bout.first().toString())
        .param("afflictionId", id.toString())
        .param("operation", action);
  }

  @Test
  void twoPoisonExposuresKeepSeparateConditionSourcesAndReplaySafely() throws Exception {
    var bout = combatFixture(true);
    forceCombatDice(19, 8, 20, 2, 3);
    submitBout(bout, "/start");
    var resisted =
        result(mockMvc.perform(poison(bout)).andExpect(status().isOk()).andReturn()).path("poison");
    assertThat(resisted.path("saveSucceeded").asBoolean()).isTrue();
    var first = poison(bout);
    var failed =
        result(mockMvc.perform(first).andExpect(status().isOk()).andReturn()).path("poison");
    UUID firstId = UUID.fromString(failed.path("afflictionId").asString());
    assertThat(failed.path("delivery").asString()).isEqualTo("CONTACT");
    mockMvc.perform(first).andExpect(status().isOk());
    var second =
        result(mockMvc.perform(poison(bout)).andExpect(status().isOk()).andReturn()).path("poison");
    UUID secondId = UUID.fromString(second.path("afflictionId").asString());
    assertThat(secondId).isNotEqualTo(firstId);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM affliction WHERE kind = 'POISON' AND character_id = ?",
                Integer.class,
                bout.left()))
        .isEqualTo(2);
    mockMvc.perform(afflictionChange(bout, firstId, "END")).andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:poisoned");
    mockMvc.perform(afflictionChange(bout, secondId, "END")).andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).conditions()).doesNotContain("srd-5.1:poisoned");
  }

  @Test
  void calmEmotionsSuppressesMadnessAndResumesItAtTheOriginalDeadline() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "bard", 3, "calm-emotions");
    forceCombatDice(19, 8, 2);
    submitBout(bout, "/start");
    UUID id = shortTermFear(bout, 420);
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:frightened");
    castCalmEmotions(bout);
    assertThat(afflictionRow(id))
        .containsEntry("state", "SUPPRESSED")
        .containsEntry("activation_applied", true);
    mockMvc
        .perform(
            get("/campaigns/" + bout.campaign() + "/characters/" + bout.left())
                .with(user("combat-one")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("affliction-suppressed:"))));
    assertThat(combatant(bout, bout.first()).conditions()).doesNotContain("srd-5.1:frightened");
    advanceEnvironmentClock(bout, 1, ClockUnit.MINUTES);
    assertThat(afflictionRow(id)).containsEntry("state", "ACTIVE");
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:frightened");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT ends_at_clock FROM affliction WHERE id = ?", Long.class, id))
        .isEqualTo(420L);
    advanceEnvironmentClock(bout, 6, ClockUnit.MINUTES);
    assertThat(afflictionRow(id))
        .containsEntry("state", "ENDED")
        .containsEntry("ended_at_clock", 420L);
  }

  @Test
  void voluntarilyEndingCalmEmotionsRestoresOnlyTheSuppressedSources() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "bard", 3, "calm-emotions");
    forceCombatDice(19, 8, 2);
    submitBout(bout, "/start");
    UUID id = shortTermFear(bout, 420);
    castCalmEmotions(bout);
    assertThat(afflictionRow(id)).containsEntry("state", "SUPPRESSED");
    mockMvc
        .perform(
            combatAction(bout.url() + "/overrides", bout.id())
                .param("kind", "end-concentration")
                .param("combatantId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(afflictionRow(id)).containsEntry("state", "ACTIVE");
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:frightened");
  }

  @Test
  void calmEmotionsNeverRestoresAnAfflictionThatEndsDuringSuppression() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "bard", 3, "calm-emotions");
    forceCombatDice(19, 8, 2);
    submitBout(bout, "/start");
    UUID id = shortTermFear(bout, 30);
    castCalmEmotions(bout);
    assertThat(afflictionRow(id)).containsEntry("state", "SUPPRESSED");
    advanceEnvironmentClock(bout, 1, ClockUnit.MINUTES);
    assertThat(afflictionRow(id))
        .containsEntry("state", "ENDED")
        .containsEntry("ended_at_clock", 30L);
    assertThat(combatant(bout, bout.first()).conditions()).doesNotContain("srd-5.1:frightened");
  }

  @Test
  void aSourceDependentMagicalCureRequiresTheDmsConfirmation() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8);
    submitBout(bout, "/start");
    UUID id = shortTermFear(bout, 420);
    mockMvc
        .perform(get(bout.url()).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("Confirm Remove Curse cure")))
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.containsString("Confirm Dispel Evil and Good cure")));
    assertThat(afflictionRow(id)).containsEntry("state", "ACTIVE");
    mockMvc
        .perform(afflictionChange(bout, id, "CURE_REMOVE_CURSE").with(user("combat-one")))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(afflictionChange(bout, id, "CURE_REMOVE_CURSE"))
        .andExpect(status().isSeeOther());
    assertThat(afflictionRow(id)).containsEntry("state", "ENDED");
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT payload->>'spellKey' FROM combat_event WHERE encounter_id = ?
          AND payload->>'afflictionId' = ? AND type = 'AfflictionEnded'
        """,
                String.class,
                bout.id(),
                id.toString()))
        .isEqualTo("srd-5.1:remove-curse");
    assertThat(combatant(bout, bout.first()).conditions()).doesNotContain("srd-5.1:frightened");
  }

  private UUID shortTermFear(CombatFixture bout, int durationSeconds) throws Exception {
    var response =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/afflictions", bout.id())
                        .header("HX-Request", "true")
                        .param("targetId", bout.first().toString())
                        .param("definitionKey", "srd-5.1:madness-short-flight")
                        .param("source", "Horror")
                        .param("durationSeconds", Integer.toString(durationSeconds)))
                .andExpect(status().isOk())
                .andReturn());
    return UUID.fromString(response.path("affliction").path("afflictionId").asString());
  }

  private void castCalmEmotions(CombatFixture bout) throws Exception {
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:calm-emotions")
                .param("targetIds", bout.first().toString()))
        .andExpect(status().isSeeOther());
  }

  @Test
  void crawlerMucusCanBeResistedAtTheEndOfTheVictimsTurn() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 2, 20);
    submitBout(bout, "/start");
    var exposure =
        result(
                mockMvc
                    .perform(poison(bout, "srd-5.1:crawler-mucus"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("poison");
    UUID id = UUID.fromString(exposure.path("afflictionId").asString());
    assertThat(combatant(bout, bout.first()).conditions())
        .contains("srd-5.1:poisoned", "srd-5.1:paralyzed");
    endFixtureTurn(bout);
    assertThat(afflictionRow(id)).containsEntry("state", "ENDED");
    assertThat(combatant(bout, bout.first()).conditions())
        .doesNotContain("srd-5.1:poisoned", "srd-5.1:paralyzed");
  }

  @Test
  void takingDamageWakesAPoisonedCreatureWithoutEndingItsPoison() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 2, 19, 18);
    submitBout(bout, "/start");
    mockMvc.perform(poison(bout, "srd-5.1:oil-of-taggit")).andExpect(status().isOk());
    assertThat(combatant(bout, bout.first()).conditions())
        .contains("srd-5.1:poisoned", "srd-5.1:unconscious");
    endFixtureTurn(bout);
    mockMvc
        .perform(
            combatAction(bout.url() + "/attacks", bout.id())
                .param("actorId", bout.second().toString())
                .param("targetId", bout.first().toString())
                .param("attackKey", "unarmed"))
        .andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).conditions())
        .contains("srd-5.1:poisoned")
        .doesNotContain("srd-5.1:unconscious");
  }

  @Test
  void burntOthurFumesRepeatsOnTheVictimsTurnsUntilThreeSuccessfulSaves() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 20, 2, 1, 1, 1, 2, 3, 20, 20, 20);
    submitBout(bout, "/start");
    int hp = fighterHp(bout.left());
    mockMvc.perform(poison(bout, "srd-5.1:burnt-othur-fumes")).andExpect(status().isOk());
    assertThat(fighterHp(bout.left())).isEqualTo(hp);
    var application = poison(bout, "srd-5.1:burnt-othur-fumes");
    UUID instance = poisonId(application);
    assertThat(poisonId(application)).isEqualTo(instance);
    assertThat(afflictionRow(instance))
        .containsEntry("state", "ACTIVE")
        .containsEntry("progress", 0L);
    assertThat(fighterHp(bout.left())).isEqualTo(hp - 3);
    endFixtureTurn(bout);
    assertThat(fighterHp(bout.left())).isEqualTo(hp - 3);
    endFixtureTurn(bout);
    assertThat(fighterHp(bout.left())).isEqualTo(hp - 6);
    for (int successes = 1; successes <= 3; successes++) {
      endFixtureTurn(bout);
      endFixtureTurn(bout);
      assertThat(afflictionRow(instance)).containsEntry("progress", (long) successes);
    }
    assertThat(afflictionRow(instance)).containsEntry("state", "ENDED");
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(8)).nextInt(20);
  }

  @Test
  void dmCanRepeatATurnBasedPoisonInASceneAndReplayDoesNotRollAgain() throws Exception {
    var bout = combatFixture(false);
    String scene = createSpellScene(bout);
    forceCombatDice(2, 1, 1, 1, 20);
    UUID instance =
        poisonId(
            action(scene + "/poison-exposures", "combat-dm", bout.campaign(), bout.dm())
                .header("HX-Request", "true")
                .param("targetId", bout.left().toString())
                .param("poisonKey", "srd-5.1:burnt-othur-fumes")
                .param("source", "Inhaled"));
    mockMvc
        .perform(
            action(scene + "/affliction-changes", "combat-one", bout.campaign(), bout.dm())
                .param("targetId", bout.left().toString())
                .param("afflictionId", instance.toString())
                .param("operation", "REPEAT_POISON"))
        .andExpect(status().isForbidden());
    var repeat =
        action(scene + "/affliction-changes", "combat-dm", bout.campaign(), bout.dm())
            .header("HX-Request", "true")
            .param("targetId", bout.left().toString())
            .param("afflictionId", instance.toString())
            .param("operation", "REPEAT_POISON");
    mockMvc.perform(repeat).andExpect(status().isOk());
    mockMvc.perform(repeat).andExpect(status().isOk());
    assertThat(afflictionRow(instance)).containsEntry("progress", 1L);
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(2)).nextInt(20);
  }

  @Test
  void paleTinctureRepeatsAcrossEveryIntervalInAClockJumpAndLongRest() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 2, 1, 2, 1, 20, 20, 20, 20, 20, 20, 20);
    submitBout(bout, "/start");
    int hp = fighterHp(bout.left());
    UUID instance = poisonId(poison(bout, "srd-5.1:pale-tincture"));
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:poisoned");
    submitBout(bout, "/end");
    advanceEnvironmentClock(bout, 72, ClockUnit.HOURS);
    assertThat(afflictionRow(instance))
        .containsEntry("progress", 2L)
        .containsEntry("next_repeat_at_clock", 345_600L);
    assertThat(fighterHp(bout.left())).isEqualTo(hp - 2);
    mockMvc
        .perform(
            action(
                    "/campaigns/" + bout.campaign() + "/rests",
                    "combat-dm",
                    bout.campaign(),
                    bout.dm())
                .param("kind", "long")
                .param("durationMinutes", "7200")
                .param("confirmWarnings", "true")
                .param("participantIds", bout.left().toString()))
        .andExpect(status().isOk());
    assertThat(afflictionRow(instance))
        .containsEntry("progress", 7L)
        .containsEntry("state", "ENDED")
        .containsEntry("ended_at_clock", 691_200L);
    assertThat(fighterHp(bout.left())).isEqualTo(hp);
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT game_time_seconds FROM campaign_event
        WHERE campaign_id = ? AND payload->>'eventType' = 'PoisonSaveRepeated'
          AND (payload->'data')->>'afflictionId' = ?
        ORDER BY game_time_seconds
        """,
                Long.class,
                bout.campaign(),
                instance.toString()))
        .containsExactly(
            86_400L, 172_800L, 259_200L, 345_600L, 432_000L, 518_400L, 604_800L, 691_200L);
    // A further pulse cannot reroll a poison that has already ended.
    advanceEnvironmentClock(bout, 24, ClockUnit.HOURS);
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(11)).nextInt(20);
  }

  @Test
  void drowPoisonFailsByFiveExactlyAndShakingEndsOnlyItsUnconsciousness() throws Exception {
    var bout = combatFixture(false);
    // The fighter adds +2 Constitution save proficiency and no ability modifier.
    jdbcTemplate.update(
        "UPDATE pc_ability SET score = 10 WHERE player_character_id = ? AND ability = 'CON'",
        bout.left());
    forceCombatDice(19, 8, 7, 6);
    submitBout(bout, "/start");
    UUID mild = poisonId(poison(bout, "srd-5.1:drow-poison"));
    assertThat(combatant(bout, bout.first()).conditions())
        .contains("srd-5.1:poisoned")
        .doesNotContain("srd-5.1:unconscious");
    UUID severe = poisonId(poison(bout, "srd-5.1:drow-poison"));
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:unconscious");
    endFixtureTurn(bout);
    mockMvc
        .perform(
            combatAction(bout.url() + "/wake-ups", bout.id())
                .param("actorId", bout.second().toString())
                .param("targetId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).conditions())
        .contains("srd-5.1:poisoned")
        .doesNotContain("srd-5.1:unconscious");
    assertThat(afflictionRow(mild)).containsEntry("state", "ACTIVE");
    assertThat(afflictionRow(severe)).containsEntry("state", "ACTIVE");
  }

  private UUID poisonId(MockHttpServletRequestBuilder application) throws Exception {
    return UUID.fromString(
        result(mockMvc.perform(application).andExpect(status().isOk()).andReturn())
            .path("poison")
            .path("afflictionId")
            .asString());
  }

  @Test
  void midnightTearsKeepsOneDeadlineAndActivatesOnTheCampaignClock() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 20, 1, 1, 1, 1, 1, 1, 1, 1, 1);
    submitBout(bout, "/start");
    int hp = combatant(bout, bout.first()).health().current();
    var exposure = poison(bout, "srd-5.1:midnight-tears");
    var result =
        result(mockMvc.perform(exposure).andExpect(status().isOk()).andReturn()).path("poison");
    UUID instance = UUID.fromString(result.path("afflictionId").asString());
    assertThat(result.path("activationAt").asLong()).isEqualTo(57_600L);
    assertThat(combatant(bout, bout.first()).health().current()).isEqualTo(hp);
    mockMvc.perform(exposure).andExpect(status().isOk());
    submitBout(bout, "/end");
    advanceEnvironmentClock(bout, 15, ClockUnit.HOURS);
    assertThat(afflictionRow(instance)).containsEntry("activation_applied", false);
    var envelope = combatCampaignEnvelope(bout.campaign(), bout.dm());
    play.advance(bout.campaign(), bout.dm(), envelope, 1, ClockUnit.HOURS);
    play.advance(bout.campaign(), bout.dm(), envelope, 1, ClockUnit.HOURS);
    assertThat(afflictionRow(instance))
        .containsEntry("activation_applied", true)
        .containsEntry("ended_at_clock", 57_600L);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT hp_current::integer FROM player_character WHERE id = ?",
                Integer.class,
                bout.left()))
        .isEqualTo(hp - 4);
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM campaign_event WHERE action_id = ?
          AND type = 'SceneEnvironmentEvent' AND payload->>'eventType' = 'PoisonActivated'
          AND (payload->'data')->>'afflictionId' = ?
        """,
                Integer.class,
                envelope.actionId(),
                instance.toString()))
        .isOne();
  }

  @Test
  void poisonOnsetDuringALongRestPrecedesItsHealing() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 20, 1, 1, 1, 1, 1, 1, 1, 1, 1);
    advanceEnvironmentClock(bout, 15, ClockUnit.HOURS);
    submitBout(bout, "/start");
    int before = fighterHp(bout.left());
    var exposure =
        result(
                mockMvc
                    .perform(poison(bout, "srd-5.1:midnight-tears"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("poison");
    UUID instance = UUID.fromString(exposure.path("afflictionId").asString());
    submitBout(bout, "/end");
    mockMvc.perform(diseaseRest(bout, null)).andExpect(status().isOk());
    assertThat(afflictionRow(instance)).containsEntry("ended_at_clock", 57_600L);
    assertThat(fighterHp(bout.left())).isEqualTo(before);
  }

  @Test
  void midnightTearsAtMidnightWaitsOneDayAndCanBeCuredBeforeItActs() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "paladin", 4, "lay-on-hands-pool", 2);
    forceCombatDice(19, 8);
    advanceEnvironmentClock(bout, 16, ClockUnit.HOURS);
    submitBout(bout, "/start");
    var result =
        result(
                mockMvc
                    .perform(poison(bout, "srd-5.1:midnight-tears"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("poison");
    UUID instance = UUID.fromString(result.path("afflictionId").asString());
    assertThat(result.path("activationAt").asLong()).isEqualTo(57_600L + 86_400L);
    mockMvc.perform(layOnHands(bout, bout.first(), 0, instance)).andExpect(status().isSeeOther());
    submitBout(bout, "/end");
    advanceEnvironmentClock(bout, 24, ClockUnit.HOURS);
    assertThat(afflictionRow(instance))
        .containsEntry("activation_applied", false)
        .containsEntry("ended_at_clock", 57_600L);
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(2)).nextInt(20);
  }

  @Test
  void cackleFeverRollsIncubationOnceAndAThirdFailedSaveStartsLinkedMadness() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 1, 2, 2, 2, 45);
    submitBout(bout, "/start");
    var disease = srdDisease(bout, "cackle-fever");
    var applied =
        result(mockMvc.perform(disease).andExpect(status().isOk()).andReturn()).path("affliction");
    UUID instance = UUID.fromString(applied.path("afflictionId").asString());
    mockMvc.perform(disease).andExpect(status().isOk());
    assertThat(afflictionRow(instance))
        .containsEntry("activation_at_clock", 3_600L)
        .containsEntry("activation_applied", false);
    mockMvc
        .perform(
            get("/campaigns/" + bout.campaign() + "/characters/" + bout.left())
                .with(user("combat-one")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Cackle Fever"))));
    submitBout(bout, "/end");
    advanceEnvironmentClock(bout, 1, ClockUnit.HOURS);
    for (int failed = 1; failed <= 3; failed++) {
      mockMvc.perform(diseaseRest(bout, instance)).andExpect(status().isOk());
      assertThat(afflictionRow(instance)).containsEntry("progress", (long) failed);
    }
    assertThat(afflictionRow(instance)).containsEntry("state", "ENDED");
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT kind FROM affliction WHERE caused_by = ? AND character_id = ? AND state = 'ACTIVE'
        """,
                String.class,
                instance,
                bout.left()))
        .isEqualTo("MADNESS_INDEFINITE");
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(1)).nextInt(4);
  }

  @Test
  void cackleFeverSaveDropsItsDcAndCuresItAtZero() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 1, 20, 6, 20, 6, 20, 6);
    submitBout(bout, "/start");
    UUID instance = diseaseInstance(bout, "cackle-fever");
    submitBout(bout, "/end");
    advanceEnvironmentClock(bout, 1, ClockUnit.HOURS);
    for (long dc : new long[] {7L, 1L, 0L}) {
      mockMvc.perform(diseaseRest(bout, instance)).andExpect(status().isOk());
      assertThat(afflictionRow(instance)).containsEntry("current_dc", dc);
    }
    assertThat(afflictionRow(instance)).containsEntry("state", "ENDED");
  }

  @Test
  void sewerPlagueSymptomsAndRestSavesChangeExhaustionOneLevelAtATime() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 1, 2, 20, 20);
    submitBout(bout, "/start");
    UUID instance = diseaseInstance(bout, "sewer-plague");
    assertThat(exhaustion(bout)).isZero();
    submitBout(bout, "/end");
    advanceEnvironmentClock(bout, 24, ClockUnit.HOURS);
    assertThat(exhaustion(bout)).isOne();
    for (int level : new int[] {2, 1, 0}) {
      mockMvc.perform(diseaseRest(bout, instance)).andExpect(status().isOk());
      assertThat(exhaustion(bout)).isEqualTo(level);
    }
    assertThat(afflictionRow(instance)).containsEntry("state", "ENDED");
  }

  @Test
  void sightRotLongRestsReachBlindnessAtFiveAndRemoveItOnCure() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8);
    submitBout(bout, "/start");
    UUID instance = diseaseInstance(bout, "sight-rot");
    submitBout(bout, "/end");
    advanceEnvironmentClock(bout, 24, ClockUnit.HOURS);
    assertThat(afflictionRow(instance)).containsEntry("progress", 1L);
    for (long progress = 2; progress <= 5; progress++) {
      mockMvc.perform(diseaseRest(bout, null)).andExpect(status().isOk());
      assertThat(afflictionRow(instance)).containsEntry("progress", progress);
    }
    var character = "/campaigns/" + bout.campaign() + "/characters/" + bout.left();
    mockMvc
        .perform(get(character).with(user("combat-one")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Sight Rot")));
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM player_character WHERE id = ?
            AND condition_effects::text LIKE '%blinded%'
        """,
                Integer.class, bout.left()))
        .isOne();
  }

  private UUID diseaseInstance(CombatFixture bout, String key) throws Exception {
    return UUID.fromString(
        result(mockMvc.perform(srdDisease(bout, key)).andExpect(status().isOk()).andReturn())
            .path("affliction")
            .path("afflictionId")
            .asString());
  }

  private MockHttpServletRequestBuilder srdDisease(CombatFixture bout, String key) {
    return combatAction(bout.url() + "/afflictions", bout.id())
        .header("HX-Request", "true")
        .param("targetId", bout.first().toString())
        .param("definitionKey", "srd-5.1:" + key)
        .param("source", "Disease exposure");
  }

  private MockHttpServletRequestBuilder diseaseRest(CombatFixture bout, UUID instance) {
    var rest =
        action("/campaigns/" + bout.campaign() + "/rests", "combat-dm", bout.campaign(), bout.dm())
            .param("kind", "long")
            .param("durationMinutes", "1440")
            .param("participantIds", bout.left().toString())
            .param("ateAndDrank[" + bout.left() + "]", "no");
    return instance == null ? rest : rest.param("diseaseSaveIds", instance.toString());
  }

  private Map<String, Object> afflictionRow(UUID instance) {
    return jdbcTemplate.queryForMap(
        """
        SELECT state, progress, current_dc, activation_applied, activation_at_clock, ended_at_clock,
               next_repeat_at_clock
        FROM affliction WHERE id = ?
        """,
        instance);
  }

  private void advanceEnvironmentClock(CombatFixture bout, int amount, ClockUnit unit) {
    play.advance(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        amount,
        unit);
  }

  private int exhaustion(CombatFixture bout) {
    return jdbcTemplate.queryForObject(
        "SELECT exhaustion::integer FROM player_character WHERE id = ?",
        Integer.class,
        bout.left());
  }

  private MockHttpServletRequestBuilder poison(CombatFixture bout) {
    return poison(bout, "step7-test:practice-poison");
  }

  private MockHttpServletRequestBuilder poison(CombatFixture bout, String key) {
    return combatAction(bout.url() + "/poison-exposures", bout.id())
        .header("HX-Request", "true")
        .param("targetId", bout.first().toString())
        .param("poisonKey", key)
        .param("source", "Practice needle");
  }

  @Test
  void aManualClockJumpExpiresCharacterAfflictionsAfterCombat() throws Exception {
    var bout = combatFixture(true);
    forceCombatDice(19, 8);
    submitBout(bout, "/start");
    var started =
        result(
                mockMvc
                    .perform(
                        combatAction(bout.url() + "/afflictions", bout.id())
                            .header("HX-Request", "true")
                            .param("targetId", bout.first().toString())
                            .param("definitionKey", "step7-test:practice-paralysis")
                            .param("source", "Ruined temple")
                            .param("durationSeconds", "240"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("affliction");
    UUID instance = UUID.fromString(started.path("afflictionId").asString());
    submitBout(bout, "/end");

    var clock = combatCampaignEnvelope(bout.campaign(), bout.dm());
    String path = "/campaigns/" + bout.campaign() + "/clock/advances";
    var advance =
        post(path)
            .with(user("combat-dm"))
            .with(csrf())
            .param("expectedVersion", Long.toString(clock.expectedVersion()))
            .param("actionId", clock.actionId().toString())
            .param("amount", "3")
            .param("unit", "hours");
    mockMvc.perform(advance).andExpect(status().isSeeOther());
    mockMvc.perform(advance).andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT state, ended_at_clock FROM affliction WHERE id = ?", instance))
        .containsEntry("state", "ENDED")
        .containsEntry("ended_at_clock", 240L);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign_event WHERE type = 'AfflictionEnded' AND payload->>'afflictionId' = ?",
                Integer.class,
                instance.toString()))
        .isOne();
  }

  @Test
  void manualClockAdvanceEntersChokingWithoutSpendingAnyTurns() throws Exception {
    var bout = combatFixture(false);
    jdbcTemplate.update(
        "UPDATE pc_ability SET score = 8 WHERE player_character_id = ? AND ability = 'CON'",
        bout.left());
    forceCombatDice(19, 8);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/breath-changes", bout.id())
                .param("targetId", bout.first().toString())
                .param("breath", "HOLD"))
        .andExpect(status().isSeeOther());
    advanceEnvironmentClock(bout, 1, ClockUnit.MINUTES);
    var breath = combatant(bout, bout.first()).breath();
    assertThat(breath.state().name()).isEqualTo("CHOKING");
    assertThat(breath.roundsLeft()).isOne();
    assertThat(breath.suffocating()).isFalse();
  }

  @Test
  void breathRunsOnTheClockAndSuffocationBlocksRecovery() throws Exception {
    var bout = combatFixture(false);
    jdbcTemplate.update(
        "UPDATE pc_ability SET score = 8 WHERE player_character_id = ? AND ability = 'CON'",
        bout.left());
    UUID healer =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(healer, "bard", 5, "healing-word");
    forceCombatDice(19, 8, 20, 4, 19, 11, 4);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/breath-changes", bout.id())
                .param("targetId", bout.first().toString())
                .param("breath", "HOLD"))
        .andExpect(status().isSeeOther());
    for (int turn = 0; turn < 10; turn++) endFixtureTurn(bout);
    assertThat(fighterHp(bout.left())).isPositive();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT breath_state FROM combatant WHERE id = ?", String.class, bout.first()))
        .isEqualTo("CHOKING");
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    assertThat(fighterHp(bout.left())).isZero();
    mockMvc
        .perform(
            combatAction(bout.url() + "/death-saves", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(fighterHp(bout.left())).isZero();
    endFixtureTurn(bout);
    var heal =
        combatAction(bout.url() + "/spells", bout.id())
            .param("actorId", bout.second().toString())
            .param("spellKey", "srd-5.1:healing-word")
            .param("targetIds", bout.first().toString());
    mockMvc.perform(heal).andExpect(status().isSeeOther());
    assertThat(fighterHp(bout.left())).isZero();
    mockMvc
        .perform(
            combatAction(bout.url() + "/stabilizations", bout.id())
                .param("actorId", bout.second().toString())
                .param("targetId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            lairView(bout).combatants().stream()
                .filter(entry -> entry.id().equals(bout.first()))
                .findFirst()
                .orElseThrow()
                .health()
                .state()
                .name())
        .isEqualTo("DYING");
    mockMvc
        .perform(
            combatAction(bout.url() + "/breath-changes", bout.id())
                .param("targetId", bout.first().toString())
                .param("breath", "BREATHE"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT suffocating FROM combatant WHERE id = ?", Boolean.class, bout.first()))
        .isFalse();
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.second().toString())
                .param("spellKey", "srd-5.1:healing-word")
                .param("targetIds", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(fighterHp(bout.left())).isPositive();
  }

  @Test
  void characterSheetsAndMonsterCardsShowTheirSenses() throws Exception {
    var bout = combatFixture(false);
    mockMvc
        .perform(
            get("/campaigns/" + bout.campaign() + "/characters/" + bout.left())
                .with(user("combat-one")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Normal sight")));
    mockMvc
        .perform(
            get("/campaigns/" + bout.campaign() + "/rules/monsters")
                .param("q", "Goblin")
                .with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Darkvision 60 ft.")));
  }

  @Test
  void scenePerceptionUsesThePerceivedCreaturesOverrideBeforeAmbientLight() throws Exception {
    var bout = combatFixture(false);
    String scene = createSpellScene(bout);
    UUID target =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    mockMvc
        .perform(
            action(scene + "/light-overrides", "combat-dm", bout.campaign(), bout.dm())
                .param("characterId", target.toString())
                .param("light", "DIM"))
        .andExpect(status().isSeeOther());

    forceCombatDice(16, 5, 16, 16);
    var inDim = scenePerception(bout, scene, target);
    var inAmbient = scenePerception(bout, scene, null);
    assertThat(inDim.path("lightPenalty").asInt()).isEqualTo(5);
    assertThat(inAmbient.path("lightPenalty").asInt()).isZero();
    assertThat(inDim.path("passivePerception").asInt())
        .isEqualTo(inAmbient.path("passivePerception").asInt() - 5);

    mockMvc
        .perform(
            action(scene + "/light-overrides", "combat-dm", bout.campaign(), bout.dm())
                .param("characterId", target.toString())
                .param("light", ""))
        .andExpect(status().isSeeOther());
    assertThat(scenePerception(bout, scene, target).path("lightPenalty").asInt()).isZero();
  }

  private tools.jackson.databind.JsonNode scenePerception(
      CombatFixture bout, String scene, UUID target) throws Exception {
    var check =
        action(scene + "/ability-checks", "combat-dm", bout.campaign(), bout.dm())
            .header("HX-Request", "true")
            .param("ability", "wis")
            .param("skillKey", "perception")
            .param("sightBased", "true")
            .param("subjectIds", bout.left().toString());
    if (target != null) check.param("perceivedCharacterId", target.toString());
    return result(mockMvc.perform(check).andExpect(status().isOk()).andReturn())
        .path("outcomes")
        .get(0);
  }

  @Test
  void manuallyTriggeredEncounterHazardAppliesItsDamageOnlyOnce() throws Exception {
    var bout = combatFixture(true);
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "step7-test:hidden-needle"))
        .andExpect(status().isSeeOther());
    UUID hazard =
        jdbcTemplate.queryForObject(
            "SELECT id FROM hazard_instance WHERE definition_key = ?",
            UUID.class,
            "step7-test:hidden-needle");
    forceCombatDice(19, 8, 3);
    submitBout(bout, "/start");
    int beforeHp = fighterHp(bout.left());
    var trigger =
        combatAction(bout.url() + "/hazard-triggers", bout.id())
            .header("HX-Request", "true")
            .param("hazardId", hazard.toString())
            .param("targetIds", bout.first().toString());
    var result = result(mockMvc.perform(trigger).andExpect(status().isOk()).andReturn());
    assertThat(result.path("hazard").path("state").asString()).isEqualTo("SPENT");
    assertThat(fighterHp(bout.left())).isEqualTo(beforeHp - 3);
    mockMvc.perform(trigger).andExpect(status().isOk());
    assertThat(fighterHp(bout.left())).isEqualTo(beforeHp - 3);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM hazard_trigger_log WHERE hazard_instance_id = ?",
                Integer.class,
                hazard))
        .isEqualTo(1);
  }

  @Test
  void aSceneCanResolveAHazardAndApplyAnAfflictionWithoutStartingCombat() throws Exception {
    var bout = combatFixture(true);
    String scene = createSpellScene(bout);
    String otherScene = createSpellScene(bout);
    mockMvc
        .perform(
            action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "step7-test:hidden-needle"))
        .andExpect(status().isSeeOther());
    UUID hazard =
        jdbcTemplate.queryForObject(
            "SELECT id FROM hazard_instance WHERE definition_key = ?",
            UUID.class,
            "step7-test:hidden-needle");
    mockMvc
        .perform(
            action(otherScene + "/hazard-triggers", "combat-dm", bout.campaign(), bout.dm())
                .param("hazardId", hazard.toString())
                .param("targetIds", bout.left().toString()))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            action(scene + "/hazard-triggers", "combat-one", bout.campaign(), bout.dm())
                .param("hazardId", hazard.toString())
                .param("targetIds", bout.left().toString()))
        .andExpect(status().isForbidden());
    int hp = fighterHp(bout.left());
    forceCombatDice(3, 2);
    var trigger =
        action(scene + "/hazard-triggers", "combat-dm", bout.campaign(), bout.dm())
            .header("HX-Request", "true")
            .param("hazardId", hazard.toString())
            .param("targetIds", bout.left().toString());
    var fired =
        result(mockMvc.perform(trigger).andExpect(status().isOk()).andReturn()).path("hazard");
    assertThat(fired.path("state").asString()).isEqualTo("SPENT");
    assertThat(fighterHp(bout.left())).isEqualTo(hp - 3);
    mockMvc.perform(trigger).andExpect(status().isOk());
    assertThat(fighterHp(bout.left())).isEqualTo(hp - 3);
    var started =
        result(
                mockMvc
                    .perform(
                        action(scene + "/afflictions", "combat-dm", bout.campaign(), bout.dm())
                            .header("HX-Request", "true")
                            .param("targetId", bout.left().toString())
                            .param("definitionKey", "step7-test:practice-paralysis")
                            .param("source", "Practice hazard")
                            .param("saveAbility", "wis")
                            .param("saveDc", "12")
                            .param("durationSeconds", "60"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("affliction");
    assertThat(started.path("applied").asBoolean()).isTrue();
    UUID instance = UUID.fromString(started.path("afflictionId").asString());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT character_id FROM affliction WHERE id = ?", UUID.class, instance))
        .isEqualTo(bout.left());
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isZero();
  }

  @Test
  void aDiscoveredSceneHazardIsRevealedAndDisarmingUsesTheAuthoredDc() throws Exception {
    var bout = combatFixture(true);
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "step7-test:hidden-needle"))
        .andExpect(status().isSeeOther());
    UUID trap =
        jdbcTemplate.queryForObject(
            "SELECT id FROM hazard_instance WHERE definition_key = 'step7-test:hidden-needle'",
            UUID.class);
    String campaignPage = "/campaigns/" + bout.campaign();
    String hazardName = "Hidden practice needle";
    mockMvc
        .perform(get(campaignPage).with(user("combat-one")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(hazardName))));
    forceCombatDice(4, 18, 17);
    assertThat(sceneHazardCheck(bout, scene, trap, "SEARCH").path("outcome").asString())
        .isEqualTo("FAILURE");
    var found = sceneHazardCheck(bout, scene, trap, "SEARCH");
    assertThat(found.path("outcome").asString()).isEqualTo("SUCCESS");
    assertThat(found.path("dc").asInt()).isEqualTo(15);
    mockMvc
        .perform(get(campaignPage).with(user("combat-one")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString(hazardName)));
    var disabled = sceneHazardCheck(bout, scene, trap, "DISARM");
    assertThat(disabled.path("outcome").asString()).isEqualTo("SUCCESS");
    assertThat(disabled.path("dc").asInt()).isEqualTo(14);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT state FROM hazard_instance WHERE id = ?", String.class, trap))
        .isEqualTo("DISABLED");
  }

  @Test
  void arcanaAndConfirmedSpellsUseTheMagicTrapDetectionAndDisableRules() throws Exception {
    var bout = combatFixture(true);
    String scene = createSpellScene(bout);
    mockMvc
        .perform(
            action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "step7-test:hidden-needle"))
        .andExpect(status().isSeeOther());
    UUID trap =
        jdbcTemplate.queryForObject(
            "SELECT id FROM hazard_instance WHERE definition_key = 'step7-test:hidden-needle'",
            UUID.class);
    assertThat(
            magicTrapCheck(bout, scene, trap, "DETECT_MAGIC", null, null, true)
                .path("state")
                .asString())
        .isEqualTo("DETECTED");
    assertThat(
            magicTrapCheck(bout, scene, trap, "DISPEL_MAGIC", null, "13", true)
                .path("outcome")
                .asString())
        .isEqualTo("FAILURE");
    var disabled = magicTrapCheck(bout, scene, trap, "DISPEL_MAGIC", null, "14", true);
    assertThat(disabled.path("dc").asInt()).isEqualTo(14);
    assertThat(disabled.path("state").asString()).isEqualTo("DISABLED");

    mockMvc
        .perform(
            action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "step7-test:hidden-needle"))
        .andExpect(status().isSeeOther());
    UUID hidden =
        jdbcTemplate.queryForObject(
            "SELECT id FROM hazard_instance WHERE definition_key = 'step7-test:hidden-needle' AND id <> ?",
            UUID.class,
            trap);
    forceCombatDice(19);
    var arcana = magicTrapCheck(bout, scene, hidden, "SEARCH", "arcana", null, true);
    assertThat(arcana.path("dc").asInt()).isEqualTo(15);
    assertThat(arcana.path("state").asString()).isEqualTo("DETECTED");
  }

  private tools.jackson.databind.JsonNode magicTrapCheck(
      CombatFixture bout,
      String scene,
      UUID trap,
      String operation,
      String skill,
      String total,
      boolean magic)
      throws Exception {
    var request =
        action(scene + "/hazard-checks", "combat-dm", bout.campaign(), bout.dm())
            .header("HX-Request", "true")
            .param("hazardId", trap.toString())
            .param("observerId", bout.left().toString())
            .param("operation", operation)
            .param("magicTrap", Boolean.toString(magic));
    if (skill != null) request.param("skillKey", skill);
    if (total != null) request.param("checkTotal", total);
    return result(mockMvc.perform(request).andExpect(status().isOk()).andReturn())
        .path("hazardCheck");
  }

  private tools.jackson.databind.JsonNode sceneHazardCheck(
      CombatFixture bout, String scene, UUID trap, String operation) throws Exception {
    return result(
            mockMvc
                .perform(
                    action(scene + "/hazard-checks", "combat-dm", bout.campaign(), bout.dm())
                        .header("HX-Request", "true")
                        .param("hazardId", trap.toString())
                        .param("observerId", bout.left().toString())
                        .param("operation", operation))
                .andExpect(status().isOk())
                .andReturn())
        .path("hazardCheck");
  }

  @Test
  void countedHazardAttacksPickTargetsWithReplacementAndSkipAnEmptyArea() throws Exception {
    var bout = combatFixture(true);
    UUID monster = addLairMonster(bout, "srd-5.1:rust-monster");
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    for (int i = 0; i < 2; i++) {
      mockMvc
          .perform(
              action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm())
                  .param("hazardKey", "srd-5.1:poison-darts"))
          .andExpect(status().isSeeOther());
    }
    var hazards =
        jdbcTemplate.queryForList(
            "SELECT id FROM hazard_instance WHERE definition_key = 'srd-5.1:poison-darts' ORDER BY id",
            UUID.class);
    forceCombatDice(19, 8, 7, 1, 18, 1, 19, 1, 1, 1, 1, 2, 1, 3, 1);
    submitBout(bout, "/start");
    var targets =
        new String[] {bout.first().toString(), bout.second().toString(), monster.toString()};
    mockMvc
        .perform(
            combatAction(bout.url() + "/hazard-triggers", bout.id())
                .with(user("combat-one"))
                .param("hazardId", hazards.getFirst().toString())
                .param("confirmTrigger", "true")
                .param("targetIds", targets))
        .andExpect(status().isForbidden());
    int health = fighterHp(bout.left());
    mockMvc
        .perform(
            combatAction(bout.url() + "/hazard-triggers", bout.id())
                .param("hazardId", hazards.getFirst().toString())
                .param("confirmTrigger", "true")
                .param("targetIds", targets))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'targetId' FROM combat_event
        WHERE encounter_id = ? AND type = 'HazardTargetPicked' ORDER BY seq
        """,
                String.class,
                bout.id()))
        .containsExactly(targets[0], targets[0], targets[1], targets[2]);
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'hit' FROM combat_event
        WHERE encounter_id = ? AND type = 'HazardAttacked' ORDER BY seq
        """,
                String.class,
                bout.id()))
        .containsExactly("true", "false", "false", "false");
    assertThat(fighterHp(bout.left())).isEqualTo(health - 2);
    mockMvc
        .perform(
            combatAction(bout.url() + "/hazard-triggers", bout.id())
                .param("hazardId", hazards.getLast().toString())
                .param("confirmTrigger", "true"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'HazardAttacksHitNothing'
        """,
                Integer.class,
                bout.id()))
        .isOne();
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(8)).nextInt(20);
    org.mockito.Mockito.verify(combatDice, org.mockito.Mockito.times(4)).nextInt(3);
  }

  @Test
  void aHiddenSceneHazardSurvivesRestartAndIsOnlyVisibleToTheDm() throws Exception {
    var bout = combatFixture(true);
    String scene = createSpellScene(bout);
    UUID sceneId = UUID.fromString(scene.substring(scene.lastIndexOf('/') + 1));
    String key = "step7-test:hidden-needle";
    var placement =
        action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm()).param("hazardKey", key);
    mockMvc.perform(placement).andExpect(status().isSeeOther());
    mockMvc.perform(placement).andExpect(status().isSeeOther());
    mockMvc
        .perform(get(scene).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Hidden practice needle")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("HIDDEN")));
    mockMvc.perform(get(scene).with(user("combat-one"))).andExpect(status().isForbidden());
    mockMvc
        .perform(
            action(scene + "/hazards", "combat-one", bout.campaign(), bout.dm())
                .param("hazardKey", key))
        .andExpect(status().isForbidden());

    try (var restarted = restartWithDice(new EncounterDice())) {
      var db = restarted.getBean(org.springframework.jdbc.core.simple.JdbcClient.class);
      assertThat(
              db.sql("SELECT state FROM hazard_instance WHERE scene_id = ? AND definition_key = ?")
                  .params(sceneId, key)
                  .query(String.class)
                  .list())
          .containsExactly("HIDDEN");
    }
  }

  @Test
  void fallCalculatorAppliesTheLandingOnceAndAllowsASoftLanding() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 2, 2, 2);
    submitBout(bout, "/start");
    int before = fighterHp(bout.left());
    var fall =
        combatAction(bout.url() + "/falls", bout.id())
            .header("HX-Request", "true")
            .param("targetId", bout.first().toString())
            .param("distanceFeet", "35");
    var landed = result(mockMvc.perform(fall).andExpect(status().isOk()).andReturn()).path("fall");
    assertThat(landed.path("roundedFeet").asInt()).isEqualTo(30);
    assertThat(landed.path("damageDice").asInt()).isEqualTo(3);
    assertThat(landed.path("prone").asBoolean()).isTrue();
    assertThat(fighterHp(bout.left())).isEqualTo(before - 6);
    var replay = result(mockMvc.perform(fall).andExpect(status().isOk()).andReturn()).path("fall");
    assertThat(replay).isEqualTo(landed);
    assertThat(fighterHp(bout.left())).isEqualTo(before - 6);

    UUID otherCharacter =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    int other = fighterHp(otherCharacter);
    var soft =
        combatAction(bout.url() + "/falls", bout.id())
            .header("HX-Request", "true")
            .param("targetId", bout.second().toString())
            .param("distanceFeet", "1000")
            .param("overrideDice", "0");
    var safe = result(mockMvc.perform(soft).andExpect(status().isOk()).andReturn()).path("fall");
    assertThat(safe.path("damageDice").asInt()).isZero();
    assertThat(safe.path("prone").asBoolean()).isFalse();
    assertThat(fighterHp(otherCharacter)).isEqualTo(other);
  }

  @Test
  void anEncounterCreatureLightOverrideAffectsOnlySightChecks() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 8, 19, 4, 19, 4, 19, 19);
    submitBout(bout, "/start");
    String endpoint = bout.url() + "/light-overrides";
    mockMvc
        .perform(
            combatAction(endpoint, bout.id())
                .with(user("combat-one"))
                .param("targetId", bout.first().toString())
                .param("light", "DIM"))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            combatAction(endpoint, bout.id())
                .param("targetId", bout.first().toString())
                .param("light", "DIM"))
        .andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).lightOverride())
        .isEqualTo(com.github.sbadolankaur.rpg.engine.light.LightLevel.DIM);
    var dim =
        result(
                mockMvc
                    .perform(encounterPerception(bout, "sight"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("outcomes")
            .get(0);
    assertThat(dim.path("lightPenalty").asInt()).isEqualTo(5);
    assertThat(dim.path("roll").path("terms").get(0).path("dice").size()).isEqualTo(2);
    var explicitlySightBased =
        result(
                mockMvc
                    .perform(encounterPerception(bout, null).param("requiresSight", "true"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("outcomes")
            .get(0);
    assertThat(explicitlySightBased.path("lightPenalty").asInt()).isEqualTo(5);
    assertThat(explicitlySightBased.path("roll").path("mode").asString()).isEqualTo("DISADVANTAGE");
    var otherwise =
        result(
                mockMvc
                    .perform(encounterPerception(bout, "hearing"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("outcomes")
            .get(0);
    assertThat(otherwise.path("roll").path("terms").get(0).path("dice").size()).isOne();
    mockMvc
        .perform(
            combatAction(endpoint, bout.id())
                .param("targetId", bout.first().toString())
                .param("light", "AMBIENT"))
        .andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).lightOverride()).isNull();
    var clear =
        result(
                mockMvc
                    .perform(encounterPerception(bout, "sight"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("outcomes")
            .get(0);
    assertThat(clear.path("lightPenalty").asInt()).isZero();
  }

  @Test
  void blindActorsFailOnlyFlaggedAbilityChecksAndStillRollFlaggedSaves() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(19, 12, 16, 15);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            conditionCorrection(
                bout, bout.first(), "srd-5.1:blinded", bout.second(), "add-condition"))
        .andExpect(status().isSeeOther());
    var blocked =
        result(
                mockMvc
                    .perform(encounterPerception(bout, null).param("requiresSight", "true"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("outcomes")
            .path(0);
    assertThat(blocked.path("automaticFailure").asBoolean()).isTrue();
    assertThat(blocked.has("roll")).isFalse();
    var hearing =
        result(
                mockMvc
                    .perform(encounterPerception(bout, null))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("outcomes")
            .path(0);
    assertThat(hearing.path("roll").path("mode").asString()).isEqualTo("NORMAL");
    var save =
        result(
                mockMvc
                    .perform(
                        combatAction(bout.url() + "/saving-throws", bout.id())
                            .header("HX-Request", "true")
                            .param("actorId", bout.first().toString())
                            .param("targetIds", bout.first().toString())
                            .param("ability", "wis")
                            .param("requiresSight", "true")
                            .param("dc", "10"))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("outcomes")
            .path(0);
    assertThat(save.path("automaticFailure").asBoolean()).isFalse();
    assertThat(save.path("roll").path("mode").asString()).isEqualTo("NORMAL");
  }

  private MockHttpServletRequestBuilder encounterPerception(CombatFixture bout, String sense) {
    var request =
        combatAction(bout.url() + "/ability-checks", bout.id())
            .header("HX-Request", "true")
            .param("actorId", bout.first().toString())
            .param("subjectIds", bout.first().toString())
            .param("ability", "wis")
            .param("skillKey", "perception");
    if (sense != null) request.param("sense", sense);
    return request;
  }

  @Test
  void dimSceneAppliesOnlyToChecksThatRelyOnSight() throws Exception {
    var bout = combatFixture(false);
    String scene = createSpellScene(bout);
    mockMvc
        .perform(
            action(scene + "/edits", "combat-dm", bout.campaign(), bout.dm())
                .param("name", "Dim corridor")
                .param("light", "DIM")
                .param("sunlit", "false"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(get(scene).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Dim light")));
    forceCombatDice(17, 4, 17);
    var sight =
        result(
                mockMvc
                    .perform(
                        action(scene + "/ability-checks", "combat-dm", bout.campaign(), bout.dm())
                            .header("HX-Request", "true")
                            .param("ability", "wis")
                            .param("skillKey", "perception")
                            .param("sightBased", "true")
                            .param("subjectIds", bout.left().toString()))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("outcomes")
            .get(0);
    assertThat(sight.path("roll").path("terms").get(0).path("dice").size()).isEqualTo(2);
    assertThat(sight.path("lightPenalty").asInt()).isEqualTo(5);

    var hearing =
        result(
                mockMvc
                    .perform(
                        action(scene + "/ability-checks", "combat-dm", bout.campaign(), bout.dm())
                            .header("HX-Request", "true")
                            .param("ability", "wis")
                            .param("skillKey", "perception")
                            .param("subjectIds", bout.left().toString()))
                    .andExpect(status().isOk())
                    .andReturn())
            .path("outcomes")
            .get(0);
    assertThat(hearing.path("roll").path("terms").get(0).path("dice").size()).isEqualTo(1);
    assertThat(hearing.path("lightPenalty").asInt()).isZero();
  }

  @Test
  void sceneCheckReplaysAnInspirationDieAndFreezesTheSceneAndSubject() throws Exception {
    var bout = combatFixture(false);
    var scene =
        play.saveScene(
            bout.campaign(),
            bout.dm(),
            combatCampaignEnvelope(bout.campaign(), bout.dm()),
            null,
            new com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.SceneInput(
                "Investigation",
                null,
                com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light.BRIGHT));
    String sceneId = scene.data().path("sceneId").asString();
    String base = "/campaigns/" + bout.campaign();
    String scenePath = base + "/scenes/" + sceneId;
    jdbcTemplate.update(
        """
        UPDATE player_character SET bardic_inspiration = '{"dieFaces":6,"endsAt":600}'::jsonb WHERE id = ?
        """,
        bout.left());
    forceCombatDice(8, 6);
    var opening =
        action(scenePath + "/ability-checks", "combat-dm", bout.campaign(), bout.dm())
            .header("HX-Request", "true")
            .param("ability", "str")
            .param("dc", "15")
            .param("subjectIds", bout.left().toString());
    var waiting = result(mockMvc.perform(opening).andExpect(status().isOk()).andReturn());
    assertThat(waiting.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("AFTER_CHECK_ROLL");
    mockMvc
        .perform(get(scenePath + "/reaction").with(user("combat-dm")).header("HX-Request", "true"))
        .andExpect(status().isOk())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("Use Bardic Inspiration")));
    mockMvc
        .perform(
            action(scenePath + "/edits", "combat-dm", bout.campaign(), bout.dm())
                .accept("application/problem+json")
                .param("name", "Frozen")
                .param("light", "BRIGHT"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REACTION_PENDING"));
    mockMvc
        .perform(
            action(
                    base + "/characters/" + bout.left() + "/edits",
                    "combat-dm",
                    bout.campaign(),
                    bout.dm())
                .accept("application/problem+json")
                .param("section", "details")
                .param("name", "Frozen"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REACTION_PENDING"));
    String answer = base + "/reactions/" + waiting.path("awaitingReaction").asString() + "/answers";
    var choice =
        action(answer, "combat-dm", bout.campaign(), bout.dm())
            .header("HX-Request", "true")
            .param("deciderId", bout.left().toString())
            .param("choice", "use")
            .param("optionKey", "bardic-inspiration");
    var completed = result(mockMvc.perform(choice).andExpect(status().isOk()).andReturn());
    assertThat(completed.path("outcomes").get(0).path("roll").path("naturalD20").asInt())
        .isEqualTo(8);
    assertThat(completed.path("outcomes").get(0).path("success").asBoolean()).isTrue();
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pending_reaction", Long.class))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM player_character WHERE bardic_inspiration IS NOT NULL",
                Long.class))
        .isZero();
  }

  @Test
  void bundledClassesCreateAndReachTheirApprovedLevelThreeFeatures() throws Exception {
    UUID dm = characterAccount("class-dm", true);
    UUID rogueOwner = characterAccount("class-rogue", false);
    UUID bardOwner = characterAccount("class-bard", false);
    UUID paladinOwner = characterAccount("class-paladin", false);
    UUID campaign = campaigns.create(dm, "Class rules").id();
    joinFixture(campaign, rogueOwner, bardOwner, paladinOwner);
    String base = "/campaigns/" + campaign + "/characters";

    UUID rogue =
        createClassCharacter(
            base,
            campaign,
            rogueOwner,
            "class-rogue",
            "rogue",
            new String[] {"athletics", "perception", "stealth", "investigation"},
            "athletics",
            "thieves_tools");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pc_proficiency WHERE player_character_id = ? AND kind = 'expertise'",
                Long.class,
                rogue))
        .isEqualTo(2);
    mockMvc
        .perform(get(base + "/" + rogue).with(user("class-rogue")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Sneak Attack")));

    UUID bard =
        createClassCharacter(
            base,
            campaign,
            bardOwner,
            "class-bard",
            "bard",
            new String[] {"athletics", "perception", "performance"});
    var bardSheet = base + "/" + bard;
    grantClassLevel(bardSheet, campaign, dm);
    mockMvc
        .perform(
            action(bardSheet + "/level-ups", "class-bard", campaign, bardOwner)
                .param("step", "review")
                .param("learnedSpellKeys", "srd-5.1:sleep")
                .param("hitPointMethod", "average"))
        .andExpect(status().isSeeOther());
    grantClassLevel(bardSheet, campaign, dm);
    mockMvc
        .perform(
            action(bardSheet + "/level-ups", "class-bard", campaign, bardOwner)
                .param("step", "review")
                .param("hitPointMethod", "average")
                .param("subclassKey", "srd-5.1:college-of-lore")
                .param("learnedSpellKeys", "srd-5.1:hold-person")
                .param("bonusSkills", "stealth", "persuasion", "arcana")
                .param("expertiseChoices", "stealth", "performance"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pc_proficiency WHERE player_character_id = ? AND source = 'srd-5.1:college-of-lore'",
                Long.class,
                bard))
        .isEqualTo(3);
    var bardPage =
        mockMvc
            .perform(get(bardSheet).with(user("class-bard")))
            .andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("Cutting Words")))
            .andReturn();
    assertThat(bardPage.getModelAndView().getModel().get("sheet"))
        .hasFieldOrPropertyWithValue("initiative", 3);

    UUID paladin =
        createClassCharacter(
            base,
            campaign,
            paladinOwner,
            "class-paladin",
            "paladin",
            new String[] {"athletics", "intimidation"});
    var paladinSheet = base + "/" + paladin;
    grantClassLevel(paladinSheet, campaign, dm);
    mockMvc
        .perform(
            action(paladinSheet + "/level-ups", "class-paladin", campaign, paladinOwner)
                .param("step", "review")
                .param("hitPointMethod", "average")
                .param("fightingStyleKey", "srd-5.1:protection"))
        .andExpect(status().isSeeOther());
    grantClassLevel(paladinSheet, campaign, dm);
    mockMvc
        .perform(
            action(paladinSheet + "/level-ups", "class-paladin", campaign, paladinOwner)
                .param("step", "review")
                .param("hitPointMethod", "average")
                .param("subclassKey", "srd-5.1:oath-of-devotion"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT fighting_style_key FROM player_character WHERE id = ?",
                String.class,
                paladin))
        .isEqualTo("srd-5.1:protection");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM pc_resource WHERE player_character_id = ? AND resource_key = 'srd-5.1:channel-divinity-uses'",
                Long.class,
                paladin))
        .isOne();
  }

  private UUID createClassCharacter(
      String url,
      UUID campaign,
      UUID actor,
      String username,
      String className,
      String[] skills,
      String... expertise)
      throws Exception {
    var request =
        action(url, username, campaign, actor)
            .param("step", "review")
            .param("speciesKey", "srd-5.1:human")
            .param("classKey", "srd-5.1:" + className)
            .param("abilityMethod", "STANDARD_ARRAY")
            .param("abilityScores", "14", "13", "15", "8", "12", "10")
            .param("skillChoices", skills)
            .param("languageChoices", "elvish")
            .param("equipmentChoices", "srd-5.1:starting-gold")
            .param("name", className);
    if (expertise.length > 0) request.param("expertiseChoices", expertise);
    if ("bard".equals(className))
      request
          .param("cantripKeys", "srd-5.1:light", "srd-5.1:vicious-mockery")
          .param(
              "learnedSpellKeys",
              "srd-5.1:bane",
              "srd-5.1:cure-wounds",
              "srd-5.1:healing-word",
              "srd-5.1:thunderwave");
    String redirect =
        mockMvc
            .perform(request)
            .andExpect(status().isSeeOther())
            .andReturn()
            .getResponse()
            .getRedirectedUrl();
    return UUID.fromString(redirect.substring(redirect.lastIndexOf('/') + 1));
  }

  private void grantClassLevel(String sheet, UUID campaign, UUID dm) throws Exception {
    mockMvc
        .perform(action(sheet + "/level-grants", "class-dm", campaign, dm))
        .andExpect(status().isSeeOther());
  }

  @Test
  void cunningActionAndFastHandsSpendTheBonusActionWithoutUsingTheMainAction() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "rogue", 3, null, 0);
    jdbcTemplate.update(
        "UPDATE pc_class SET subclass_key = 'srd-5.1:thief' WHERE player_character_id = ?",
        bout.left());
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/dashes", bout.id())
                .param("actorId", bout.first().toString())
                .param("bonusAction", "true"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject("SELECT budget->>'actions' FROM encounter", Integer.class))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject("SELECT budget->>'dashes' FROM encounter", Integer.class))
        .isEqualTo(1);
    mockMvc
        .perform(
            combatAction(bout.url() + "/object-uses", bout.id())
                .param("actorId", bout.first().toString())
                .param("bonusAction", "true")
                .param("note", "Open a chest")
                .accept("application/problem+json"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("NO_ACTIONS_LEFT"));
    for (var actor : java.util.List.of(bout.first(), bout.second())) {
      mockMvc
          .perform(
              combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", actor.toString()))
          .andExpect(status().isSeeOther());
    }
    mockMvc
        .perform(
            combatAction(bout.url() + "/object-uses", bout.id())
                .param("actorId", bout.first().toString())
                .param("bonusAction", "true")
                .param("note", "Open a chest"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject("SELECT budget->>'actions' FROM encounter", Integer.class))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT budget->>'interactionAvailable' FROM encounter", Boolean.class))
        .isTrue();
  }

  @Test
  void divineSenseSpendsAnActionAndOneUseBeforeTheDmNarrates() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "paladin", 1, "divine-sense-uses", 0);
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    String route = bout.url() + "/feature-uses";
    mockMvc
        .perform(
            combatAction(route, bout.id())
                .param("actorId", bout.first().toString())
                .param("featureKey", "srd-5.1:divine-sense")
                .param("targetId", bout.second().toString())
                .accept("application/problem+json"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.details.field").value("targetId"));
    mockMvc
        .perform(
            combatAction(route, bout.id())
                .param("actorId", bout.first().toString())
                .param("featureKey", "srd-5.1:divine-sense"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject("SELECT budget->>'actions' FROM encounter", Integer.class))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT used FROM pc_resource WHERE player_character_id = ? AND resource_key = 'srd-5.1:divine-sense-uses'
        """,
                Integer.class,
                bout.left()))
        .isOne();
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT audience FROM combat_event WHERE type = 'DivineSenseUsed'", String.class))
        .containsExactly("DM");
  }

  @Test
  void devotionTurnsAnUndeadThroughTheSavingThrowPipeline() throws Exception {
    var bout = combatFixture(false);
    devotion(bout);
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("monsterKey", "srd-5.1:undead-target"))
        .andExpect(status().isSeeOther());
    UUID undead =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE monster_key = 'srd-5.1:undead-target'", UUID.class);
    forceCombatDice(18, 12, 7, 2);
    submitBout(bout, "/start");
    String action = bout.url() + "/feature-uses";
    mockMvc
        .perform(
            combatAction(action, bout.id())
                .param("actorId", bout.first().toString())
                .param("featureKey", "srd-5.1:turn-the-unholy")
                .param("targetIds", bout.second().toString())
                .accept("application/problem+json"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.details.field").value("targetIds"));
    mockMvc
        .perform(
            combatAction(action, bout.id())
                .param("actorId", bout.first().toString())
                .param("featureKey", "srd-5.1:turn-the-unholy")
                .param("targetIds", undead.toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT (npc_vitals->'effects')::text FROM combatant WHERE id = ?",
                String.class,
                undead))
        .contains("srd-5.1:turned");
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT used FROM pc_resource WHERE player_character_id = ? AND resource_key = 'srd-5.1:channel-divinity-uses'
        """,
                Integer.class,
                bout.left()))
        .isEqualTo(1);
  }

  @Test
  void sacredWeaponBoostsTheHeldAttackAndUsesChannelDivinity() throws Exception {
    var bout = combatFixture(false);
    devotion(bout);
    equipLongsword(bout.left());
    forceCombatDice(18, 12, 15, 5, 15);
    submitBout(bout, "/start");
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "divineSmiteTiming",
        "BEFORE_ATTACK");
    mockMvc
        .perform(
            combatAction(bout.url() + "/feature-uses", bout.id())
                .param("actorId", bout.first().toString())
                .param("featureKey", "srd-5.1:sacred-weapon"))
        .andExpect(status().isSeeOther());
    for (var actor : java.util.List.of(bout.first(), bout.second())) {
      mockMvc
          .perform(
              combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", actor.toString()))
          .andExpect(status().isSeeOther());
    }
    var hit =
        result(
            mockMvc
                .perform(
                    combatStrike(
                        bout.url(),
                        commands.newActionId(),
                        combatVersion(bout.id()),
                        bout.first(),
                        bout.second(),
                        "srd-5.1:longsword"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(hit.path("attack").path("roll").path("total").asInt()).isEqualTo(20);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT payload->>'magical' FROM combat_event WHERE type = 'DamageTaken'",
                Boolean.class))
        .isTrue();

    endBoutTurn(bout, bout.first());
    endBoutTurn(bout, bout.second());
    jdbcTemplate.update(
        """
        UPDATE inventory_item SET equipment_slot = NULL
        WHERE player_character_id = ? AND item_key = 'srd-5.1:longsword'
        """,
        bout.left());
    var unarmed =
        result(
            mockMvc
                .perform(
                    combatStrike(
                        bout.url(),
                        commands.newActionId(),
                        combatVersion(bout.id()),
                        bout.first(),
                        bout.second(),
                        "unarmed"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(unarmed.path("attack").path("roll").path("total").asInt()).isEqualTo(19);
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT payload->>'magical' FROM combat_event WHERE type = 'DamageTaken'
        ORDER BY seq DESC LIMIT 1
        """,
                Boolean.class))
        .isFalse();
  }

  private void devotion(CombatFixture bout) throws Exception {
    stepEightClass(bout, "paladin", 3, "channel-divinity-uses", 0);
    jdbcTemplate.update(
        "UPDATE pc_class SET subclass_key = 'srd-5.1:oath-of-devotion' WHERE player_character_id = ?",
        bout.left());
  }

  @Test
  void passingTwoOpportunityAttacksAppliesTheManualMoveOnce() throws Exception {
    var bout = combatFixture(false);
    UUID secondReactor = addProtector(bout);
    forceCombatDice(18, 12, 6);
    submitBout(bout, "/start");
    var opened =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/manual-moves", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("distanceFeet", "10")
                        .param("leavesReachOf", secondReactor.toString(), bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(opened.path("reaction").path("prompt").path("decider").asString())
        .isEqualTo(bout.second().toString());

    var next = decideCombatReaction(bout, opened, bout.second(), null);
    assertThat(next.path("reaction").path("prompt").path("decider").asString())
        .isEqualTo(secondReactor.toString());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT (budget->>'movementSpent')::int FROM encounter", Integer.class))
        .isZero();

    var moved = decideCombatReaction(bout, next, secondReactor, null);
    assertThat(moved.path("movement").path("movementSpent").asInt()).isEqualTo(10);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT (budget->>'movementSpent')::int FROM encounter", Integer.class))
        .isEqualTo(10);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE type = 'MovementResolved'", Long.class))
        .isOne();
  }

  @Test
  void opportunityAttackStopsMovementWhenItDropsTheMover() throws Exception {
    var bout = combatFixture(false);
    jdbcTemplate.update("UPDATE player_character SET hp_current = 1 WHERE id = ?", bout.left());
    jdbcTemplate.update(
        """
        UPDATE inventory_item i SET equipment_slot = 'BOTH_HANDS'
        FROM combatant c WHERE c.id = ? AND c.character_id = i.player_character_id
          AND i.item_key = 'srd-5.1:crossbow-light'
        """,
        bout.second());
    forceCombatDice(18, 12, 19);
    submitBout(bout, "/start");
    var waiting =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/manual-moves", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("distanceFeet", "10")
                        .param("leavesReachOf", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(waiting.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("ON_MOVE_STEP");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT budget->>'movementSpent' FROM encounter", Integer.class))
        .isZero();
    String key =
        waiting
            .path("reaction")
            .path("prompt")
            .path("options")
            .valueStream()
            .map(option -> option.path("key").asString())
            .filter(option -> option.equals("opportunity:unarmed"))
            .findFirst()
            .orElseThrow();
    String answer =
        "/campaigns/"
            + bout.campaign()
            + "/reactions/"
            + waiting.path("awaitingReaction").asString()
            + "/answers";
    mockMvc
        .perform(
            post(answer)
                .with(user("combat-dm"))
                .with(csrf())
                .header("HX-Request", "true")
                .param("actionId", commands.newActionId().toString())
                .param("expectedVersion", Long.toString(combatVersion(bout.id())))
                .param("deciderId", bout.second().toString())
                .param("choice", "use")
                .param("optionKey", key))
        .andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, bout.left()))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT budget->>'movementSpent' FROM encounter", Integer.class))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject("SELECT budget->>'actions' FROM encounter", Integer.class))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT tactics->>'reactionAvailable' FROM combatant WHERE id = ?",
                Boolean.class,
                bout.second()))
        .isFalse();
  }

  @Test
  void disengageAndEmptyReachListDoNotRequireAnAnswer() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/manual-moves", bout.id())
                .param("actorId", bout.first().toString())
                .param("distanceFeet", "5"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/disengages", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/manual-moves", bout.id())
                .param("actorId", bout.first().toString())
                .param("distanceFeet", "10")
                .param("leavesReachOf", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT budget->>'movementSpent' FROM encounter", Integer.class))
        .isEqualTo(15);
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pending_reaction", Long.class))
        .isZero();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'reason' FROM combat_event WHERE type = 'OpportunityAttackSkipped'
        """,
                String.class))
        .containsExactly("The mover used Disengage.");
  }

  @Test
  void spentReactionSkipsOpportunityAttackAndExplainsWhy() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    jdbcTemplate.update(
        """
        UPDATE combatant SET tactics = jsonb_set(tactics, '{reactionAvailable}', 'false') WHERE id = ?
        """,
        bout.second());
    mockMvc
        .perform(
            combatAction(bout.url() + "/manual-moves", bout.id())
                .param("actorId", bout.first().toString())
                .param("distanceFeet", "5")
                .param("leavesReachOf", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pending_reaction", Long.class))
        .isZero();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'reason' FROM combat_event WHERE type = 'OpportunityAttackSkipped'
        """,
                String.class))
        .containsExactly("Reaction already used this round.");
  }

  @Test
  void actionSurgeValidatesInputsAndGrantsAnAdditionalAction() throws Exception {
    var bout = combatFixture(false);
    jdbcTemplate.update("UPDATE pc_class SET level = 2 WHERE player_character_id = ?", bout.left());
    jdbcTemplate.update(
        """
        INSERT INTO pc_class_level(player_character_id, class_key, class_level, character_level, raw_hit_points)
        VALUES (?, 'srd-5.1:fighter', 2, 2, 6)
        """,
        bout.left());
    jdbcTemplate.update(
        """
        INSERT INTO pc_resource (player_character_id, resource_key)
        VALUES (?, 'srd-5.1:action-surge-uses')
        """,
        bout.left());
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    String route = bout.url() + "/feature-uses";
    mockMvc
        .perform(
            combatAction(route, bout.id())
                .accept("application/problem+json")
                .param("actorId", bout.first().toString())
                .param("featureKey", "srd-5.1:action-surge")
                .param("targetId", bout.second().toString()))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("FEATURE_INPUT_INVALID"))
        .andExpect(jsonPath("$.details.field").value("targetId"));
    mockMvc
        .perform(
            combatAction(route, bout.id())
                .param("actorId", bout.first().toString())
                .param("featureKey", "srd-5.1:action-surge"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject("SELECT budget->>'actions' FROM encounter", Integer.class))
        .isEqualTo(2);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT used FROM pc_resource WHERE resource_key = 'srd-5.1:action-surge-uses'",
                Integer.class))
        .isEqualTo(1);
    mockMvc
        .perform(
            combatAction(route, bout.id())
                .accept("application/problem+json")
                .param("actorId", bout.first().toString())
                .param("featureKey", "srd-5.1:action-surge"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("FEATURE_USES_EXHAUSTED"));
  }

  @Test
  void layOnHandsCuresOnlySelectedActiveInstancesAndKeepsThePoolOnInvalidInput() throws Exception {
    var bout = combatFixture(true);
    stepEightClass(bout, "paladin", 4, "lay-on-hands-pool", 2);
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("monsterKey", "step7-test:training-creature"))
        .andExpect(status().isSeeOther());
    UUID construct =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE monster_key = 'step7-test:training-creature'",
            UUID.class);
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("monsterKey", "srd-5.1:undead-target"))
        .andExpect(status().isSeeOther());
    UUID undead =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE monster_key = 'srd-5.1:undead-target'", UUID.class);
    UUID disease = affliction(bout.second(), "DISEASE");
    UUID poison = affliction(bout.second(), "POISON");
    UUID otherPoison = affliction(bout.second(), "POISON");
    UUID madness = affliction(bout.second(), "MADNESS_INDEFINITE");
    UUID wrongTarget = affliction(bout.first(), "DISEASE");
    jdbcTemplate.update(
        """
        UPDATE player_character p SET condition_effects = jsonb_build_array(
            jsonb_build_object('key','srd-5.1:poisoned','source', ?::uuid),
            jsonb_build_object('key','srd-5.1:poisoned','source', ?::uuid))
        FROM combatant c WHERE c.id = ? AND c.character_id = p.id
        """,
        poison,
        otherPoison,
        bout.second());
    forceCombatDice(18, 12, 7, 4);
    submitBout(bout, "/start");
    mockMvc
        .perform(get(bout.url()).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Lay on Hands")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString(poison.toString())));
    for (var invalid :
        java.util.List.of(
            java.util.Map.entry(layOnHands(bout, construct, 2), "targetId"),
            java.util.Map.entry(layOnHands(bout, undead, 2), "targetId"),
            java.util.Map.entry(layOnHands(bout, bout.second(), 0, wrongTarget), "cureIds"),
            java.util.Map.entry(layOnHands(bout, bout.second(), 0, madness), "cureIds"),
            java.util.Map.entry(layOnHands(bout, bout.second(), 14, disease), "healPoints"),
            java.util.Map.entry(layOnHands(bout, bout.second(), 0), "healPoints"))) {
      mockMvc
          .perform(invalid.getKey().accept("application/problem+json"))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.code").value("FEATURE_INPUT_INVALID"))
          .andExpect(jsonPath("$.details.field").value(invalid.getValue()));
      assertThat(layOnHandsUsed(bout)).isEqualTo(2);
    }
    mockMvc
        .perform(layOnHands(bout, bout.second(), 0, disease, poison))
        .andExpect(status().isSeeOther());
    assertThat(layOnHandsUsed(bout)).isEqualTo(12);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM affliction WHERE state = 'ENDED'", Long.class))
        .isEqualTo(2);
    String effects =
        jdbcTemplate.queryForObject(
            """
        SELECT p.condition_effects::text FROM player_character p
        JOIN combatant c ON p.id = c.character_id WHERE c.id = ?
        """,
            String.class,
            bout.second());
    assertThat(effects).contains(otherPoison.toString()).doesNotContain(poison.toString());
  }

  @Test
  void declaredSmiteSpendsOnlyOnAHitAndDoublesOnACritical() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "paladin", 2, "lay-on-hands-pool", 0);
    equipLongsword(bout.left());
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "divineSmiteTiming",
        "BEFORE_ATTACK");
    forceCombatDice(18, 12, 1, 20, 2, 3, 1, 2, 3, 4);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatStrike(
                    bout.url(),
                    commands.newActionId(),
                    combatVersion(bout.id()),
                    bout.first(),
                    bout.second(),
                    "srd-5.1:longsword")
                .param("smiteSlotLevel", "2")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            combatStrike(
                    bout.url(),
                    commands.newActionId(),
                    combatVersion(bout.id()),
                    bout.first(),
                    bout.second(),
                    "srd-5.1:longsword")
                .param("smiteSlotLevel", "1"))
        .andExpect(status().isOk());
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pc_slot", Long.class)).isZero();
    for (UUID actor : java.util.List.of(bout.first(), bout.second())) {
      mockMvc
          .perform(
              combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", actor.toString()))
          .andExpect(status().isSeeOther());
    }
    var hit =
        result(
            mockMvc
                .perform(
                    combatStrike(
                            bout.url(),
                            commands.newActionId(),
                            combatVersion(bout.id()),
                            bout.first(),
                            bout.second(),
                            "srd-5.1:longsword")
                        .param("smiteSlotLevel", "1"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(hit.path("damage").path("radiant").asInt()).isEqualTo(10);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT used FROM pc_slot WHERE slot_level = 1", Integer.class))
        .isEqualTo(1);
  }

  @Test
  void bardicInspirationHasATimerAndCanBeUsedOnOneAttack() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "bard", 1, "bardic-inspiration-uses", 0);
    forceCombatDice(18, 12, 7, 6);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/feature-uses", bout.id())
                .param("actorId", bout.first().toString())
                .param("featureKey", "srd-5.1:bardic-inspiration")
                .param("targetId", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT p.bardic_inspiration->>'endsAt' FROM player_character p
        JOIN combatant c ON p.id = c.character_id WHERE c.id = ?
        """,
                Long.class,
                bout.second()))
        .isEqualTo(600);
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    var waiting =
        result(
            mockMvc
                .perform(
                    combatStrike(
                        bout.url(),
                        commands.newActionId(),
                        combatVersion(bout.id()),
                        bout.second(),
                        bout.first(),
                        "unarmed"))
                .andExpect(status().isOk())
                .andReturn());
    var prompt = waiting.path("reaction").path("prompt");
    assertThat(prompt.path("point").asString()).isEqualTo("AFTER_ATTACK_ROLL");
    var outcome = answerFeatureReaction(bout, waiting, bout.second(), "bardic-inspiration");
    assertThat(outcome.path("attack").path("roll").path("total").asInt())
        .isEqualTo(prompt.path("disclosure").path("total").asInt() + 6);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM player_character WHERE bardic_inspiration IS NOT NULL",
                Long.class))
        .isZero();
  }

  @Test
  void cuttingWordsUsesSeparateAttackAndDamageWindowsAndPassingRevealsNothing() throws Exception {
    var bout = combatFixture(false);
    UUID bard = loreBard(bout.second(), 0);
    forceCombatDice(18, 12, 19, 2);
    submitBout(bout, "/start");

    var attackWindow = normalStrike(bout, "unarmed");
    assertCuttingWords(attackWindow, "AFTER_ATTACK_ROLL", bout.second());
    var damageWindow = decideCombatReaction(bout, attackWindow, bout.second(), null);
    assertCuttingWords(damageWindow, "AFTER_DAMAGE_ROLL", bout.second());
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM combat_event WHERE type = 'ReactionRollRevealed'
        """,
                Long.class))
        .isZero();
    assertThat(inspirationUsesSpent(bard)).isZero();

    var resolved = decideCombatReaction(bout, damageWindow, bout.second(), "cutting-words");
    assertThat(resolved.path("damage").path("bludgeoning").asInt()).isEqualTo(1);
    assertThat(inspirationUsesSpent(bard)).isOne();
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT (tactics->>'reactionAvailable')::boolean FROM combatant WHERE id = ?
        """,
                Boolean.class,
                bout.second()))
        .isFalse();
  }

  @Test
  void cuttingWordsOffersAfterAnAbilityCheckInCombat() throws Exception {
    var bout = combatFixture(false);
    UUID bard = loreBard(bout.second(), 0);
    forceCombatDice(18, 12, 11, 5);
    submitBout(bout, "/start");

    var waiting =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/ability-checks", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("subjectIds", bout.first().toString())
                        .param("ability", "str"))
                .andExpect(status().isOk())
                .andReturn());
    assertCuttingWords(waiting, "AFTER_CHECK_ROLL", bout.second());
    var resolved = decideCombatReaction(bout, waiting, bout.second(), "cutting-words");
    assertThat(resolved.path("outcomes").get(0).path("roll").path("total").asInt()).isEqualTo(8);
    assertThat(inspirationUsesSpent(bard)).isOne();
  }

  @Test
  void cuttingWordsOffersInASceneAndCanTurnASuccessIntoAFailure() throws Exception {
    var bout = combatFixture(false);
    UUID bard = loreBard(bout.second(), 0);
    var scene =
        play.saveScene(
            bout.campaign(),
            bout.dm(),
            combatCampaignEnvelope(bout.campaign(), bout.dm()),
            null,
            new com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.SceneInput(
                "Investigation",
                null,
                com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light.BRIGHT));
    forceCombatDice(8, 2);
    String base = "/campaigns/" + bout.campaign();
    String scenePath = base + "/scenes/" + scene.data().path("sceneId").asString();

    var waiting =
        result(
            mockMvc
                .perform(
                    action(scenePath + "/ability-checks", "combat-dm", bout.campaign(), bout.dm())
                        .header("HX-Request", "true")
                        .param("ability", "str")
                        .param("dc", "10")
                        .param("subjectIds", bout.left().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertCuttingWords(waiting, "AFTER_CHECK_ROLL", bard);

    var resolved =
        result(
            mockMvc
                .perform(
                    action(
                            reactionRoute(bout, waiting) + "/answers",
                            "combat-dm",
                            bout.campaign(),
                            bout.dm())
                        .header("HX-Request", "true")
                        .param("deciderId", bard.toString())
                        .param("choice", "use")
                        .param("optionKey", "cutting-words"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(resolved.path("outcomes").get(0).path("roll").path("total").asInt()).isEqualTo(8);
    assertThat(resolved.path("outcomes").get(0).path("success").asBoolean()).isFalse();
    assertThat(inspirationUsesSpent(bard)).isOne();
  }

  @Test
  void bardicInspirationPrecedesTwoCuttingWordsAndEachBardUsesOneReaction() throws Exception {
    var bout = combatFixture(false);
    UUID secondBardEntry = addProtector(bout);
    UUID firstBard = loreBard(bout.second(), 0);
    UUID secondBard = loreBard(secondBardEntry, 0);
    jdbcTemplate.update(
        """
        UPDATE player_character SET bardic_inspiration = '{"dieFaces":6,"endsAt":600}'::jsonb
        WHERE id = ?
        """,
        bout.left());
    forceCombatDice(18, 12, 6, 18, 6, 1, 2);
    submitBout(bout, "/start");

    var inspiration = normalStrike(bout, "unarmed");
    assertThat(
            inspiration
                .path("reaction")
                .path("prompt")
                .path("options")
                .get(0)
                .path("key")
                .asString())
        .isEqualTo("bardic-inspiration");
    var first = decideCombatReaction(bout, inspiration, bout.first(), "bardic-inspiration");
    assertCuttingWords(first, "AFTER_ATTACK_ROLL", bout.second());
    var second = decideCombatReaction(bout, first, bout.second(), "cutting-words");
    assertCuttingWords(second, "AFTER_ATTACK_ROLL", secondBardEntry);
    var resolved = decideCombatReaction(bout, second, secondBardEntry, "cutting-words");

    assertThat(resolved.path("attack").path("roll").path("total").asInt()).isEqualTo(25);
    assertThat(resolved.path("awaitingReaction").isMissingNode()).isTrue();
    assertThat(inspirationUsesSpent(firstBard)).isOne();
    assertThat(inspirationUsesSpent(secondBard)).isOne();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'choice' FROM combat_event WHERE type = 'ReactionAnswered' ORDER BY seq
        """,
                String.class))
        .containsExactly("bardic-inspiration", "cutting-words", "cutting-words");
  }

  @org.junit.jupiter.params.ParameterizedTest(name = "Cutting Words is unavailable with {0}")
  @org.junit.jupiter.params.provider.ValueSource(
      strings = {
        "reaction spent",
        "uses exhausted",
        "incapacitated",
        "blinded",
        "deafened",
        "always pass",
        "own roll"
      })
  void cuttingWordsNeverOffersAnIneligibleBard(String scenario) throws Exception {
    var bout = combatFixture(false);
    boolean exhausted = scenario.equals("uses exhausted");
    UUID bardEntry = scenario.equals("own roll") ? bout.first() : bout.second();
    UUID bard = loreBard(bardEntry, exhausted ? 1 : 0);
    if ("incapacitated".equals(scenario) || "blinded".equals(scenario))
      jdbcTemplate.update("INSERT INTO pc_condition VALUES (?, ?)", bard, "srd-5.1:" + scenario);
    if ("deafened".equals(scenario))
      jdbcTemplate.update("INSERT INTO pc_condition VALUES (?, 'srd-5.1:deafened')", bout.left());
    if ("always pass".equals(scenario))
      jdbcTemplate.update(
          """
          INSERT INTO character_reaction_preference VALUES (?, 'srd-5.1:cutting-words')
          """,
          bard);
    forceCombatDice(18, 12, 19, 19);
    submitBout(bout, "/start");
    if ("reaction spent".equals(scenario))
      jdbcTemplate.update(
          """
          UPDATE combatant SET tactics = jsonb_set(tactics, '{reactionAvailable}', 'false')
          WHERE id = ?
          """,
          bardEntry);

    assertThat(normalStrike(bout, "unarmed").path("awaitingReaction").isMissingNode()).isTrue();
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pending_reaction", Long.class))
        .isZero();
    assertThat(inspirationUsesSpent(bard)).isEqualTo(exhausted ? 1 : 0);
  }

  @Test
  void cuttingWordsDoesNotOfferAgainstACharmImmuneRoller() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "bard", 3, "bardic-inspiration-uses", 0);
    jdbcTemplate.update(
        """
        UPDATE pc_class SET subclass_key = 'srd-5.1:college-of-lore'
        WHERE player_character_id = ?
        """,
        bout.left());
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("monsterKey", "srd-5.1:undead-target"))
        .andExpect(status().isSeeOther());
    UUID immune =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE monster_key = 'srd-5.1:undead-target'", UUID.class);
    forceCombatDice(18, 12, 6, 11);
    submitBout(bout, "/start");

    var resolved =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/ability-checks", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("subjectIds", immune.toString())
                        .param("ability", "str"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(resolved.path("awaitingReaction").isMissingNode()).isTrue();
    assertThat(resolved.path("outcomes").get(0).path("roll").path("naturalD20").asInt())
        .isEqualTo(11);
    assertThat(inspirationUsesSpent(bout.left())).isZero();
  }

  @Test
  void sneakAttackUsesTheManualAdjacencyOnceAndResetsOnTheNextTurn() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "rogue", 3, null, 0);
    equipDaggers(bout.left(), true);
    forceCombatDice(18, 12, 19, 1, 1, 2, 19, 1, 19, 1, 1, 2);
    submitBout(bout, "/start");

    var first = sneakStrike(bout, "srd-5.1:dagger", "true", "normal");
    assertThat(first.path("damage").path("piercing").asInt()).isEqualTo(6);
    var second = sneakStrike(bout, "srd-5.1:dagger-off-hand", "true", "normal");
    assertThat(second.path("damage").path("piercing").asInt()).isOne();
    assertThat(sneakAttackDice()).containsExactly(3);

    endBoutTurn(bout, bout.first());
    endBoutTurn(bout, bout.second());
    sneakStrike(bout, "srd-5.1:dagger", "true", "normal");
    assertThat(sneakAttackDice()).containsExactly(3, 3);
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.CsvSource({
    "false, normal, false",
    "false, advantage, true",
    "true, disadvantage, false"
  })
  void sneakAttackRespectsAdvantageAndManualAdjacency(String nearby, String mode, boolean sneaks)
      throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "rogue", 3, null, 0);
    equipDaggers(bout.left(), false);
    if ("normal".equals(mode)) forceCombatDice(18, 12, 19, 2);
    else forceCombatDice(18, 12, 19, 19, 2, 1, 3);
    submitBout(bout, "/start");

    var hit = sneakStrike(bout, "srd-5.1:dagger", nearby, mode);
    assertThat(hit.path("hit").asBoolean()).isTrue();
    assertThat(hit.path("damage").path("piercing").asInt()).isEqualTo(sneaks ? 8 : 4);
    assertThat(sneakAttackDice())
        .containsExactlyElementsOf(sneaks ? java.util.List.of(4) : java.util.List.of());
  }

  @Test
  void sneakAttackDoublesItsOwnDiceOnACriticalHit() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "rogue", 3, null, 0);
    equipDaggers(bout.left(), false);
    forceCombatDice(18, 12, 20, 1, 2, 1, 2, 3, 4);
    submitBout(bout, "/start");

    var hit = sneakStrike(bout, "srd-5.1:dagger", "true", "normal");
    assertThat(hit.path("outcome").asString()).isEqualTo("critical-hit");
    assertThat(sneakAttackDice()).containsExactly(10);
  }

  @Test
  void enemyNearTargetIsRefusedForAnAttackerWithoutSneakAttackEvenIfFalse() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    for (String value : java.util.List.of("true", "false")) {
      mockMvc
          .perform(
              combatStrike(
                      bout.url(),
                      commands.newActionId(),
                      combatVersion(bout.id()),
                      bout.first(),
                      bout.second(),
                      "unarmed")
                  .param("enemyNearTarget", value)
                  .accept("application/problem+json"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
          .andExpect(jsonPath("$.errors[0].field").value("enemyNearTarget"))
          .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    }
  }

  private UUID loreBard(UUID entry, int used) {
    UUID character =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, entry);
    defineStepEightClass(character, "bard", 3, "bardic-inspiration-uses", used);
    jdbcTemplate.update(
        "UPDATE pc_class SET subclass_key = 'srd-5.1:college-of-lore' WHERE player_character_id = ?",
        character);
    return character;
  }

  private int inspirationUsesSpent(UUID character) {
    return jdbcTemplate.queryForObject(
        """
        SELECT used FROM pc_resource WHERE player_character_id = ?
          AND resource_key = 'srd-5.1:bardic-inspiration-uses'
        """,
        Integer.class,
        character);
  }

  private static void assertCuttingWords(
      tools.jackson.databind.JsonNode data, String point, UUID decider) {
    var prompt = data.path("reaction").path("prompt");
    assertThat(prompt.path("point").asString()).isEqualTo(point);
    assertThat(prompt.path("decider").asString()).isEqualTo(decider.toString());
    assertThat(prompt.path("options").get(0).path("key").asString()).isEqualTo("cutting-words");
  }

  private tools.jackson.databind.JsonNode decideCombatReaction(
      CombatFixture bout, tools.jackson.databind.JsonNode waiting, UUID decider, String option)
      throws Exception {
    var answer =
        reactionRequest(
                reactionRoute(bout, waiting) + "/answers",
                commands.newActionId(),
                combatVersion(bout.id()))
            .param("deciderId", decider.toString())
            .param("choice", option == null ? "pass" : "use");
    if (option != null) answer.param("optionKey", option);
    return result(mockMvc.perform(answer).andExpect(status().isOk()).andReturn());
  }

  private tools.jackson.databind.JsonNode normalStrike(CombatFixture bout, String key)
      throws Exception {
    return result(
        mockMvc
            .perform(
                combatStrike(
                    bout.url(),
                    commands.newActionId(),
                    combatVersion(bout.id()),
                    bout.first(),
                    bout.second(),
                    key))
            .andExpect(status().isOk())
            .andReturn());
  }

  private tools.jackson.databind.JsonNode sneakStrike(
      CombatFixture bout, String key, String nearby, String mode) throws Exception {
    return result(
        mockMvc
            .perform(
                combatStrike(
                        bout.url(),
                        commands.newActionId(),
                        combatVersion(bout.id()),
                        bout.first(),
                        bout.second(),
                        key)
                    .param("enemyNearTarget", nearby)
                    .param("rollMode", mode))
            .andExpect(status().isOk())
            .andReturn());
  }

  private java.util.List<Integer> sneakAttackDice() {
    return jdbcTemplate.queryForList(
        """
        SELECT (payload->'roll'->>'total')::int FROM combat_event
        WHERE type = 'DiceRolled' AND payload->>'purpose' = 'Sneak Attack' ORDER BY seq
        """,
        Integer.class);
  }

  private void equipDaggers(UUID character, boolean two) {
    for (String hand :
        two ? java.util.List.of("MAIN_HAND", "OFF_HAND") : java.util.List.of("MAIN_HAND")) {
      jdbcTemplate.update(
          "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:dagger', 1, ?)",
          commands.newActionId(),
          character,
          hand);
    }
  }

  @Test
  void bardicInspirationTurnsAFailedDeathSaveIntoASuccessOnReplay() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(18, 12, 7, 4);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatCorrection(
                bout.url(), bout.id(), bout.second(), 0, "players", "Set up a dying combatant"))
        .andExpect(status().isSeeOther());
    jdbcTemplate.update(
        """
        UPDATE player_character SET bardic_inspiration = '{"dieFaces":6,"endsAt":600}'::jsonb
        WHERE id = (SELECT character_id FROM combatant WHERE id = ?)
        """,
        bout.second());
    endBoutTurn(bout, bout.first());
    var waiting =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/death-saves", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(waiting.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("AFTER_SAVE_ROLL");

    answerFeatureReaction(bout, waiting, bout.second(), "bardic-inspiration");
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT death_successes FROM player_character WHERE id =
            (SELECT character_id FROM combatant WHERE id = ?)
        """,
                Integer.class,
                bout.second()))
        .isOne();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM player_character WHERE bardic_inspiration IS NOT NULL",
                Long.class))
        .isZero();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->'roll'->>'total' FROM combat_event
        WHERE type = 'DiceRolled' AND payload->>'purpose' IN ('DeathSave', 'Bardic Inspiration')
        ORDER BY seq
        """,
                String.class))
        .containsExactly("7", "4");
  }

  @Test
  void defaultSmiteOffersAfterAHitAndUsesTheRecordedAttackRoll() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "paladin", 2, "lay-on-hands-pool", 0);
    equipLongsword(bout.left());
    forceCombatDice(18, 12, 20, 2, 3, 1, 2, 3, 4);
    submitBout(bout, "/start");
    var waiting =
        result(
            mockMvc
                .perform(
                    combatStrike(
                        bout.url(),
                        commands.newActionId(),
                        combatVersion(bout.id()),
                        bout.first(),
                        bout.second(),
                        "srd-5.1:longsword"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(waiting.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("AFTER_HIT");
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pc_slot", Long.class)).isZero();
    var hit = answerFeatureReaction(bout, waiting, bout.first(), "1");
    assertThat(hit.path("attack").path("roll").path("naturalD20").asInt()).isEqualTo(20);
    assertThat(hit.path("damage").path("radiant").asInt()).isEqualTo(10);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT used FROM pc_slot WHERE slot_level = 1", Integer.class))
        .isEqualTo(1);
  }

  @Test
  void smiteAndUncannyDodgeAreRecordedOnceInAfterHitOrder() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "paladin", 2, "lay-on-hands-pool", 0);
    var rogue =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    defineStepEightClass(rogue, "rogue", 5, null, 0);
    equipLongsword(bout.left());
    forceCombatDice(18, 12, 19, 6, 3, 4);
    submitBout(bout, "/start");

    var smite = beginSmite(bout, commands.newActionId());
    var dodge = answerFeatureReaction(bout, smite, bout.first(), "1");
    assertThat(dodge.path("reaction").path("prompt").path("options").get(0).path("key").asString())
        .isEqualTo("uncanny-dodge");
    var hit = answerFeatureReaction(bout, dodge, bout.second(), "uncanny-dodge");
    assertThat(hit.path("damage").path("slashing").asInt()).isEqualTo(4);
    assertThat(hit.path("damage").path("radiant").asInt()).isEqualTo(3);
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'choice' FROM combat_event WHERE type = 'ReactionAnswered' ORDER BY seq
        """,
                String.class))
        .containsExactly("1", "uncanny-dodge");
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT (tactics->>'reactionAvailable')::boolean FROM combatant WHERE id = ?
        """,
                Boolean.class,
                bout.second()))
        .isFalse();
    assertThat(jdbcTemplate.queryForObject("SELECT used FROM pc_slot", Integer.class)).isOne();
  }

  @Test
  void pendingSmiteUsesItsOriginalSettingAndWeaponDefinition() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "paladin", 2, "lay-on-hands-pool", 0);
    equipLongsword(bout.left());
    forceCombatDice(18, 12, 19, 2, 3, 4, 19, 2);
    submitBout(bout, "/start");
    var waiting = beginSmite(bout, commands.newActionId());

    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "divineSmiteTiming",
        "BEFORE_ATTACK");
    var upgraded = BundledPacksFixture.piercingLongsword();
    contentPacks.seed(upgraded);
    jdbcTemplate.update(
        """
        UPDATE campaign_pack SET pack_id = (SELECT id FROM content_pack WHERE hash = ?)
        WHERE campaign_id = ? AND pack_key = 'srd-5.1'
        """,
        upgraded.hash(),
        bout.campaign());

    var originalHit = answerFeatureReaction(bout, waiting, bout.first(), "1");
    assertThat(originalHit.path("damage").path("slashing").asInt()).isPositive();
    assertThat(originalHit.path("damage").path("piercing").isMissingNode()).isTrue();
    assertThat(originalHit.path("damage").path("radiant").asInt()).isEqualTo(7);

    endBoutTurn(bout, bout.first());
    endBoutTurn(bout, bout.second());
    var nextHit = beginSmite(bout, commands.newActionId());
    assertThat(nextHit.path("damage").path("piercing").asInt()).isPositive();
    assertThat(nextHit.path("damage").path("radiant").isMissingNode()).isTrue();
    assertThat(nextHit.path("awaitingReaction").isMissingNode()).isTrue();
  }

  @Test
  void cancellingAfterTheAttackKeepsDiceAndRejectsALateAnswer() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "paladin", 2, "lay-on-hands-pool", 0);
    equipLongsword(bout.left());
    forceCombatDice(18, 12, 20);
    submitBout(bout, "/start");
    UUID attack = commands.newActionId();
    var waiting = beginSmite(bout, attack);
    UUID cancel = commands.newActionId();
    long version = combatVersion(bout.id());
    String route = reactionRoute(bout, waiting);
    var first =
        result(
            mockMvc
                .perform(cancelReaction(route, cancel, version))
                .andExpect(status().isOk())
                .andReturn());
    var repeated =
        result(
            mockMvc
                .perform(cancelReaction(route, cancel, version))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(first.path("outcome").asString()).isEqualTo("cancelled");
    assertThat(repeated.path("outcome").asString()).isEqualTo("cancelled");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->'roll'->>'naturalD20')::int FROM combat_event
        WHERE action_id = ? AND type = 'DiceRolled'
        """,
                Integer.class,
                attack))
        .containsExactly(20);
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT type FROM combat_event WHERE action_id = ?", String.class, cancel))
        .containsExactly("ActionCancelled");
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pc_slot", Long.class)).isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE type = 'DamageTaken'", Long.class))
        .isZero();
    mockMvc
        .perform(chooseSmite(bout, route, commands.newActionId(), combatVersion(bout.id())))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("REACTION_OPTION_INVALID"));
  }

  @Test
  void simultaneousAnswersForTheSameReactionHaveOneWinnerAndAStoredReceipt() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "paladin", 2, "lay-on-hands-pool", 0);
    equipLongsword(bout.left());
    forceCombatDice(18, 12, 19, 2, 3, 4);
    submitBout(bout, "/start");
    var waiting = beginSmite(bout, commands.newActionId());
    String route = reactionRoute(bout, waiting);
    long version = combatVersion(bout.id());
    UUID firstId = commands.newActionId();
    UUID secondId = commands.newActionId();

    var responses =
        combatRace(
            chooseSmite(bout, route, firstId, version),
            chooseSmite(bout, route, secondId, version));
    int firstStatus = responses.getFirst().getResponse().getStatus();
    int secondStatus = responses.getLast().getResponse().getStatus();
    assertThat(java.util.List.of(firstStatus, secondStatus)).containsExactlyInAnyOrder(200, 422);
    var rejected = firstStatus == 422 ? responses.getFirst() : responses.getLast();
    jsonPath("$.code").value("REACTION_OPTION_INVALID").match(rejected);
    UUID winner = firstStatus == 200 ? firstId : secondId;
    assertThat(
            result(
                    mockMvc
                        .perform(chooseSmite(bout, route, winner, version))
                        .andExpect(status().isOk())
                        .andReturn())
                .path("damage")
                .path("radiant")
                .asInt())
        .isEqualTo(7);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE type = 'ReactionAnswered'", Long.class))
        .isOne();
    assertThat(jdbcTemplate.queryForObject("SELECT used FROM pc_slot", Integer.class)).isOne();
  }

  @Test
  void cancellingAndAnsweringTheSameReactionRaceToOneResolution() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "paladin", 2, "lay-on-hands-pool", 0);
    equipLongsword(bout.left());
    forceCombatDice(18, 12, 19, 2, 3, 4);
    submitBout(bout, "/start");
    var waiting = beginSmite(bout, commands.newActionId());
    String route = reactionRoute(bout, waiting);
    long version = combatVersion(bout.id());

    var responses =
        combatRace(
            cancelReaction(route, commands.newActionId(), version),
            chooseSmite(bout, route, commands.newActionId(), version));
    int cancelledStatus = responses.getFirst().getResponse().getStatus();
    int answeredStatus = responses.getLast().getResponse().getStatus();
    assertThat(java.util.List.of(cancelledStatus, answeredStatus))
        .containsExactlyInAnyOrder(200, 422);
    var rejected = cancelledStatus == 422 ? responses.getFirst() : responses.getLast();
    jsonPath("$.code").value("REACTION_OPTION_INVALID").match(rejected);
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT type FROM combat_event WHERE type IN ('ActionCancelled', 'ReactionAnswered')
        """,
                String.class))
        .containsExactly(cancelledStatus == 200 ? "ActionCancelled" : "ReactionAnswered");
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pc_slot", Long.class))
        .isEqualTo(answeredStatus == 200 ? 1L : 0L);
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pending_reaction", Long.class))
        .isZero();
  }

  private void endBoutTurn(CombatFixture bout, UUID actor) throws Exception {
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", actor.toString()))
        .andExpect(status().isSeeOther());
  }

  private tools.jackson.databind.JsonNode beginSmite(CombatFixture bout, UUID action)
      throws Exception {
    return result(
        mockMvc
            .perform(
                combatStrike(
                    bout.url(),
                    action,
                    combatVersion(bout.id()),
                    bout.first(),
                    bout.second(),
                    "srd-5.1:longsword"))
            .andExpect(status().isOk())
            .andReturn());
  }

  private static String reactionRoute(CombatFixture bout, tools.jackson.databind.JsonNode waiting) {
    return "/campaigns/"
        + bout.campaign()
        + "/reactions/"
        + waiting.path("awaitingReaction").asString();
  }

  private MockHttpServletRequestBuilder chooseSmite(
      CombatFixture bout, String route, UUID action, long version) {
    return reactionRequest(route + "/answers", action, version)
        .param("deciderId", bout.first().toString())
        .param("choice", "use")
        .param("slotLevel", "1");
  }

  private MockHttpServletRequestBuilder cancelReaction(String route, UUID action, long version) {
    return reactionRequest(route + "/cancellations", action, version)
        .param("reason", "Target selected in error");
  }

  private MockHttpServletRequestBuilder reactionRequest(String route, UUID action, long version) {
    return post(route)
        .with(user("combat-dm"))
        .with(csrf())
        .header("HX-Request", "true")
        .accept("application/problem+json")
        .param("actionId", action.toString())
        .param("expectedVersion", Long.toString(version));
  }

  private tools.jackson.databind.JsonNode answerFeatureReaction(
      CombatFixture bout, tools.jackson.databind.JsonNode waiting, UUID decider, String option)
      throws Exception {
    String route =
        "/campaigns/"
            + bout.campaign()
            + "/reactions/"
            + waiting.path("awaitingReaction").asString()
            + "/answers";
    return result(
        mockMvc
            .perform(
                post(route)
                    .with(user("combat-dm"))
                    .with(csrf())
                    .header("HX-Request", "true")
                    .param("actionId", commands.newActionId().toString())
                    .param("expectedVersion", Long.toString(combatVersion(bout.id())))
                    .param("deciderId", decider.toString())
                    .param("choice", "use")
                    .param("optionKey", option))
            .andExpect(status().isOk())
            .andReturn());
  }

  private UUID affliction(UUID combatant, String kind) {
    UUID id = commands.newActionId();
    jdbcTemplate.update(
        """
        INSERT INTO affliction(id, combatant_id, kind, state, definition_key, source, started_at_clock)
        VALUES (?, ?, ?, 'ACTIVE', 'step8-test:sample', 'test', 0)
        """,
        id,
        combatant,
        kind);
    return id;
  }

  private int layOnHandsUsed(CombatFixture bout) {
    return jdbcTemplate.queryForObject(
        """
        SELECT used FROM pc_resource WHERE player_character_id = ? AND resource_key = 'srd-5.1:lay-on-hands-pool'
        """,
        Integer.class,
        bout.left());
  }

  private MockHttpServletRequestBuilder layOnHands(
      CombatFixture bout, UUID target, int heal, UUID... cures) {
    var form =
        combatAction(bout.url() + "/feature-uses", bout.id())
            .param("actorId", bout.first().toString())
            .param("featureKey", "srd-5.1:lay-on-hands")
            .param("targetId", target.toString())
            .param("healPoints", Integer.toString(heal));
    for (var cure : cures) form.param("cureIds", cure.toString());
    return form;
  }

  private void stepEightClass(
      CombatFixture bout, String className, int level, String pool, int used) throws Exception {
    pinScenarioPack(bout, BundledPacksFixture.stepEight());
    defineStepEightClass(bout.left(), className, level, pool, used);
  }

  private void pinScenarioPack(CombatFixture bout, ContentPack pack) {
    contentPacks.seed(pack);
    jdbcTemplate.update(
        """
        UPDATE campaign_pack SET pack_id = (SELECT id FROM content_pack WHERE hash = ?)
        WHERE campaign_id = ? AND pack_key = 'srd-5.1'
        """,
        pack.hash(),
        bout.campaign());
  }

  private void defineStepEightClass(
      UUID character, String className, int level, String pool, int used) {
    String classKey = "srd-5.1:" + className;
    jdbcTemplate.update("UPDATE player_character SET hp_current = 6 WHERE id = ?", character);
    jdbcTemplate.update("DELETE FROM pc_class_level WHERE player_character_id = ?", character);
    jdbcTemplate.update(
        "UPDATE pc_class SET class_key = ?, level = ? WHERE player_character_id = ?",
        classKey,
        level,
        character);
    for (int i = 1; i <= level; i++) {
      jdbcTemplate.update(
          "INSERT INTO pc_class_level VALUES (?, ?, ?, ?, 6)", character, classKey, i, i);
    }
    if (pool != null) {
      jdbcTemplate.update(
          "INSERT INTO pc_resource VALUES (?, ?, ?)", character, "srd-5.1:" + pool, used);
    }
  }

  private void equipLongsword(UUID character) {
    jdbcTemplate.update(
        """
        UPDATE inventory_item SET equipment_slot = 'MAIN_HAND'
        WHERE player_character_id = ? AND item_key = 'srd-5.1:longsword'
        """,
        character);
  }

  @Test
  void protectionPausesBeforeDiceAndAnAnswerIsAppliedExactlyOnce() throws Exception {
    var bout = combatFixture(false);
    UUID protector = addProtector(bout);
    forceCombatDice(18, 12, 6, 20, 2);
    submitBout(bout, "/start");
    assertThat(jdbcTemplate.queryForObject("SELECT acting_id FROM encounter", UUID.class))
        .isEqualTo(bout.first());
    long initialVersion = combatVersion(bout.id());
    UUID attackId = commands.newActionId();
    var waiting =
        result(
            mockMvc
                .perform(
                    combatStrike(
                            bout.url(),
                            attackId,
                            initialVersion,
                            bout.first(),
                            bout.second(),
                            "unarmed")
                        .param("protectingAllyIds", protector.toString()))
                .andExpect(status().isOk())
                .andExpect(
                    content().string(org.hamcrest.Matchers.containsString("Reaction decision")))
                .andReturn());
    assertThat(waiting.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("BEFORE_ATTACK_ROLL");
    String window = waiting.path("reactionWindowId").asString();
    long version = combatVersion(bout.id());
    assertThat(version).isEqualTo(initialVersion + 1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE action_id = ? AND type = 'DiceRolled'",
                Long.class,
                attackId))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject("SELECT budget->>'actions' FROM encounter", Integer.class))
        .isEqualTo(1);
    mockMvc
        .perform(get(bout.url() + "/reaction").with(user("combat-dm")).header("HX-Request", "true"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Protection")));
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .accept("application/problem+json")
                .param("actorId", bout.first().toString()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REACTION_PENDING"));
    assertThatThrownBy(
            () ->
                play.advance(
                    bout.campaign(),
                    bout.dm(),
                    combatCampaignEnvelope(bout.campaign(), bout.dm()),
                    1,
                    ClockUnit.MINUTES))
        .hasMessage("REACTION_PENDING");
    mockMvc
        .perform(
            action(
                    "/campaigns/" + bout.campaign() + "/rests",
                    "combat-dm",
                    bout.campaign(),
                    bout.dm())
                .accept("application/problem+json")
                .param("kind", "short")
                .param("durationMinutes", "60")
                .param("participantIds", bout.left().toString()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REACTION_PENDING"));
    mockMvc
        .perform(
            action(
                    "/campaigns/" + bout.campaign() + "/characters/" + bout.left() + "/edits",
                    "combat-dm",
                    bout.campaign(),
                    bout.dm())
                .accept("application/problem+json")
                .param("section", "details")
                .param("name", "Frozen until the attack ends"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REACTION_PENDING"));
    mockMvc
        .perform(
            combatCorrection(
                bout.url(),
                bout.id(),
                bout.first(),
                1,
                "players",
                "Attempt a change while pending"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REACTION_PENDING"));
    UUID owner =
        jdbcTemplate.queryForObject(
            "SELECT owner_id FROM player_character WHERE id = ?", UUID.class, bout.left());
    mockMvc
        .perform(
            action(
                    "/campaigns/" + bout.campaign() + "/characters/" + bout.left() + "/level-ups",
                    "combat-one",
                    bout.campaign(),
                    owner)
                .param("step", "review")
                .param("hitPointMethod", "average")
                .accept("application/problem+json"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REACTION_PENDING"));
    assertThat(reactions.protectsCharacter(bout.campaign(), bout.left())).isTrue();
    mockMvc
        .perform(
            combatStrike(
                    bout.url(), attackId, initialVersion, bout.first(), bout.second(), "unarmed")
                .param("protectingAllyIds", protector.toString()))
        .andExpect(status().isOk());
    UUID answerId = commands.newActionId();
    String answer = "/campaigns/" + bout.campaign() + "/reactions/" + window + "/answers";
    mockMvc
        .perform(reactionAnswer(answer, answerId, version, protector, "combat-protector"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("REACTION_NOT_PERMITTED"));
    mockMvc
        .perform(reactionAnswer(answer, answerId, initialVersion, protector, "combat-dm"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ENCOUNTER_VERSION_CONFLICT"));
    var outcome =
        result(
            mockMvc
                .perform(
                    reactionAnswer(answer, answerId, version, protector, "combat-dm")
                        .accept("text/html"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(outcome.path("hit").asBoolean()).isFalse();
    assertThat(outcome.path("attack").path("roll").path("naturalD20").asInt()).isEqualTo(2);
    assertThat(reactions.protectsCharacter(bout.campaign(), bout.left())).isFalse();
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pending_reaction", Long.class))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT tactics->>'reactionAvailable' FROM combatant WHERE id = ?",
                Boolean.class,
                protector))
        .isFalse();
    var repeated =
        mockMvc
            .perform(
                reactionAnswer(answer, answerId, version, protector, "combat-dm")
                    .accept("text/html"))
            .andExpect(status().isOk())
            .andReturn();
    assertThat(repeated.getModelAndView().getModel().get("replay")).isEqualTo(true);
    assertThat(result(repeated)).isEqualTo(outcome);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE action_id = ? AND type = 'DiceRolled'",
                Long.class,
                answerId))
        .isOne();
  }

  @Test
  void coldInstanceCanResumePersistedProtectionPrompt() throws Exception {
    var bout = combatFixture(false);
    UUID protector = addProtector(bout);
    forceCombatDice(18, 12, 6);
    submitBout(bout, "/start");
    var waiting =
        result(
            mockMvc
                .perform(
                    combatStrike(
                            bout.url(),
                            commands.newActionId(),
                            combatVersion(bout.id()),
                            bout.first(),
                            bout.second(),
                            "unarmed")
                        .param("protectingAllyIds", protector.toString()))
                .andExpect(status().isOk())
                .andReturn());
    UUID window = UUID.fromString(waiting.path("reactionWindowId").asString());
    long version = combatVersion(bout.id());
    var restartDice = org.mockito.Mockito.mock(EncounterDice.class);
    org.mockito.Mockito.when(restartDice.nextInt(20)).thenReturn(19, 1);
    try (var restarted = restartWithDice(restartDice)) {
      var reactions = restarted.getBean(EncounterCommands.class);
      assertThat(reactions.reaction(bout.campaign(), bout.id(), bout.dm()).id()).isEqualTo(window);
      var envelope =
          new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
              commands.newActionId(), version);
      var resolved =
          reactions.answer(
              bout.campaign(),
              window,
              bout.dm(),
              envelope,
              new ReactionAnswer(AnswerKind.ANSWER, protector, "protection", null));
      assertThat(resolved.data().path("attack").path("roll").path("naturalD20").asInt())
          .isEqualTo(2);
      assertThat(resolved.version()).isEqualTo(version + 1);
      org.mockito.Mockito.verify(restartDice, org.mockito.Mockito.times(2)).nextInt(20);
      assertThat(reactions.reaction(bout.campaign(), bout.id(), bout.dm())).isNull();
    }
  }

  @Test
  void coldInstanceResumesSmiteWithoutRollingTheAttackAgain() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "paladin", 2, "lay-on-hands-pool", 0);
    equipLongsword(bout.left());
    forceCombatDice(18, 12, 19);
    submitBout(bout, "/start");

    UUID attack = commands.newActionId();
    var waiting = beginSmite(bout, attack);
    UUID window = UUID.fromString(waiting.path("awaitingReaction").asString());
    long version = combatVersion(bout.id());
    var dice = org.mockito.Mockito.mock(EncounterDice.class);
    org.mockito.Mockito.when(dice.nextInt(8)).thenReturn(1, 2, 3);

    try (var restarted = restartWithDice(dice)) {
      var service = restarted.getBean(EncounterCommands.class);
      assertThat(service.reaction(bout.campaign(), bout.id(), bout.dm()).prompt().point().name())
          .isEqualTo("AFTER_HIT");
      var envelope =
          new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
              commands.newActionId(), version);
      var answer = new ReactionAnswer(AnswerKind.ANSWER, bout.first(), "1", null);
      var hit = service.answer(bout.campaign(), window, bout.dm(), envelope, answer);
      assertThat(hit.data().path("attack").path("roll").path("naturalD20").asInt()).isEqualTo(19);
      assertThat(hit.data().path("damage").path("radiant").asInt()).isEqualTo(7);
      assertThat(service.answer(bout.campaign(), window, bout.dm(), envelope, answer).data())
          .isEqualTo(hit.data());
      org.mockito.Mockito.verify(dice, org.mockito.Mockito.times(3)).nextInt(8);
      org.mockito.Mockito.verifyNoMoreInteractions(dice);
    }
  }

  private org.springframework.context.ConfigurableApplicationContext restartWithDice(
      EncounterDice dice) {
    return restartWithDice(dice, false);
  }

  private org.springframework.context.ConfigurableApplicationContext restartWithDice(
      EncounterDice dice, boolean mappedHazardsEnabled) {
    return restartWithDice(dice, mappedHazardsEnabled, false);
  }

  private org.springframework.context.ConfigurableApplicationContext restartWithDice(
      EncounterDice dice, boolean mappedHazardsEnabled, boolean mappedLightingEnabled) {
    return restartWithDice(dice, mappedHazardsEnabled, mappedLightingEnabled, List.of());
  }

  private org.springframework.context.ConfigurableApplicationContext restartWithDice(
      EncounterDice dice,
      boolean mappedHazardsEnabled,
      boolean mappedLightingEnabled,
      List<String> additionalArguments) {
    var arguments =
        new java.util.ArrayList<>(
            List.of(
                "--server.port=0",
                "--app.jdbc-sessions=false",
                "--app.mapped-hazards.enabled=" + mappedHazardsEnabled,
                "--app.mapped-lighting.enabled=" + mappedLightingEnabled,
                "--app.instance-key=" + INSTANCE_KEY,
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword()));
    arguments.addAll(additionalArguments);
    return new SpringApplicationBuilder(RpgApplication.class)
        .initializers(
            context -> {
              var fixedDice = new RootBeanDefinition(EncounterDice.class);
              fixedDice.setPrimary(true);
              fixedDice.setInstanceSupplier(() -> dice);
              ((BeanDefinitionRegistry) context.getBeanFactory())
                  .registerBeanDefinition("restartDice", fixedDice);
            })
        .run(arguments.toArray(String[]::new));
  }

  @Test
  void cancellingProtectionLeavesOriginalAttackAndReactionUnspent() throws Exception {
    var bout = combatFixture(false);
    UUID protector = addProtector(bout);
    forceCombatDice(18, 12, 6);
    submitBout(bout, "/start");
    var waiting =
        result(
            mockMvc
                .perform(
                    combatStrike(
                            bout.url(),
                            commands.newActionId(),
                            combatVersion(bout.id()),
                            bout.first(),
                            bout.second(),
                            "unarmed")
                        .param("protectingAllyIds", protector.toString()))
                .andExpect(status().isOk())
                .andReturn());
    String cancel =
        "/campaigns/"
            + bout.campaign()
            + "/reactions/"
            + waiting.path("reactionWindowId").asString()
            + "/cancellations";
    UUID cancelId = commands.newActionId();
    long version = combatVersion(bout.id());
    var cancellation =
        post(cancel)
            .with(user("combat-dm"))
            .with(csrf())
            .header("HX-Request", "true")
            .param("actionId", cancelId.toString())
            .param("expectedVersion", Long.toString(version))
            .param("reason", "Target selected in error");
    var completed = result(mockMvc.perform(cancellation).andExpect(status().isOk()).andReturn());
    assertThat(completed.path("outcome").asString()).isEqualTo("cancelled");
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM pending_reaction", Long.class))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject("SELECT budget->>'actions' FROM encounter", Integer.class))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT tactics->>'reactionAvailable' FROM combatant WHERE id = ?",
                Boolean.class,
                protector))
        .isTrue();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT type FROM combat_event WHERE action_id = ?", String.class, cancelId))
        .isEqualTo("ActionCancelled");
  }

  private UUID addProtector(CombatFixture bout) throws Exception {
    UUID player = characterAccount("combat-protector", false);
    joinFixture(bout.campaign(), player);
    UUID character =
        createCombatFighter(
            "/campaigns/" + bout.campaign() + "/characters",
            bout.campaign(),
            player,
            "combat-protector",
            "srd-5.1:protection");
    jdbcTemplate.update(
        "UPDATE inventory_item SET equipment_slot = 'OFF_HAND' WHERE player_character_id = ? AND item_key = ?",
        character,
        "srd-5.1:shield");
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("characterId", character.toString()))
        .andExpect(status().isSeeOther());
    return jdbcTemplate.queryForObject(
        "SELECT id FROM combatant WHERE encounter_id = ? AND character_id = ?",
        UUID.class,
        bout.id(),
        character);
  }

  private MockHttpServletRequestBuilder reactionAnswer(
      String url, UUID id, long version, UUID decider, String userName) {
    return post(url)
        .with(user(userName))
        .with(csrf())
        .header("HX-Request", "true")
        .accept("application/problem+json")
        .param("actionId", id.toString())
        .param("expectedVersion", Long.toString(version))
        .param("deciderId", decider.toString())
        .param("choice", "use")
        .param("optionKey", "protection");
  }

  private tools.jackson.databind.JsonNode grapple(CombatFixture bout) throws Exception {
    return result(
        mockMvc
            .perform(
                combatAction(bout.url() + "/grapples", bout.id())
                    .header("HX-Request", "true")
                    .param("actorId", bout.first().toString())
                    .param("targetId", bout.second().toString()))
            .andExpect(status().isOk())
            .andReturn());
  }

  @Test
  void searchDiscoversTheHiderAndAThrownInCreatureArrivesProneWithDisadvantage() throws Exception {
    var bout = combatFixture(true);
    forceCombatDice(18, 11, 12, 15, 17, 8);
    submitBout(bout, "/start");
    String first = bout.first().toString();
    String second = bout.second().toString();
    mockMvc
        .perform(
            combatAction(bout.url() + "/hides", bout.id())
                .param("actorId", first)
                .param("observerIds", second))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", first))
        .andExpect(status().isSeeOther());
    var search =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/ability-checks", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", second)
                        .param("subjectIds", second)
                        .param("searchTargetId", first)
                        .param("ability", "wisdom")
                        .param("skillKey", "perception"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(search.path("outcomes").get(0).path("detected").asBoolean()).isTrue();
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("monsterKey", "step7-test:training-creature")
                .param("initiativeMode", "disadvantage")
                .param("conditionKey", "srd-5.1:prone"))
        .andExpect(status().isSeeOther());
    var added =
        encounters
            .view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50)
            .combatants()
            .getLast();
    assertThat(added.initiative()).isEqualTo(8);
    assertThat(added.conditions()).contains("srd-5.1:prone");
    mockMvc
        .perform(combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", second))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/stands", bout.id()).param("actorId", added.id().toString()))
        .andExpect(status().isSeeOther());
    var after = encounters.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50);
    assertThat(after.table().budget().movementRemaining(30)).isEqualTo(15);
    assertThat(after.combatants().getLast().conditions()).isEmpty();
  }

  @Test
  void simultaneousCombatSubmissionsCommitOnlyOnceOnPostgres() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(18, 11);
    submitBout(bout, "/start");
    long original = combatVersion(bout.id());
    var actor = bout.first().toString();
    UUID replayId = commands.newActionId();
    var repeat =
        combatRace(
            concurrentCombatPost(bout, "/dashes", replayId, original, actor),
            concurrentCombatPost(bout, "/dashes", replayId, original, actor));
    assertThat(repeat.stream().map(response -> response.getResponse().getStatus()))
        .containsExactly(200, 200);
    assertThat(repeat.stream().map(response -> response.getModelAndView().getModel().get("replay")))
        .containsExactlyInAnyOrder(true, false);
    assertThat(result(repeat.getFirst())).isEqualTo(result(repeat.getLast()));
    assertThat(combatVersion(bout.id())).isEqualTo(original + 1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND action_id = ?",
                Integer.class,
                bout.id(),
                replayId))
        .isEqualTo(1);

    long contested = combatVersion(bout.id());
    var race =
        combatRace(
            concurrentCombatPost(bout, "/drops-prone", commands.newActionId(), contested, actor),
            concurrentCombatPost(bout, "/end-turn", commands.newActionId(), contested, actor));
    assertThat(race.stream().map(response -> response.getResponse().getStatus()))
        .containsExactlyInAnyOrder(200, 409);
    var rejected =
        race.stream()
            .filter(response -> response.getResponse().getStatus() == 409)
            .findFirst()
            .orElseThrow();
    assertThat(rejected.getResponse().getContentAsString()).contains("ENCOUNTER_VERSION_CONFLICT");
    assertThat(combatVersion(bout.id())).isEqualTo(contested + 1);
  }

  private java.util.List<MvcResult> combatRace(
      MockHttpServletRequestBuilder first, MockHttpServletRequestBuilder second) throws Exception {
    var barrier = new java.util.concurrent.CyclicBarrier(2);
    var timeout = java.util.concurrent.TimeUnit.SECONDS;
    try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
      var a =
          pool.submit(
              () -> {
                barrier.await(10, timeout);
                return mockMvc.perform(first).andReturn();
              });
      var b =
          pool.submit(
              () -> {
                barrier.await(10, timeout);
                return mockMvc.perform(second).andReturn();
              });
      return java.util.List.of(a.get(20, timeout), b.get(20, timeout));
    }
  }

  private MockHttpServletRequestBuilder concurrentCombatPost(
      CombatFixture bout, String route, UUID action, long version, String actor) {
    return post(bout.url() + route)
        .with(user("combat-dm"))
        .with(csrf())
        .header("HX-Request", "true")
        .accept("application/problem+json")
        .param("actionId", action.toString())
        .param("expectedVersion", Long.toString(version))
        .param("actorId", actor);
  }

  private static tools.jackson.databind.JsonNode result(MvcResult request) {
    return (tools.jackson.databind.JsonNode) request.getModelAndView().getModel().get("result");
  }

  private void forceCombatDice(Integer... values) {
    var faces = new java.util.ArrayDeque<>(java.util.List.of(values));
    org.mockito.Mockito.when(combatDice.nextInt(org.mockito.ArgumentMatchers.anyInt()))
        .thenAnswer(
            call -> {
              int face = faces.removeFirst();
              assertThat(face).isBetween(1, call.getArgument(0, Integer.class));
              return face - 1;
            });
  }

  private MockHttpServletRequestBuilder conditionCorrection(
      CombatFixture bout, UUID target, String condition, UUID source, String kind) {
    return combatAction(bout.url() + "/overrides", bout.id())
        .param("kind", kind)
        .param("combatantId", target.toString())
        .param("conditionKey", condition)
        .param("sourceId", source.toString())
        .param("reason", "Apply the test condition");
  }

  private String conditionEffects(UUID character) {
    return jdbcTemplate.queryForObject(
        "SELECT condition_effects::text FROM player_character WHERE id = ?",
        String.class,
        character);
  }

  @Test
  void we1FireballSelectsGridTargetsAndSharesDamageAcrossIndependentSaves() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "fireball");
    jdbcTemplate.update(
        "UPDATE pc_ability SET score = 15 WHERE player_character_id = ? AND ability = 'INT'",
        bout.left());
    var pack =
        packLoader.loadFolder(
            java.nio.file.Path.of("src/test/resources/content-fixtures/step10-spells"), List.of());
    contentPacks.seed(pack);
    jdbcTemplate.update(
        """
        INSERT INTO campaign_pack(campaign_id, pack_id, pack_key, position)
        SELECT ?, id, pack_key, 1 FROM content_pack WHERE hash = ?
        """,
        bout.campaign(),
        pack.hash());
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "groupInitiative",
        "false");
    for (int i = 0; i < 3; i++)
      mockMvc
          .perform(
              combatAction(bout.url() + "/combatants", bout.id())
                  .param("monsterKey", "step10-test:goblin"))
          .andExpect(status().isSeeOther());
    var goblins =
        jdbcTemplate.queryForList(
            """
        SELECT id FROM combatant WHERE encounter_id = ? AND monster_key IS NOT NULL ORDER BY ordinal
        """,
            UUID.class,
            bout.id());

    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "7,0");
    placeBattleToken(bout, bout.second(), "8,4");
    placeBattleToken(bout, goblins.get(0), "0,2");
    placeBattleToken(bout, goblins.get(1), "2,0");
    placeBattleToken(bout, goblins.get(2), "4,0");
    forceCombatDice(20, 8, 17, 13, 11, 6, 5, 4, 4, 3, 2, 2, 1, 9, 15);
    submitBout(bout, "/start");
    var response =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:fireball")
                        .param("targetPoint[column]", "0")
                        .param("targetPoint[row]", "0"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(response.path("outcome").asString()).isEqualTo("resolved");
    var rolls = response.path("rolls");
    assertThat(rolls).hasSize(3);
    assertThat(rolls.get(0).path("total").asInt()).isEqualTo(27);
    assertThat(rolls.get(1).path("total").asInt()).isEqualTo(11);
    assertThat(rolls.get(2).path("total").asInt()).isEqualTo(17);
    assertThat(response.path("outcomes").get(0).path("success").asBoolean()).isFalse();
    assertThat(response.path("outcomes").get(1).path("success").asBoolean()).isTrue();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT type FROM combat_event WHERE encounter_id = ?
        AND seq >= (SELECT seq FROM combat_event WHERE encounter_id = ? AND type = 'SpellCast')
        AND type IN ('SpellCast', 'DiceRolled', 'TestResolved', 'DamageTaken') ORDER BY seq
        """,
                String.class,
                bout.id(),
                bout.id()))
        .containsExactly(
            "SpellCast",
            "DiceRolled",
            "DiceRolled",
            "DiceRolled",
            "TestResolved",
            "DamageTaken",
            "DamageTaken");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT concat(payload->>'targetId', ':', payload->'damage'->>'fire')
        FROM combat_event WHERE encounter_id = ? AND type = 'DamageTaken' ORDER BY seq
        """,
                String.class,
                bout.id()))
        .containsExactly(goblins.get(0) + ":27", goblins.get(1) + ":13");
    assertThat(spentSpellSlots(bout.left(), 3)).isOne();
  }

  @Test
  void unmappedFireballRollsOnceForThreeTargetsAndThreeQuartersCoverChangesTheSave()
      throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "fireball");
    jdbcTemplate.update(
        "UPDATE pc_ability SET score = 15 WHERE player_character_id = ? AND ability = 'INT'",
        bout.left());
    UUID third = addProtector(bout);
    forceCombatDice(20, 16, 12, 6, 5, 4, 4, 3, 2, 2, 1, 9, 9, 9);
    submitBout(bout, "/start");
    var cast =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:fireball")
                        .param(
                            "targetIds",
                            third.toString(),
                            bout.second().toString(),
                            bout.first().toString())
                        .param("targetCover[" + bout.second() + "]", "three_quarters"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(cast.path("rolls")).hasSize(4);
    assertThat(cast.path("rolls").get(0).path("total").asInt()).isEqualTo(27);
    assertThat(cast.path("rolls").get(1).path("total").asInt()).isEqualTo(11);
    assertThat(cast.path("rolls").get(2).path("total").asInt()).isEqualTo(16);
    assertThat(cast.path("rolls").get(3).path("total").asInt()).isEqualTo(11);
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->'damage'->>'fire')::integer FROM combat_event
        WHERE encounter_id = ? AND type = 'DamageTaken' ORDER BY seq
        """,
                Integer.class,
                bout.id()))
        .containsExactly(27, 13, 27);
  }

  @Test
  void sculptedFireballTargetAutomaticallySucceedsAndTakesNoDamage() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "fireball");
    jdbcTemplate.update(
        "UPDATE pc_class SET subclass_key = 'srd-5.1:school-of-evocation' WHERE player_character_id = ?",
        bout.left());
    forceCombatDice(18, 12, 6, 5, 4, 4, 3, 2, 2, 1, 3);
    submitBout(bout, "/start");
    var response =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:fireball")
                        .param("targetIds", bout.first().toString(), bout.second().toString())
                        .param("sculptedTargetIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(response.path("rolls").size()).isEqualTo(2);
    assertThat(response.path("spellSaves").get(1).path("success").asBoolean()).isTrue();
    assertThat(response.path("spellSaves").get(1).path("automaticSuccess").asBoolean()).isTrue();
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT (payload->'damage'->>'fire')::integer FROM combat_event "
                    + "WHERE encounter_id = ? AND type = 'DamageTaken' ORDER BY seq",
                Integer.class,
                bout.id()))
        .containsExactly(27);
  }

  @Test
  void invisibilityEndsAfterTheSpellAttackThatBenefitsFromIt() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "invisibility", "fire-bolt");
    forceCombatDice(18, 12, 2, 19, 2, 3);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:invisibility")
                .param("targetIds", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(bout.left())).contains("srd-5.1:invisible");
    for (UUID who : java.util.List.of(bout.first(), bout.second()))
      mockMvc
          .perform(
              combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", who.toString()))
          .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:fire-bolt")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT (payload->'damage'->>'fire')::integer FROM combat_event "
                    + "WHERE encounter_id = ? AND type = 'DamageTaken'",
                Integer.class,
                bout.id()))
        .containsExactly(5);
    assertThat(conditionEffects(bout.left())).doesNotContain("srd-5.1:invisible");
  }

  @Test
  void tierOneSpellRollCanBeAppliedOncePerTargetThroughTheCombatLog() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "poison-spray");
    forceCombatDice(18, 12, 2, 3);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .header("HX-Request", "true")
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:poison-spray")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isOk())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("spell-roll-applications")));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'DamageTaken'",
                Integer.class,
                bout.id()))
        .isZero();
    UUID roll =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combat_event WHERE encounter_id = ? AND type = 'SpellEffectRolled'",
            UUID.class,
            bout.id());
    String route = bout.url() + "/spell-roll-applications";
    mockMvc
        .perform(
            combatAction(route, bout.id())
                .param("rollId", roll.toString())
                .param("targetId", bout.second().toString())
                .param("amount", "3"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT (payload->'damage'->>'poison')::integer FROM combat_event "
                    + "WHERE encounter_id = ? AND type = 'DamageTaken'",
                Integer.class,
                bout.id()))
        .containsExactly(3);
    mockMvc
        .perform(
            combatAction(route, bout.id())
                .accept("application/problem+json")
                .param("rollId", roll.toString())
                .param("targetId", bout.second().toString()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
  }

  @Test
  void bonusActionSpellAllowsOnlyAnActionCantripOnTheSameTurn() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "bard", 5, "healing-word", "cure-wounds", "vicious-mockery");
    forceCombatDice(18, 12, 4, 3, 4, 2);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:healing-word")
                .param("targetIds", bout.first().toString()))
        .andExpect(status().isSeeOther());
    long before = combatVersion(bout.id());
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .accept("application/problem+json")
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:cure-wounds")
                .param("targetIds", bout.first().toString()))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("SPELL_BONUS_ACTION_RULE"));
    assertThat(combatVersion(bout.id())).isEqualTo(before);
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:vicious-mockery")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
  void slowDelaysAnActionSpellUntilTheNextTurnOrWastesIt(boolean complete) throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "slow");
    UUID right =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(right, "wizard", 5, "magic-missile");
    forceCombatDice(18, 12, 3, 11, 20, 1, 2, 3);
    submitBout(bout, "/start");
    String castRoute = bout.url() + "/spells";
    mockMvc
        .perform(
            combatAction(castRoute, bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:slow")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    var delayed =
        result(
            mockMvc
                .perform(
                    combatAction(castRoute, bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.second().toString())
                        .param("spellKey", "srd-5.1:magic-missile")
                        .param("targetIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(delayed.path("outcome").asString()).isEqualTo("delayed");
    assertThat(spentSpellSlots(right, 1)).isOne();
    var eventKinds =
        """
        SELECT type FROM combat_event WHERE encounter_id = ? AND
        type IN ('SpellDelayed', 'DelayedSpellCompleted', 'DelayedSpellWasted', 'DamageTaken')
        ORDER BY seq
        """;
    assertThat(jdbcTemplate.queryForList(eventKinds, String.class, bout.id()))
        .containsExactly("SpellDelayed");
    String instance =
        jdbcTemplate.queryForObject(
            "SELECT payload->>'spellInstance' FROM combat_event WHERE encounter_id = ? AND type = 'SpellDelayed'",
            String.class,
            bout.id());
    for (UUID who : java.util.List.of(bout.second(), bout.first()))
      mockMvc
          .perform(
              combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", who.toString()))
          .andExpect(status().isSeeOther());
    assertThat(conditionEffects(right)).doesNotContain("srd-5.1:slowed");
    if (complete) {
      mockMvc
          .perform(
              combatAction(bout.url() + "/spell-completions", bout.id())
                  .param("actorId", bout.second().toString())
                  .param("spellInstance", instance))
          .andExpect(status().isSeeOther());
      assertThat(jdbcTemplate.queryForList(eventKinds, String.class, bout.id()))
          .containsExactly(
              "SpellDelayed", "DamageTaken", "DamageTaken", "DamageTaken", "DelayedSpellCompleted");
    } else {
      mockMvc
          .perform(
              combatAction(bout.url() + "/end-turn", bout.id())
                  .param("actorId", bout.second().toString()))
          .andExpect(status().isSeeOther());
      assertThat(jdbcTemplate.queryForList(eventKinds, String.class, bout.id()))
          .containsExactly("SpellDelayed", "DelayedSpellWasted");
    }
    assertThat(spentSpellSlots(right, 1)).isOne();
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
  void readiedSpellSpendsItsSlotAndReleasesOnlyWhileConcentrating(boolean release)
      throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "burning-hands");
    if (release) forceCombatDice(18, 12, 1, 2, 3, 19);
    else forceCombatDice(18, 12, 2);
    submitBout(bout, "/start");
    var held =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/readies", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:burning-hands")
                        .param("actionKind", "spell")
                        .param("trigger", "When the enemy moves")
                        .param("targetIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(held.path("outcome").asString()).isEqualTo("readied");
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
    assertThat(conditionEffects(bout.left())).contains("concentration:srd-5.1:burning-hands");
    String damage =
        "SELECT (payload->'damage'->>'fire')::integer FROM combat_event "
            + "WHERE encounter_id = ? AND type = 'DamageTaken'";
    assertThat(jdbcTemplate.queryForList(damage, Integer.class, bout.id())).isEmpty();
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    String instance =
        jdbcTemplate.queryForObject(
            "SELECT payload->>'spellInstance' FROM combat_event WHERE encounter_id = ? AND type = 'SpellReadied'",
            String.class,
            bout.id());
    var trigger =
        combatAction(bout.url() + "/readied-spell-triggers", bout.id())
            .header("HX-Request", "true")
            .param("actorId", bout.first().toString())
            .param("spellInstance", instance);
    if (release) {
      var pending = result(mockMvc.perform(trigger).andExpect(status().isOk()).andReturn());
      assertThat(pending.path("reaction").path("prompt").path("point").asString())
          .isEqualTo("ON_READIED_TRIGGER");
      var resolved = decideCombatReaction(bout, pending, bout.first(), "release-readied-spell");
      assertThat(resolved.path("outcome").asString()).isEqualTo("resolved");
      assertThat(jdbcTemplate.queryForList(damage, Integer.class, bout.id())).containsExactly(3);
    } else {
      mockMvc
          .perform(
              combatAction(bout.url() + "/overrides", bout.id())
                  .param("kind", "concentration-save")
                  .param("combatantId", bout.first().toString())
                  .param("dc", "10"))
          .andExpect(status().isSeeOther());
      mockMvc
          .perform(
              combatAction(bout.url() + "/readied-spell-triggers", bout.id())
                  .accept("application/problem+json")
                  .param("actorId", bout.first().toString())
                  .param("spellInstance", instance))
          .andExpect(status().isBadRequest());
      assertThat(jdbcTemplate.queryForList(damage, Integer.class, bout.id())).isEmpty();
    }
    assertThat(conditionEffects(bout.left())).doesNotContain("concentration:");
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
  }

  @org.junit.jupiter.params.ParameterizedTest(name = "{0} rolls shared damage before the save")
  @org.junit.jupiter.params.provider.CsvSource({
    "acid-splash, wizard, acid, 2, 4, false",
    "burning-hands, wizard, fire, 3, 6, false",
    "lightning-bolt, wizard, lightning, 8, 16, false",
    "shatter, wizard, thunder, 3, 6, false",
    "thunderwave, wizard, thunder, 2, 4, true",
    "vicious-mockery, bard, psychic, 2, 4, false"
  })
  void curatedSaveDamageSpellsEmitOrderedRollSaveAndDamageEvents(
      String spell, String casterClass, String damageType, int dice, int damage, boolean pushes)
      throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), casterClass, 5, spell);
    Integer[] faces = new Integer[dice + 3];
    java.util.Arrays.fill(faces, 2);
    faces[0] = 18;
    faces[1] = 12;
    forceCombatDice(faces);
    submitBout(bout, "/start");
    var response =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:" + spell)
                        .param("targetIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(response.path("rolls").get(0).path("total").asInt()).isEqualTo(damage);
    assertThat(response.path("spellSaves").get(0).path("success").asBoolean()).isFalse();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->'damage'->>?)::integer FROM combat_event
        WHERE encounter_id = ? AND type = 'DamageTaken' ORDER BY seq
        """,
                Integer.class,
                damageType,
                bout.id()))
        .containsExactly(damage);
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT type FROM combat_event WHERE encounter_id = ?
        AND type IN ('SpellCast', 'TestResolved', 'DamageTaken', 'SpellForcedMovement')
        ORDER BY seq
        """,
                String.class,
                bout.id()))
        .containsExactlyElementsOf(
            pushes
                ? java.util.List.of(
                    "SpellCast", "TestResolved", "DamageTaken", "SpellForcedMovement")
                : java.util.List.of("SpellCast", "TestResolved", "DamageTaken"));
  }

  @org.junit.jupiter.params.ParameterizedTest(name = "{0} resolves an attack and its hit effect")
  @org.junit.jupiter.params.provider.CsvSource({
    "chill-touch, necrotic, srd-5.1:healing-blocked",
    "ray-of-frost, cold, srd-5.1:frosted",
    "shocking-grasp, lightning, srd-5.1:reactions-blocked"
  })
  void curatedAttackCantripsApplyTheHitEffectToTheDefender(
      String spell, String damageType, String effect) throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, spell);
    forceCombatDice(18, 12, 19, 2, 3);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:" + spell)
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    UUID target =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    assertThat(conditionEffects(target)).contains(effect);
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->'damage'->>?)::integer FROM combat_event
        WHERE encounter_id = ? AND type = 'DamageTaken' ORDER BY seq
        """,
                Integer.class,
                damageType,
                bout.id()))
        .containsExactly(5);
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT type FROM combat_event WHERE encounter_id = ?
        AND type IN ('SpellCast', 'DamageTaken', 'SpellConditionApplied') ORDER BY seq
        """,
                String.class,
                bout.id()))
        .containsExactly("SpellCast", "DamageTaken", "SpellConditionApplied");
  }

  @org.junit.jupiter.params.ParameterizedTest(name = "{0} records its conditions and concentration")
  @org.junit.jupiter.params.provider.CsvSource({
    "aid, paladin, aided, false, false, false, 1",
    "bane, bard, baned, false, true, true, 1",
    "bless, paladin, blessed, false, false, true, 1",
    "blur, wizard, blurred, true, false, true, 1",
    "faerie-fire, bard, glowing, false, true, true, 1",
    "fear, wizard, frightened, false, true, true, 1",
    "hold-person, wizard, paralyzed, false, true, true, 1",
    "hypnotic-pattern, wizard, hypnotized, false, true, true, 3",
    "hideous-laughter, bard, incapacitated, false, true, true, 2",
    "shield-of-faith, paladin, faith-armor, false, false, true, 1",
    "mage-armor, wizard, mage-armored, false, false, false, 1",
    "heroism, bard, heroic, false, false, true, 1",
    "web, wizard, web-exposed, false, false, true, 1",
    "divine-favor, paladin, rider:srd-5.1:divine-favor, true, false, true, 1",
    "branding-smite, paladin, rider:srd-5.1:branding-smite, true, false, true, 1"
  })
  void curatedConditionSpellsRecordExactlyTheirApplicationEvents(
      String spell,
      String casterClass,
      String condition,
      boolean onCaster,
      boolean hasSave,
      boolean concentrates,
      int effects)
      throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), casterClass, 5, spell);
    if (hasSave) forceCombatDice(18, 12, 2);
    else forceCombatDice(18, 12);
    submitBout(bout, "/start");
    UUID subject = onCaster ? bout.first() : bout.second();
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:" + spell)
                .param("targetIds", subject.toString()))
        .andExpect(status().isSeeOther());
    UUID target =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, subject);
    assertThat(conditionEffects(target))
        .contains(condition.contains(":") ? condition : "srd-5.1:" + condition);
    assertThat(conditionEffects(bout.left()).contains("concentration:srd-5.1:" + spell))
        .isEqualTo(concentrates);
    var expected = new java.util.ArrayList<>(java.util.List.of("SpellCast"));
    if (concentrates) expected.add("ConcentrationStarted");
    if (hasSave) expected.add("TestResolved");
    for (int effect = 0; effect < effects; effect++) expected.add("SpellConditionApplied");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT type FROM combat_event WHERE encounter_id = ?
        AND type IN ('SpellCast', 'ConcentrationStarted', 'TestResolved', 'SpellConditionApplied')
        ORDER BY seq
        """,
                String.class,
                bout.id()))
        .containsExactlyElementsOf(expected);
  }

  @Test
  void dispellingHasteFromItsRecipientEndsTheOriginalCastersConcentration() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "haste");
    UUID right =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(right, "wizard", 5, "dispel-magic");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:haste")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    String focus =
        jdbcTemplate.queryForObject(
            "SELECT payload->>'effectId' FROM combat_event WHERE encounter_id = ? AND type = 'SpellCast'",
            String.class,
            bout.id());
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.second().toString())
                .param("spellKey", "srd-5.1:dispel-magic")
                .param("targetIds", bout.second().toString())
                .param("effectId", focus))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(bout.left())).doesNotContain("concentration:");
    assertThat(conditionEffects(right))
        .contains("srd-5.1:haste-lethargy")
        .doesNotContain("srd-5.1:hasted");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'reason' FROM combat_event
        WHERE encounter_id = ? AND type = 'ConcentrationEnded'
        """,
                String.class,
                bout.id()))
        .containsExactly("DISPELLED");
  }

  @Test
  void restorationSpellsEndOnlyTheirOwnMadnessKinds() throws Exception {
    var bout = combatFixture(false);
    UUID bard =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(bard, "bard", 9, "lesser-restoration", "greater-restoration");
    forceCombatDice(19, 8);
    submitBout(bout, "/start");
    UUID shortMadness =
        afflictionId(
            result(
                mockMvc
                    .perform(srdAffliction(bout, "madness-short-paralysis"))
                    .andExpect(status().isOk())
                    .andReturn()));
    UUID indefinite =
        afflictionId(
            result(
                mockMvc
                    .perform(
                        combatAction(bout.url() + "/afflictions", bout.id())
                            .header("HX-Request", "true")
                            .param("targetId", bout.first().toString())
                            .param("definitionKey", "srd-5.1:madness-indefinite-friend")
                            .param("source", "Madness test"))
                    .andExpect(status().isOk())
                    .andReturn()));
    endFixtureTurn(bout);
    mockMvc
        .perform(restoreMadness(bout, "lesser-restoration", indefinite))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(restoreMadness(bout, "lesser-restoration", shortMadness))
        .andExpect(status().isSeeOther());
    assertThat(afflictionState(shortMadness)).isEqualTo("ENDED");
    assertThat(afflictionState(indefinite)).isEqualTo("ACTIVE");
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    mockMvc
        .perform(restoreMadness(bout, "greater-restoration", indefinite))
        .andExpect(status().isSeeOther());
    assertThat(afflictionState(indefinite)).isEqualTo("ENDED");
  }

  private static UUID afflictionId(tools.jackson.databind.JsonNode receipt) {
    return UUID.fromString(receipt.path("affliction").path("afflictionId").asString());
  }

  private String afflictionState(UUID id) {
    return jdbcTemplate.queryForObject(
        "SELECT state FROM affliction WHERE id = ?", String.class, id);
  }

  private MockHttpServletRequestBuilder restoreMadness(
      CombatFixture bout, String spell, UUID instance) {
    return combatAction(bout.url() + "/spells", bout.id())
        .param("actorId", bout.second().toString())
        .param("targetIds", bout.first().toString())
        .param("spellKey", "srd-5.1:" + spell)
        .param("effectId", instance.toString());
  }

  @Test
  void madnessBabblingHidesSpellsAndRefusesCastOnTheServer() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "bard", 5, "cure-wounds");
    forceCombatDice(19, 8);
    submitBout(bout, "/start");
    var action = srdAffliction(bout, "madness-short-babbling");
    mockMvc.perform(action).andExpect(status().isOk());
    mockMvc
        .perform(get(bout.url()).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Cure Wounds"))));
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .accept("application/problem+json")
                .param("actorId", bout.first().toString())
                .param("targetIds", bout.second().toString())
                .param("spellKey", "srd-5.1:cure-wounds"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("CAST_COMPONENTS_MISSING")));
  }

  @Test
  void lesserRestorationEndsOnlyTheSelectedAilment() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "bard", 5, "lesser-restoration");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    for (String condition : java.util.List.of("poisoned", "deafened"))
      mockMvc
          .perform(
              conditionCorrection(
                  bout, bout.second(), "srd-5.1:" + condition, UUID.randomUUID(), "add-condition"))
          .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:lesser-restoration")
                .param("targetIds", bout.second().toString())
                .param("conditionKey", "srd-5.1:poisoned"))
        .andExpect(status().isSeeOther());
    UUID target =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    assertThat(conditionEffects(target))
        .contains("srd-5.1:deafened")
        .doesNotContain("srd-5.1:poisoned");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'condition' FROM combat_event WHERE encounter_id = ?
        AND type = 'SpellConditionRemoved'
        """,
                String.class,
                bout.id()))
        .containsExactly("srd-5.1:poisoned");
    assertThat(spentSpellSlots(bout.left(), 2)).isOne();
  }

  @Test
  void scorchingRayRollsEachRayIndependentlyAndSpendsOneSlot() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "scorching-ray");
    forceCombatDice(18, 12, 19, 1, 1, 2, 19, 1, 2);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:scorching-ray")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->'damage'->>'fire')::integer FROM combat_event
        WHERE encounter_id = ? AND type = 'DamageTaken' ORDER BY seq
        """,
                Integer.class,
                bout.id()))
        .containsExactly(2, 3);
    assertThat(spentSpellSlots(bout.left(), 2)).isOne();
  }

  @Test
  void mistyStepRecordsItsUnmappedTeleportWithoutSpendingMovement() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "misty-step");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:misty-step"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->>'distanceLimit')::integer FROM combat_event
        WHERE encounter_id = ? AND type = 'TeleportResolved'
        """,
                Integer.class,
                bout.id()))
        .containsExactly(30);
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT (budget->>'movementSpent')::integer FROM encounter WHERE id = ?
        """,
                Integer.class,
                bout.id()))
        .isZero();
    assertThat(spentSpellSlots(bout.left(), 2)).isOne();
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
  void revivifyValidatesTheNamedComponentAndSupportsUntrackedMaterials(boolean tracked)
      throws Exception {
    var bout = combatFixture(false);
    // This fixture supplies a level-three slot for Revivify before Paladin level nine is playable.
    makeCaster(bout.left(), "wizard", 5, "revivify");
    UUID right =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(right, "wizard", 5, "fireball");
    jdbcTemplate.update(
        "UPDATE pc_class_level SET raw_hit_points = 4 WHERE player_character_id = ?", right);
    forceCombatDice(18, 12, 6, 6, 6, 6, 6, 6, 6, 6, 2);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.second().toString())
                .param("spellKey", "srd-5.1:fireball")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.second().toString()))
        .andExpect(status().isSeeOther());
    String route = bout.url() + "/spells";
    mockMvc
        .perform(
            combatAction(route, bout.id())
                .accept("application/problem+json")
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:revivify")
                .param("targetIds", bout.second().toString())
                .param("materialItemId", UUID.randomUUID().toString()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("materialItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    assertThat(spentSpellSlots(bout.left(), 3)).isZero();
    UUID item = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:components-revivify', 1, NULL)",
        item,
        bout.left());
    var cast =
        combatAction(route, bout.id())
            .param("actorId", bout.first().toString())
            .param("spellKey", "srd-5.1:revivify")
            .param("targetIds", bout.second().toString());
    if (tracked) cast.param("materialItemId", item.toString());
    mockMvc.perform(cast).andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, right))
        .isOne();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM inventory_item WHERE id = ?", Integer.class, item))
        .isEqualTo(tracked ? 0 : 1);
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'SpellMaterialConsumed'
        """,
                Integer.class,
                bout.id()))
        .isEqualTo(tracked ? 1 : 0);
    if (!tracked)
      assertThat(
              jdbcTemplate.queryForObject(
                  """
        SELECT payload->>'material' FROM combat_event WHERE encounter_id = ?
        AND type = 'SpellCast' AND payload->>'spellKey' = 'srd-5.1:revivify'
        """,
                  String.class,
                  bout.id()))
          .isEqualTo("Material was not tracked");
    assertThat(spentSpellSlots(bout.left(), 3)).isOne();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT type FROM combat_event WHERE encounter_id = ?
        AND type IN ('CreatureDied', 'CreatureRevived') ORDER BY seq
        """,
                String.class,
                bout.id()))
        .containsExactly("CreatureDied", "CreatureRevived");
  }

  @org.junit.jupiter.params.ParameterizedTest(name = "{0} restores a downed ally")
  @org.junit.jupiter.params.provider.CsvSource({"cure-wounds, 7", "healing-word, 3"})
  void curatedHealingSpellsRestoreHitPointsAndSpendOneSlot(String spell, int face)
      throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "bard", 5, spell);
    UUID target =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    jdbcTemplate.update("UPDATE player_character SET hp_current = 0 WHERE id = ?", target);
    forceCombatDice(18, 12, face);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:" + spell)
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->>'amount')::integer FROM combat_event
        WHERE encounter_id = ? AND type = 'HitPointsRegained'
        """,
                Integer.class,
                bout.id()))
        .containsExactly(face);
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.CsvSource({
    "ALERT, A spell is being cast.",
    "REVEAL, Fireball is being cast at level 3.",
    "SILENT, ''"
  })
  void counterspellDisclosesOnlyTheConfiguredInformationToTheEligibleOwner(
      String mode, String expected) throws Exception {
    var bout = combatFixture(false);
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "counterspellInfo",
        mode);
    makeCaster(bout.left(), "wizard", 5, "fireball");
    UUID right =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(right, "wizard", 5, "counterspell");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    var waiting =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:fireball")
                        .param("targetIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(waiting.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("ON_CAST");
    UUID eligible =
        jdbcTemplate.queryForObject(
            "SELECT owner_id FROM player_character WHERE id = ?", UUID.class, right);
    UUID ineligible =
        jdbcTemplate.queryForObject(
            "SELECT owner_id FROM player_character WHERE id = ?", UUID.class, bout.left());
    var alerts =
        encounters.visibleEvents(bout.campaign(), bout.id(), eligible).stream()
            .filter(event -> event.type().equals("CounterspellAlert"))
            .map(event -> event.text())
            .toList();
    assertThat(alerts)
        .containsExactlyElementsOf(
            expected.isEmpty() ? java.util.List.of() : java.util.List.of(expected));
    assertThat(encounters.visibleEvents(bout.campaign(), bout.id(), ineligible))
        .noneMatch(event -> event.type().equals("CounterspellAlert"));
    decideCombatReaction(bout, waiting, bout.second(), "srd-5.1:counterspell/3");
    assertThat(spentSpellSlots(right, 3)).isOne();
  }

  @Test
  void counteredShieldSpendsItsSlotButDoesNotStopTheWeaponHit() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "counterspell");
    UUID right =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(right, "wizard", 1, "shield");
    forceCombatDice(18, 12, 9);
    submitBout(bout, "/start");
    var waiting =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/attacks", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("targetId", bout.second().toString())
                        .param("attackKey", "unarmed"))
                .andExpect(status().isOk())
                .andReturn());
    var counter = decideCombatReaction(bout, waiting, bout.second(), "srd-5.1:shield/1");
    assertThat(counter.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("ON_CAST");
    var resolved = decideCombatReaction(bout, counter, bout.first(), "srd-5.1:counterspell/3");
    assertThat(resolved.path("hit").asBoolean()).isTrue();
    assertThat(conditionEffects(right)).doesNotContain("srd-5.1:spell-shield");
    assertThat(spentSpellSlots(right, 1)).isOne();
    assertThat(spentSpellSlots(bout.left(), 3)).isOne();
  }

  @Test
  void shieldStopsEveryMagicMissileDartWithoutRollingDamage() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "magic-missile");
    UUID right =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(right, "wizard", 1, "shield");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    var waiting =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:magic-missile")
                        .param("targetIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    var resolved = decideCombatReaction(bout, waiting, bout.second(), "srd-5.1:shield/1");
    assertThat(resolved.path("outcome").asString()).isEqualTo("resolved");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT type FROM combat_event WHERE encounter_id = ?
        AND type IN ('DamageTaken', 'DamageBlocked')
        """,
                String.class,
                bout.id()))
        .isEmpty();
    assertThat(spentSpellSlots(right, 1)).isOne();
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(
      strings = {"spent-reaction", "no-slot", "incapacitated", "blinded", "always-pass"})
  void ineligibleCreaturesDoNotGetCounterspellWindows(String reason) throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "magic-missile", "counterspell");
    UUID reactor =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(reactor, "wizard", 5, "counterspell");
    forceCombatDice(18, 12, 1, 1, 1);
    submitBout(bout, "/start");
    switch (reason) {
      case "spent-reaction" ->
          jdbcTemplate.update(
              "UPDATE combatant SET tactics = jsonb_set(tactics, '{reactionAvailable}', 'false') WHERE id = ?",
              bout.second());
      case "no-slot" -> jdbcTemplate.update("INSERT INTO pc_slot VALUES (?, 3, 2)", reactor);
      case "incapacitated", "blinded" ->
          jdbcTemplate.update(
              "INSERT INTO pc_condition VALUES (?, ?)", reactor, "srd-5.1:" + reason);
      case "always-pass" ->
          jdbcTemplate.update(
              "INSERT INTO character_reaction_preference VALUES (?, ?)",
              reactor,
              "srd-5.1:counterspell");
      default -> throw new AssertionError(reason);
    }
    var cast =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:magic-missile")
                        .param("targetIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(cast.path("outcome").asString()).isEqualTo("resolved");
    assertThat(cast.has("reactionWindowId")).isFalse();
    assertThat(spentSpellSlots(bout.left(), 3)).isZero();
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
  void counterspellIsPreflightedAndOfferedBeforeShieldInTheSameWindow(boolean counter)
      throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "magic-missile");
    UUID defender =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(defender, "wizard", 5, "counterspell", "shield");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    settings.mode(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "ASK_AS_NEEDED");
    String spells = bout.url() + "/spells";
    long version = combatVersion(bout.id());
    mockMvc
        .perform(
            combatAction(spells, bout.id())
                .accept("application/problem+json")
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:magic-missile")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SETTING_DECISION_REQUIRED"))
        .andExpect(
            jsonPath(
                "$.details.settingKeys",
                org.hamcrest.Matchers.containsInAnyOrder(
                    "counterspellInfo",
                    "bonusActionSpellRule",
                    "missileRoll",
                    "missileDamageSources")));
    assertThat(combatVersion(bout.id())).isEqualTo(version);
    assertThat(spentSpellSlots(bout.left(), 1)).isZero();
    for (var setting :
        Map.of(
                "counterspellInfo",
                "ALERT",
                "bonusActionSpellRule",
                "OWN_TURN",
                "missileRoll",
                "PER_DART",
                "missileDamageSources",
                "PER_DART")
            .entrySet()) {
      settings.decide(
          bout.campaign(),
          bout.dm(),
          combatCampaignEnvelope(bout.campaign(), bout.dm()),
          setting.getKey(),
          setting.getValue());
    }
    var waiting =
        result(
            mockMvc
                .perform(
                    combatAction(spells, bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:magic-missile")
                        .param("targetIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    var options = waiting.path("reaction").path("prompt").path("options");
    assertThat(options).hasSize(1);
    assertThat(options.get(0).path("key").asString()).isEqualTo("srd-5.1:counterspell/3");
    if (counter) {
      var resolved = decideCombatReaction(bout, waiting, bout.second(), "srd-5.1:counterspell/3");
      assertThat(resolved.path("outcome").asString()).isEqualTo("countered");
      assertThat(conditionEffects(defender)).doesNotContain("srd-5.1:spell-shield");
    } else {
      var pendingShield = decideCombatReaction(bout, waiting, bout.second(), null);
      var shieldOptions = pendingShield.path("reaction").path("prompt").path("options");
      assertThat(shieldOptions.get(0).path("key").asString()).isEqualTo("srd-5.1:shield/1");
      var resolved = decideCombatReaction(bout, pendingShield, bout.second(), "srd-5.1:shield/1");
      assertThat(resolved.path("outcome").asString()).isEqualTo("resolved");
      assertThat(conditionEffects(defender)).contains("srd-5.1:spell-shield");
    }
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
    assertThat(spentSpellSlots(defender, 1)).isEqualTo(counter ? 0 : 1);
    assertThat(spentSpellSlots(defender, 3)).isEqualTo(counter ? 1 : 0);
  }

  @Test
  void shieldChainUsesTheUndecidedCounterspellDefaultUntilTheNextCast() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "magic-missile", "counterspell");
    UUID target =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(target, "wizard", 5, "shield", "counterspell");
    forceCombatDice(18, 12, 9);
    submitBout(bout, "/start");
    settings.mode(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "ASK_AS_NEEDED");
    var hit =
        result(
            mockMvc
                .perform(
                    combatStrike(
                        bout.url(),
                        commands.newActionId(),
                        combatVersion(bout.id()),
                        bout.first(),
                        bout.second(),
                        "unarmed"))
                .andExpect(status().isOk())
                .andReturn());
    var shield = decideCombatReaction(bout, hit, bout.second(), "srd-5.1:shield/1");
    assertThat(shield.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("ON_CAST");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'text' FROM combat_event
        WHERE encounter_id = ? AND type = 'CounterspellAlert'
        """,
                String.class,
                bout.id()))
        .containsExactly("A spell is being cast.");
    decideCombatReaction(bout, shield, bout.first(), null);
    assertThat(
            settings.panel(bout.campaign(), bout.dm()).rows().stream()
                .filter(row -> row.definition().key().equals("counterspellInfo")))
        .singleElement()
        .satisfies(row -> assertThat(row.isDefault()).isTrue());

    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.second().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .accept("application/problem+json")
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:magic-missile")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SETTING_DECISION_REQUIRED"))
        .andExpect(
            jsonPath("$.details.settingKeys", org.hamcrest.Matchers.hasItem("counterspellInfo")));
  }

  @Test
  void missileSettingsAreRequestedTogetherBeforeSpendingTheSlot() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "magic-missile");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    settings.mode(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "ASK_AS_NEEDED");
    long version = combatVersion(bout.id());
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .accept("application/problem+json")
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:magic-missile")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SETTING_DECISION_REQUIRED"))
        .andExpect(
            jsonPath(
                "$.details.settingKeys",
                org.hamcrest.Matchers.containsInAnyOrder("missileRoll", "missileDamageSources")));
    assertThat(spentSpellSlots(bout.left(), 1)).isZero();
    assertThat(combatVersion(bout.id())).isEqualTo(version);
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.CsvSource({
    "PER_DART, PER_DART, 3/4/5",
    "PER_DART, ONE_ROLL, 3/3/3",
    "SINGLE, PER_DART, 12",
    "SINGLE, ONE_ROLL, 9"
  })
  void magicMissileRollAndDamageSourceSettingsAreIndependent(
      String sources, String rolls, String amounts) throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "magic-missile");
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "missileDamageSources",
        sources);
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "missileRoll",
        rolls);
    if ("ONE_ROLL".equals(rolls)) forceCombatDice(18, 12, 2);
    else forceCombatDice(18, 12, 2, 3, 4);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:magic-missile")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->'damage'->>'force')::integer
        FROM combat_event WHERE encounter_id = ? AND type = 'DamageTaken' ORDER BY seq
        """,
                Integer.class,
                bout.id()))
        .containsExactlyElementsOf(
            java.util.Arrays.stream(amounts.split("/")).map(Integer::valueOf).toList());
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.CsvSource({
    "range, 400, VALIDATION_FAILED",
    "touch, 400, VALIDATION_FAILED",
    "total-cover, 422, CAST_NO_CLEAR_PATH",
    "armor, 422, CAST_ARMOR_NOT_PROFICIENT",
    "verbal, 422, CAST_COMPONENTS_MISSING",
    "insufficient-slot, 400, VALIDATION_FAILED"
  })
  void failedSpellPreconditionsLeaveTheActionSlotAndLogUntouched(
      String cause, int statusCode, String problem) throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "fireball", "fire-bolt", "shocking-grasp");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    var cast =
        combatAction(bout.url() + "/spells", bout.id())
            .accept("application/problem+json")
            .param("actorId", bout.first().toString())
            .param(
                "spellKey",
                switch (cause) {
                  case "touch" -> "srd-5.1:shocking-grasp";
                  case "total-cover" -> "srd-5.1:fire-bolt";
                  default -> "srd-5.1:fireball";
                })
            .param("targetIds", bout.second().toString());
    switch (cause) {
      case "range" -> cast.param("targetDistanceFeet[" + bout.second() + "]", "151");
      case "touch" -> cast.param("targetDistanceFeet[" + bout.second() + "]", "6");
      case "total-cover" -> cast.param("targetCover[" + bout.second() + "]", "total");
      case "armor" -> {
        jdbcTemplate.update(
            "DELETE FROM pc_proficiency WHERE player_character_id = ? AND kind = 'armor'",
            bout.left());
        jdbcTemplate.update(
            "UPDATE inventory_item SET equipment_slot = NULL WHERE player_character_id = ? AND equipment_slot = 'ARMOR'",
            bout.left());
        jdbcTemplate.update(
            "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:chain-mail', 1, 'ARMOR')",
            UUID.randomUUID(),
            bout.left());
      }
      case "verbal" ->
          jdbcTemplate.update(
              "INSERT INTO pc_condition VALUES (?, 'srd-5.1:silenced')", bout.left());
      case "insufficient-slot" -> cast.param("slotLevel", "2");
      default -> throw new AssertionError(cause);
    }
    long version = combatVersion(bout.id());
    mockMvc
        .perform(cast)
        .andExpect(status().is(statusCode))
        .andExpect(jsonPath("$.code").value(problem));
    assertThat(spentSpellSlots(bout.left(), 3)).isZero();
    assertThat(combatVersion(bout.id())).isEqualTo(version);
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT type FROM combat_event WHERE encounter_id = ? AND type = 'SpellCast'
        """,
                String.class,
                bout.id()))
        .isEmpty();
  }

  @Test
  void failedCounterspellAgainstAHigherSlotStillSpendsTheReactionSlot() throws Exception {
    var bout = combatFixture(false);
    pinScenarioPack(bout, BundledPacksFixture.fourthLevelSlot());
    makeCaster(bout.left(), "wizard", 5, "fireball");
    UUID right =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(right, "wizard", 5, "counterspell");
    forceCombatDice(18, 12, 2, 1, 1, 1, 1, 1, 1, 1, 1, 1, 19);
    submitBout(bout, "/start");
    var waiting =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:fireball")
                        .param("slotLevel", "4")
                        .param("targetIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    var resolved = decideCombatReaction(bout, waiting, bout.second(), "srd-5.1:counterspell/3");
    assertThat(resolved.path("outcome").asString()).isEqualTo("resolved");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->'damage'->>'fire')::integer FROM combat_event
        WHERE encounter_id = ? AND type = 'DamageTaken'
        """,
                Integer.class,
                bout.id()))
        .containsExactly(4);
    assertThat(spentSpellSlots(bout.left(), 4)).isOne();
    assertThat(spentSpellSlots(right, 3)).isOne();
  }

  @Test
  void restorationRefusesMissingOrInvalidChoicesAndCuresTheNamedDisease() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "bard", 5, "lesser-restoration");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    UUID disease = affliction(bout.second(), "DISEASE");
    UUID other = affliction(bout.first(), "DISEASE");
    UUID madness = affliction(bout.second(), "MADNESS_INDEFINITE");
    String route = bout.url() + "/spells";
    var rejects =
        java.util.List.of(
            Map.entry(java.util.Map.<String, String>of(), "REQUIRED"),
            Map.entry(Map.of("effectId", other.toString()), "INCORRECT"),
            Map.entry(Map.of("effectId", madness.toString()), "INCORRECT"),
            Map.entry(Map.of("conditionKey", "srd-5.1:blinded"), "INCORRECT"),
            Map.entry(Map.of("conditionKey", "srd-5.1:prone"), "INCORRECT"),
            Map.entry(
                Map.of("conditionKey", "srd-5.1:blinded", "effectId", disease.toString()),
                "INCORRECT"));
    for (var refusal : rejects) {
      var form =
          combatAction(route, bout.id())
              .accept("application/problem+json")
              .param("actorId", bout.first().toString())
              .param("spellKey", "srd-5.1:lesser-restoration")
              .param("targetIds", bout.second().toString());
      refusal.getKey().forEach((field, value) -> form.param(field, value));
      mockMvc
          .perform(form)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].code").value(refusal.getValue()));
    }
    assertThat(spentSpellSlots(bout.left(), 2)).isZero();
    mockMvc
        .perform(
            combatAction(route, bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:lesser-restoration")
                .param("targetIds", bout.second().toString())
                .param("effectId", disease.toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT state FROM affliction WHERE id = ?", String.class, disease))
        .isEqualTo("ENDED");
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT state FROM affliction WHERE id IN (?, ?)", String.class, other, madness))
        .containsExactly("ACTIVE", "ACTIVE");
  }

  @Test
  void spellsWithoutChoicesRefuseBothFieldsAndDispelRequiresAnEffect() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "fireball", "dispel-magic");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    var fields =
        Map.of(
            "conditionKey",
            "srd-5.1:blinded",
            "effectId",
            UUID.randomUUID().toString(),
            "materialItemId",
            UUID.randomUUID().toString());
    for (var field : fields.entrySet())
      mockMvc
          .perform(
              combatAction(bout.url() + "/spells", bout.id())
                  .accept("application/problem+json")
                  .param("actorId", bout.first().toString())
                  .param("spellKey", "srd-5.1:fireball")
                  .param("targetIds", bout.second().toString())
                  .param(field.getKey(), field.getValue()))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].field").value(field.getKey()))
          .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .accept("application/problem+json")
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:dispel-magic")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("effectId"))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    assertThat(spentSpellSlots(bout.left(), 3)).isZero();
  }

  @Test
  void sceneCastsApplyAreaDamageAndUseTheCampaignVersionAndSharedSlotPool() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "fireball");
    UUID target =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    String scene = createSpellScene(bout);
    mockMvc
        .perform(get(scene).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Fireball")));
    forceCombatDice(2, 2, 2, 2, 2, 2, 2, 2, 19);
    var cast =
        result(
            mockMvc
                .perform(
                    action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                        .header("HX-Request", "true")
                        .param("casterId", bout.left().toString())
                        .param("spellKey", "srd-5.1:fireball")
                        .param("targetIds", target.toString())
                        .param("targetDistanceFeet[" + target + "]", "120")
                        .param("targetCover[" + target + "]", "total"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(cast.path("outcome").asString()).isEqualTo("resolved");
    assertThat(spentSpellSlots(bout.left(), 3)).isOne();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->'data'->'damage'->>'fire')::integer FROM campaign_event
        WHERE campaign_id = ? AND type = 'SceneSpellEvent' AND payload->>'eventType' = 'DamageTaken'
        """,
                Integer.class,
                bout.campaign()))
        .containsExactly(8);
  }

  @Test
  void sceneCounterspellUsesTheExistingAnswerRouteAndAlertsOnlyItsOwner() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "fireball");
    UUID reactor =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(reactor, "wizard", 5, "counterspell");
    String scene = createSpellScene(bout);
    forceCombatDice();
    var waiting =
        result(
            mockMvc
                .perform(
                    action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                        .header("HX-Request", "true")
                        .param("casterId", bout.left().toString())
                        .param("spellKey", "srd-5.1:fireball")
                        .param("targetIds", reactor.toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(waiting.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("ON_CAST");
    assertThat(spentSpellSlots(bout.left(), 3)).isOne();
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .accept("application/problem+json")
                .param("casterId", bout.left().toString())
                .param("spellKey", "srd-5.1:fireball")
                .param("targetIds", reactor.toString()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REACTION_PENDING"));

    UUID eligible =
        jdbcTemplate.queryForObject(
            "SELECT owner_id FROM player_character WHERE id = ?", UUID.class, reactor);
    UUID other =
        jdbcTemplate.queryForObject(
            "SELECT owner_id FROM player_character WHERE id = ?", UUID.class, bout.left());
    assertThat(
            commands.recentEvents(bout.campaign(), eligible).stream()
                .filter(event -> event.type().equals("CounterspellAlert"))
                .map(event -> event.text()))
        .containsExactly("A spell is being cast.");
    assertThat(commands.recentEvents(bout.campaign(), other))
        .noneMatch(event -> event.type().equals("CounterspellAlert"));
    var answer =
        result(
            mockMvc
                .perform(
                    action(
                            reactionRoute(bout, waiting) + "/answers",
                            "combat-dm",
                            bout.campaign(),
                            bout.dm())
                        .header("HX-Request", "true")
                        .param("deciderId", reactor.toString())
                        .param("choice", "use")
                        .param("optionKey", "srd-5.1:counterspell/3"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(answer.path("outcome").asString()).isEqualTo("countered");
    assertThat(spentSpellSlots(reactor, 3)).isOne();
    assertThat(spentSpellSlots(bout.left(), 3)).isOne();
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM campaign_event WHERE campaign_id = ? AND type = 'SceneSpellEvent'
        AND payload->>'eventType' = 'SpellCast'
        """,
                Integer.class,
                bout.campaign()))
        .isEqualTo(2);
  }

  @Test
  void counterspellChainStopsAtTheSharedDepthLimit() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "mage-armor", "counterspell");
    UUID second =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(second, "wizard", 5, "counterspell");
    for (int index = 1; index <= 5; index++) {
      String name = "counterspeller-" + index;
      UUID player = characterAccount(name, false);
      joinFixture(bout.campaign(), player);
      UUID character =
          createCombatFighter(
              "/campaigns/" + bout.campaign() + "/characters", bout.campaign(), player, name);
      makeCaster(character, "wizard", 5, "counterspell");
    }
    String scene = createSpellScene(bout);
    forceCombatDice();
    var state =
        result(
            mockMvc
                .perform(
                    action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                        .header("HX-Request", "true")
                        .param("casterId", bout.left().toString())
                        .param("spellKey", "srd-5.1:mage-armor")
                        .param("targetIds", bout.left().toString()))
                .andExpect(status().isOk())
                .andReturn());
    int deepest = 0;
    for (int answer = 0; answer < 7 && state.has("awaitingReaction"); answer++) {
      var prompt = state.path("reaction").path("prompt");
      deepest = Math.max(deepest, prompt.path("frames").size());
      state =
          result(
              mockMvc
                  .perform(
                      action(
                              reactionRoute(bout, state) + "/answers",
                              "combat-dm",
                              bout.campaign(),
                              bout.dm())
                          .header("HX-Request", "true")
                          .param("deciderId", prompt.path("decider").asString())
                          .param("choice", "use")
                          .param("optionKey", "srd-5.1:counterspell/3"))
                  .andExpect(status().isOk())
                  .andReturn());
    }
    assertThat(deepest).isEqualTo(6);
    assertThat(state.has("awaitingReaction")).isFalse();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'point' FROM campaign_event WHERE campaign_id = ? AND type = 'SceneSpellEvent'
        AND payload->>'eventType' = 'ReactionDepthLimit'
        """,
                String.class,
                bout.campaign()))
        .contains("ON_CAST");
  }

  @Test
  void sceneCureWoundsSpendsASlotWithoutAdvancingTheClock() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "bard", 5, "cure-wounds", "healing-word", "alarm");
    UUID target =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    jdbcTemplate.update("UPDATE player_character SET hp_current = 1 WHERE id = ?", target);
    String scene = createSpellScene(bout);
    settings.mode(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "ASK_AS_NEEDED");
    long start = commands.readClock(bout.campaign(), bout.dm()).gameSeconds();
    forceCombatDice(3, 4);
    var cast =
        action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
            .param("casterId", bout.left().toString())
            .param("spellKey", "srd-5.1:cure-wounds")
            .param("targetIds", target.toString());
    mockMvc.perform(cast).andExpect(status().isSeeOther());
    mockMvc.perform(cast).andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, target))
        .isEqualTo(4);
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(start);
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .param("casterId", bout.left().toString())
                .param("spellKey", "srd-5.1:healing-word")
                .param("targetIds", target.toString()))
        .andExpect(status().isSeeOther());
    assertThat(spentSpellSlots(bout.left(), 1)).isEqualTo(2);
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(start);
  }

  @Test
  void sceneLongCastAdvancesClockAndSceneRejectsCellsAndActorId() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "alarm");
    String scene = createSpellScene(bout);
    long start = commands.readClock(bout.campaign(), bout.dm()).gameSeconds();
    var cell =
        action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
            .accept("application/problem+json")
            .param("casterId", bout.left().toString())
            .param("spellKey", "srd-5.1:alarm")
            .param("targetCell", "1,1");
    mockMvc
        .perform(cell)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("targetCell"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .accept("application/problem+json")
                .param("actorId", bout.left().toString())
                .param("spellKey", "srd-5.1:alarm"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("actorId"));
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .accept("application/problem+json")
                .param("spellKey", "srd-5.1:alarm"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("casterId"));
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(start);
    assertThat(spentSpellSlots(bout.left(), 1)).isZero();
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .param("casterId", bout.left().toString())
                .param("spellKey", "srd-5.1:alarm"))
        .andExpect(status().isSeeOther());
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(start + 60);
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
  }

  @Test
  void sceneCastRefusesAStaleCampaignVersionAndAnActiveEncounter() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "alarm");
    String scene = createSpellScene(bout);
    long version = commands.readClock(bout.campaign(), bout.dm()).version();
    mockMvc
        .perform(
            post(scene + "/spells")
                .with(user("combat-dm"))
                .with(csrf())
                .accept("application/problem+json")
                .param("actionId", commands.newActionId().toString())
                .param("expectedVersion", Long.toString(version - 1))
                .param("casterId", bout.left().toString())
                .param("spellKey", "srd-5.1:alarm"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CAMPAIGN_VERSION_CONFLICT"));
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .accept("application/problem+json")
                .param("casterId", bout.left().toString())
                .param("spellKey", "srd-5.1:alarm"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ENCOUNTER_ACTIVE"));
    assertThat(spentSpellSlots(bout.left(), 1)).isZero();
  }

  @Test
  void counteredLongSceneCastAdvancesTheClockOnlyOnce() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "alarm");
    UUID reactor =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(reactor, "wizard", 5, "counterspell");
    String scene = createSpellScene(bout);
    long start = commands.readClock(bout.campaign(), bout.dm()).gameSeconds();
    forceCombatDice();
    var waiting =
        result(
            mockMvc
                .perform(
                    action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                        .header("HX-Request", "true")
                        .param("casterId", bout.left().toString())
                        .param("spellKey", "srd-5.1:alarm"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(waiting.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("ON_CAST");
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(start);
    var answer =
        action(reactionRoute(bout, waiting) + "/answers", "combat-dm", bout.campaign(), bout.dm())
            .header("HX-Request", "true")
            .param("deciderId", reactor.toString())
            .param("choice", "use")
            .param("optionKey", "srd-5.1:counterspell/3");
    var resolved = result(mockMvc.perform(answer).andExpect(status().isOk()).andReturn());
    assertThat(resolved.path("outcome").asString()).isEqualTo("countered");
    mockMvc.perform(answer).andExpect(status().isOk());
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(start + 60);
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
    assertThat(spentSpellSlots(reactor, 3)).isOne();
  }

  @Test
  void sceneRevivifyConsumesOnlyTheDiamondStackNamedByTheDm() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "revivify");
    UUID fallen =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(fallen, "wizard", 5, "fireball");
    jdbcTemplate.update(
        "UPDATE pc_class_level SET raw_hit_points = 4 WHERE player_character_id = ?", fallen);
    String scene = createSpellScene(bout);
    forceCombatDice(6, 6, 6, 6, 6, 6, 6, 6, 2);
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .param("casterId", fallen.toString())
                .param("spellKey", "srd-5.1:fireball")
                .param("targetIds", fallen.toString()))
        .andExpect(status().isSeeOther());
    UUID selected = UUID.randomUUID();
    UUID spare = UUID.randomUUID();
    for (UUID diamond : java.util.List.of(selected, spare))
      jdbcTemplate.update(
          "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:components-revivify', 1, NULL)",
          diamond,
          bout.left());
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .param("casterId", bout.left().toString())
                .param("spellKey", "srd-5.1:revivify")
                .param("targetIds", fallen.toString())
                .param("materialItemId", selected.toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, fallen))
        .isOne();
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT id FROM inventory_item WHERE id IN (?, ?)", UUID.class, selected, spare))
        .containsExactly(spare);
    assertThat(spentSpellSlots(bout.left(), 3)).isOne();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->'data'->>'materialItemId' FROM campaign_event
        WHERE campaign_id = ? AND type = 'SceneSpellEvent'
        AND payload->>'eventType' = 'SpellMaterialConsumed'
        """,
                String.class,
                bout.campaign()))
        .containsExactly(selected.toString());
  }

  private String createSpellScene(CombatFixture bout) {
    var scene =
        play.saveScene(
            bout.campaign(),
            bout.dm(),
            combatCampaignEnvelope(bout.campaign(), bout.dm()),
            null,
            new com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.SceneInput(
                "Spellcasting scene",
                null,
                com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light.BRIGHT));
    return "/campaigns/" + bout.campaign() + "/scenes/" + scene.data().path("sceneId").asString();
  }

  @Test
  void shockingGraspHasAdvantageAgainstMetalArmor() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "shocking-grasp");
    UUID defender =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    jdbcTemplate.update(
        """
        UPDATE inventory_item SET equipment_slot = NULL
        WHERE player_character_id = ? AND equipment_slot = 'ARMOR'
        """,
        defender);
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:chain-mail', 1, 'ARMOR')",
        UUID.randomUUID(),
        defender);
    forceCombatDice(18, 12, 1, 19, 2, 3);
    submitBout(bout, "/start");
    var cast =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:shocking-grasp")
                        .param("targetIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(cast.path("rolls").get(0).path("mode").asString()).isEqualTo("ADVANTAGE");
    assertThat(cast.path("rolls").get(0).path("naturalD20").asInt()).isEqualTo(19);
    assertThat(conditionEffects(defender)).contains("srd-5.1:reactions-blocked");
  }

  @Test
  void shatterMakesAnInorganicCreatureSaveWithDisadvantage() throws Exception {
    var bout = combatFixture(true);
    makeCaster(bout.left(), "wizard", 5, "shatter");
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("monsterKey", "step7-test:training-creature"))
        .andExpect(status().isSeeOther());
    UUID construct =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE encounter_id = ? AND monster_key IS NOT NULL",
            UUID.class,
            bout.id());
    forceCombatDice(18, 12, 8, 2, 2, 2, 19, 2);
    submitBout(bout, "/start");
    var cast =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:shatter")
                        .param("targetIds", construct.toString()))
                .andExpect(status().isOk())
                .andReturn());
    var save = cast.path("spellSaves").get(0);
    assertThat(save.path("roll").path("mode").asString()).isEqualTo("DISADVANTAGE");
    assertThat(save.path("success").asBoolean()).isFalse();
  }

  @Test
  void chillTouchMakesTheUndeadAttackerRollWithDisadvantageAgainstItsCaster() throws Exception {
    var bout = combatFixture(false);
    pinScenarioPack(bout, BundledPacksFixture.stepEight());
    makeCaster(bout.left(), "wizard", 5, "chill-touch");
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("monsterKey", "srd-5.1:undead-target"))
        .andExpect(status().isSeeOther());
    UUID undead =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE encounter_id = ? AND monster_key IS NOT NULL",
            UUID.class,
            bout.id());
    forceCombatDice(18, 3, 12, 18, 1, 1, 19, 1);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:chill-touch")
                .param("targetIds", undead.toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    var attack =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/attacks", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", undead.toString())
                        .param("targetId", bout.first().toString())
                        .param("attackKey", "srd-5.1:undead-target-attack-0"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(attack.path("attack").path("roll").path("mode").asString())
        .isEqualTo("DISADVANTAGE");
    assertThat(attack.path("hit").asBoolean()).isFalse();
  }

  @Test
  void failedConstitutionSaveEndsHasteWithoutReturningItsSlot() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "haste");
    forceCombatDice(18, 12, 18, 2);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:haste")
                .param("targetIds", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(bout.left()))
        .contains("concentration:srd-5.1:haste", "srd-5.1:hasted");
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/attacks", bout.id())
                .param("actorId", bout.second().toString())
                .param("targetId", bout.first().toString())
                .param("attackKey", "unarmed"))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(bout.left()))
        .contains("srd-5.1:haste-lethargy")
        .doesNotContain("concentration:srd-5.1:haste", "srd-5.1:hasted");
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT payload->>'reason' FROM combat_event
        WHERE encounter_id = ? AND type = 'ConcentrationEnded'
        """,
                String.class,
                bout.id()))
        .isEqualTo("SAVE_FAILED");
    assertThat(spentSpellSlots(bout.left(), 3)).isOne();
  }

  @Test
  void counterspellCommitsAndTheOriginalCasterCanCounterInTheSameWindow() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "fireball", "counterspell");
    UUID counter =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(counter, "wizard", 5, "counterspell");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    var waiting =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:fireball")
                        .param("targetIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(waiting.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("ON_CAST");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'spellKey' FROM combat_event WHERE encounter_id = ? AND type = 'SpellCast'
        """,
                String.class,
                bout.id()))
        .containsExactly("srd-5.1:fireball");
    assertThat(spentSpellSlots(bout.left(), 3)).isOne();
    var nested = decideCombatReaction(bout, waiting, bout.second(), "srd-5.1:counterspell/3");
    assertThat(spentSpellSlots(counter, 3)).isOne();
    UUID window = UUID.fromString(nested.path("reactionWindowId").asString());
    var restartDice = org.mockito.Mockito.mock(EncounterDice.class);
    org.mockito.Mockito.when(restartDice.nextInt(6)).thenReturn(0);
    org.mockito.Mockito.when(restartDice.nextInt(20)).thenReturn(17);
    try (var restarted = restartWithDice(restartDice)) {
      var service = restarted.getBean(EncounterCommands.class);
      assertThat(service.reaction(bout.campaign(), bout.id(), bout.dm()).id()).isEqualTo(window);
      var envelope =
          new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
              commands.newActionId(), combatVersion(bout.id()));
      var resolved =
          service.answer(
              bout.campaign(),
              window,
              bout.dm(),
              envelope,
              new ReactionAnswer(AnswerKind.ANSWER, bout.first(), "srd-5.1:counterspell/3", null));
      assertThat(resolved.data().path("outcome").asString()).isEqualTo("resolved");
      org.mockito.Mockito.verify(restartDice, org.mockito.Mockito.times(8)).nextInt(6);
      org.mockito.Mockito.verify(restartDice).nextInt(20);
    }
    assertThat(spentSpellSlots(bout.left(), 3)).isEqualTo(2);
    assertThat(spentSpellSlots(counter, 3)).isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'spellKey' FROM combat_event
        WHERE encounter_id = ? AND type = 'SpellCountered' ORDER BY seq
        """,
                String.class,
                bout.id()))
        .containsExactly("srd-5.1:counterspell");
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(strings = {"ENDS_OLD", "KEEP_OLD"})
  void counteredConcentrationFollowsTheCampaignSettingWhilePaused(String rule) throws Exception {
    var bout = combatFixture(false);
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "counteredConcentration",
        rule);
    makeCaster(bout.left(), "wizard", 5, "haste", "blur");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:haste")
                .param("targetIds", bout.first().toString()))
        .andExpect(status().isSeeOther());
    UUID counter =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(counter, "wizard", 5, "counterspell");
    for (UUID who : java.util.List.of(bout.first(), bout.second()))
      mockMvc
          .perform(
              combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", who.toString()))
          .andExpect(status().isSeeOther());

    var waiting =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:blur"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(spentSpellSlots(bout.left(), 2)).isOne();
    boolean keepsOld = rule.equals("KEEP_OLD");
    assertThat(conditionEffects(bout.left()).contains("concentration:srd-5.1:haste"))
        .isEqualTo(keepsOld);
    var resolved = decideCombatReaction(bout, waiting, bout.second(), "srd-5.1:counterspell/3");
    assertThat(resolved.path("outcome").asString()).isEqualTo("countered");
    assertThat(conditionEffects(bout.left())).doesNotContain("concentration:srd-5.1:blur");
    assertThat(conditionEffects(bout.left()).contains("concentration:srd-5.1:haste"))
        .isEqualTo(keepsOld);
    assertThat(spentSpellSlots(counter, 3)).isOne();
  }

  @Test
  void sleepWorkedExampleSpendsPoolInInitiativeOrderAndSkipsUndead() throws Exception {
    var bout = combatFixture(true);
    pinScenarioPack(bout, BundledPacksFixture.stepEight());
    makeCaster(bout.left(), "wizard", 5, "sleep");
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "groupInitiative",
        "false");
    for (String monster :
        java.util.List.of(
            "step7-test:training-creature",
            "step7-test:training-creature",
            "step7-test:training-creature",
            "srd-5.1:undead-target",
            "step7-test:training-creature")) {
      mockMvc
          .perform(combatAction(bout.url() + "/combatants", bout.id()).param("monsterKey", monster))
          .andExpect(status().isSeeOther());
    }
    var targets =
        jdbcTemplate.queryForList(
            """
        SELECT id FROM combatant WHERE encounter_id = ? AND monster_key IS NOT NULL
        ORDER BY ordinal
        """,
            UUID.class,
            bout.id());
    int[] current = {7, 7, 9, 13, 59};
    for (int i = 0; i < current.length; i++)
      jdbcTemplate.update(
          """
          UPDATE combatant SET npc_vitals = jsonb_set(
            jsonb_set(npc_vitals, '{health,current}', to_jsonb(CAST(? AS integer))),
            '{health,maximum}', to_jsonb(CAST(? AS integer)))
          WHERE id = ?
          """,
          current[i],
          current[i],
          targets.get(i));
    forceCombatDice(20, 17, 16, 15, 13, 12, 11, 8, 7, 5, 4, 3);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:sleep")
                .param(
                    "targetIds",
                    targets.reversed().stream().map(UUID::toString).toArray(String[]::new)))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'targetId' FROM combat_event WHERE encounter_id = ?
        AND type = 'SpellConditionApplied' ORDER BY seq
        """,
                String.class,
                bout.id()))
        .containsExactlyElementsOf(targets.subList(0, 3).stream().map(UUID::toString).toList());
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->>'poolRemaining')::integer FROM combat_event WHERE encounter_id = ?
        AND type = 'SpellConditionApplied' ORDER BY seq
        """,
                Integer.class,
                bout.id()))
        .containsExactly(20, 13, 4);
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/wake-ups", bout.id())
                .param("actorId", bout.second().toString())
                .param("targetId", targets.get(2).toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'targetId' FROM combat_event WHERE encounter_id = ?
        AND type = 'SpellEffectEnded'
        """,
                String.class,
                bout.id()))
        .containsExactly(targets.get(2).toString());
  }

  @Test
  void sleepRollsOnlyLegalD8FacesAndAllowsAnotherCreatureToWakeTheTarget() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 1, "sleep");
    forceCombatDice(18, 12, 8, 7, 5, 4, 3);
    submitBout(bout, "/start");
    var cast =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:sleep")
                        .param("targetIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(cast.path("rolls").get(0).path("total").asInt()).isEqualTo(27);
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT payload->>'condition' FROM combat_event
        WHERE encounter_id = ? AND type = 'SpellConditionApplied'
        """,
                String.class,
                bout.id()))
        .isEqualTo("srd-5.1:unconscious");
    for (UUID who : java.util.List.of(bout.first(), bout.second()))
      mockMvc
          .perform(
              combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", who.toString()))
          .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/wake-ups", bout.id())
                .param("actorId", bout.first().toString())
                .param("targetId", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT payload->>'reason' FROM combat_event
        WHERE encounter_id = ? AND type = 'SpellEffectEnded'
        """,
                String.class,
                bout.id()))
        .isEqualTo("SHAKEN");
  }

  @Test
  void shieldSpendsASlotAndTurnsTheTriggeringWeaponHitIntoAMiss() throws Exception {
    var bout = combatFixture(false);
    UUID wizard =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(wizard, "wizard", 1, "shield");
    forceCombatDice(18, 12, 9);
    submitBout(bout, "/start");
    var waiting =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/attacks", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("targetId", bout.second().toString())
                        .param("attackKey", "unarmed"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(waiting.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("AFTER_HIT");
    var resolved = decideCombatReaction(bout, waiting, bout.second(), "srd-5.1:shield/1");
    assertThat(resolved.path("hit").asBoolean()).isFalse();
    assertThat(conditionEffects(wizard)).contains("srd-5.1:spell-shield");
    assertThat(spentSpellSlots(wizard, 1)).isOne();
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
  void we4ConcentrationChecksEachSourceAndEndsHasteOnTheAlly(boolean firstSaveSucceeds)
      throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "haste");
    jdbcTemplate.update("UPDATE player_character SET hp_current = 40 WHERE id = ?", bout.left());
    jdbcTemplate.update(
        "UPDATE pc_ability SET score = 14 WHERE player_character_id = ? AND ability = 'CON'",
        bout.left());
    jdbcTemplate.update(
        "DELETE FROM pc_proficiency WHERE player_character_id = ? AND kind = 'save'", bout.left());
    UUID ally =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    if (firstSaveSucceeds) forceCombatDice(18, 12, 9, 9);
    else forceCombatDice(18, 12, 7);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:haste")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(ally)).contains("srd-5.1:hasted");

    UUID actionId = commands.newActionId();
    SpellDamageFixture.arrowAndFireBreath(
        combatCommands,
        bout.campaign(),
        bout.id(),
        bout.dm(),
        new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
            actionId, combatVersion(bout.id())),
        bout.first());

    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT coalesce(payload->'damage'->>'piercing', payload->'damage'->>'fire')
        FROM combat_event WHERE action_id = ? AND type = 'DamageTaken' ORDER BY seq
        """,
                String.class,
                actionId))
        .containsExactly("7", "26");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->'roll'->>'total' FROM combat_event
        WHERE action_id = ? AND type = 'DiceRolled' ORDER BY seq
        """,
                String.class,
                actionId))
        .containsExactlyElementsOf(firstSaveSucceeds ? List.of("11", "11") : List.of("9"));
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT CASE type WHEN 'TestResolved' THEN payload->'outcomes'->0->>'success'
            WHEN 'ConcentrationEnded' THEN payload->>'reason' ELSE payload->>'dc' END
        FROM combat_event WHERE action_id = ?
        AND type IN ('TestResolved', 'ConcentrationEnded', 'ConcentrationSaveSkipped') ORDER BY seq
        """,
                String.class,
                actionId))
        .containsExactlyElementsOf(
            firstSaveSucceeds
                ? List.of("true", "false", "SAVE_FAILED")
                : List.of("false", "SAVE_FAILED", "13"));
    assertThat(conditionEffects(bout.left())).doesNotContain("concentration:srd-5.1:haste");
    assertThat(conditionEffects(ally))
        .doesNotContain("srd-5.1:hasted")
        .contains("srd-5.1:haste-lethargy", "UNTIL_TURN_END");
    assertThat(spentSpellSlots(bout.left(), 3)).isOne();

    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(ally)).contains("srd-5.1:haste-lethargy");
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(ally)).doesNotContain("srd-5.1:haste-lethargy");
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(strings = {"PER_DART", "SINGLE"})
  void magicMissileConcentrationSavesFollowTheDamageSourceSetting(String sources) throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "haste");
    UUID second =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(second, "wizard", 1, "magic-missile");
    jdbcTemplate.update("UPDATE player_character SET hp_current = 40 WHERE id = ?", bout.left());
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "missileDamageSources",
        sources);
    boolean perDart = sources.equals("PER_DART");
    if (perDart) forceCombatDice(18, 12, 1, 18, 2, 2, 3);
    else forceCombatDice(18, 12, 1, 2, 3, 2);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:haste")
                .param("targetIds", bout.first().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.second().toString())
                .param("spellKey", "srd-5.1:magic-missile")
                .param("targetIds", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT type FROM combat_event WHERE encounter_id = ?
        AND type IN ('TestResolved', 'ConcentrationEnded', 'ConcentrationSaveSkipped') ORDER BY seq
        """,
                String.class,
                bout.id()))
        .containsExactlyElementsOf(
            perDart
                ? List.of(
                    "TestResolved",
                    "TestResolved",
                    "ConcentrationEnded",
                    "ConcentrationSaveSkipped")
                : List.of("TestResolved", "ConcentrationEnded"));
    assertThat(conditionEffects(bout.left())).doesNotContain("srd-5.1:hasted");
    assertThat(spentSpellSlots(second, 1)).isOne();
  }

  @Test
  void referenceOnlyClassesAreExcludedAndDirectSelectionIsRefused() throws Exception {
    UUID dm = characterAccount("reference-dm", true);
    UUID player = characterAccount("reference-player", false);
    UUID campaign = campaigns.create(dm, "Catalog class test").id();
    joinFixture(campaign, player);
    String base = "/campaigns/" + campaign + "/characters";
    mockMvc
        .perform(
            post(base)
                .with(user("reference-player"))
                .with(csrf())
                .param("step", "species")
                .param("speciesKey", "srd-5.1:human"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("srd-5.1:wizard")))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("srd-5.1:warlock"))));
    mockMvc
        .perform(
            post(base)
                .with(user("reference-player"))
                .with(csrf())
                .accept("application/problem+json")
                .param("step", "class")
                .param("speciesKey", "srd-5.1:human")
                .param("classKey", "srd-5.1:warlock"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("classKey"))
        .andExpect(jsonPath("$.errors[0].code").value("UNKNOWN_VALUE"));
  }

  @Test
  void hastedDashLeavesTheRegularActionForCasting() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "haste");
    UUID hasted =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    makeCaster(hasted, "wizard", 5, "mage-armor");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    for (String forbidden : java.util.List.of("dashes", "dodges", "spells")) {
      var form =
          combatAction(bout.url() + "/" + forbidden, bout.id())
              .accept("application/problem+json")
              .param("actorId", bout.first().toString())
              .param("hasteAction", "true");
      mockMvc
          .perform(form)
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].field").value("hasteAction"));
    }
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:haste")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/dashes", bout.id())
                .param("actorId", bout.second().toString())
                .param("hasteAction", "true"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.second().toString())
                .param("spellKey", "srd-5.1:mage-armor")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(hasted)).contains("srd-5.1:mage-armored");
    assertThat(spentSpellSlots(hasted, 1)).isOne();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'action' FROM combat_event WHERE encounter_id = ?
        AND type = 'HasteActionUsed'
        """,
                String.class,
                bout.id()))
        .containsExactly("dash");
  }

  @Test
  void explicitFalseHasteActionSpendsTheRegularActionForAnUnhastedCreature() throws Exception {
    var bout = combatFixture(false);
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/dashes", bout.id())
                .param("actorId", bout.first().toString())
                .param("hasteAction", "false"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT (budget->>'actions')::integer FROM encounter WHERE id = ?",
                Integer.class,
                bout.id()))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT (budget->>'hasteActionSpent')::boolean FROM encounter WHERE id = ?",
                Boolean.class,
                bout.id()))
        .isFalse();
  }

  @Test
  void hasteTokenReturnsEachTurnAndDisappearsAfterConcentrationEnds() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "haste");
    String caster = bout.first().toString();
    String target = bout.second().toString();
    forceCombatDice(18, 12, 15);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", caster)
                .param("spellKey", "srd-5.1:haste")
                .param("targetIds", target))
        .andExpect(status().isSeeOther());

    for (String route : List.of("disengages", "hides", "object-uses")) {
      mockMvc
          .perform(combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", caster))
          .andExpect(status().isSeeOther());
      var form =
          combatAction(bout.url() + "/" + route, bout.id())
              .param("actorId", target)
              .param("hasteAction", "true");
      if (route.equals("hides")) form.param("observerIds", caster);
      if (route.equals("object-uses")) form.param("note", "Open a chest");
      mockMvc.perform(form).andExpect(status().isSeeOther());
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT (budget->>'actions')::integer FROM encounter WHERE id = ?",
                  Integer.class,
                  bout.id()))
          .isOne();
      mockMvc
          .perform(combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", target))
          .andExpect(status().isSeeOther());
    }

    mockMvc
        .perform(
            combatAction(bout.url() + "/overrides", bout.id())
                .param("kind", "end-concentration")
                .param("combatantId", caster))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(combatAction(bout.url() + "/end-turn", bout.id()).param("actorId", caster))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(get(bout.url()).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Use the Haste action"))));
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload->>'action' FROM combat_event WHERE encounter_id = ?
        AND type = 'HasteActionUsed' ORDER BY seq
        """,
                String.class,
                bout.id()))
        .containsExactly("disengage", "hide", "use_object");
  }

  @Test
  void hasteAttackLeavesExtraAttackAndActionSurgeAvailableForRegularActions() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "haste");
    UUID fighter =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    defineStepEightClass(fighter, "fighter", 5, "action-surge-uses", 0);
    forceCombatDice(18, 12, 5, 5, 5);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:haste")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(get(bout.url()).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Use the Haste action")));
    mockMvc
        .perform(
            combatAction(bout.url() + "/attacks", bout.id())
                .param("actorId", bout.second().toString())
                .param("targetId", bout.first().toString())
                .param("attackKey", "unarmed")
                .param("hasteAction", "true"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT (budget->>'actions')::integer FROM encounter WHERE id = ?
        """,
                Integer.class,
                bout.id()))
        .isOne();
    mockMvc
        .perform(
            combatAction(bout.url() + "/dashes", bout.id())
                .accept("application/problem+json")
                .param("actorId", bout.second().toString())
                .param("hasteAction", "true"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("hasteAction"));

    for (int attacksLeft : new int[] {1, 0}) {
      mockMvc
          .perform(
              combatAction(bout.url() + "/attacks", bout.id())
                  .param("actorId", bout.second().toString())
                  .param("targetId", bout.first().toString())
                  .param("attackKey", "unarmed"))
          .andExpect(status().isSeeOther());
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT (budget->>'attacksLeft')::integer FROM encounter WHERE id = ?",
                  Integer.class,
                  bout.id()))
          .isEqualTo(attacksLeft);
    }
    mockMvc
        .perform(
            combatAction(bout.url() + "/feature-uses", bout.id())
                .param("actorId", bout.second().toString())
                .param("featureKey", "srd-5.1:action-surge"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/dodges", bout.id())
                .param("actorId", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'HasteActionUsed'",
                Long.class,
                bout.id()))
        .isOne();
  }

  @Test
  void activeEncounterRefusesBothPreparationAndRitualWithoutAdvancingTheClock() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "detect-magic");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    String sheet = "/campaigns/" + bout.campaign() + "/characters/" + bout.left();
    long before = commands.readClock(bout.campaign(), bout.dm()).gameSeconds();
    for (var form :
        List.of(
            action(sheet + "/spell-preparations", "combat-dm", bout.campaign(), bout.dm())
                .param("spellKeys", "srd-5.1:detect-magic"),
            action(sheet + "/ritual-casts", "combat-dm", bout.campaign(), bout.dm())
                .param("spellKey", "srd-5.1:detect-magic"))) {
      mockMvc
          .perform(form.accept("application/problem+json"))
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.code").value("ENCOUNTER_ACTIVE"));
    }
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(before);
    assertThat(spentSpellSlots(bout.left(), 1)).isZero();
    assertThat(conditionEffects(bout.left())).doesNotContain("concentration:");
  }

  @Test
  void bardCanRituallyCastAKnownSpellAndACharacterWithoutRitualCastingCannot() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "bard", 5, "detect-magic", "cure-wounds");
    jdbcTemplate.update(
        """
        UPDATE pc_spell SET sources = ARRAY['KNOWN'], prepared = false
        WHERE player_character_id = ?
        """,
        bout.left());
    UUID fighter =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    String characters = "/campaigns/" + bout.campaign() + "/characters/";
    for (var badCast :
        Map.of(bout.left(), "srd-5.1:cure-wounds", fighter, "srd-5.1:detect-magic").entrySet()) {
      mockMvc
          .perform(
              action(
                      characters + badCast.getKey() + "/ritual-casts",
                      "combat-dm",
                      bout.campaign(),
                      bout.dm())
                  .accept("application/problem+json")
                  .param("spellKey", badCast.getValue()))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].field").value("spellKey"))
          .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    }
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isZero();
    mockMvc
        .perform(
            action(
                    characters + bout.left() + "/ritual-casts",
                    "combat-dm",
                    bout.campaign(),
                    bout.dm())
                .param("spellKey", "srd-5.1:detect-magic"))
        .andExpect(status().isSeeOther());
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(606);
    assertThat(spentSpellSlots(bout.left(), 1)).isZero();
    assertThat(conditionEffects(bout.left())).contains("concentration:srd-5.1:detect-magic");
  }

  @Test
  void wizardPreparationAndInterruptedRitualUseTheCampaignEnvelope() throws Exception {
    UUID dm = characterAccount("spell-dm", true);
    UUID player = characterAccount("spell-player", false);
    UUID campaign = campaigns.create(dm, "Spell preparation").id();
    joinFixture(campaign, player);
    String base = "/campaigns/" + campaign + "/characters";
    var form =
        action(base, "spell-player", campaign, player)
            .param("step", "review")
            .param("speciesKey", "srd-5.1:human")
            .param("classKey", "srd-5.1:wizard")
            .param("abilityMethod", "STANDARD_ARRAY")
            .param("abilityScores", "8", "13", "14", "15", "12", "10")
            .param("skillChoices", "arcana", "history")
            .param("languageChoices", "elvish")
            .param("equipmentChoices", "srd-5.1:starting-gold")
            .param("name", "Aelin")
            .param("cantripKeys", "srd-5.1:fire-bolt", "srd-5.1:light", "srd-5.1:ray-of-frost")
            .param(
                "learnedSpellKeys",
                "srd-5.1:detect-magic",
                "srd-5.1:magic-missile",
                "srd-5.1:shield",
                "srd-5.1:burning-hands",
                "srd-5.1:alarm",
                "srd-5.1:identify")
            .param("preparedSpellKeys", "srd-5.1:magic-missile", "srd-5.1:shield");
    String sheet =
        mockMvc
            .perform(form)
            .andExpect(status().isSeeOther())
            .andReturn()
            .getResponse()
            .getRedirectedUrl();
    UUID wizard = UUID.fromString(sheet.substring(sheet.lastIndexOf('/') + 1));
    play.start(campaign, dm, combatCampaignEnvelope(campaign, dm));
    jdbcTemplate.update(
        "UPDATE player_character SET last_long_rest_end_seconds = 0 WHERE id = ?", wizard);
    mockMvc.perform(get(sheet + "/spells").with(user("spell-dm"))).andExpect(status().isOk());
    mockMvc
        .perform(get(sheet + "/spells").with(user("spell-player")))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            get("/campaigns/" + campaign + "/rules/spells")
                .param("q", "fireball")
                .with(user("spell-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Fireball")));
    mockMvc
        .perform(
            action(sheet + "/spell-preparations", "spell-dm", campaign, dm)
                .param("spellKeys", "srd-5.1:burning-hands"))
        .andExpect(status().isSeeOther());
    assertThat(commands.readClock(campaign, dm).gameSeconds()).isEqualTo(60);
    mockMvc
        .perform(
            action(sheet + "/spell-preparations", "spell-dm", campaign, dm)
                .param("spellKeys", "srd-5.1:magic-missile"))
        .andExpect(status().isUnprocessableContent());
    mockMvc
        .perform(
            action(sheet + "/ritual-casts", "spell-dm", campaign, dm)
                .param("spellKey", "srd-5.1:detect-magic")
                .param("slotLevel", "2"))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            action(sheet + "/ritual-casts", "spell-dm", campaign, dm)
                .param("spellKey", "srd-5.1:detect-magic")
                .param("interrupted", "true"))
        .andExpect(status().isSeeOther());
    assertThat(commands.readClock(campaign, dm).gameSeconds()).isEqualTo(666);
    assertThat(spentSpellSlots(wizard, 1)).isZero();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT type FROM campaign_event WHERE campaign_id = ? AND type IN ('RitualCast','RitualInterrupted')
        """,
                String.class,
                campaign))
        .containsExactly("RitualInterrupted");
    assertThat(conditionEffects(wizard)).doesNotContain("concentration:");
    mockMvc
        .perform(
            action(sheet + "/ritual-casts", "spell-dm", campaign, dm)
                .param("spellKey", "srd-5.1:detect-magic"))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(wizard)).contains("concentration:srd-5.1:detect-magic");
    assertThat(spentSpellSlots(wizard, 1)).isZero();
    jdbcTemplate.update(
        """
        UPDATE pc_spell SET sources = ARRAY['SPELLBOOK','PREPARED'], prepared = true
        WHERE player_character_id = ? AND spell_key = 'srd-5.1:alarm'
        """,
        wizard);
    String longCast = sheet + "/spell-casts";
    mockMvc
        .perform(
            action(longCast, "spell-dm", campaign, dm)
                .param("spellKey", "srd-5.1:alarm")
                .param("interrupted", "true"))
        .andExpect(status().isSeeOther());
    assertThat(spentSpellSlots(wizard, 1)).isZero();
    assertThat(commands.readClock(campaign, dm).gameSeconds()).isEqualTo(1_332);
    assertThat(conditionEffects(wizard)).doesNotContain("concentration:");
    mockMvc
        .perform(action(longCast, "spell-dm", campaign, dm).param("spellKey", "srd-5.1:alarm"))
        .andExpect(status().isSeeOther());
    assertThat(spentSpellSlots(wizard, 1)).isOne();
    assertThat(commands.readClock(campaign, dm).gameSeconds()).isEqualTo(1_392);
    UUID pearl = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:components-identify', 1, NULL)",
        pearl,
        wizard);
    UUID unidentified = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO inventory_item (id, player_character_id, item_key, quantity, identified)
        VALUES (?, ?, 'srd-5.1:amulet-of-health', 1, FALSE)
        """,
        unidentified,
        wizard);
    String ritual = sheet + "/ritual-casts";
    mockMvc
        .perform(
            action(ritual, "spell-dm", campaign, dm)
                .accept("application/problem+json")
                .param("spellKey", "srd-5.1:detect-magic")
                .param("materialItemId", pearl.toString()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("materialItemId"));
    mockMvc
        .perform(
            action(ritual, "spell-dm", campaign, dm)
                .accept("application/problem+json")
                .param("spellKey", "srd-5.1:identify")
                .param("effectId", UUID.randomUUID().toString()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("effectId"));
    mockMvc
        .perform(
            action(ritual, "spell-dm", campaign, dm)
                .param("spellKey", "srd-5.1:identify")
                .param("materialItemId", pearl.toString())
                .param("identifyItemId", unidentified.toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT quantity FROM inventory_item WHERE id = ?", Integer.class, pearl))
        .isOne();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT identified FROM inventory_item WHERE id = ?", Boolean.class, unidentified))
        .isTrue();
    assertThat(spentSpellSlots(wizard, 1)).isOne();
    assertThat(commands.readClock(campaign, dm).gameSeconds()).isEqualTo(2_052);
  }

  private void makeCaster(UUID character, String classKey, int level, String... spells) {
    defineStepEightClass(character, classKey, level, null, 0);
    for (String spell : spells)
      jdbcTemplate.update(
          """
        INSERT INTO pc_spell(player_character_id, class_key, spell_key, sources, prepared)
        VALUES (?, ?, ?, ARRAY['PREPARED'], true)
        """,
          character,
          "srd-5.1:" + classKey,
          "srd-5.1:" + spell);
  }

  private int spentSpellSlots(UUID character, int level) {
    return jdbcTemplate.queryForObject(
        """
        SELECT coalesce((SELECT used FROM pc_slot WHERE player_character_id = ? AND slot_level = ?),0)
        """,
        Integer.class,
        character,
        level);
  }

  private int npcHitPoints(UUID combatant) {
    return jdbcTemplate.queryForObject(
        "SELECT (npc_vitals->'health'->>'current')::integer FROM combatant WHERE id = ?",
        Integer.class,
        combatant);
  }

  private String npcState(UUID combatant) {
    return jdbcTemplate.queryForObject(
        "SELECT npc_vitals->'health'->>'state' FROM combatant WHERE id = ?",
        String.class,
        combatant);
  }

  private void hitMonster(CombatFixture bout, UUID monster, int attackRoll) throws Exception {
    var actor = lairView(bout).table().acting();
    mockMvc
        .perform(
            combatAction(bout.url() + "/attacks", bout.id())
                .param("actorId", actor.toString())
                .param("targetId", monster.toString())
                .param("attackKey", "unarmed"))
        .andExpect(status().isSeeOther());
  }

  @Test
  void undeadFortitudeKeepsAZombieUpOnASuccessfulConstitutionSave() throws Exception {
    var bout = combatFixture(false);
    UUID zombie = addLairMonster(bout, "srd-5.1:zombie");
    forceCombatDice(18, 12, 2, 15, 20);
    submitBout(bout, "/start");
    mockMvc
        .perform(combatCorrection(bout.url(), bout.id(), zombie, 1, "quiet", "Set up the zombie"))
        .andExpect(status().isSeeOther());
    hitMonster(bout, zombie, 15);
    assertThat(npcHitPoints(zombie)).isEqualTo(1);
    assertThat(npcState(zombie)).isEqualTo("ALIVE");
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT payload->>'purpose' FROM combat_event WHERE encounter_id = ? AND type = 'DiceRolled' ORDER BY seq",
                String.class,
                bout.id()))
        .contains("Saving throw");
  }

  @Test
  void aFailedUndeadFortitudeSaveLeavesTheZombieDead() throws Exception {
    var bout = combatFixture(false);
    UUID zombie = addLairMonster(bout, "srd-5.1:zombie");
    forceCombatDice(18, 12, 2, 15, 1);
    submitBout(bout, "/start");
    mockMvc
        .perform(combatCorrection(bout.url(), bout.id(), zombie, 1, "quiet", "Set up the zombie"))
        .andExpect(status().isSeeOther());
    hitMonster(bout, zombie, 15);
    assertThat(npcState(zombie)).isEqualTo("DEAD");
  }

  @Test
  void aTrollAtZeroFallsUnconsciousAndRegeneratesAtTheStartOfItsTurn() throws Exception {
    var bout = combatFixture(false);
    UUID troll = addLairMonster(bout, "srd-5.1:troll");
    forceCombatDice(18, 12, 2, 15);
    submitBout(bout, "/start");
    mockMvc
        .perform(combatCorrection(bout.url(), bout.id(), troll, 1, "quiet", "Set up the troll"))
        .andExpect(status().isSeeOther());
    hitMonster(bout, troll, 15);
    assertThat(npcHitPoints(troll)).isZero();
    assertThat(npcState(troll)).isEqualTo("DYING");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT dying_by_trait FROM combatant WHERE id = ?", Boolean.class, troll))
        .isTrue();
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().acting()).isEqualTo(troll);
    assertThat(npcHitPoints(troll)).isEqualTo(10);
    assertThat(npcState(troll)).isEqualTo("ALIVE");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT dying_by_trait FROM combatant WHERE id = ?", Boolean.class, troll))
        .isFalse();
  }

  @Test
  void aZeroHitPointHookOutcomeSurvivesARestartAndRegenerationRunsFromTheColdInstance()
      throws Exception {
    var bout = combatFixture(false);
    UUID troll = addLairMonster(bout, "srd-5.1:troll");
    UUID zombie = addLairMonster(bout, "srd-5.1:zombie");
    forceCombatDice(18, 12, 2, 1, 15, 15, 20);
    submitBout(bout, "/start");
    for (UUID target : List.of(troll, zombie))
      mockMvc
          .perform(combatCorrection(bout.url(), bout.id(), target, 1, "quiet", "Set up"))
          .andExpect(status().isSeeOther());
    hitMonster(bout, troll, 15);
    endFixtureTurn(bout);
    hitMonster(bout, zombie, 15);
    assertThat(npcState(troll)).isEqualTo("DYING");
    assertThat(npcHitPoints(zombie)).isEqualTo(1);
    var before =
        lairView(bout).combatants().stream()
            .filter(c -> c.id().equals(troll) || c.id().equals(zombie))
            .toList();
    try (var restarted = restartWithDice(org.mockito.Mockito.mock(EncounterDice.class))) {
      var service =
          restarted.getBean(com.github.sbadolankaur.rpg.encounter.application.Encounters.class);
      var cold = service.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 10);
      assertThat(
              cold.combatants().stream()
                  .filter(c -> c.id().equals(troll) || c.id().equals(zombie))
                  .toList())
          .isEqualTo(before);
      for (int turn = 0; turn < 8 && !troll.equals(cold.table().acting()); turn++) {
        service.endTurn(
            bout.campaign(),
            bout.id(),
            bout.dm(),
            new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
                commands.newActionId(), cold.table().version()),
            cold.table().acting());
        cold = service.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 10);
      }
      assertThat(cold.table().acting()).isEqualTo(troll);
    }
    assertThat(npcHitPoints(troll)).isEqualTo(10);
    assertThat(npcState(troll)).isEqualTo("ALIVE");
    assertThat(npcHitPoints(zombie)).isEqualTo(1);
  }

  private MockHttpServletRequestBuilder monsterAction(
      CombatFixture bout, UUID actor, String action, UUID... targets) {
    var form =
        combatAction(bout.url() + "/monster-actions", bout.id())
            .accept("application/problem+json")
            .param("actorId", actor.toString())
            .param("actionName", action);
    for (UUID target : targets) form.param("targetIds", target.toString());
    return form;
  }

  private java.util.Map<String, Integer> spentAbilities(UUID combatant) throws Exception {
    return new tools.jackson.databind.json.JsonMapper()
        .readValue(
            jdbcTemplate.queryForObject(
                "SELECT resources_spent::text FROM combatant WHERE id = ?",
                String.class,
                combatant),
            new tools.jackson.core.type.TypeReference<java.util.Map<String, Integer>>() {});
  }

  @Test
  void mappedMonsterActionsDistinguishUnknownAndUnchoosableTargetsBeforeTheyRoll()
      throws Exception {
    var bout = combatFixture(false);
    UUID dragon = addLairMonster(bout, "srd-5.1:young-blue-dragon");
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, dragon, "0,0");
    placeBattleToken(bout, bout.second(), "2,0");
    forceCombatDice(2, 1, 18);
    submitBout(bout, "/start");
    long version = combatVersion(bout.id());
    mockMvc
        .perform(monsterAction(bout, dragon, "Bite", UUID.randomUUID()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
        .andExpect(jsonPath("$.errors[0].field").value("targetIds"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(monsterAction(bout, dragon, "Multiattack", bout.second(), dragon))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("INVALID_TARGET"))
        .andExpect(jsonPath("$.title").value("That target cannot be chosen."))
        .andExpect(jsonPath("$.detail").value("Choose another target."));
    mockMvc
        .perform(monsterAction(bout, dragon, "Lightning Breath (Recharge 5–6)", bout.first()))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("INVALID_TARGET"));
    assertThat(combatVersion(bout.id())).isEqualTo(version);
  }

  @Test
  void aDragonRunsMultiattackAsOneActionAndSpendsItsRechargeBreathUntilItRecharges()
      throws Exception {
    var bout = combatFixture(false);
    UUID dragon = addLairMonster(bout, "srd-5.1:young-blue-dragon");
    forceCombatDice(
        2, 1, 18, // initiative: the dragon acts first
        12, 1, 1, 1, 1, 1, // bite and its lightning hit; the two claws miss
        20, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, // breath: one save, then ten d10
        3, 5); // recharge rolls at the start of the dragon's next two turns
    submitBout(bout, "/start");
    assertThat(lairView(bout).table().acting()).isEqualTo(dragon);

    mockMvc
        .perform(monsterAction(bout, dragon, "Multiattack", bout.first()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT payload->>'hit' FROM combat_event WHERE encounter_id = ? AND type = 'AttackResolved' ORDER BY seq",
                String.class,
                bout.id()))
        .containsExactly("true", "false", "false");
    mockMvc
        .perform(monsterAction(bout, dragon, "Bite", bout.first()))
        .andExpect(status().isUnprocessableContent());

    endFixtureTurn(bout);
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().acting()).isEqualTo(dragon);
    mockMvc
        .perform(monsterAction(bout, dragon, "Lightning Breath (Recharge 5–6)", bout.second()))
        .andExpect(status().isSeeOther());
    assertThat(spentAbilities(dragon)).containsEntry("Lightning Breath (Recharge 5–6)", 1);

    endFixtureTurn(bout);
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().acting()).isEqualTo(dragon);
    assertThat(spentAbilities(dragon)).containsEntry("Lightning Breath (Recharge 5–6)", 1);
    mockMvc
        .perform(monsterAction(bout, dragon, "Lightning Breath (Recharge 5–6)", bout.first()))
        .andExpect(status().isUnprocessableContent());
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().acting()).isEqualTo(dragon);
    assertThat(spentAbilities(dragon)).isEmpty();
  }

  private tools.jackson.databind.JsonNode followUpCombatReaction(
      CombatFixture bout, tools.jackson.databind.JsonNode waiting, UUID decider, String option)
      throws Exception {
    var answer =
        reactionRequest(
                reactionRoute(bout, waiting) + "/follow-ups",
                commands.newActionId(),
                combatVersion(bout.id()))
            .param("deciderId", decider.toString())
            .param("optionKey", option);
    return result(mockMvc.perform(answer).andExpect(status().isOk()).andReturn());
  }

  private int legendaryPoints(UUID combatant) {
    return jdbcTemplate.queryForObject(
        "SELECT legendary_points FROM combatant WHERE id = ?", Integer.class, combatant);
  }

  private tools.jackson.databind.JsonNode endFixtureTurnForReaction(CombatFixture bout, UUID actor)
      throws Exception {
    return result(
        mockMvc
            .perform(
                combatAction(bout.url() + "/end-turn", bout.id())
                    .header("HX-Request", "true")
                    .accept("application/problem+json")
                    .param("actorId", actor.toString()))
            .andExpect(status().isOk())
            .andReturn());
  }

  @Test
  void aLegendaryCreatureActsAtTheEndOfOtherTurnsSpendsPointsAndRefillsOnItsOwnTurn()
      throws Exception {
    var bout = combatFixture(false);
    UUID dragon = addLairMonster(bout, "srd-5.1:adult-red-dragon");
    forceCombatDice(18, 12, 2, 1, 20, 1, 1);
    submitBout(bout, "/start");
    assertThat(legendaryPoints(dragon)).isEqualTo(3);

    var waiting = endFixtureTurnForReaction(bout, bout.first());
    assertThat(waiting.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("ON_TURN_END");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT point FROM pending_reaction WHERE encounter_id = ?",
                String.class,
                bout.id()))
        .isEqualTo("ON_TURN_END");
    var target = decideCombatReaction(bout, waiting, dragon, "legendary:Tail Attack");
    assertThat(target.path("reaction").path("prompt").path("followUp").asBoolean()).isTrue();
    followUpCombatReaction(bout, target, dragon, bout.first().toString());
    assertThat(legendaryPoints(dragon)).isEqualTo(2);
    assertThat(lairView(bout).table().acting()).isEqualTo(bout.second());

    var second = endFixtureTurnForReaction(bout, bout.second());
    var wing =
        decideCombatReaction(bout, second, dragon, "legendary:Wing Attack (Costs 2 Actions)");
    var more = followUpCombatReaction(bout, wing, dragon, bout.second().toString());
    followUpCombatReaction(bout, more, dragon, "done");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT sum((payload->>'cost')::integer) FROM combat_event WHERE encounter_id = ? AND type = 'LegendaryActionUsed'",
                Integer.class,
                bout.id()))
        .isEqualTo(3);
    assertThat(lairView(bout).table().acting()).isEqualTo(dragon);
    assertThat(legendaryPoints(dragon)).isEqualTo(3);
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT payload->>'optionName' FROM combat_event WHERE encounter_id = ? AND type = 'LegendaryActionUsed' ORDER BY seq",
                String.class,
                bout.id()))
        .containsExactly("Tail Attack", "Wing Attack (Costs 2 Actions)");

    var own = endFixtureTurnForReaction(bout, dragon);
    assertThat(own.has("reaction")).isFalse();
  }

  @Test
  void aLegendaryActionWindowSurvivesARestartAndResolvesFromTheColdInstance() throws Exception {
    var bout = combatFixture(false);
    UUID dragon = addLairMonster(bout, "srd-5.1:adult-red-dragon");
    forceCombatDice(18, 12, 2, 1, 20, 1, 1);
    submitBout(bout, "/start");
    var waiting = endFixtureTurnForReaction(bout, bout.first());
    UUID window = UUID.fromString(waiting.path("reactionWindowId").asString());
    long version = combatVersion(bout.id());
    var restartDice = org.mockito.Mockito.mock(EncounterDice.class);
    org.mockito.Mockito.when(restartDice.nextInt(20)).thenReturn(14);
    try (var restarted = restartWithDice(restartDice)) {
      var service = restarted.getBean(EncounterCommands.class);
      var pending = service.reaction(bout.campaign(), bout.id(), bout.dm());
      assertThat(pending.id()).isEqualTo(window);
      assertThat(pending.prompt().point().name()).isEqualTo("ON_TURN_END");
      var chosen =
          service.answer(
              bout.campaign(),
              window,
              bout.dm(),
              new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
                  commands.newActionId(), version),
              new ReactionAnswer(AnswerKind.ANSWER, dragon, "legendary:Tail Attack", null));
      assertThat(chosen.data().path("reaction").path("prompt").path("followUp").asBoolean())
          .isTrue();
      UUID next = UUID.fromString(chosen.data().path("reactionWindowId").asString());
      service.answer(
          bout.campaign(),
          next,
          bout.dm(),
          new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
              commands.newActionId(), combatVersion(bout.id())),
          new ReactionAnswer(AnswerKind.FOLLOW_UP, dragon, bout.first().toString(), null));
      assertThat(service.reaction(bout.campaign(), bout.id(), bout.dm())).isNull();
    }
    assertThat(legendaryPoints(dragon)).isEqualTo(2);
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT payload->>'optionName' FROM combat_event WHERE encounter_id = ? AND type = 'LegendaryActionUsed'",
                String.class,
                bout.id()))
        .containsExactly("Tail Attack");
  }

  @Test
  void aSpentRechargeAbilityPersistsAcrossARestartAndRechargesFromTheColdInstance()
      throws Exception {
    var bout = combatFixture(false);
    UUID dragon = addLairMonster(bout, "srd-5.1:young-blue-dragon");
    forceCombatDice(2, 1, 18, 20, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1);
    submitBout(bout, "/start");
    mockMvc
        .perform(monsterAction(bout, dragon, "Lightning Breath (Recharge 5–6)", bout.first()))
        .andExpect(status().isSeeOther());
    assertThat(spentAbilities(dragon)).containsEntry("Lightning Breath (Recharge 5–6)", 1);
    var restartDice = org.mockito.Mockito.mock(EncounterDice.class);
    org.mockito.Mockito.when(restartDice.nextInt(6)).thenReturn(4);
    try (var restarted = restartWithDice(restartDice)) {
      var service =
          restarted.getBean(com.github.sbadolankaur.rpg.encounter.application.Encounters.class);
      for (int turn = 0; turn < 3; turn++) {
        var table = service.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 10).table();
        service.endTurn(
            bout.campaign(),
            bout.id(),
            bout.dm(),
            new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
                commands.newActionId(), table.version()),
            table.acting());
      }
      assertThat(
              service
                  .view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 10)
                  .table()
                  .acting())
          .isEqualTo(dragon);
      org.mockito.Mockito.verify(restartDice).nextInt(6);
    }
    assertThat(spentAbilities(dragon)).isEmpty();
  }

  private tools.jackson.databind.JsonNode dragonSave(CombatFixture bout, UUID dragon)
      throws Exception {
    return result(
        mockMvc
            .perform(
                combatAction(bout.url() + "/saving-throws", bout.id())
                    .header("HX-Request", "true")
                    .accept("application/problem+json")
                    .param("actorId", bout.first().toString())
                    .param("ability", "dexterity")
                    .param("dc", "20")
                    .param("targetIds", dragon.toString()))
            .andExpect(status().isOk())
            .andReturn());
  }

  @Test
  void legendaryResistanceIsOfferedAfterAFailedSaveAndSpendsAUse() throws Exception {
    var bout = combatFixture(false);
    UUID dragon = addLairMonster(bout, "srd-5.1:adult-red-dragon");
    forceCombatDice(18, 12, 2, 1, 1, 1, 1, 1);
    submitBout(bout, "/start");

    var waiting = dragonSave(bout, dragon);
    assertThat(waiting.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("AFTER_SAVE_FAIL");
    var saved = decideCombatReaction(bout, waiting, dragon, "legendary-resistance");
    assertThat(saved.path("outcomes").get(0).path("success").asBoolean()).isTrue();
    assertThat(spentAbilities(dragon)).containsEntry("Legendary Resistance (3/Day)", 1);

    var again = dragonSave(bout, dragon);
    var failed = decideCombatReaction(bout, again, dragon, null);
    assertThat(failed.path("outcomes").get(0).path("success").asBoolean()).isFalse();
    assertThat(spentAbilities(dragon)).containsEntry("Legendary Resistance (3/Day)", 1);
  }

  @Test
  void anAutomaticFailureOffersLegendaryResistanceOnlyWhileTheSettingAllowsIt() throws Exception {
    var bout = combatFixture(false);
    UUID dragon = addLairMonster(bout, "srd-5.1:adult-red-dragon");
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "legendaryResistanceOverridesAutoFail",
        "true");
    forceCombatDice(18, 12, 2);
    submitBout(bout, "/start");
    mockMvc
        .perform(conditionCorrection(bout, dragon, "srd-5.1:stunned", dragon, "add-condition"))
        .andExpect(status().isSeeOther());

    var waiting = dragonSave(bout, dragon);
    var saved = decideCombatReaction(bout, waiting, dragon, "legendary-resistance");
    assertThat(saved.path("outcomes").get(0).path("automaticFailure").asBoolean()).isTrue();
    assertThat(saved.path("outcomes").get(0).path("success").asBoolean()).isTrue();
  }

  @Test
  void anAutomaticFailureStandsWhenTheSettingIsOff() throws Exception {
    var bout = combatFixture(false);
    UUID dragon = addLairMonster(bout, "srd-5.1:adult-red-dragon");
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "legendaryResistanceOverridesAutoFail",
        "false");
    forceCombatDice(18, 12, 2);
    submitBout(bout, "/start");
    mockMvc
        .perform(conditionCorrection(bout, dragon, "srd-5.1:stunned", dragon, "add-condition"))
        .andExpect(status().isSeeOther());
    var outcome = dragonSave(bout, dragon);
    assertThat(outcome.has("reaction")).isFalse();
    assertThat(outcome.path("outcomes").get(0).path("success").asBoolean()).isFalse();
  }

  private com.github.sbadolankaur.rpg.encounter.application.Encounters.Combatant combatant(
      CombatFixture bout, UUID id) {
    return lairView(bout).combatants().stream()
        .filter(row -> row.id().equals(id))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void aGiantSpiderPoisonThatReducesATargetToZeroLeavesItStablePoisonedAndParalyzed()
      throws Exception {
    var bout = combatFixture(false);
    UUID spider = addLairMonster(bout, "srd-5.1:giant-spider");
    forceCombatDice(2, 1, 18, 18, 1, 1, 8, 8, 1);
    submitBout(bout, "/start");
    mockMvc
        .perform(combatCorrection(bout.url(), bout.id(), bout.first(), 8, "players", "Set up"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(monsterAction(bout, spider, "Bite", bout.first()))
        .andExpect(status().isSeeOther());
    var target = combatant(bout, bout.first());
    assertThat(target.health().current()).isZero();
    assertThat(target.health().state().name()).isEqualTo("STABLE");
    assertThat(target.conditions()).contains("srd-5.1:poisoned", "srd-5.1:paralyzed");
  }

  @Test
  void aWightsLifeDrainReducesTheHitPointMaximumByTheDamageTaken() throws Exception {
    var bout = combatFixture(false);
    UUID wight = addLairMonster(bout, "srd-5.1:wight");
    forceCombatDice(2, 1, 18, 18, 1, 1);
    submitBout(bout, "/start");
    int before = combatant(bout, bout.first()).health().maximum();
    mockMvc
        .perform(monsterAction(bout, wight, "Life Drain", bout.first()))
        .andExpect(status().isSeeOther());
    var drained = combatant(bout, bout.first());
    assertThat(drained.health().maximum()).isEqualTo(before - 3);
  }

  private static byte[] png(int width, int height) throws Exception {
    var out = new java.io.ByteArrayOutputStream();
    javax.imageio.ImageIO.write(
        new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_RGB),
        "png",
        out);
    return out.toByteArray();
  }

  private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder
      imageUpload(
          CombatFixture bout, String user, String monster, String name, String type, byte[] bytes) {
    return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(
            "/campaigns/" + bout.campaign() + "/monsters/" + monster + "/images")
        .file(new org.springframework.mock.web.MockMultipartFile("file", name, type, bytes))
        .with(user(user))
        .with(csrf())
        .accept("application/problem+json")
        .param("actionId", commands.newActionId().toString())
        .param(
            "expectedVersion",
            Long.toString(commands.readClock(bout.campaign(), bout.dm()).version()));
  }

  private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder
      portraitUpload(CombatFixture bout, String username, byte[] bytes) {
    return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(
            portraitPath(bout))
        .file(
            new org.springframework.mock.web.MockMultipartFile(
                "file", "portrait.png", "image/png", bytes))
        .with(user(username))
        .with(csrf())
        .accept("application/problem+json")
        .param("actionId", commands.newActionId().toString())
        .param(
            "expectedVersion",
            Long.toString(commands.readClock(bout.campaign(), bout.dm()).version()));
  }

  private static String portraitPath(CombatFixture bout) {
    return "/campaigns/" + bout.campaign() + "/characters/" + bout.left() + "/portraits";
  }

  private static String assetPath(CombatFixture bout, String assetId) {
    return "/campaigns/" + bout.campaign() + "/assets/" + assetId;
  }

  @Test
  void characterPortraitsAreVisibleOnlyToTheirAudienceAndRemovalReturnsToInitials()
      throws Exception {
    var bout = combatFixture(false);
    byte[] photo = png(18, 19);
    mockMvc.perform(portraitUpload(bout, "combat-two", photo)).andExpect(status().isForbidden());
    mockMvc.perform(portraitUpload(bout, "combat-dm", photo)).andExpect(status().isForbidden());
    var upload = portraitUpload(bout, "combat-one", photo).header("HX-Request", "true");
    var response =
        mockMvc
            .perform(upload)
            .andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("id=\"portrait\"")))
            .andExpect(
                content()
                    .string(
                        org.hamcrest.Matchers.containsString(
                            "id=\"sheet-hero\" class=\"creature-card creature-card--hero card\" hx-swap-oob=\"true\"")))
            .andReturn();
    var sheet =
        (com.github.sbadolankaur.rpg.character.application.CharacterSheets.View)
            response.getModelAndView().getModel().get("sheet");
    String assetId = sheet.portraitAssetId();
    assertThat(assetId).matches("[0-9a-f]{64}");
    assertThat(combatant(bout, bout.first()).portraitAssetId()).isEqualTo(assetId);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT kind FROM asset WHERE campaign_id = ? AND content_hash = ?",
                String.class,
                bout.campaign(),
                assetId))
        .isEqualTo("PORTRAIT");

    mockMvc.perform(upload).andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign_action WHERE campaign_id = ? AND kind = 'PORTRAIT_SET'",
                Integer.class,
                bout.campaign()))
        .isOne();
    for (String viewer : List.of("combat-one", "combat-dm")) {
      mockMvc
          .perform(get(assetPath(bout, assetId)).with(user(viewer)))
          .andExpect(status().isOk())
          .andExpect(content().contentType("image/png"))
          .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }
    mockMvc
        .perform(get(assetPath(bout, assetId)).with(user("combat-two")))
        .andExpect(status().isNotFound());
    var list =
        mockMvc
            .perform(get("/campaigns/" + bout.campaign() + "/characters").with(user("combat-one")))
            .andExpect(status().isOk())
            .andReturn();
    assertThat(list.getModelAndView().getModel().get("characters").toString()).contains(assetId);

    mockMvc
        .perform(imageUpload(bout, "combat-dm", "srd-5.1:goblin", "shared.png", "image/png", photo))
        .andExpect(status().isOk());

    mockMvc
        .perform(action(portraitPath(bout) + "/removals", "combat-two", bout.campaign(), bout.dm()))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(action(portraitPath(bout) + "/removals", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(assetId))));
    mockMvc
        .perform(get(assetPath(bout, assetId)).with(user("combat-one")))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get(assetPath(bout, assetId)).with(user("combat-dm")))
        .andExpect(status().isOk());
    assertThat(combatant(bout, bout.first()).portraitAssetId()).isNull();
  }

  @Test
  void portraitIsOptionalAndSavedInTheCharacterCreationCommand() throws Exception {
    var bout = combatFixture(false);
    UUID owner =
        jdbcTemplate.queryForObject(
            "SELECT owner_id FROM player_character WHERE id = ?", UUID.class, bout.left());
    String collection = "/campaigns/" + bout.campaign() + "/characters";
    var fields =
        fighterForm(collection, "combat-one", "review")
            .buildRequest(new org.springframework.mock.web.MockServletContext())
            .getParameterMap();
    long version = commands.readClock(bout.campaign(), owner).version();
    for (byte[] picture : List.of(new byte[] {0}, png(24, 24))) {
      var request =
          org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(collection)
              .file(
                  new org.springframework.mock.web.MockMultipartFile(
                      "file", "portrait.png", "image/png", picture))
              .with(user("combat-one"))
              .with(csrf())
              .accept("application/problem+json")
              .param("actionId", commands.newActionId().toString())
              .param("expectedVersion", Long.toString(version));
      fields.forEach(request::param);
      var response = mockMvc.perform(request);
      if (picture.length == 1) {
        response
            .andExpect(status().isUnprocessableContent())
            .andExpect(jsonPath("$.code").value("ASSET_INVALID"));
        assertThat(commands.readClock(bout.campaign(), owner).version()).isEqualTo(version);
      } else {
        String location =
            response.andExpect(status().isSeeOther()).andReturn().getResponse().getRedirectedUrl();
        UUID character = UUID.fromString(location.substring(location.lastIndexOf('/') + 1));
        assertThat(
                jdbcTemplate.queryForObject(
                    "SELECT portrait_asset_id FROM player_character WHERE id = ?",
                    String.class,
                    character))
            .matches("[0-9a-f]{64}");
      }
    }
  }

  /** Two fighters tie on initiative and a third rolls low. */
  private record TieTable(UUID campaign, String url, UUID encounter, UUID[] entries) {}

  private TieTable tiedTable(boolean deadFirst) throws Exception {
    UUID dm = characterAccount("combat-dm", true);
    UUID one = characterAccount("tie-one", false);
    UUID two = characterAccount("tie-two", false);
    UUID campaign = campaigns.create(dm, "Tie table").id();
    joinFixture(campaign, one, two);
    String characters = "/campaigns/" + campaign + "/characters";
    UUID a = createCombatFighter(characters, campaign, one, "tie-one");
    UUID b = createCombatFighter(characters, campaign, two, "tie-two");
    UUID c = createCombatFighter(characters, campaign, one, "tie-one");
    if (deadFirst) {
      jdbcTemplate.update(
          "UPDATE player_character SET hp_current = 0, death_failures = 3 WHERE id = ?", a);
    }
    play.start(campaign, dm, combatCampaignEnvelope(campaign, dm));
    String url =
        mockMvc
            .perform(
                action("/campaigns/" + campaign + "/encounters", "combat-dm", campaign, dm)
                    .param("name", "Tie practice"))
            .andExpect(status().isSeeOther())
            .andReturn()
            .getResponse()
            .getRedirectedUrl();
    UUID encounter = UUID.fromString(url.substring(url.lastIndexOf('/') + 1));
    UUID[] entries = new UUID[3];
    int index = 0;
    for (UUID character : java.util.List.of(a, b, c)) {
      mockMvc
          .perform(
              combatAction(url + "/combatants", encounter)
                  .param("characterId", character.toString()))
          .andExpect(status().isSeeOther());
      entries[index++] =
          jdbcTemplate.queryForObject(
              "SELECT id FROM combatant WHERE character_id = ?", UUID.class, character);
    }
    org.mockito.Mockito.when(combatDice.nextInt(20)).thenReturn(9, 9, 1);
    mockMvc.perform(combatAction(url + "/start", encounter)).andExpect(status().isSeeOther());
    return new TieTable(campaign, url, encounter, entries);
  }

  @Test
  void removingATiedCombatantEndsTheTieAndStartsTheFirstTurn() throws Exception {
    var table = tiedTable(false);
    assertThat(jdbcTemplate.queryForObject("SELECT state FROM encounter", String.class))
        .isEqualTo("INITIATIVE");
    mockMvc
        .perform(
            combatAction(
                table.url() + "/combatants/" + table.entries()[1] + "/removals", table.encounter()))
        .andExpect(status().isSeeOther());
    assertThat(jdbcTemplate.queryForObject("SELECT state FROM encounter", String.class))
        .isEqualTo("ACTIVE");
    assertThat(jdbcTemplate.queryForObject("SELECT acting_id FROM encounter", UUID.class))
        .isEqualTo(table.entries()[0]);
  }

  @Test
  void aDeadCombatantNeverNeedsATieBreakAndNeverTakesTheFirstTurn() throws Exception {
    var table = tiedTable(true);
    assertThat(jdbcTemplate.queryForObject("SELECT state FROM encounter", String.class))
        .isEqualTo("ACTIVE");
    assertThat(jdbcTemplate.queryForObject("SELECT acting_id FROM encounter", UUID.class))
        .isEqualTo(table.entries()[1]);
  }

  @Test
  void aCharacterWithHitPointsIsNeverDeadAndKeepsNoDeathSaves() throws Exception {
    var bout = combatFixture(false);
    String path = "/campaigns/" + bout.campaign() + "/characters/" + bout.left();
    jdbcTemplate.update(
        "UPDATE player_character SET hp_current = 0, death_successes = 1, death_failures = 3 WHERE id = ?",
        bout.left());
    var dead =
        (com.github.sbadolankaur.rpg.character.application.CharacterSheets.View)
            mockMvc
                .perform(get(path).with(user("combat-dm")))
                .andExpect(status().isOk())
                .andReturn()
                .getModelAndView()
                .getModel()
                .get("sheet");
    assertThat(dead.cardState()).isEqualTo("dead");

    mockMvc
        .perform(
            action(path + "/edits", "combat-dm", bout.campaign(), bout.dm())
                .param("section", "hit-points")
                .param("currentHp", "5")
                .param("temporaryHp", "0"))
        .andExpect(status().isSeeOther());
    var healed =
        (com.github.sbadolankaur.rpg.character.application.CharacterSheets.View)
            mockMvc
                .perform(get(path).with(user("combat-dm")))
                .andReturn()
                .getModelAndView()
                .getModel()
                .get("sheet");
    assertThat(healed.cardState()).isNull();
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT death_successes, death_failures FROM player_character WHERE id = ?",
                bout.left()))
        .singleElement()
        .satisfies(
            row -> {
              assertThat(((Number) row.get("death_successes")).intValue()).isZero();
              assertThat(((Number) row.get("death_failures")).intValue()).isZero();
            });
    // Falling to 0 again starts the death saves over.
    mockMvc
        .perform(
            action(path + "/edits", "combat-dm", bout.campaign(), bout.dm())
                .param("section", "hit-points")
                .param("currentHp", "0")
                .param("temporaryHp", "0"))
        .andExpect(status().isSeeOther());
    var down =
        (com.github.sbadolankaur.rpg.character.application.CharacterSheets.View)
            mockMvc
                .perform(get(path).with(user("combat-dm")))
                .andReturn()
                .getModelAndView()
                .getModel()
                .get("sheet");
    assertThat(down.cardState()).isEqualTo("down");
  }

  @Test
  void theEncounterPageOffersStartSessionBeforeASessionRunsAndStillRenders() throws Exception {
    UUID dm = characterAccount("setup-dm", true);
    UUID campaign = campaigns.create(dm, "Setup table").id();
    String url =
        mockMvc
            .perform(
                action("/campaigns/" + campaign + "/encounters", "setup-dm", campaign, dm)
                    .param("name", "Early fight")
                    .param("inLair", "false"))
            .andExpect(status().isSeeOther())
            .andReturn()
            .getResponse()
            .getRedirectedUrl();
    mockMvc
        .perform(get(url).with(user("setup-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("No session is running")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Start session")))
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.containsString("data-effects-enabled=\"true\"")));
  }

  @Test
  void invalidPortraitUploadsUseTheSharedLimitWithoutChangingTheCharacter() throws Exception {
    var bout = combatFixture(false);
    for (byte[] invalid : List.of(new byte[] {1}, png(4097, 1), new byte[5 * 1024 * 1024 + 1])) {
      mockMvc
          .perform(portraitUpload(bout, "combat-one", invalid))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.code").value("ASSET_INVALID"));
    }
    for (int index = 0; index < 17; index++) {
      mockMvc
          .perform(portraitUpload(bout, "combat-one", new byte[] {1}))
          .andExpect(status().isUnprocessableContent());
    }
    mockMvc
        .perform(portraitUpload(bout, "combat-one", png(1, 1)))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    assertThat(combatant(bout, bout.first()).portraitAssetId()).isNull();
  }

  @Test
  void savedEffectsPreferenceIsUsedInCombatAndOtherPreferenceChangesKeepIt() throws Exception {
    var bout = combatFixture(false);
    mockMvc
        .perform(get(bout.url()).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(model().attribute("effectsEnabled", true));
    var principal =
        new com.github.sbadolankaur.rpg.platform.security.AppUserPrincipal(
            users.findById(bout.dm()).orElseThrow());
    mockMvc
        .perform(
            post("/account/preferences")
                .with(user(principal))
                .with(csrf())
                .param("theme", "dark")
                .param("effects", "false"))
        .andExpect(status().is3xxRedirection());
    mockMvc
        .perform(
            post("/account/preferences").with(user(principal)).with(csrf()).param("theme", "light"))
        .andExpect(status().is3xxRedirection());
    mockMvc
        .perform(get(bout.url()).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(model().attribute("effectsEnabled", false));
  }

  @Test
  void creatureCardStatesFollowHealthAndDoNotGrantSheetAccess() throws Exception {
    var bout = combatFixture(false);
    assertThat(combatant(bout, bout.first()).cardState()).isNull();
    jdbcTemplate.update("UPDATE player_character SET hp_current = 0 WHERE id = ?", bout.left());
    assertThat(combatant(bout, bout.first()).cardState()).isEqualTo("down");
    jdbcTemplate.update("UPDATE player_character SET death_failures = 3 WHERE id = ?", bout.left());
    assertThat(combatant(bout, bout.first()).cardState()).isEqualTo("dead");
    String sheet = "/campaigns/" + bout.campaign() + "/characters/" + bout.left();
    mockMvc.perform(get(sheet).with(user("combat-two"))).andExpect(status().isForbidden());
    jdbcTemplate.update(
        "UPDATE player_character SET hp_current = 1, death_failures = 0 WHERE id = ?", bout.left());
    assertThat(combatant(bout, bout.first()).cardState()).isNull();
  }

  @Test
  void campaignExportRoundTripsStateAndMatchesOrHoldsOwners() throws Exception {
    var bout = combatFixture(false);
    var unrelatedPack =
        packLoader.loadFolder(
            java.nio.file.Path.of("src/test/resources/content-fixtures/step7-combat"),
            java.util.List.of());
    contentPacks.seed(unrelatedPack);
    play.saveScene(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        null,
        new com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.SceneInput(
            "Archive notes",
            unrelatedPack.hash(),
            com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light.BRIGHT));
    String code = invites.issue(bout.campaign(), bout.dm(), 2, 7);
    UUID formerDm = characterAccount("archive-importer", false);
    String path = "/campaigns/" + bout.campaign() + "/exports";
    mockMvc
        .perform(post(path).with(user("combat-one")).with(csrf()))
        .andExpect(status().isForbidden());
    var export = mockMvc.perform(post(path).with(user("combat-dm")).with(csrf())).andReturn();
    var download =
        mockMvc
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch(
                    export))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "application/zip"))
            .andExpect(header().exists("Content-Disposition"))
            .andReturn()
            .getResponse();
    var files =
        com.github.sbadolankaur.rpg.platform.BoundedZip.read(
            download.getContentAsByteArray(),
            256 * 1024 * 1024,
            5000,
            200,
            name -> 256 * 1024 * 1024);
    String state = new String(files.get("state.json"), java.nio.charset.StandardCharsets.UTF_8);
    assertThat(state)
        .contains("combat-dm", "combat-one", "combat-two")
        .doesNotContain(
            bout.dm().toString(), code, "\"code_hash\"", "password_hash", "spring_session");
    assertThat(new String(files.get("manifest.json"), java.nio.charset.StandardCharsets.UTF_8))
        .contains("\"formatVersion\":1", "\"schemaVersion\":1", "srd-5.1")
        .doesNotContain(unrelatedPack.hash());
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM campaign_event WHERE campaign_id = ? AND type = 'CampaignExported'
        """,
                Integer.class,
                bout.campaign()))
        .isEqualTo(1);
    var session = new MockHttpSession();
    var form =
        mockMvc
            .perform(get("/imports").with(user("combat-dm")).session(session))
            .andExpect(status().isOk())
            .andReturn();
    String token = form.getModelAndView().getModel().get("formToken").toString();
    byte[] complete = download.getContentAsByteArray();
    var review =
        mockMvc
            .perform(importArchive(session, complete, token, "Imported acceptance combat"))
            .andExpect(status().isOk())
            .andReturn();
    var preview =
        (com.github.sbadolankaur.rpg.campaign.application.CampaignImports.Review)
            review.getModelAndView().getModel().get("review");
    assertThat(preview.owners())
        .allMatch(
            com.github.sbadolankaur.rpg.campaign.application.CampaignImports.OwnerMatch::matched);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign WHERE name = 'Imported acceptance combat'",
                Integer.class))
        .isZero();
    String confirmation = review.getModelAndView().getModel().get("formToken").toString();
    mockMvc
        .perform(importArchive(session, complete, confirmation, "Changed name"))
        .andExpect(status().isBadRequest());
    var confirmed =
        mockMvc
            .perform(importArchive(session, complete, confirmation, "Imported acceptance combat"))
            .andExpect(status().isSeeOther())
            .andReturn();
    String location = confirmed.getResponse().getRedirectedUrl();
    assertThat(location).endsWith("/players");
    UUID imported = UUID.fromString(location.split("/")[2]);
    mockMvc
        .perform(importArchive(session, complete, confirmation, "Imported acceptance combat"))
        .andExpect(status().isSeeOther())
        .andExpect(redirectedUrl(location));
    assertThat(imported).isNotEqualTo(bout.campaign());
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT id FROM player_character WHERE campaign_id = ?", UUID.class, imported))
        .hasSize(2)
        .doesNotContainAnyElementsOf(
            jdbcTemplate.queryForList(
                "SELECT id FROM player_character WHERE campaign_id = ?",
                UUID.class,
                bout.campaign()));
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM campaign_member WHERE campaign_id = ? AND user_id = ? AND role = 'DM'
        """,
                Integer.class,
                imported,
                bout.dm()))
        .isEqualTo(1);

    var changed = new java.util.LinkedHashMap<>(files);
    changed.put(
        "state.json",
        state
            .replace("combat-one", "accountmissing")
            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    UUID withHeld = imports.create(bout.dm(), "Held acceptance combat", archive(changed));
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM player_character WHERE campaign_id = ? AND held_owner_username = 'accountmissing'
        """,
                Integer.class,
                withHeld))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM combatant c JOIN encounter e ON e.id = c.encounter_id
        JOIN player_character p ON p.id = c.character_id
        WHERE e.campaign_id = ? AND p.held_owner_username IS NOT NULL
        """,
                Integer.class,
                withHeld))
        .isZero();
    byte[] truncated = java.util.Arrays.copyOf(complete, complete.length / 2);
    assertThatThrownBy(() -> imports.create(bout.dm(), "Truncated", truncated))
        .isInstanceOfSatisfying(
            com.github.sbadolankaur.rpg.campaign.application.CampaignException.class,
            refused -> assertThat(refused.details().get("rule")).isEqualTo("schema"));
    var json = new tools.jackson.databind.json.JsonMapper();
    var future = new java.util.LinkedHashMap<>(files);
    var manifest =
        (tools.jackson.databind.node.ObjectNode) json.readTree(files.get("manifest.json"));
    manifest.put("formatVersion", 2);
    future.put("manifest.json", json.writeValueAsBytes(manifest));
    assertThatThrownBy(() -> imports.review(archive(future)))
        .isInstanceOfSatisfying(
            com.github.sbadolankaur.rpg.campaign.application.CampaignException.class,
            refused -> assertThat(refused.details().get("rule")).isEqualTo("format-version"));
    var crowded = new java.util.LinkedHashMap<>(files);
    for (int entry = 0; entry < 5000; entry++) crowded.put("entries/" + entry, new byte[] {});
    assertThatThrownBy(() -> imports.review(archive(crowded)))
        .isInstanceOfSatisfying(
            com.github.sbadolankaur.rpg.campaign.application.CampaignException.class,
            refused -> assertThat(refused.code().name()).isEqualTo("CONTENT_INVALID"));
    changed.put("../outside.txt", new byte[] {1});
    byte[] invalidEntry = archive(changed);
    assertThatThrownBy(() -> imports.review(invalidEntry))
        .isInstanceOfSatisfying(
            com.github.sbadolankaur.rpg.campaign.application.CampaignException.class,
            refused -> assertThat(refused.details().get("rule")).isEqualTo("schema"));
    UUID otherImport = imports.create(formerDm, "Different importer", complete);
    assertThat(invites.members(otherImport, formerDm))
        .anySatisfy(
            member -> {
              assertThat(member.username()).isEqualTo("combat-dm");
              assertThat(member.role()).isEqualTo("PLAYER");
            });
    assertThat(invites.list(otherImport, formerDm))
        .singleElement()
        .satisfies(
            invite -> {
              assertThat(invite.state()).isEqualTo("Imported active (unusable)");
              assertThat(invite.usesLeft()).isEqualTo(2);
            });
    verifyFreshInstall(complete, code);
  }

  private static void verifyFreshInstall(byte[] archive, String originalInvite) {
    try (var database = new PostgreSQLContainer(DockerImageName.parse("postgres:16.15"))) {
      database.start();
      var instanceKey = HexFormat.of().formatHex(new SecureRandom().generateSeed(32));
      try (var fresh =
          new SpringApplicationBuilder(RpgApplication.class)
              .run(
                  "--server.port=0",
                  "--spring.datasource.url=" + database.getJdbcUrl(),
                  "--spring.datasource.username=" + database.getUsername(),
                  "--spring.datasource.password=" + database.getPassword(),
                  "--app.instance-key=" + instanceKey,
                  "--app.asset-dir=" + temporaryAssetDirectory())) {
        var data = fresh.getBean(JdbcTemplate.class);
        var accounts = new java.util.HashMap<String, UUID>();
        for (String name : List.of("combat-dm", "combat-one", "combat-two")) {
          UUID id = ServerIds.at(Instant.now());
          data.update(
              "INSERT INTO app_user VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)",
              id,
              name,
              "test-fixture-hash",
              name,
              false);
          accounts.put(name, id);
        }
        UUID owner = accounts.get("combat-dm");
        var freshImports =
            fresh.getBean(com.github.sbadolankaur.rpg.campaign.application.CampaignImports.class);
        var freshCommands =
            fresh.getBean(com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.class);
        var freshPlay =
            fresh.getBean(com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.class);
        UUID campaign = freshImports.create(owner, "Archive copied to a fresh install", archive);
        assertThat(
                data.queryForList(
                    "SELECT owner_id FROM player_character WHERE campaign_id = ?",
                    UUID.class,
                    campaign))
            .containsExactlyInAnyOrder(accounts.get("combat-one"), accounts.get("combat-two"));
        var freshInvites =
            fresh.getBean(com.github.sbadolankaur.rpg.campaign.application.Invites.class);
        assertThat(freshInvites.list(campaign, owner))
            .singleElement()
            .satisfies(
                invite -> assertThat(invite.state()).isEqualTo("Imported active (unusable)"));
        assertThatThrownBy(() -> freshInvites.join(accounts.get("combat-one"), originalInvite))
            .isInstanceOfSatisfying(
                com.github.sbadolankaur.rpg.campaign.application.CampaignException.class,
                refused ->
                    assertThat(refused.code())
                        .isEqualTo(
                            com.github.sbadolankaur.rpg.campaign.application.CampaignException.Code
                                .INVITE_INVALID));
        var clock = freshCommands.readClock(campaign, owner);
        var envelope =
            new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
                freshCommands.newActionId(), clock.version());
        freshPlay.advance(campaign, owner, envelope, 1, ClockUnit.MINUTES);
        assertThat(freshCommands.readClock(campaign, owner).gameSeconds())
            .isEqualTo(clock.gameSeconds() + 60);
      }
    }
  }

  private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder
      importArchive(MockHttpSession session, byte[] bytes, String token, String name) {
    return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/imports")
        .file(
            new org.springframework.mock.web.MockMultipartFile(
                "file", "campaign.zip", "application/zip", bytes))
        .session(session)
        .with(user("combat-dm"))
        .with(csrf())
        .param("formToken", token)
        .param("name", name);
  }

  @Test
  void scenePreviewsStayPrivateAndHandoutsAreFilteredByAudience() throws Exception {
    var bout = combatFixture(false);
    String campaign = "/campaigns/" + bout.campaign();
    var saved =
        play.saveScene(
            bout.campaign(),
            bout.dm(),
            combatCampaignEnvelope(bout.campaign(), bout.dm()),
            null,
            new com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.SceneInput(
                "Hidden shrine",
                null,
                com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light.BRIGHT));
    UUID scene = UUID.fromString(saved.data().path("sceneId").asString());
    String scenePath = campaign + "/scenes/" + scene;
    mockMvc
        .perform(sharedImageUpload(bout, scenePath + "/images", pngWithText()))
        .andExpect(status().isOk());
    String image =
        jdbcTemplate.queryForObject(
            "SELECT preview_image_id FROM scene WHERE id = ?", String.class, scene);
    assertThat(image).isNotBlank();
    String asset = campaign + "/assets/" + image;
    byte[] normalized =
        mockMvc
            .perform(get(asset).with(user("combat-dm")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(normalized)).getWidth())
        .isEqualTo(23);
    assertThat(new String(normalized, java.nio.charset.StandardCharsets.ISO_8859_1))
        .doesNotContain("Private image metadata");
    mockMvc.perform(get(asset).with(user("combat-one"))).andExpect(status().isNotFound());
    mockMvc
        .perform(action(scenePath + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    mockMvc.perform(get(asset).with(user("combat-one"))).andExpect(status().isOk());

    mockMvc
        .perform(sharedImageUpload(bout, scenePath + "/images", png(24, 24)))
        .andExpect(status().isOk());
    String replacement =
        jdbcTemplate.queryForObject(
            "SELECT preview_image_id FROM scene WHERE id = ?", String.class, scene);
    assertThat(replacement).isNotEqualTo(image);
    mockMvc
        .perform(get(campaign + "/assets/" + replacement).with(user("combat-one")))
        .andExpect(status().isNotFound());
    mockMvc.perform(get(asset).with(user("combat-one"))).andExpect(status().isOk());

    UUID viewer = characterAccount("handout-viewer", false);
    joinFixture(bout.campaign(), viewer);
    mockMvc
        .perform(
            sharedImageUpload(bout, campaign + "/handouts", png(25, 25))
                .param("title", "Shrine letter")
                .param("audience", "named-players")
                .param("playerIds", viewer.toString()))
        .andExpect(status().isOk());
    String handout =
        jdbcTemplate.queryForObject(
            "SELECT content_hash FROM handout WHERE campaign_id = ?",
            String.class,
            bout.campaign());
    mockMvc
        .perform(get(campaign + "/assets/" + handout).with(user("handout-viewer")))
        .andExpect(status().isOk());
    mockMvc
        .perform(get(campaign + "/assets/" + handout).with(user("combat-two")))
        .andExpect(status().isNotFound());
    jdbcTemplate.update(
        "DELETE FROM campaign_member WHERE campaign_id = ? AND user_id = ?",
        bout.campaign(),
        viewer);
    mockMvc.perform(get(asset).with(user("handout-viewer"))).andExpect(status().isNotFound());
    mockMvc
        .perform(get(campaign + "/assets/" + handout).with(user("handout-viewer")))
        .andExpect(status().isNotFound());
  }

  private static byte[] pngWithText() throws Exception {
    byte[] image = png(23, 23);
    byte[] data =
        "Comment\0Private image metadata".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
    byte[] type = "tEXt".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    var crc = new java.util.zip.CRC32();
    crc.update(type);
    crc.update(data);
    int endChunk = image.length - 12;
    var bytes = new java.io.ByteArrayOutputStream();
    try (var output = new java.io.DataOutputStream(bytes)) {
      output.write(image, 0, endChunk);
      output.writeInt(data.length);
      output.write(type);
      output.write(data);
      output.writeInt((int) crc.getValue());
      output.write(image, endChunk, 12);
    }
    return bytes.toByteArray();
  }

  private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder
      sharedImageUpload(CombatFixture bout, String path, byte[] bytes) {
    return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path)
        .file(
            new org.springframework.mock.web.MockMultipartFile(
                "file", "image.png", "image/png", bytes))
        .with(user("combat-dm"))
        .with(csrf())
        .param("actionId", commands.newActionId().toString())
        .param(
            "expectedVersion",
            Long.toString(commands.readClock(bout.campaign(), bout.dm()).version()));
  }

  private static byte[] archive(Map<String, byte[]> files) throws Exception {
    var bytes = new java.io.ByteArrayOutputStream();
    try (var zip = new java.util.zip.ZipOutputStream(bytes)) {
      for (var file : files.entrySet()) {
        zip.putNextEntry(new java.util.zip.ZipEntry(file.getKey()));
        zip.write(file.getValue());
        zip.closeEntry();
      }
    }
    return bytes.toByteArray();
  }

  @Test
  void uploadsReviewsEnablesDisablesAndDeletesAHomebrewPack() throws Exception {
    var bout = combatFixture(false);
    String path = "/campaigns/" + bout.campaign() + "/packs";
    var session = new org.springframework.mock.web.MockHttpSession();
    var list =
        mockMvc
            .perform(get(path).with(user("combat-dm")).session(session))
            .andExpect(status().isOk())
            .andReturn();
    var token = list.getModelAndView().getModel().get("packUploadToken").toString();
    var buffer = new java.io.ByteArrayOutputStream();
    var fixture = java.nio.file.Path.of("src/test/resources/content-fixtures/sample-v1");
    try (var paths = java.nio.file.Files.walk(fixture);
        var zip = new java.util.zip.ZipOutputStream(buffer)) {
      for (var file : paths.filter(java.nio.file.Files::isRegularFile).toList()) {
        zip.putNextEntry(
            new java.util.zip.ZipEntry(fixture.relativize(file).toString().replace('\\', '/')));
        java.nio.file.Files.copy(file, zip);
        zip.closeEntry();
      }
    }
    var posted =
        mockMvc
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path)
                    .file(
                        new org.springframework.mock.web.MockMultipartFile(
                            "file", "sample.zip", "application/zip", buffer.toByteArray()))
                    .session(session)
                    .with(user("combat-dm"))
                    .with(csrf())
                    .param("formToken", token))
            .andExpect(status().isOk())
            .andReturn();
    var enabled =
        (com.github.sbadolankaur.rpg.content.PackLifecycle.Review)
            posted.getModelAndView().getModel().get("lifecycleReview");
    UUID pack = enabled.pack().id();
    assertThat(enabled.pack().enabled()).isFalse();
    assertThat(enabled.blockers()).isEmpty();
    var invalid =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM campaign_pack WHERE pack_id = ?", Integer.class, pack);
    assertThat(invalid).isZero();
    applyPackLifecycle(bout, path, pack, enabled, "enablements", null);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign_pack WHERE pack_id = ?", Integer.class, pack))
        .isEqualTo(1);

    var refusingDelete = packLifecycleReview(path, pack, "delete");
    assertThat(refusingDelete.blockers()).contains("A campaign enables this version");
    var disable = packLifecycleReview(path, pack, "disable");
    applyPackLifecycle(bout, path, pack, disable, "disablements", null);
    var delete = packLifecycleReview(path, pack, "delete");
    applyPackLifecycle(bout, path, pack, delete, "deletions", delete.pack().name());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM content_pack WHERE id = ?", Integer.class, pack))
        .isZero();
  }

  @Test
  void homebrewUpgradesRevalidateEnabledDependents() throws Exception {
    var bout = combatFixture(false);
    String path = "/campaigns/" + bout.campaign() + "/packs";
    var base = uploadPackFixture(path, packFixture("base-fixture", "1.0.0", null));
    applyPackLifecycle(bout, path, base.pack().id(), base, "enablements", null);
    var dependent =
        uploadPackFixture(path, packFixture("dependent-fixture", "1.0.0", "base-fixture"));
    applyPackLifecycle(bout, path, dependent.pack().id(), dependent, "enablements", null);
    var compatible = uploadPackFixture(path, packFixture("base-fixture", "1.1.0", null));
    UUID source = base.pack().id();
    var upgrade = packageUpgradeReview(path, source, "1.1.0");
    assertThat(upgrade.blockers()).isEmpty();
    assertThat(upgrade.groups().get("dependencies")).containsExactly("dependent-fixture");
    mockMvc
        .perform(
            action(path + "/" + source + "/upgrades", "combat-dm", bout.campaign(), bout.dm())
                .param("targetVersion", "1.1.0")
                .param("reviewHash", upgrade.hash())
                .param("confirmGroups", upgrade.groups().keySet().toArray(String[]::new)))
        .andExpect(status().isSeeOther());
    assertThat(contentPacks.open(bout.campaign()).packHashes())
        .contains(upgrade.nextHash())
        .doesNotContain(upgrade.previousHash());
    uploadPackFixture(path, packFixture("base-fixture", "2.0.0", null));
    var blocked = packageUpgradeReview(path, compatible.pack().id(), "2.0.0");
    assertThat(blocked.blockers()).anyMatch(reason -> reason.contains("base-fixture"));
    assertThat(contentPacks.open(bout.campaign()).packHashes()).contains(upgrade.nextHash());
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM content_import_log WHERE campaign_id = ? AND outcome = 'INSTALLED'
        """,
                Integer.class,
                bout.campaign()))
        .isEqualTo(4);
  }

  private com.github.sbadolankaur.rpg.content.ContentPacks.UpgradeReview packageUpgradeReview(
      String path, UUID source, String version) throws Exception {
    var response =
        mockMvc
            .perform(
                post(path + "/" + source + "/reviews")
                    .with(user("combat-dm"))
                    .with(csrf())
                    .param("action", "upgrade")
                    .param("targetVersion", version))
            .andExpect(status().isOk())
            .andReturn();
    return (com.github.sbadolankaur.rpg.content.ContentPacks.UpgradeReview)
        response.getModelAndView().getModel().get("review");
  }

  private com.github.sbadolankaur.rpg.content.PackLifecycle.Review uploadPackFixture(
      String path, byte[] bytes) throws Exception {
    var session = new MockHttpSession();
    var list =
        mockMvc
            .perform(get(path).with(user("combat-dm")).session(session))
            .andExpect(status().isOk())
            .andReturn();
    var posted =
        mockMvc
            .perform(
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(path)
                    .file(
                        new org.springframework.mock.web.MockMultipartFile(
                            "file", "pack.zip", "application/zip", bytes))
                    .session(session)
                    .with(user("combat-dm"))
                    .with(csrf())
                    .param(
                        "formToken",
                        list.getModelAndView().getModel().get("packUploadToken").toString()))
            .andExpect(status().isOk())
            .andReturn();
    return (com.github.sbadolankaur.rpg.content.PackLifecycle.Review)
        posted.getModelAndView().getModel().get("lifecycleReview");
  }

  private static byte[] packFixture(String key, String version, String dependency)
      throws Exception {
    var root = java.nio.file.Path.of("src/test/resources/content-fixtures/sample-v1");
    var manifest =
        java.nio.file.Files.readString(root.resolve("manifest.json"))
            .replace("sample-pack", key)
            .replace("1.0.0", version);
    if (dependency != null) {
      manifest =
          manifest.replace(
              "\"vocabulary\": 1,",
              """
          "vocabulary": 1,
          "dependencies": [{"id": "%s", "minVersion": "1.0.0"}],
          """
                  .formatted(dependency));
    }
    var condition =
        java.nio.file.Files.readString(root.resolve("conditions/condition.json"))
            .replace("sample-pack", key);
    return archive(
        Map.of(
            "manifest.json", manifest.getBytes(java.nio.charset.StandardCharsets.UTF_8),
            "conditions/condition.json",
                condition.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
  }

  private com.github.sbadolankaur.rpg.content.PackLifecycle.Review packLifecycleReview(
      String path, UUID pack, String action) throws Exception {
    return (com.github.sbadolankaur.rpg.content.PackLifecycle.Review)
        mockMvc
            .perform(
                post(path + "/" + pack + "/reviews")
                    .with(user("combat-dm"))
                    .with(csrf())
                    .param("action", action))
            .andExpect(status().isOk())
            .andReturn()
            .getModelAndView()
            .getModel()
            .get("lifecycleReview");
  }

  private void applyPackLifecycle(
      CombatFixture bout,
      String path,
      UUID pack,
      com.github.sbadolankaur.rpg.content.PackLifecycle.Review review,
      String route,
      String name)
      throws Exception {
    var request =
        post(path + "/" + pack + "/" + route)
            .with(user("combat-dm"))
            .with(csrf())
            .param("reviewHash", review.hash())
            .param("actionId", commands.newActionId().toString())
            .param(
                "expectedVersion",
                Long.toString(commands.readClock(bout.campaign(), bout.dm()).version()));
    if (!review.groups().isEmpty())
      request.param("confirmGroups", review.groups().keySet().toArray(String[]::new));
    if (name != null) request.param("confirmName", name);
    mockMvc.perform(request).andExpect(status().isSeeOther());
  }

  @Test
  void soundLibraryUsesByteTypesAndServesRangesOnlyToTheDm() throws Exception {
    var bout = combatFixture(false);
    String library = "/campaigns/" + bout.campaign() + "/sounds";
    byte[] frame = new byte[417];
    frame[0] = (byte) 0xff;
    frame[1] = (byte) 0xfb;
    frame[2] = (byte) 0x90;
    var upload = soundUpload(bout, library, frame).param("kind", "music");
    var submitted = mockMvc.perform(upload).andReturn();
    var stored = submitted.getResponse();
    var failure = submitted.getResolvedException();
    assertThat(stored.getStatus())
        .withFailMessage(
            "Sound upload returned %s at %s",
            stored.getContentAsString(),
            failure == null ? "request dispatch" : failure.getStackTrace()[0])
        .isEqualTo(303);
    mockMvc.perform(upload).andExpect(status().isSeeOther());
    UUID track =
        jdbcTemplate.queryForObject(
            "SELECT id FROM campaign_sound WHERE campaign_id = ?", UUID.class, bout.campaign());
    var bytes =
        mockMvc
            .perform(
                get(library + "/" + track).with(user("combat-dm")).header("Range", "bytes=0-3"))
            .andExpect(status().isPartialContent())
            .andExpect(header().string("Content-Range", "bytes 0-3/417"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("Content-Type", "audio/mpeg"))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(bytes).containsExactly(java.util.Arrays.copyOf(frame, 4));
    mockMvc.perform(get(library).with(user("combat-one"))).andExpect(status().isForbidden());
    mockMvc
        .perform(get(library + "/" + track).with(user("combat-one")))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(soundUpload(bout, library, new byte[] {1, 2, 3, 4}).param("kind", "music"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("ASSET_INVALID"));
    mockMvc
        .perform(soundUpload(bout, library, frame).param("kind", "effect").param("playsOn", "hit"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            soundUpload(bout, library, frame)
                .param("kind", "effect")
                .param("playsOn", "hit")
                .param("name", "Replacement"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign_sound WHERE campaign_id = ?",
                Integer.class,
                bout.campaign()))
        .isEqualTo(2);
    mockMvc.perform(get(library).with(user("combat-dm"))).andExpect(status().isOk());
    mockMvc
        .perform(
            post(library + "/" + track + "/removals")
                .with(user("combat-dm"))
                .with(csrf())
                .param("actionId", commands.newActionId().toString())
                .param(
                    "expectedVersion",
                    Long.toString(commands.readClock(bout.campaign(), bout.dm()).version())))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(get(library + "/" + track).with(user("combat-dm")))
        .andExpect(status().isNotFound());
  }

  @org.junit.jupiter.params.ParameterizedTest
  @org.junit.jupiter.params.provider.ValueSource(
      strings = {"scene", "silence", "removed", "no scene", "no prior", "keep", "end track"})
  void encounterEndChoosesOneFinalAmbience(String setting) throws Exception {
    var bout = combatFixture(false);
    String base = "/campaigns/" + bout.campaign();
    String library = base + "/sounds";
    byte[] frame = new byte[417];
    frame[0] = (byte) 0xff;
    frame[1] = (byte) 0xfb;
    frame[2] = (byte) 0x90;
    for (String name : List.of("Prior music", "Scene music", "Fight music")) {
      mockMvc
          .perform(
              soundUpload(bout, library, frame)
                  .param("kind", "music")
                  .with(
                      request -> {
                        request.setParameter("name", name);
                        return request;
                      }))
          .andExpect(status().isSeeOther());
    }
    var tracks = new java.util.HashMap<String, UUID>();
    ambience
        .music(bout.campaign(), bout.dm())
        .forEach(track -> tracks.put(track.name(), track.id()));
    UUID prior = tracks.get("Prior music");
    UUID sceneTrack = tracks.get("Scene music");
    UUID fight = tracks.get("Fight music");
    if (!setting.equals("no prior")) activateAmbience(bout, "Preliminary", prior.toString());
    switch (setting) {
      case "scene", "removed" -> activateAmbience(bout, "Current place", sceneTrack.toString());
      case "silence" -> activateAmbience(bout, "Quiet place", "none");
      case "no scene" ->
          jdbcTemplate.update(
              "UPDATE scene SET active = false WHERE campaign_id = ?", bout.campaign());
      default -> {}
    }
    String ending =
        switch (setting) {
          case "keep" -> null;
          case "end track" -> sceneTrack.toString();
          default -> "scene";
        };
    ambience.encounterChoice(bout.campaign(), bout.id(), fight.toString(), ending);
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    var fighting = ambience.view(bout.campaign(), bout.dm());
    assertThat(fighting.soundId()).isEqualTo(fight);
    if (setting.equals("removed")) {
      mockMvc
          .perform(
              action(
                  library + "/" + sceneTrack + "/removals",
                  "combat-dm",
                  bout.campaign(),
                  bout.dm()))
          .andExpect(status().isSeeOther());
      assertThat(ambience.view(bout.campaign(), bout.dm())).isEqualTo(fighting);
    }
    String end = bout.url() + "/end";
    var finish = combatAction(end, bout.id());
    mockMvc.perform(finish).andExpect(status().isSeeOther());
    UUID expected =
        switch (setting) {
          case "scene", "end track" -> sceneTrack;
          case "no scene" -> prior;
          case "keep" -> fight;
          default -> null;
        };
    var finalState = ambience.view(bout.campaign(), bout.dm());
    assertThat(finalState.soundId()).isEqualTo(expected);
    assertThat(finalState.revision())
        .isEqualTo(fighting.revision() + (setting.equals("keep") ? 0 : 1));
    mockMvc.perform(finish).andExpect(status().isSeeOther());
    assertThat(ambience.view(bout.campaign(), bout.dm())).isEqualTo(finalState);
    mockMvc.perform(get(library).with(user("combat-one"))).andExpect(status().isForbidden());
  }

  private void activateAmbience(CombatFixture bout, String name, String sound) throws Exception {
    String base = "/campaigns/" + bout.campaign() + "/scenes";
    mockMvc
        .perform(
            action(base, "combat-dm", bout.campaign(), bout.dm())
                .param("name", name)
                .param("light", "BRIGHT")
                .param("soundId", sound))
        .andExpect(status().isSeeOther());
    UUID scene =
        jdbcTemplate.queryForObject(
            "SELECT id FROM scene WHERE campaign_id = ? AND name = ?",
            UUID.class,
            bout.campaign(),
            name);
    mockMvc
        .perform(
            action(base + "/" + scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
  }

  private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder
      soundUpload(CombatFixture bout, String library, byte[] bytes) {
    return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(library)
        .file(
            new org.springframework.mock.web.MockMultipartFile(
                "file", "misleading.png", "image/png", bytes))
        .with(user("combat-dm"))
        .with(csrf())
        .accept("application/problem+json")
        .param("name", "Battle theme")
        .param("actionId", commands.newActionId().toString())
        .param(
            "expectedVersion",
            Long.toString(commands.readClock(bout.campaign(), bout.dm()).version()));
  }

  @Test
  void aDmUploadsAMonsterImageThatServesEveryCopyAndOthersCannotTouchIt() throws Exception {
    var bout = combatFixture(false);
    String monster = "srd-5.1:goblin";
    var upload = png(32, 24);
    var stored =
        mockMvc
            .perform(imageUpload(bout, "combat-dm", monster, "any-name.png", "image/png", upload))
            .andExpect(status().isOk())
            .andReturn();
    var data = result(stored);
    String asset = data.path("assetId").asString();
    assertThat(asset).matches("[0-9a-f]{64}");
    assertThat(data.path("widthPx").asInt()).isEqualTo(32);
    assertThat(data.path("heightPx").asInt()).isEqualTo(24);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT content_hash FROM monster_image WHERE campaign_id = ? AND monster_key = ?",
                String.class,
                bout.campaign(),
                monster))
        .isEqualTo(asset);

    var again =
        result(
            mockMvc
                .perform(imageUpload(bout, "combat-dm", monster, "other.png", "image/png", upload))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(again.path("assetId").asString()).isEqualTo(asset);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM asset WHERE campaign_id = ?", Integer.class, bout.campaign()))
        .isOne();

    mockMvc
        .perform(get("/campaigns/" + bout.campaign() + "/assets/" + asset).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(header().string("X-Content-Type-Options", "nosniff"))
        .andExpect(content().contentType("image/png"));
    mockMvc
        .perform(get("/campaigns/" + bout.campaign() + "/assets/" + asset).with(user("combat-one")))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(imageUpload(bout, "combat-one", monster, "x.png", "image/png", upload))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            imageUpload(bout, "combat-dm", "srd-5.1:no-such-monster", "x.png", "image/png", upload))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(
            get("/campaigns/" + bout.campaign() + "/rules/monsters")
                .with(user("combat-dm"))
                .param("q", "gob"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Goblin")));

    mockMvc
        .perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(
                    "/campaigns/" + bout.campaign() + "/monsters/" + monster + "/images/removals")
                .with(user("combat-dm"))
                .with(csrf())
                .param("actionId", commands.newActionId().toString())
                .param(
                    "expectedVersion",
                    Long.toString(commands.readClock(bout.campaign(), bout.dm()).version())))
        .andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM monster_image WHERE campaign_id = ?",
                Integer.class,
                bout.campaign()))
        .isZero();
  }

  @Test
  void aWebpMonsterImageIsStoredAsAnReencodedPng() throws Exception {
    var bout = combatFixture(false);
    byte[] webp;
    try (var in = getClass().getResourceAsStream("/images/lossy-with-metadata.webp")) {
      webp = in.readAllBytes();
    }
    var data =
        result(
            mockMvc
                .perform(
                    imageUpload(bout, "combat-dm", "srd-5.1:goblin", "m.webp", "image/webp", webp))
                .andExpect(status().isOk())
                .andReturn());
    var served =
        mockMvc
            .perform(
                get("/campaigns/" + bout.campaign() + "/assets/" + data.path("assetId").asString())
                    .with(user("combat-dm")))
            .andExpect(status().isOk())
            .andExpect(content().contentType("image/png"))
            .andReturn()
            .getResponse()
            .getContentAsByteArray();
    assertThat(new String(served, java.nio.charset.StandardCharsets.ISO_8859_1))
        .doesNotContain("location-secret", "creator-secret");
  }

  @Test
  void aRefusedMonsterImageStoresNothing() throws Exception {
    var bout = combatFixture(false);
    String monster = "srd-5.1:goblin";
    var svg =
        "<svg xmlns='http://www.w3.org/2000/svg'/>"
            .getBytes(java.nio.charset.StandardCharsets.UTF_8);
    mockMvc
        .perform(imageUpload(bout, "combat-dm", monster, "a.png", "image/png", svg))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("ASSET_INVALID"));
    mockMvc
        .perform(imageUpload(bout, "combat-dm", monster, "a.png", "image/png", png(4097, 2)))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("ASSET_INVALID"));
    mockMvc
        .perform(
            imageUpload(
                bout, "combat-dm", monster, "a.png", "image/png", new byte[5 * 1024 * 1024 + 1]))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("ASSET_INVALID"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM asset WHERE campaign_id = ?", Integer.class, bout.campaign()))
        .isZero();
  }

  @Test
  void imageUploadsAreLimitedToTwentyAnHourForEachUser() throws Exception {
    var bout = combatFixture(false);
    var upload = png(4, 4);
    for (int i = 0; i < 20; i++)
      mockMvc
          .perform(imageUpload(bout, "combat-dm", "srd-5.1:goblin", "a.png", "image/png", upload))
          .andExpect(status().isOk());
    mockMvc
        .perform(imageUpload(bout, "combat-dm", "srd-5.1:goblin", "a.png", "image/png", upload))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"));
  }

  private String damageDealt(CombatFixture bout, UUID target, String type) {
    return jdbcTemplate.queryForObject(
        """
        SELECT payload->'damage'->>? FROM combat_event
        WHERE encounter_id = ? AND type = 'DamageTaken' AND payload->>'targetId' = ?
        ORDER BY seq DESC LIMIT 1
        """,
        String.class,
        type,
        bout.id(),
        target.toString());
  }

  @Test
  void packTacticsGivesAWolfAdvantageOnlyWhenTheDmConfirmsAnAllyNearTheTarget() throws Exception {
    var bout = combatFixture(false);
    UUID wolf = addLairMonster(bout, "srd-5.1:wolf");
    forceCombatDice(2, 1, 18, 3, 18, 1, 1, 20);
    submitBout(bout, "/start");
    mockMvc
        .perform(monsterAction(bout, wolf, "Bite", bout.first()).param("allyNearTarget", "true"))
        .andExpect(status().isSeeOther());
    assertThat(damageDealt(bout, bout.first(), "piercing")).isEqualTo("4");
  }

  @Test
  void martialAdvantageAddsItsDiceOnceWhenAnAllyIsNearTheTarget() throws Exception {
    var bout = combatFixture(false);
    UUID hobgoblin = addLairMonster(bout, "srd-5.1:hobgoblin");
    forceCombatDice(2, 1, 18, 18, 1, 1, 1);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            monsterAction(bout, hobgoblin, "Longsword", bout.first())
                .param("allyNearTarget", "true"))
        .andExpect(status().isSeeOther());
    assertThat(damageDealt(bout, bout.first(), "slashing")).isEqualTo("4");
  }

  @Test
  void aBugbearSurprisesACreatureForExtraDamageInTheFirstRound() throws Exception {
    var bout = combatFixture(false);
    UUID bugbear = addLairMonster(bout, "srd-5.1:bugbear");
    forceCombatDice(2, 1, 18, 18, 1, 1, 1, 1);
    mockMvc
        .perform(
            combatAction(bout.url() + "/start", bout.id())
                .param("surprisedIds", bout.first().toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(monsterAction(bout, bugbear, "Morningstar", bout.first()))
        .andExpect(status().isSeeOther());
    assertThat(damageDealt(bout, bout.first(), "piercing")).isEqualTo("6");
  }

  @Test
  void aGnollMayRampageWithABonusActionAfterAMeleeKill() throws Exception {
    var bout = combatFixture(false);
    UUID gnoll = addLairMonster(bout, "srd-5.1:gnoll");
    forceCombatDice(2, 1, 18, 18, 1, 18, 1);
    submitBout(bout, "/start");
    mockMvc
        .perform(combatCorrection(bout.url(), bout.id(), bout.first(), 1, "players", "Set up"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(monsterAction(bout, gnoll, "Rampage", bout.second()))
        .andExpect(status().isUnprocessableContent());
    mockMvc
        .perform(monsterAction(bout, gnoll, "Bite", bout.first()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'RampageOffered'",
                Integer.class,
                bout.id()))
        .isOne();
    mockMvc
        .perform(monsterAction(bout, gnoll, "Rampage", bout.second()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT payload->>'hit' FROM combat_event WHERE encounter_id = ? AND type = 'AttackResolved' ORDER BY seq",
                String.class,
                bout.id()))
        .containsExactly("true", "true");
    mockMvc
        .perform(monsterAction(bout, gnoll, "Rampage", bout.second()))
        .andExpect(status().isUnprocessableContent());
  }

  @Test
  void aSwarmBitesForLessAtHalfItsHitPointsAndMayNotRegainThem() throws Exception {
    var bout = combatFixture(false);
    UUID rats = addLairMonster(bout, "srd-5.1:swarm-of-rats");
    forceCombatDice(2, 1, 18, 18, 1);
    submitBout(bout, "/start");
    mockMvc
        .perform(combatCorrection(bout.url(), bout.id(), rats, 10, "quiet", "Set up the swarm"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(monsterAction(bout, rats, "Bites", bout.first()))
        .andExpect(status().isSeeOther());
    assertThat(damageDealt(bout, bout.first(), "piercing")).isEqualTo("1");
    mockMvc
        .perform(
            combatAction(bout.url() + "/overrides", bout.id())
                .param("kind", "adjust-hit-points")
                .param("combatantId", rats.toString())
                .param("amount", "5")
                .param("reason", "A healing spell has no effect")
                .param("visibility", "quiet"))
        .andExpect(status().isSeeOther());
    assertThat(npcHitPoints(rats)).isEqualTo(10);
  }

  @Test
  void aCreatedCreatureHasItsOwnHitPointsAndLeavesTheEncounterTotal() throws Exception {
    var bout = combatFixture(false);
    addLairMonster(bout, "srd-5.1:goblin");
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("monsterKey", "srd-5.1:wolf")
                .param("created", "true")
                .param("controllerId", bout.dm().toString()))
        .andExpect(status().isSeeOther());
    assertThat(lairView(bout).encounterXp()).isEqualTo(50);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT created FROM combatant WHERE encounter_id = ? AND monster_key = 'srd-5.1:wolf'",
                Boolean.class,
                bout.id()))
        .isTrue();
  }

  @Test
  void animateDeadCastInASceneQueuesUndeadThatJoinTheNextEncounterWithoutExperience()
      throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "animate-dead");
    addLairMonster(bout, "srd-5.1:goblin");
    String scene = createSpellScene(bout);
    // A creature the spell does not offer is refused before any slot is spent.
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .accept("application/problem+json")
                .param("casterId", bout.left().toString())
                .param("spellKey", "srd-5.1:animate-dead")
                .param("creatureKey", "srd-5.1:wolf"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("creatureKey"));
    assertThat(spentSpellSlots(bout.left(), 3)).isZero();
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .param("casterId", bout.left().toString())
                .param("spellKey", "srd-5.1:animate-dead")
                .param("creatureKey", "srd-5.1:skeleton"))
        .andExpect(status().isSeeOther());
    assertThat(spentSpellSlots(bout.left(), 3)).isOne();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT creature_count FROM queued_creature WHERE campaign_id = ?",
                Integer.class,
                bout.campaign()))
        .isEqualTo(1);
    forceCombatDice(2, 1, 18, 9);
    submitBout(bout, "/start");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT created FROM combatant WHERE encounter_id = ? AND monster_key = 'srd-5.1:skeleton'",
                Boolean.class,
                bout.id()))
        .isTrue();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM queued_creature WHERE campaign_id = ?",
                Integer.class,
                bout.campaign()))
        .isZero();
    assertThat(lairView(bout).encounterXp()).isEqualTo(50);
  }

  @Test
  void animatedUndeadStayButObeyNoOneOnceTheControlTimeHasPassed() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "animate-dead");
    UUID owner =
        jdbcTemplate.queryForObject(
            "SELECT owner_id FROM player_character WHERE id = ?", UUID.class, bout.left());
    String scene = createSpellScene(bout);
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .param("casterId", bout.left().toString())
                .param("spellKey", "srd-5.1:animate-dead")
                .param("creatureKey", "srd-5.1:zombie"))
        .andExpect(status().isSeeOther());
    forceCombatDice(18, 12, 2);
    submitBout(bout, "/start");
    UUID zombie =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE encounter_id = ? AND monster_key = 'srd-5.1:zombie'",
            UUID.class,
            bout.id());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT controller_user_id FROM combatant WHERE id = ?", UUID.class, zombie))
        .isEqualTo(owner);
    play.advance(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        2,
        com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.ClockUnit.DAYS);
    for (int turn = 0; turn < 6 && !zombie.equals(lairView(bout).table().acting()); turn++)
      endFixtureTurn(bout);
    assertThat(lairView(bout).table().acting()).isEqualTo(zombie);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT controller_user_id FROM combatant WHERE id = ?", UUID.class, zombie))
        .isNull();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'ControlExpired'",
                Integer.class,
                bout.id()))
        .isOne();
    assertThat(npcHitPoints(zombie)).isPositive();
  }

  @Test
  void aCreatureBoundToAConcentrationLeavesWithoutDyingWhenThatConcentrationEnds()
      throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "haste");
    forceCombatDice(18, 12, 10);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:haste")
                .param("targetIds", bout.second().toString()))
        .andExpect(status().isSeeOther());
    String focus =
        jdbcTemplate.queryForObject(
            "SELECT payload->>'effectId' FROM combat_event WHERE encounter_id = ? AND type = 'SpellCast'",
            String.class,
            bout.id());
    mockMvc
        .perform(
            combatAction(bout.url() + "/combatants", bout.id())
                .param("monsterKey", "srd-5.1:wolf")
                .param("created", "true")
                .param("controllerId", bout.dm().toString()))
        .andExpect(status().isSeeOther());
    UUID wolf =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE encounter_id = ? AND monster_key = 'srd-5.1:wolf'",
            UUID.class,
            bout.id());
    // The tie is what a create_creature spell with concentration writes when it spawns.
    jdbcTemplate.update(
        "UPDATE combatant SET resources_spent = CAST(? AS jsonb) WHERE id = ?",
        "{\"bound:" + focus + "\": 1}",
        wolf);
    assertThat(lairView(bout).combatants()).anyMatch(c -> wolf.equals(c.id()));
    mockMvc
        .perform(
            combatAction(bout.url() + "/overrides", bout.id())
                .param("kind", "end-concentration")
                .param("combatantId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(lairView(bout).combatants()).noneMatch(c -> wolf.equals(c.id()));
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT type FROM combat_event WHERE encounter_id = ? AND type IN ('CreatureVanished', 'DeathSave', 'CombatantDied')",
                String.class,
                bout.id()))
        .containsExactly("CreatureVanished");
  }

  @Test
  void aFamiliarVanishesAtZeroHitPointsAndANewCastReplacesTheWaitingOne() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "find-familiar");
    UUID owner =
        jdbcTemplate.queryForObject(
            "SELECT owner_id FROM player_character WHERE id = ?", UUID.class, bout.left());
    String scene = createSpellScene(bout);
    for (String form : List.of("srd-5.1:cat", "srd-5.1:owl"))
      mockMvc
          .perform(
              action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                  .param("casterId", bout.left().toString())
                  .param("spellKey", "srd-5.1:find-familiar")
                  .param("creatureKey", form))
          .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT monster_key FROM queued_creature WHERE campaign_id = ?",
                String.class,
                bout.campaign()))
        .containsExactly("srd-5.1:owl");
    forceCombatDice(18, 12, 2, 15);
    submitBout(bout, "/start");
    UUID owl =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE encounter_id = ? AND monster_key = 'srd-5.1:owl'",
            UUID.class,
            bout.id());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT controller_user_id FROM combatant WHERE id = ?", UUID.class, owl))
        .isEqualTo(owner);
    mockMvc
        .perform(combatCorrection(bout.url(), bout.id(), owl, 1, "quiet", "Set up the familiar"))
        .andExpect(status().isSeeOther());
    hitMonster(bout, owl, 15);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'CreatureVanished'",
                Integer.class,
                bout.id()))
        .isOne();
    assertThat(lairView(bout).combatants()).noneMatch(c -> owl.equals(c.id()));
  }

  @Test
  void aWerewolfChangesFormAndOnlyTheActionsOfThatFormRemain() throws Exception {
    var bout = combatFixture(false);
    UUID werewolf = addLairMonster(bout, "srd-5.1:werewolf");
    forceCombatDice(2, 1, 18);
    submitBout(bout, "/start");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT form FROM combatant WHERE id = ?", String.class, werewolf))
        .isEqualTo("humanoid");
    mockMvc
        .perform(monsterAction(bout, werewolf, "Bite (Wolf or Hybrid Form Only)", bout.first()))
        .andExpect(status().isUnprocessableContent());
    mockMvc
        .perform(
            combatAction(bout.url() + "/form-changes", bout.id())
                .param("actorId", werewolf.toString())
                .param("form", "wolf"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT form FROM combatant WHERE id = ?", String.class, werewolf))
        .isEqualTo("wolf");
  }

  @Test
  void aMappedWightUsesSunlightAndTheDmCanOverrideItUntilCleared() throws Exception {
    var bout = combatFixture(false);
    UUID wight = addLairMonster(bout, "srd-5.1:wight");
    var scene =
        play.saveScene(
            bout.campaign(),
            bout.dm(),
            combatCampaignEnvelope(bout.campaign(), bout.dm()),
            null,
            new com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.SceneInput(
                "Sunny yard",
                null,
                com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light.BRIGHT),
            true);
    String path =
        "/campaigns/" + bout.campaign() + "/scenes/" + scene.data().path("sceneId").asString();
    mockMvc
        .perform(action(path + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, wight, "1,0");
    placeBattleToken(bout, bout.first(), "2,0");
    placeBattleToken(bout, bout.second(), "8,8");
    forceCombatDice(2, 1, 18);
    submitBout(bout, "/start");

    var dice = org.mockito.Mockito.mock(EncounterDice.class);
    org.mockito.Mockito.when(dice.nextInt(20)).thenReturn(1, 2);
    try (var running = restartWithDice(dice, false, true)) {
      running
          .getBean(com.github.sbadolankaur.rpg.campaign.application.CampaignSettings.class)
          .decide(
              bout.campaign(),
              bout.dm(),
              combatCampaignEnvelope(bout.campaign(), bout.dm()),
              "lightingMode",
              "AUTOMATIC");
      var http = lightingMockMvc(running);
      var fighting =
          running.getBean(com.github.sbadolankaur.rpg.encounter.application.Encounters.class);
      http.perform(monsterAction(bout, wight, "Longsword", bout.first()))
          .andExpect(status().isSeeOther());
      org.mockito.Mockito.verify(dice, org.mockito.Mockito.times(2)).nextInt(20);
      org.mockito.Mockito.clearInvocations(dice);
      http.perform(
              combatAction(bout.url() + "/ability-checks", bout.id())
                  .param("actorId", wight.toString())
                  .param("subjectIds", wight.toString())
                  .param("ability", "wisdom")
                  .param("skillKey", "perception")
                  .param("sense", "sight"))
          .andExpect(status().isSeeOther());
      org.mockito.Mockito.verify(dice, org.mockito.Mockito.times(2)).nextInt(20);
      org.mockito.Mockito.clearInvocations(dice);
      http.perform(
              combatAction(bout.url() + "/ability-checks", bout.id())
                  .param("actorId", wight.toString())
                  .param("subjectIds", wight.toString())
                  .param("ability", "wisdom")
                  .param("skillKey", "perception")
                  .param("sense", "hearing"))
          .andExpect(status().isSeeOther());
      org.mockito.Mockito.verify(dice).nextInt(20);
      for (int i = 0; i < 3; i++) {
        fighting.endTurn(
            bout.campaign(),
            bout.id(),
            bout.dm(),
            testEncounterEnvelope(bout),
            actingCombatant(bout));
      }

      org.mockito.Mockito.clearInvocations(dice);
      http.perform(
              combatAction(bout.url() + "/sunlight-settings", bout.id())
                  .param("combatantId", wight.toString())
                  .param("inSunlight", "false"))
          .andExpect(status().isSeeOther());
      http.perform(monsterAction(bout, wight, "Longsword", bout.first()))
          .andExpect(status().isSeeOther());
      org.mockito.Mockito.verify(dice).nextInt(20);
      for (int i = 0; i < 3; i++) {
        fighting.endTurn(
            bout.campaign(),
            bout.id(),
            bout.dm(),
            testEncounterEnvelope(bout),
            actingCombatant(bout));
      }

      org.mockito.Mockito.clearInvocations(dice);
      http.perform(
              combatAction(bout.url() + "/sunlight-settings", bout.id())
                  .param("combatantId", wight.toString())
                  .param("useMapLight", "true"))
          .andExpect(status().isSeeOther());
      http.perform(monsterAction(bout, wight, "Longsword", bout.first()))
          .andExpect(status().isSeeOther());
      org.mockito.Mockito.verify(dice, org.mockito.Mockito.times(2)).nextInt(20);
    }
  }

  @Test
  void aWightInSunlightAttacksWithDisadvantageOnceTheDmSetsTheFlag() throws Exception {
    var bout = combatFixture(false);
    UUID wight = addLairMonster(bout, "srd-5.1:wight");
    forceCombatDice(2, 1, 18, 20, 3);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/sunlight-settings", bout.id())
                .param("combatantId", wight.toString())
                .param("inSunlight", "true"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(monsterAction(bout, wight, "Longsword", bout.first()))
        .andExpect(status().isSeeOther());
    // Both d20s were rolled and the lower one (3 plus 4) missed the armor class.
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT payload->>'hit' FROM combat_event WHERE encounter_id = ? AND type = 'AttackResolved'",
                String.class,
                bout.id()))
        .containsExactly("false");
  }

  @Test
  void aSkeletonIsImmuneToExhaustion() throws Exception {
    var bout = combatFixture(false);
    UUID skeleton = addLairMonster(bout, "srd-5.1:skeleton");
    forceCombatDice(18, 12, 2);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/overrides", bout.id())
                .param("kind", "set-exhaustion")
                .param("combatantId", skeleton.toString())
                .param("amount", "2")
                .param("reason", "A spell")
                .param("visibility", "quiet"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT (npc_vitals->>'exhaustion')::integer FROM combatant WHERE id = ?",
                Integer.class,
                skeleton))
        .isZero();
  }

  private int corrosionOf(UUID character, String itemKey) {
    return jdbcTemplate.queryForObject(
        "SELECT coalesce(max(corrosion), -1) FROM inventory_item WHERE player_character_id = ? AND item_key = ?",
        Integer.class,
        character,
        itemKey);
  }

  @Test
  void aNonmagicalMetalWeaponThatHitsARustMonsterLosesOnePointAndIsDestroyedAtFive()
      throws Exception {
    var bout = combatFixture(false);
    UUID rust = addLairMonster(bout, "srd-5.1:rust-monster");
    equipLongsword(bout.left());
    String weapon = "srd-5.1:longsword";
    String item = weapon;
    var dice = new java.util.ArrayList<Integer>(java.util.List.of(18, 12, 2));
    for (int round = 0; round < 6; round++) {
      dice.add(15);
      dice.add(1);
    }
    forceCombatDice(dice.toArray(Integer[]::new));
    submitBout(bout, "/start");
    for (int hits = 1; hits <= 4; hits++) {
      mockMvc
          .perform(
              combatAction(bout.url() + "/attacks", bout.id())
                  .param("actorId", bout.first().toString())
                  .param("targetId", rust.toString())
                  .param("attackKey", weapon))
          .andExpect(status().isSeeOther());
      assertThat(corrosionOf(bout.left(), item)).isEqualTo(hits);
      endFixtureTurn(bout);
      endFixtureTurn(bout);
      endFixtureTurn(bout);
    }
    mockMvc
        .perform(
            combatAction(bout.url() + "/attacks", bout.id())
                .param("actorId", bout.first().toString())
                .param("targetId", rust.toString())
                .param("attackKey", weapon))
        .andExpect(status().isSeeOther());
    assertThat(corrosionOf(bout.left(), item)).isEqualTo(-1);
  }

  @Test
  void aRustMonsterAntennaeCorrodeWornMetalArmorUnlessTheWearerSaves() throws Exception {
    var bout = combatFixture(false);
    UUID rust = addLairMonster(bout, "srd-5.1:rust-monster");
    forceCombatDice(2, 1, 18, 20, 1);
    submitBout(bout, "/start");
    assertThat(
            jdbcTemplate.update(
                "UPDATE inventory_item SET equipment_slot = 'ARMOR' WHERE player_character_id = ? AND item_key = 'srd-5.1:chain-mail'",
                bout.left()))
        .isOne();
    var armor =
        jdbcTemplate.queryForMap(
            "SELECT id, item_key FROM inventory_item WHERE player_character_id = ? AND equipment_slot = 'ARMOR'",
            bout.left());
    UUID armorId = (UUID) armor.get("id");
    mockMvc
        .perform(
            monsterAction(bout, rust, "Antennae", bout.first()).param("itemId", armorId.toString()))
        .andExpect(status().isSeeOther());
    assertThat(corrosionOf(bout.left(), (String) armor.get("item_key"))).isZero();
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    mockMvc
        .perform(
            monsterAction(bout, rust, "Antennae", bout.first()).param("itemId", armorId.toString()))
        .andExpect(status().isSeeOther());
    assertThat(corrosionOf(bout.left(), (String) armor.get("item_key"))).isEqualTo(1);
  }

  @Test
  void aSpidersWebHoldsATargetUntilTheWebObjectIsDestroyedWithTheRightDamage() throws Exception {
    var bout = combatFixture(false);
    UUID spider = addLairMonster(bout, "srd-5.1:giant-spider");
    forceCombatDice(2, 1, 18, 18);
    submitBout(bout, "/start");
    mockMvc
        .perform(monsterAction(bout, spider, "Web (Recharge 5–6)", bout.first()))
        .andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:restrained");
    // Immune to bludgeoning, so this does nothing.
    webStrike(bout, "bludgeoning", 20);
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:restrained");
    webStrike(bout, "slashing", 3);
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:restrained");
    // The immersed object resists fire, cancelling its vulnerability.
    mockMvc
        .perform(
            combatAction(bout.url() + "/web-strikes", bout.id())
                .param("targetId", bout.first().toString())
                .param("amount", "1")
                .param("damageType", "fire")
                .param("underwater", "true"))
        .andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:restrained");
    webStrike(bout, "fire", 2);
    assertThat(combatant(bout, bout.first()).conditions()).doesNotContain("srd-5.1:restrained");
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT type FROM combat_event WHERE encounter_id = ? AND type IN ('WebDamaged', 'WebDestroyed') ORDER BY seq",
                String.class,
                bout.id()))
        .containsExactly("WebDamaged", "WebDamaged", "WebDamaged", "WebDestroyed");
  }

  private void webStrike(CombatFixture bout, String type, int amount) throws Exception {
    mockMvc
        .perform(
            combatAction(bout.url() + "/web-strikes", bout.id())
                .param("targetId", bout.first().toString())
                .param("amount", String.valueOf(amount))
                .param("damageType", type))
        .andExpect(status().isSeeOther());
  }

  @Test
  void aMimicsAdhesiveGrappleIsEscapedWithAStrengthCheckAtDisadvantage() throws Exception {
    var bout = combatFixture(false);
    UUID mimic = addLairMonster(bout, "srd-5.1:mimic");
    // The escape rolls 19 and then 4: with disadvantage the 4 stands and the check fails.
    forceCombatDice(2, 1, 18, 18, 1, 19, 4);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/form-changes", bout.id())
                .param("actorId", mimic.toString())
                .param("form", "object"))
        .andExpect(status().isSeeOther());
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    mockMvc
        .perform(monsterAction(bout, mimic, "Pseudopod", bout.first()))
        .andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:grappled");
    endFixtureTurn(bout);
    assertThat(lairView(bout).table().acting()).isEqualTo(bout.first());
    mockMvc
        .perform(
            combatAction(bout.url() + "/web-escapes", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:grappled");
  }

  @Test
  void metalAmmunitionThatHitsARustMonsterCannotBeRecoveredAfterTheFight() throws Exception {
    var bout = combatFixture(false);
    UUID rust = addLairMonster(bout, "srd-5.1:rust-monster");
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:shortbow', 1, 'BOTH_HANDS')",
        UUID.randomUUID(),
        bout.left());
    UUID arrows = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:arrows', 1, NULL)", arrows, bout.left());
    forceCombatDice(18, 12, 2, 15, 5);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/attacks", bout.id())
                .param("actorId", bout.first().toString())
                .param("targetId", rust.toString())
                .param("attackKey", "srd-5.1:shortbow")
                .param("distanceFeet", "20"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'AmmunitionDestroyed'",
                Integer.class,
                bout.id()))
        .isOne();
    submitBout(bout, "/end");
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "ammunitionRecovery",
        "HALF");
    mockMvc
        .perform(
            action(bout.url() + "/ammunition-recoveries", "combat-dm", bout.campaign(), bout.dm())
                .param("characterId", bout.left().toString())
                .param("itemId", arrows.toString()))
        .andExpect(status().isUnprocessableContent());
  }

  @Test
  void aMimicInObjectFormGrapplesWithItsPseudopodAndOnlyThen() throws Exception {
    var bout = combatFixture(false);
    UUID mimic = addLairMonster(bout, "srd-5.1:mimic");
    forceCombatDice(2, 1, 18, 18, 1);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/form-changes", bout.id())
                .param("actorId", mimic.toString())
                .param("form", "object"))
        .andExpect(status().isSeeOther());
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    endFixtureTurn(bout);
    mockMvc
        .perform(monsterAction(bout, mimic, "Pseudopod", bout.first()))
        .andExpect(status().isSeeOther());
    assertThat(combatant(bout, bout.first()).conditions()).contains("srd-5.1:grappled");
  }

  @Test
  void keenSensesGiveAdvantageOnlyOnAChecktheDmMarksAsRelyingOnThatSense() throws Exception {
    var bout = combatFixture(false);
    UUID wolf = addLairMonster(bout, "srd-5.1:wolf");
    forceCombatDice(2, 1, 18, 3, 17);
    submitBout(bout, "/start");
    var outcome =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/ability-checks", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", wolf.toString())
                        .param("ability", "wisdom")
                        .param("skillKey", "perception")
                        .param("sense", "hearing")
                        .param("subjectIds", wolf.toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(outcome.path("outcomes").get(0).path("roll").path("naturalD20").asInt())
        .isEqualTo(17);
  }

  @Test
  void aGoblinMayDisengageAsABonusActionAndAWolfMayNot() throws Exception {
    var bout = combatFixture(false);
    UUID goblin = addLairMonster(bout, "srd-5.1:goblin");
    UUID wolf = addLairMonster(bout, "srd-5.1:wolf");
    forceCombatDice(2, 1, 18, 5);
    submitBout(bout, "/start");
    assertThat(lairView(bout).table().acting()).isEqualTo(goblin);
    mockMvc
        .perform(
            combatAction(bout.url() + "/disengages", bout.id())
                .param("actorId", goblin.toString())
                .param("bonusAction", "true"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT (budget->>'bonusAvailable')::boolean FROM encounter WHERE id = ?",
                Boolean.class,
                bout.id()))
        .isFalse();
    assertThat(wolf).isNotNull();
  }

  @Test
  void aMageCastsThroughPartEWithItsOwnNumbersAndSpendsItsOwnSlots() throws Exception {
    var bout = combatFixture(false);
    UUID mage = addLairMonster(bout, "srd-5.1:mage");
    forceCombatDice(2, 1, 18, 1, 1, 1);
    submitBout(bout, "/start");
    var cast =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", mage.toString())
                        .param("spellKey", "srd-5.1:magic-missile")
                        .param("targetIds", bout.first().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(cast.path("outcome").asString()).isEqualTo("resolved");
    assertThat(spentAbilities(mage)).containsEntry("slot:1", 1);
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .accept("application/problem+json")
                .param("actorId", mage.toString())
                .param("spellKey", "srd-5.1:bless")
                .param("targetIds", bout.first().toString()))
        .andExpect(status().is4xxClientError());
  }

  @Test
  void doorsAndPortcullisesHaveIndependentSightCoverAndMovement() throws Exception {
    var bout = combatFixture(false);
    var scene =
        play.saveScene(
            bout.campaign(),
            bout.dm(),
            combatCampaignEnvelope(bout.campaign(), bout.dm()),
            null,
            new com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.SceneInput(
                "Gate house",
                null,
                com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light.BRIGHT));
    String sceneId = scene.data().path("sceneId").asString();
    mockMvc
        .perform(
            action(
                "/campaigns/" + bout.campaign() + "/scenes/" + sceneId + "/activations",
                "combat-dm",
                bout.campaign(),
                bout.dm()))
        .andExpect(status().isSeeOther());

    UUID grid = blankGrid(bout);
    assignBattleMap(bout, grid);
    String squares = "/campaigns/" + bout.campaign() + "/maps/" + grid + "/squares";
    mockMvc
        .perform(
            action(squares, "combat-dm", bout.campaign(), bout.dm())
                .param("encounterId", bout.id().toString())
                .param("structureCell", "1,0")
                .param("structure", "PORTCULLIS"))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.containsString("data-structure=\"PORTCULLIS\"")));
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT terrain, blocks_sight, cover FROM map_cell WHERE map_id = ? AND cell_column = 1",
                grid))
        .containsEntry("terrain", "OBSTACLE")
        .containsEntry("blocks_sight", false)
        .containsEntry("cover", "THREE_QUARTERS");

    mockMvc
        .perform(
            action(squares, "combat-dm", bout.campaign(), bout.dm())
                .param("encounterId", bout.id().toString())
                .param("structureCell", "2,0")
                .param("structure", "DOOR_CLOSED")
                .param("hidden", "true"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("data-hidden=\"true\"")));
    mockMvc
        .perform(get("/campaigns/" + bout.campaign()).with(user("combat-one")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("DOOR_CLOSED"))));
    mockMvc
        .perform(
            post(squares)
                .with(user("combat-one"))
                .with(csrf())
                .param("structureCell", "2,0")
                .param("structure", "DOOR_OPEN"))
        .andExpect(status().isForbidden());
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT terrain, blocks_sight, cover, hidden FROM map_cell WHERE map_id = ? AND cell_column = 2",
                grid))
        .containsEntry("terrain", "OBSTACLE")
        .containsEntry("blocks_sight", true)
        .containsEntry("cover", "TOTAL")
        .containsEntry("hidden", true);
    mockMvc
        .perform(
            action(squares, "combat-dm", bout.campaign(), bout.dm())
                .param("encounterId", bout.id().toString())
                .param("structureCell", "2,0")
                .param("structure", "DOOR_OPEN"))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("data-hidden=\"true\"")));
    long mapVersion =
        jdbcTemplate.queryForObject(
            "SELECT version FROM battle_map WHERE id = ?", Long.class, grid);
    long lightVersion =
        jdbcTemplate.queryForObject(
            "SELECT light_version FROM scene WHERE id = ?", Long.class, UUID.fromString(sceneId));
    mockMvc
        .perform(
            action(squares, "combat-dm", bout.campaign(), bout.dm())
                .param("encounterId", bout.id().toString())
                .param("structureCell", "2,0")
                .param("structure", "DOOR_OPEN")
                .param("hidden", "false"))
        .andExpect(status().isOk())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("data-structure=\"DOOR_OPEN\"")));
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT terrain, blocks_sight, cover, hidden FROM map_cell WHERE map_id = ? AND cell_column = 2",
                grid))
        .containsEntry("terrain", "CLEAR")
        .containsEntry("blocks_sight", false)
        .containsEntry("cover", "NONE")
        .containsEntry("hidden", false);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT version FROM battle_map WHERE id = ?", Long.class, grid))
        .isEqualTo(mapVersion + 1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT light_version FROM scene WHERE id = ?",
                Long.class,
                UUID.fromString(sceneId)))
        .isEqualTo(lightVersion + 1);
  }

  @Test
  void theNamedObserverIsTheDmsSightRulingWithoutAutomaticSight() throws Exception {
    var bout = combatFixture(false);
    UUID map = blankGrid(bout);
    mockMvc
        .perform(
            action(
                    "/campaigns/" + bout.campaign() + "/maps/" + map + "/squares",
                    "combat-dm",
                    bout.campaign(),
                    bout.dm())
                .param("encounterId", bout.id().toString())
                .param("obstacle", "1,0", "1,1", "1,2"))
        .andExpect(status().isOk());
    assignBattleMap(bout, map);
    placeBattleToken(bout, bout.first(), "0,1");
    placeBattleToken(bout, bout.second(), "2,1");
    forceCombatDice(20, 20);
    var reply =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/hides", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("observerIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(reply.path("stealth").path("hiddenFrom")).hasSize(1);
    assertThat(reply.path("stealth").path("hiddenFrom").get(0).asString())
        .isEqualTo(bout.second().toString());
    assertThat(reply.path("stealth").path("noticedBy")).isEmpty();

    mockMvc
        .perform(
            action(
                    "/campaigns/" + bout.campaign() + "/maps/" + map + "/squares",
                    "combat-dm",
                    bout.campaign(),
                    bout.dm())
                .param("encounterId", bout.id().toString())
                .param("erase", "1,0", "1,1", "1,2"))
        .andExpect(status().isOk());

    var exposed =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/hides", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("observerIds", bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(exposed.path("stealth").path("hiddenFrom").path(0).asString())
        .isEqualTo(bout.second().toString());
  }

  @Test
  void hideObserversAreExplicitAndRulingsCanSetOrClearWithoutRolling() throws Exception {
    var bout = combatFixture(false);
    UUID wolf = addLairMonster(bout, "srd-5.1:wolf");
    UUID goblin = addLairMonster(bout, "srd-5.1:goblin");
    UUID observerCharacter =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    jdbcTemplate.update(
        "UPDATE pc_ability SET score = 14 WHERE player_character_id = ? AND ability = 'WIS'",
        observerCharacter);
    forceCombatDice(13, 11, 12, 18);
    MockHttpServletRequestBuilder missing = hideFrom(bout, bout.first());
    mockMvc
        .perform(missing.accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("observerIds"))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    for (UUID[] invalid :
        List.of(
            new UUID[] {bout.first()},
            new UUID[] {wolf, wolf},
            new UUID[] {UUID.randomUUID()},
            java.util.stream.IntStream.range(0, 31)
                .mapToObj(index -> UUID.randomUUID())
                .toArray(UUID[]::new))) {
      mockMvc
          .perform(hideFrom(bout, bout.first(), invalid).accept("application/problem+json"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].field").value("observerIds"))
          .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    }
    var first =
        result(
            mockMvc
                .perform(hideFrom(bout, bout.first(), bout.second()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(first.path("stealth").path("total").asInt()).isEqualTo(15);
    assertThat(first.path("observerResults").path(bout.second().toString()).asString())
        .isEqualTo("HIDDEN");
    var noticed =
        result(
            mockMvc
                .perform(hideFrom(bout, bout.first(), bout.second()))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(noticed.path("stealth").path("total").asInt()).isEqualTo(13);
    assertThat(noticed.path("observerResults").path(bout.second().toString()).asString())
        .isEqualTo("NOTICED");
    var tied =
        result(
            mockMvc
                .perform(hideFrom(bout, bout.first(), bout.second(), wolf, goblin))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(tied.path("stealth").path("total").asInt()).isEqualTo(14);
    assertThat(tied.path("observerResults").size()).isEqualTo(3);
    assertThat(tied.path("observerResults").path(bout.second().toString()).asString())
        .isEqualTo("TIE");
    assertThat(
            tied.path("stealth").path("hiddenFrom").values().stream()
                .map(tools.jackson.databind.JsonNode::asString))
        .doesNotContain(bout.second().toString());

    mockMvc
        .perform(hidingRuling(bout, bout.first(), bout.second(), true).with(user("combat-one")))
        .andExpect(status().isForbidden());
    var ruled =
        result(
            mockMvc
                .perform(hidingRuling(bout, bout.first(), bout.second(), true))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(ruled.path("stealth").path("total").asInt()).isEqualTo(14);
    assertThat(ruled.path("observerResults").path(bout.second().toString()).asString())
        .isEqualTo("HIDDEN");
    var cleared =
        result(
            mockMvc
                .perform(hidingRuling(bout, bout.first(), bout.second(), false))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(cleared.path("observerResults").path(bout.second().toString()).asString())
        .isEqualTo("NOTICED");

    var replaced =
        result(
            mockMvc
                .perform(hideFrom(bout, bout.first(), goblin))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(replaced.path("stealth").path("total").asInt()).isEqualTo(20);
    assertThat(replaced.path("observerResults").propertyNames()).containsExactly(goblin.toString());
    assertThat(
            replaced.path("stealth").path("hiddenFrom").values().stream()
                .map(tools.jackson.databind.JsonNode::asString))
        .containsExactly(goblin.toString());
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'DiceRolled'
          AND payload->>'purpose' = 'Hide'
        """,
                Long.class,
                bout.id()))
        .isEqualTo(4);
  }

  private MockHttpServletRequestBuilder hideFrom(
      CombatFixture bout, UUID actor, UUID... observers) {
    var request =
        combatAction(bout.url() + "/hides", bout.id())
            .header("HX-Request", "true")
            .param("actorId", actor.toString());
    for (UUID observer : observers) request.param("observerIds", observer.toString());
    return request;
  }

  private MockHttpServletRequestBuilder hidingRuling(
      CombatFixture bout, UUID actor, UUID observer, boolean hidden) {
    return combatAction(bout.url() + "/hiding-rulings", bout.id())
        .header("HX-Request", "true")
        .param("actorId", actor.toString())
        .param("observerIds", observer.toString())
        .param("hidden", Boolean.toString(hidden));
  }

  @Test
  void hidingAffectsAttacksAndMovementThenClearsForEveryObserver() throws Exception {
    var bout = combatFixture(false);
    UUID wolf = addLairMonster(bout, "srd-5.1:wolf");
    UUID goblin = addLairMonster(bout, "srd-5.1:goblin");
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, wolf, "0,0");
    placeBattleToken(bout, goblin, "0,1");
    placeBattleToken(bout, bout.first(), "1,0");
    placeBattleToken(bout, bout.second(), "8,8");
    forceCombatDice(19, 10, 3, 2, 1, 2, 3, 4);
    mockMvc.perform(hidingRuling(bout, bout.first(), wolf, true)).andExpect(status().isOk());
    mockMvc.perform(hidingRuling(bout, wolf, bout.second(), true)).andExpect(status().isOk());
    submitBout(bout, "/start");

    var leaving =
        result(mockMvc.perform(mappedMove(bout, "2,0")).andExpect(status().isOk()).andReturn());
    assertThat(leaving.path("reaction").path("prompt").path("decider").asString())
        .isEqualTo(goblin.toString());
    var resumed = decideCombatReaction(bout, leaving, goblin, null);
    assertThat(resumed.path("reaction").isMissingNode()).isTrue();
    assertThat(tokenPosition(bout.first())).containsExactly(2, 0);

    mockMvc.perform(mappedMove(bout, "1,0")).andExpect(status().isOk());
    mockMvc.perform(hidingRuling(bout, bout.first(), goblin, true)).andExpect(status().isOk());
    var attack =
        result(
            mockMvc
                .perform(
                    combatStrike(
                        bout.url(),
                        commands.newActionId(),
                        combatVersion(bout.id()),
                        bout.first(),
                        wolf,
                        "unarmed"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(attack.path("attack").path("roll").path("mode").asString()).isEqualTo("ADVANTAGE");
    for (int turn = 0; turn < 4; turn++) endFixtureTurn(bout);
    var nextAttack =
        result(
            mockMvc
                .perform(
                    combatStrike(
                        bout.url(),
                        commands.newActionId(),
                        combatVersion(bout.id()),
                        bout.first(),
                        goblin,
                        "unarmed"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(nextAttack.path("attack").path("roll").path("mode").asString()).isEqualTo("NORMAL");

    UUID player =
        jdbcTemplate.queryForObject(
            "SELECT id FROM app_user WHERE username = 'combat-two'", UUID.class);
    assertThat(
            encounters.visibleEvents(bout.campaign(), bout.id(), player).stream()
                .map(Object::toString))
        .noneMatch(event -> event.contains("HidingRuled") || event.contains("is hidden from"));
    submitBout(bout, "/end");
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM combatant
        WHERE encounter_id = ? AND tactics->>'stealth' IS NOT NULL
        """,
                Long.class,
                bout.id()))
        .isZero();
  }

  @Test
  void hideInDimLightUsesTheHidersSpaceForObserversPassivePerception() throws Exception {
    var bout = combatFixture(false);
    jdbcTemplate.update(
        "UPDATE pc_ability SET score = 14 WHERE player_character_id = ? AND ability = 'WIS'",
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second()));
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "3,0");
    forceCombatDice(19, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/light-overrides", bout.id())
                .param("targetId", bout.first().toString())
                .param("light", "DIM"))
        .andExpect(status().isSeeOther());
    var dice = org.mockito.Mockito.mock(EncounterDice.class);
    org.mockito.Mockito.when(dice.nextInt(20)).thenReturn(7, 6, 18);
    try (var running = restartWithDice(dice, false, true)) {
      running
          .getBean(com.github.sbadolankaur.rpg.campaign.application.CampaignSettings.class)
          .decide(
              bout.campaign(),
              bout.dm(),
              combatCampaignEnvelope(bout.campaign(), bout.dm()),
              "lightingMode",
              "AUTOMATIC");
      var http = lightingMockMvc(running);
      var observer = bout.second().toString();
      var hidden =
          result(
              http.perform(hideFrom(bout, bout.first(), bout.second()))
                  .andExpect(status().isOk())
                  .andReturn());
      assertThat(hidden.path("stealth").path("total").asInt()).isEqualTo(10);
      assertThat(hidden.path("observerResults").path(observer).asString()).isEqualTo("HIDDEN");

      endFixtureTurn(bout);
      endFixtureTurn(bout);
      var tie =
          result(
              http.perform(hideFrom(bout, bout.first(), bout.second()))
                  .andExpect(status().isOk())
                  .andReturn());
      assertThat(tie.path("stealth").path("total").asInt()).isEqualTo(9);
      assertThat(tie.path("observerResults").path(observer).asString()).isEqualTo("TIE");

      endFixtureTurn(bout);
      endFixtureTurn(bout);
      mockMvc
          .perform(
              combatAction(bout.url() + "/light-overrides", bout.id())
                  .param("targetId", bout.first().toString())
                  .param("light", "BRIGHT"))
          .andExpect(status().isSeeOther());
      var seen =
          result(
              http.perform(hideFrom(bout, bout.first(), bout.second()))
                  .andExpect(status().isOk())
                  .andReturn());
      assertThat(seen.path("stealth").path("total").asInt()).isEqualTo(21);
      assertThat(seen.path("observerResults").path(observer).asString()).isEqualTo("NOTICED");
    }
  }

  @Test
  void markedMapCellCuesOnlyTheDmOnceAcrossMovementAndRetries() throws Exception {
    var bout = combatFixture(false);
    UUID grid = blankGrid(bout);
    String maps = "/campaigns/" + bout.campaign() + "/maps/" + grid;
    mockMvc
        .perform(
            action(maps + "/triggers", "combat-two", bout.campaign(), bout.dm())
                .param("name", "Private gate")
                .param("cells", "1,0"))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            action(maps + "/triggers", "combat-dm", bout.campaign(), bout.dm())
                .param("name", "Private gate")
                .param("cells", "1,0"))
        .andExpect(status().isOk())
        .andExpect(view().name("map-triggers :: map-editor"));
    mockMvc
        .perform(
            action(maps + "/squares", "combat-dm", bout.campaign(), bout.dm())
                .param("obstacle", "1,0"))
        .andExpect(status().isBadRequest());
    assignBattleMap(bout, grid);
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "8,8");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    var move = mappedMove(bout, "2,0");
    mockMvc
        .perform(move)
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Private gate")));
    mockMvc
        .perform(move)
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Private gate"))));
    mockMvc
        .perform(mappedMove(bout, "0,0"))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Private gate"))));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM map_trigger_use WHERE encounter_id = ?",
                Integer.class,
                bout.id()))
        .isEqualTo(1);
  }

  @Test
  void dmCreatesBlankMapAndMovesAroundAMarkedWall() throws Exception {
    var bout = combatFixture(false);
    String maps = "/campaigns/" + bout.campaign() + "/maps";
    mockMvc
        .perform(
            action(maps + "/blank-grids", "combat-dm", bout.campaign(), bout.dm())
                .param("name", "Oversize")
                .param("columns", "201")
                .param("rows", "20")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

    UUID grid = blankGrid(bout);
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT columns, rows, square_size_px, background_asset_id FROM battle_map WHERE id = ?",
                grid))
        .containsEntry("columns", 30L)
        .containsEntry("rows", 20L)
        .containsEntry("square_size_px", 32L)
        .containsEntry("background_asset_id", null);
    mockMvc
        .perform(
            action(maps + "/" + grid + "/squares", "combat-dm", bout.campaign(), bout.dm())
                .param("encounterId", bout.id().toString())
                .param("obstacle", "1,0"))
        .andExpect(status().isOk())
        .andExpect(view().name("fragments/battle-map :: map"));
    assignBattleMap(bout, grid);
    mockMvc
        .perform(get(bout.url() + "/map").with(user("combat-dm")).header("HX-Request", "true"))
        .andExpect(status().isOk())
        .andExpect(view().name("fragments/battle-map :: map"))
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("data-map-id=\"" + grid + "\"")));
    mockMvc
        .perform(get(bout.url() + "/map").with(user("combat-two")))
        .andExpect(status().isForbidden());
    placeBattleToken(bout, bout.first(), "0,0");
    mockMvc
        .perform(
            post(bout.url() + "/placement/tokens")
                .with(user("combat-two"))
                .with(csrf())
                .param("actionId", commands.newActionId().toString())
                .param("expectedVersion", String.valueOf(combatVersion(bout.id())))
                .param("combatantId", bout.second().toString())
                .param("cell", "8,8"))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            combatAction(bout.url() + "/placement/tokens", bout.id())
                .param("combatantId", bout.second().toString())
                .param("cell", "1,0")
                .accept("application/problem+json"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("PLACEMENT_INVALID"));
    placeBattleToken(bout, bout.second(), "9,9");
    mockMvc
        .perform(
            combatAction(
                bout.url() + "/placement/tokens/" + bout.second() + "/removals", bout.id()))
        .andExpect(status().isOk())
        .andExpect(view().name("fragments/battle-map :: map"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT cell_column FROM combatant WHERE id = ?", Long.class, bout.second()))
        .isNull();
    placeBattleToken(bout, bout.second(), "8,8");

    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/manual-moves", bout.id())
                .param("actorId", bout.first().toString())
                .param("distanceFeet", "5")
                .accept("application/problem+json"))
        .andExpect(jsonPath("$.code").value("MANUAL_MOVE_NOT_ALLOWED"));
    mockMvc
        .perform(
            combatAction(bout.url() + "/moves/previews", bout.id())
                .param("actorId", bout.first().toString())
                .param("destination", "3,0"))
        .andExpect(status().isOk())
        .andExpect(view().name("fragments/battle-map :: move-preview"));
    mockMvc
        .perform(
            get(bout.url() + "/reach")
                .with(user("combat-dm"))
                .param("combatant", bout.first().toString()))
        .andExpect(status().isOk())
        .andExpect(view().name("fragments/battle-map :: map"));

    var move = mappedMove(bout, "3,0");
    var resolved = result(mockMvc.perform(move).andExpect(status().isOk()).andReturn());
    assertThat(resolved.path("movement").path("costScaled").asInt()).isEqualTo(400);
    for (var cell : resolved.path("movement").path("path")) {
      assertThat(cell.path("column").asInt() == 1 && cell.path("row").asInt() == 0).isFalse();
    }
    assertThat(tokenPosition(bout.first())).containsExactly(3, 0);
    assertThat(tokenPosition(bout.second())).containsExactly(8, 8);
    mockMvc.perform(move).andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'MovementResolved'",
                Long.class,
                bout.id()))
        .isOne();
  }

  @Test
  void mappedMovementUsesThePeerAndContinuesWhenItStops() throws Exception {
    var bout = combatFixture(false);
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "8,8");
    forceCombatDice(19, 12);
    submitBout(bout, "/start");
    var calls = new java.util.concurrent.atomic.AtomicInteger();
    var peer =
        com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
    peer.createContext(
        "/v1/path",
        exchange -> {
          try (exchange) {
            calls.incrementAndGet();
            exchange.getRequestBody().transferTo(java.io.OutputStream.nullOutputStream());
            var body =
                """
            {"found":true,"path":[[0,0],[1,0],[2,0]],"cost":200,"expansions":3}
            """
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
          }
        });
    peer.start();
    try (var running =
        restartWithDice(
            new EncounterDice(),
            false,
            false,
            List.of(
                "--pathfinder.mode=auto",
                "--pathfinder.url=http://127.0.0.1:" + peer.getAddress().getPort()))) {
      var http = lightingMockMvc(running);
      var first = mappedMove(bout, "2,0");
      http.perform(first).andExpect(status().isOk());
      assertThat(tokenPosition(bout.first())).containsExactly(2, 0);
      assertThat(calls.get()).isOne();
      peer.stop(0);
      http.perform(first).andExpect(status().isOk());
      http.perform(mappedMove(bout, "3,0")).andExpect(status().isOk());
      assertThat(tokenPosition(bout.first())).containsExactly(3, 0);
      var metrics = running.getBean(io.micrometer.core.instrument.MeterRegistry.class);
      assertThat(metrics.get("pathfinder.fallback").counter().count()).isEqualTo(1);
    } finally {
      peer.stop(0);
    }
  }

  @Test
  void mappedOpportunityAttacksDistinguishTouchingFromLeavingReach() throws Exception {
    var bout = combatFixture(false);
    UUID wolf = addLairMonster(bout, "srd-5.1:wolf");
    jdbcTemplate.update(
        """
        INSERT INTO campaign_setting
          (campaign_id, key, value, source, decided_by, decided_at, decided_game_time)
        VALUES (?, 'distanceMetric', '"TRUE_DIAGONAL"'::jsonb, 'WIZARD', ?, CURRENT_TIMESTAMP, 0)
        ON CONFLICT (campaign_id, key) DO UPDATE SET value = EXCLUDED.value
        """,
        bout.campaign(),
        bout.dm());
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, wolf, "0,0");
    placeBattleToken(bout, bout.first(), "1,0");
    placeBattleToken(bout, bout.second(), "8,8");
    forceCombatDice(19, 12, 2, 1, 1);
    submitBout(bout, "/start");

    var touching =
        result(mockMvc.perform(mappedMove(bout, "1,1")).andExpect(status().isOk()).andReturn());
    assertThat(touching.path("outcome").asString()).isEqualTo("moved");
    assertThat(tokenPosition(bout.first())).containsExactly(1, 1);
    mockMvc
        .perform(
            combatStrike(
                    bout.url(),
                    commands.newActionId(),
                    combatVersion(bout.id()),
                    bout.first(),
                    wolf,
                    "unarmed")
                .param("distanceFeet", "99"))
        .andExpect(status().isOk());

    var leaving =
        result(mockMvc.perform(mappedMove(bout, "2,1")).andExpect(status().isOk()).andReturn());
    assertThat(leaving.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("ON_MOVE_STEP");
    assertThat(leaving.path("reaction").path("prompt").path("decider").asString())
        .isEqualTo(wolf.toString());
    assertThat(tokenPosition(bout.first())).containsExactly(1, 1);
    String opportunity =
        leaving.path("reaction").path("prompt").path("options").get(0).path("key").asString();
    assertThat(opportunity).startsWith("opportunity:");
    var resumed = decideCombatReaction(bout, leaving, wolf, opportunity);
    assertThat(resumed.path("movement").path("costScaled").asInt()).isEqualTo(100);
    assertThat(tokenPosition(bout.first())).containsExactly(2, 1);
    mockMvc
        .perform(
            combatStrike(
                    bout.url(),
                    commands.newActionId(),
                    combatVersion(bout.id()),
                    bout.first(),
                    wolf,
                    "unarmed")
                .param("distanceFeet", "5")
                .accept("application/problem+json"))
        .andExpect(jsonPath("$.code").value("TARGET_OUT_OF_RANGE"));
  }

  @Test
  void mappedAttackReportsComputedCoverAndHonorsOverridesInBothDirections() throws Exception {
    var bout = combatFixture(false);
    UUID map = blankGrid(bout);
    assignBattleMap(bout, map);
    String squares = "/campaigns/" + bout.campaign() + "/maps/" + map + "/squares";
    mockMvc
        .perform(
            action(squares, "combat-dm", bout.campaign(), bout.dm())
                .param("encounterId", bout.id().toString())
                .param("structureCell", "1,0")
                .param("structure", "LOW_WALL"))
        .andExpect(status().isOk());
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "2,0");
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:shortbow', 1, 'BOTH_HANDS')",
        UUID.randomUUID(),
        bout.left());
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:arrows', 3, NULL)",
        UUID.randomUUID(),
        bout.left());
    forceCombatDice(19, 12, 1, 1, 1);
    submitBout(bout, "/start");

    var automatic =
        result(mockMvc.perform(mappedBowAttack(bout)).andExpect(status().isOk()).andReturn());
    assertThat(automatic.path("cover").asString()).isEqualTo("HALF");
    assertThat(automatic.path("coverSource").asString()).isEqualTo("PARTIAL_TERRAIN");
    endFixtureTurn(bout);
    endFixtureTurn(bout);

    var lower =
        result(
            mockMvc
                .perform(mappedBowAttack(bout).param("cover", "NONE"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(lower.path("cover").asString()).isEqualTo("NONE");
    assertThat(lower.path("coverSource").asString()).isEqualTo("DM_OVERRIDE");
    endFixtureTurn(bout);
    endFixtureTurn(bout);

    var raise =
        result(
            mockMvc
                .perform(mappedBowAttack(bout).param("cover", "THREE_QUARTERS"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(raise.path("cover").asString()).isEqualTo("THREE_QUARTERS");
    assertThat(raise.path("coverSource").asString()).isEqualTo("DM_OVERRIDE");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT payload #>> '{roll,coverSource}' FROM combat_event
        WHERE encounter_id = ? AND type = 'DiceRolled' AND payload ->> 'purpose' = 'Attack'
        ORDER BY round
        """,
                String.class,
                bout.id()))
        .containsExactly("PARTIAL_TERRAIN", "DM_OVERRIDE", "DM_OVERRIDE");
    assertThat(
            encounters
                .visibleEvents(
                    bout.campaign(),
                    bout.id(),
                    jdbcTemplate.queryForObject(
                        "SELECT id FROM app_user WHERE username = 'combat-two'", UUID.class))
                .stream()
                .map(Object::toString))
        .anyMatch(event -> event.contains("Half cover from terrain"))
        .anyMatch(event -> event.contains("DM ruled no cover"));
  }

  private MockHttpServletRequestBuilder mappedBowAttack(CombatFixture bout) {
    return combatStrike(
        bout.url(),
        commands.newActionId(),
        combatVersion(bout.id()),
        bout.first(),
        bout.second(),
        "srd-5.1:shortbow");
  }

  @Test
  void mappedFearUsesLineOfSightEvenInDarknessAndStopsWhenADoorBlocksIt() throws Exception {
    var bout = combatFixture(false);
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    jdbcTemplate.update(
        "UPDATE scene SET ambient_light = 'DARK' WHERE campaign_id = ? AND active",
        bout.campaign());
    UUID map = blankGrid(bout);
    assignBattleMap(bout, map);
    String squares = "/campaigns/" + bout.campaign() + "/maps/" + map + "/squares";
    mockMvc
        .perform(
            action(squares, "combat-dm", bout.campaign(), bout.dm())
                .param("encounterId", bout.id().toString())
                .param("obstacle", "2,0", "2,2"))
        .andExpect(status().isOk());
    placeBattleToken(bout, bout.first(), "0,1");
    placeBattleToken(bout, bout.second(), "4,1");
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:shortbow', 1, 'BOTH_HANDS')",
        UUID.randomUUID(),
        bout.left());
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:arrows', 1, NULL)",
        UUID.randomUUID(),
        bout.left());
    forceCombatDice(19, 12, 17, 4, 16, 1, 15);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            conditionCorrection(
                bout, bout.first(), "srd-5.1:frightened", bout.second(), "add-condition"))
        .andExpect(status().isSeeOther());

    var open =
        result(mockMvc.perform(mappedFearCheck(bout)).andExpect(status().isOk()).andReturn());
    assertThat(open.path("outcomes").get(0).path("roll").path("mode").asString())
        .isEqualTo("DISADVANTAGE");
    assertThat(open.path("outcomes").get(0).path("roll").path("naturalD20").asInt()).isEqualTo(4);
    var attack =
        result(mockMvc.perform(mappedBowAttack(bout)).andExpect(status().isOk()).andReturn());
    assertThat(attack.path("rolls").get(0).path("mode").asString()).isEqualTo("DISADVANTAGE");
    assertThat(attack.path("rolls").get(0).path("naturalD20").asInt()).isOne();

    mockMvc
        .perform(
            action(squares, "combat-dm", bout.campaign(), bout.dm())
                .param("encounterId", bout.id().toString())
                .param("structureCell", "2,1")
                .param("structure", "DOOR_CLOSED"))
        .andExpect(status().isOk());
    var blocked =
        result(
            mockMvc
                .perform(mappedFearCheck(bout).param("fearSourceVisible", "true"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(blocked.path("outcomes").get(0).path("roll").path("mode").asString())
        .isEqualTo("NORMAL");
    assertThat(blocked.path("outcomes").get(0).path("roll").path("naturalD20").asInt())
        .isEqualTo(15);

    mockMvc
        .perform(mappedMove(bout, "1,1").accept("application/problem+json"))
        .andExpect(jsonPath("$.code").value("INVALID_PATH"));
    assertThat(tokenPosition(bout.first())).containsExactly(0, 1);
    mockMvc.perform(mappedMove(bout, "0,6")).andExpect(status().isOk());
    assertThat(tokenPosition(bout.first())).containsExactly(0, 6);
  }

  private MockHttpServletRequestBuilder mappedFearCheck(CombatFixture bout) {
    return combatAction(bout.url() + "/ability-checks", bout.id())
        .header("HX-Request", "true")
        .param("actorId", bout.first().toString())
        .param("subjectIds", bout.first().toString())
        .param("ability", "strength")
        .param("skillKey", "athletics");
  }

  @Test
  void aSpellRequiringSightRefusesDarkOrHiddenTargetsButAcceptsDimLight() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "hold-person");
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "3,0");
    forceCombatDice(19, 12);
    submitBout(bout, "/start");
    var dice = org.mockito.Mockito.mock(EncounterDice.class);
    org.mockito.Mockito.when(dice.nextInt(20)).thenReturn(19);
    try (var running = restartWithDice(dice, false, true)) {
      running
          .getBean(com.github.sbadolankaur.rpg.campaign.application.CampaignSettings.class)
          .decide(
              bout.campaign(),
              bout.dm(),
              combatCampaignEnvelope(bout.campaign(), bout.dm()),
              "lightingMode",
              "AUTOMATIC");
      var http = lightingMockMvc(running);
      mockMvc
          .perform(
              combatAction(bout.url() + "/light-overrides", bout.id())
                  .param("targetId", bout.second().toString())
                  .param("light", "DARKNESS"))
          .andExpect(status().isSeeOther());
      http.perform(holdPerson(bout))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.code").value("INVALID_TARGET"));
      mockMvc
          .perform(
              combatAction(bout.url() + "/light-overrides", bout.id())
                  .param("targetId", bout.second().toString())
                  .param("light", "DIM"))
          .andExpect(status().isSeeOther());
      mockMvc
          .perform(hidingRuling(bout, bout.second(), bout.first(), true))
          .andExpect(status().isOk());
      http.perform(holdPerson(bout))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.code").value("INVALID_TARGET"));
      mockMvc
          .perform(hidingRuling(bout, bout.second(), bout.first(), false))
          .andExpect(status().isOk());
      http.perform(holdPerson(bout)).andExpect(status().isSeeOther());
    }
  }

  @Test
  void fogChangesSightButLeavesMovementAndCoverIndependent() throws Exception {
    var bout = combatFixture(false);
    UUID map = blankGrid(bout);
    assignBattleMap(bout, map);
    makeCaster(bout.left(), "wizard", 5, "hold-person");
    placeBattleToken(bout, bout.first(), "0,1");
    placeBattleToken(bout, bout.second(), "3,1");
    UUID bulette = addLairMonster(bout, "srd-5.1:bulette");
    placeBattleToken(bout, bulette, "0,3");
    forceCombatDice(19, 12, 1);
    submitBout(bout, "/start");

    var dice = org.mockito.Mockito.mock(EncounterDice.class);
    org.mockito.Mockito.when(dice.nextInt(20)).thenReturn(19);
    try (var running = restartWithDice(dice, false, true)) {
      running
          .getBean(com.github.sbadolankaur.rpg.campaign.application.CampaignSettings.class)
          .decide(
              bout.campaign(),
              bout.dm(),
              combatCampaignEnvelope(bout.campaign(), bout.dm()),
              "lightingMode",
              "AUTOMATIC");
      var http = lightingMockMvc(running);

      http.perform(fogSquare(bout, map, "3,1", "THIN"))
          .andExpect(status().isOk())
          .andExpect(content().string(org.hamcrest.Matchers.containsString("Thin fog (3, 1)")));
      var thin =
          result(
              http.perform(
                      sightRuling(bout, bout.first(), bout.second()).param("sight", "AUTOMATIC"))
                  .andExpect(status().isOk())
                  .andReturn());
      assertThat(thin.path("sight").asString()).isEqualTo("SEEN_OBSCURED");

      for (int row = 0; row <= 2; row++)
        http.perform(fogSquare(bout, map, "1," + row, "DENSE")).andExpect(status().isOk());
      assertThat(
              jdbcTemplate.queryForMap(
                  """
          SELECT terrain, blocks_sight, cover, fog FROM map_cell
          WHERE map_id = ? AND cell_column = 1 AND cell_row = 1
          """,
                  map))
          .containsEntry("terrain", "CLEAR")
          .containsEntry("cover", null)
          .containsEntry("blocks_sight", null)
          .containsEntry("fog", "DENSE");
      http.perform(holdPerson(bout))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.code").value("INVALID_TARGET"));

      http.perform(fogSquare(bout, map, "3,1", "DENSE")).andExpect(status().isOk());
      var tremor =
          result(
              http.perform(
                      sightRuling(bout, bulette, bout.second()).param("tremorConfirmed", "true"))
                  .andExpect(status().isOk())
                  .andReturn());
      assertThat(tremor.path("located").asBoolean()).isTrue();
      assertThat(tremor.path("sight").asString()).isEqualTo("NOT_SEEN");
      var cleared =
          result(
              http.perform(
                      sightRuling(bout, bulette, bout.second()).param("tremorConfirmed", "false"))
                  .andExpect(status().isOk())
                  .andReturn());
      assertThat(cleared.path("located").asBoolean()).isFalse();
      http.perform(
              sightRuling(bout, bout.first(), bout.second())
                  .param("sight", "SEEN")
                  .with(user("combat-one")))
          .andExpect(status().isForbidden());
      http.perform(sightRuling(bout, bout.first(), bout.second()).param("sight", "SEEN"))
          .andExpect(status().isOk());
    }

    try (var restarted = restartWithDice(dice, false, true)) {
      var http = lightingMockMvc(restarted);
      var reverse =
          result(
              http.perform(
                      sightRuling(bout, bout.second(), bout.first()).param("sight", "AUTOMATIC"))
                  .andExpect(status().isOk())
                  .andReturn());
      assertThat(reverse.path("sight").asString()).isEqualTo("NOT_SEEN");
      http.perform(holdPerson(bout)).andExpect(status().isSeeOther());
      assertThat(spentSpellSlots(bout.left(), 2)).isOne();
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT payload->'sightRulings'->>? FROM combat_event "
                      + "WHERE encounter_id = ? AND type = 'SpellCast'",
                  String.class,
                  bout.second().toString(),
                  bout.id()))
          .isEqualTo("SEEN");
    }
  }

  private MockHttpServletRequestBuilder fogSquare(
      CombatFixture bout, UUID map, String square, String fog) {
    return action(
            "/campaigns/" + bout.campaign() + "/maps/" + map + "/squares",
            "combat-dm",
            bout.campaign(),
            bout.dm())
        .param("encounterId", bout.id().toString())
        .param("fogCell", square)
        .param("fog", fog);
  }

  private MockHttpServletRequestBuilder sightRuling(CombatFixture bout, UUID viewer, UUID target) {
    return combatAction(bout.url() + "/sight-rulings", bout.id())
        .header("HX-Request", "true")
        .param("viewerId", viewer.toString())
        .param("targetId", target.toString());
  }

  @Test
  void mappedSpellCoverRulingsApplyToAttacksAndAreaSaves() throws Exception {
    var bout = combatFixture(false);
    UUID map = blankGrid(bout);
    assignBattleMap(bout, map);
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "2,0");
    mockMvc
        .perform(
            action(
                    "/campaigns/" + bout.campaign() + "/maps/" + map + "/squares",
                    "combat-dm",
                    bout.campaign(),
                    bout.dm())
                .param("encounterId", bout.id().toString())
                .param("structureCell", "1,0")
                .param("structure", "LOW_WALL"))
        .andExpect(status().isOk());
    makeCaster(bout.left(), "wizard", 5, "fire-bolt", "fireball");
    forceCombatDice(19, 12, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2, 2);
    submitBout(bout, "/start");
    var field = "targetCoverOverride[" + bout.second() + "]";
    mockMvc
        .perform(
            fireBolt(bout)
                .param("targetCover[" + bout.second() + "]", "none")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("targetCover"));

    var computed = result(mockMvc.perform(fireBolt(bout)).andExpect(status().isOk()).andReturn());
    assertThat(computed.path("rolls").path(0).path("cover").asString()).isEqualTo("HALF");
    assertThat(computed.path("rolls").path(0).path("coverSource").asString())
        .isEqualTo("PARTIAL_TERRAIN");
    endFixtureTurn(bout);
    endFixtureTurn(bout);

    var lowered =
        result(
            mockMvc
                .perform(fireBolt(bout).param(field, "none"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(lowered.path("rolls").path(0).path("cover").asString()).isEqualTo("NONE");
    assertThat(lowered.path("rolls").path(0).path("coverSource").asString())
        .isEqualTo("DM_OVERRIDE");
    endFixtureTurn(bout);
    endFixtureTurn(bout);

    var raised =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/spells", bout.id())
                        .header("HX-Request", "true")
                        .param("actorId", bout.first().toString())
                        .param("spellKey", "srd-5.1:fireball")
                        .param("slotLevel", "3")
                        .param("targetPoint[column]", "4")
                        .param("targetPoint[row]", "1")
                        .param(field, "three-quarters"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(
            raised.path("spellSaves").values().stream()
                .filter(
                    save -> save.path("combatantId").asString().equals(bout.second().toString())))
        .singleElement()
        .satisfies(
            save -> {
              assertThat(save.path("cover").asString()).isEqualTo("THREE_QUARTERS");
              assertThat(save.path("coverSource").asString()).isEqualTo("DM_OVERRIDE");
            });
    assertThat(
            encounters
                .visibleEvents(
                    bout.campaign(),
                    bout.id(),
                    jdbcTemplate.queryForObject(
                        "SELECT id FROM app_user WHERE username = 'combat-two'", UUID.class))
                .stream()
                .map(Object::toString))
        .anyMatch(event -> event.contains("DM ruled three-quarters cover."));
  }

  private MockHttpServletRequestBuilder fireBolt(CombatFixture bout) {
    return combatAction(bout.url() + "/spells", bout.id())
        .header("HX-Request", "true")
        .param("actorId", bout.first().toString())
        .param("targetIds", bout.second().toString())
        .param("spellKey", "srd-5.1:fire-bolt");
  }

  private MockHttpServletRequestBuilder holdPerson(CombatFixture bout) {
    return combatAction(bout.url() + "/spells", bout.id())
        .param("actorId", bout.first().toString())
        .param("targetIds", bout.second().toString())
        .param("spellKey", "srd-5.1:hold-person")
        .param("slotLevel", "2")
        .accept("application/problem+json");
  }

  @Test
  void automaticMappedSightUsesTheMoversLightAndTheReactorsSenses() throws Exception {
    var bout = combatFixture(false);
    var scene =
        play.saveScene(
            bout.campaign(),
            bout.dm(),
            combatCampaignEnvelope(bout.campaign(), bout.dm()),
            null,
            new com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.SceneInput(
                "Unlit corridor",
                null,
                com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light.DARK));
    String scenePath =
        "/campaigns/" + bout.campaign() + "/scenes/" + scene.data().path("sceneId").asString();
    mockMvc
        .perform(action(scenePath + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    UUID wolf = addLairMonster(bout, "srd-5.1:wolf");
    UUID goblin = addLairMonster(bout, "srd-5.1:goblin");
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, wolf, "0,0");
    placeBattleToken(bout, goblin, "0,1");
    placeBattleToken(bout, bout.first(), "1,0");
    placeBattleToken(bout, bout.second(), "8,8");
    forceCombatDice(19, 12, 4, 1);
    submitBout(bout, "/start");
    assertThatThrownBy(
            () ->
                settings.decide(
                    bout.campaign(),
                    bout.dm(),
                    combatCampaignEnvelope(bout.campaign(), bout.dm()),
                    "lightingMode",
                    "AUTOMATIC"))
        .isInstanceOf(com.github.sbadolankaur.rpg.campaign.application.CampaignException.class);

    var move =
        new com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.Move(
            bout.first(), new com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell(2, 0));
    UUID window;
    try (var running = restartWithDice(new EncounterDice(), false, true)) {
      var configured =
          running.getBean(com.github.sbadolankaur.rpg.campaign.application.CampaignSettings.class);
      configured.decide(
          bout.campaign(),
          bout.dm(),
          combatCampaignEnvelope(bout.campaign(), bout.dm()),
          "lightingMode",
          "AUTOMATIC");
      var runningCommands = running.getBean(EncounterCommands.class);
      assertThat(
              runningCommands
                  .mapPreview(bout.campaign(), bout.id(), bout.dm(), move)
                  .opportunityAttackers())
          .extracting(
              com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.Token::combatantId)
          .containsExactly(goblin);

      for (String light : List.of("BRIGHT", "")) {
        mockMvc
            .perform(
                action(scenePath + "/light-overrides", "combat-dm", bout.campaign(), bout.dm())
                    .param("characterId", bout.left().toString())
                    .param("light", light))
            .andExpect(status().isSeeOther());
        var attackers =
            runningCommands
                .mapPreview(bout.campaign(), bout.id(), bout.dm(), move)
                .opportunityAttackers();
        if (light.isEmpty())
          assertThat(attackers)
              .extracting(
                  com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.Token
                      ::combatantId)
              .containsExactly(goblin);
        else
          assertThat(attackers)
              .extracting(
                  com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.Token
                      ::combatantId)
              .containsExactlyInAnyOrder(goblin, wolf);
      }

      var pending =
          running
              .getBean(com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.class)
              .move(bout.campaign(), bout.id(), bout.dm(), testEncounterEnvelope(bout), move);
      assertThat(pending.data().path("reaction").path("prompt").path("decider").asString())
          .isEqualTo(goblin.toString());
      window = UUID.fromString(pending.data().path("reactionWindowId").asString());
    }
    var passed =
        combatCommands.answer(
            bout.campaign(),
            window,
            bout.dm(),
            testEncounterEnvelope(bout),
            new ReactionAnswer(AnswerKind.ANSWER, goblin, null, null));
    assertThat(passed.data().path("outcome").asString()).isEqualTo("moved");
    assertThat(tokenPosition(bout.first())).containsExactly(2, 0);
  }

  @Test
  void mappedDropAndPickupRetainTheStackIdForItemAnchors() throws Exception {
    var bout = combatFixture(false);
    UUID map = blankGrid(bout);
    assignBattleMap(bout, map);
    placeBattleToken(bout, bout.first(), "1,1");
    placeBattleToken(bout, bout.second(), "7,7");
    forceCombatDice(19, 12);
    submitBout(bout, "/start");
    UUID item =
        jdbcTemplate.queryForObject(
            "SELECT id FROM inventory_item WHERE player_character_id = ? AND item_key = 'srd-5.1:longsword'",
            UUID.class,
            bout.left());

    mockMvc
        .perform(
            combatAction(bout.url() + "/object-uses", bout.id())
                .param("actorId", bout.first().toString())
                .param("itemId", item.toString())
                .param("groundAction", "DROP"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT ground_encounter_id, ground_x, ground_y, player_character_id FROM inventory_item WHERE id = ?",
                item))
        .containsEntry("ground_encounter_id", bout.id())
        .containsEntry("ground_x", 1L)
        .containsEntry("ground_y", 1L)
        .containsEntry("player_character_id", null);

    mockMvc
        .perform(
            combatAction(bout.url() + "/object-uses", bout.id())
                .param("actorId", bout.first().toString())
                .param("itemId", item.toString())
                .param("groundAction", "PICK_UP")
                .param("usesAction", "true"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT ground_encounter_id, ground_x, ground_y, player_character_id FROM inventory_item WHERE id = ?",
                item))
        .containsEntry("player_character_id", bout.left())
        .containsEntry("ground_encounter_id", null)
        .containsEntry("ground_x", null)
        .containsEntry("ground_y", null);
  }

  @Test
  void zoneAnchorFieldsAreValidatedBeforeSpendingTheCast() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "light", "darkness", "magic-missile");
    UUID map = blankGrid(bout);
    assignBattleMap(bout, map);
    placeBattleToken(bout, bout.first(), "1,1");
    placeBattleToken(bout, bout.second(), "2,1");
    forceCombatDice(19, 12);
    submitBout(bout, "/start");

    UUID carried = itemsLongsword(bout.left());
    UUID other =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    UUID borrowed = itemsLongsword(other);
    mockMvc
        .perform(zoneCast(bout, "light").accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("zoneItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    mockMvc
        .perform(
            zoneCast(bout, "light")
                .param("zoneItemId", borrowed.toString())
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("zoneItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(zoneCast(bout, "daylight").accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("targetPoint"))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    mockMvc
        .perform(
            zoneCast(bout, "daylight")
                .param("zoneItemId", carried.toString())
                .param("targetPoint[column]", "1")
                .param("targetPoint[row]", "1")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("zoneItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            zoneCast(bout, "darkness")
                .param("zoneItemId", carried.toString())
                .param("directionPoint[column]", "2")
                .param("directionPoint[row]", "1")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("directionPoint"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            zoneCast(bout, "magic-missile")
                .param("zoneItemId", carried.toString())
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("zoneItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));

    mockMvc
        .perform(
            action(
                    "/campaigns/"
                        + bout.campaign()
                        + "/characters/"
                        + bout.left()
                        + "/ritual-casts",
                    "combat-dm",
                    bout.campaign(),
                    bout.dm())
                .param("spellKey", "srd-5.1:identify")
                .param("zoneItemId", carried.toString())
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("zoneItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));

    mockMvc
        .perform(get(bout.url()).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"zoneItemId\"")));
    mockMvc
        .perform(zoneCast(bout, "light").param("zoneItemId", carried.toString()))
        .andExpect(status().isSeeOther());
    endBoutTurn(bout, bout.first());
    endBoutTurn(bout, bout.second());
    mockMvc
        .perform(
            combatAction(bout.url() + "/object-uses", bout.id())
                .param("actorId", bout.first().toString())
                .param("itemId", carried.toString())
                .param("groundAction", "DROP"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(zoneCast(bout, "darkness").param("zoneItemId", carried.toString()))
        .andExpect(status().isSeeOther());
    assertThat(spentSpellSlots(bout.left(), 2)).isOne();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT payload->>'zoneItemId' FROM combat_event WHERE encounter_id = ? AND type = 'SpellManualEffect' AND payload->>'spellKey' = 'srd-5.1:darkness'",
                String.class,
                bout.id()))
        .isEqualTo(carried.toString());
  }

  @Test
  void sceneSpellAcceptsItsCastersInventoryAnchor() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 1, "light");
    UUID carried = itemsLongsword(bout.left());
    String scene = createSpellScene(bout);
    mockMvc
        .perform(get(scene).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("name=\"zoneItemId\"")));
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .param("casterId", bout.left().toString())
                .param("spellKey", "srd-5.1:light")
                .param("zoneItemId", carried.toString()))
        .andExpect(status().isSeeOther());
  }

  @Test
  void aTorchLightsOneUnitAndKeepsBurningOnTheGroundUntilDoused() throws Exception {
    var bout = combatFixture(false);
    var scene =
        play.saveScene(
            bout.campaign(),
            bout.dm(),
            combatCampaignEnvelope(bout.campaign(), bout.dm()),
            null,
            new com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.SceneInput(
                "Torch passage",
                null,
                com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light.DARK));
    String scenePath =
        "/campaigns/" + bout.campaign() + "/scenes/" + scene.data().path("sceneId").asString();
    mockMvc
        .perform(action(scenePath + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    UUID watcher = addLairMonster(bout, "srd-5.1:bandit");
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, watcher, "0,0");
    placeBattleToken(bout, bout.first(), "1,0");
    placeBattleToken(bout, bout.second(), "10,10");
    forceCombatDice(19, 16, 3);
    submitBout(bout, "/start");

    UUID torch = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO inventory_item (id, player_character_id, item_key, quantity) VALUES (?, ?, 'srd-5.1:torch', 2)",
        torch,
        bout.left());
    try (var running = restartWithDice(new EncounterDice(), false, true)) {
      var configured =
          running.getBean(com.github.sbadolankaur.rpg.campaign.application.CampaignSettings.class);
      configured.decide(
          bout.campaign(),
          bout.dm(),
          combatCampaignEnvelope(bout.campaign(), bout.dm()),
          "lightingMode",
          "AUTOMATIC");
      var encounter = running.getBean(EncounterCommands.class);
      var preview = mapMove(bout.first(), 2, 0);
      assertThat(
              encounter
                  .mapPreview(bout.campaign(), bout.id(), bout.dm(), preview)
                  .opportunityAttackers())
          .isEmpty();

      var http =
          org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(
                  (org.springframework.web.context.WebApplicationContext) running)
              .apply(
                  org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers
                      .springSecurity())
              .build();
      long before = activeLightVersion(bout);
      http.perform(
              combatAction(bout.url() + "/object-uses", bout.id())
                  .param("actorId", bout.first().toString())
                  .param("itemId", torch.toString())
                  .param("lightAction", "LIGHT"))
          .andExpect(status().isSeeOther());
      assertThat(
              encounter
                  .mapPreview(bout.campaign(), bout.id(), bout.dm(), preview)
                  .opportunityAttackers())
          .extracting(
              com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.Token::combatantId)
          .containsExactly(watcher);
      long lit = activeLightVersion(bout);
      assertThat(lit).isGreaterThan(before);
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT quantity FROM inventory_item WHERE id = ?", Integer.class, torch))
          .isEqualTo(1);
      long deadline =
          jdbcTemplate.queryForObject(
              "SELECT light_ends_at FROM inventory_item WHERE id = ?", Long.class, torch);
      assertThat(deadline)
          .isEqualTo(commands.readClock(bout.campaign(), bout.dm()).gameSeconds() + 3600);
      http.perform(
              combatAction(bout.url() + "/object-uses", bout.id())
                  .param("actorId", bout.first().toString())
                  .param("itemId", torch.toString())
                  .param("groundAction", "DROP"))
          .andExpect(status().isSeeOther());
      assertThat(activeLightVersion(bout)).isGreaterThan(lit);
      assertThat(
              jdbcTemplate.queryForMap(
                  "SELECT ground_encounter_id, ground_x, ground_y, light_ends_at FROM inventory_item WHERE id = ?",
                  torch))
          .containsEntry("ground_encounter_id", bout.id())
          .containsEntry("ground_x", 1L)
          .containsEntry("ground_y", 0L)
          .containsEntry("light_ends_at", deadline);
    }
    try (var running = restartWithDice(new EncounterDice(), false, true)) {
      var encounter = running.getBean(EncounterCommands.class);
      var fighting =
          running.getBean(com.github.sbadolankaur.rpg.encounter.application.Encounters.class);
      var preview = mapMove(bout.first(), 2, 0);
      assertThat(
              encounter
                  .mapPreview(bout.campaign(), bout.id(), bout.dm(), preview)
                  .opportunityAttackers())
          .extracting(
              com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.Token::combatantId)
          .containsExactly(watcher);
      for (int i = 0; i < 3; i++) {
        fighting.endTurn(
            bout.campaign(),
            bout.id(),
            bout.dm(),
            testEncounterEnvelope(bout),
            actingCombatant(bout));
      }
      var http =
          org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(
                  (org.springframework.web.context.WebApplicationContext) running)
              .apply(
                  org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers
                      .springSecurity())
              .build();
      long before = activeLightVersion(bout);
      http.perform(
              combatAction(bout.url() + "/object-uses", bout.id())
                  .param("actorId", bout.first().toString())
                  .param("itemId", torch.toString())
                  .param("lightAction", "DOUSE"))
          .andExpect(status().isSeeOther());
      assertThat(activeLightVersion(bout)).isGreaterThan(before);
      assertThat(
              encounter
                  .mapPreview(bout.campaign(), bout.id(), bout.dm(), preview)
                  .opportunityAttackers())
          .isEmpty();
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT light_remaining_seconds FROM inventory_item WHERE id = ?",
                  Long.class,
                  torch))
          .isBetween(1L, 3599L);
    }
  }

  @Test
  void aBullseyeLanternSpendsOneOilFlaskAndExpiresOnceOnTheCampaignClock() throws Exception {
    var bout = combatFixture(false);
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "1,1");
    placeBattleToken(bout, bout.second(), "8,8");
    forceCombatDice(19, 3);
    submitBout(bout, "/start");
    UUID lantern = UUID.randomUUID();
    UUID oil = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO inventory_item (id, player_character_id, item_key, quantity) VALUES
          (?, ?, 'srd-5.1:lantern-bullseye', 2), (?, ?, 'srd-5.1:oil-flask', 2)
        """,
        lantern,
        bout.left(),
        oil,
        bout.left());

    try (var running = restartWithDice(new EncounterDice(), false, true)) {
      var http = lightingMockMvc(running);
      http.perform(get(bout.url()).with(user("combat-dm")))
          .andExpect(status().isOk())
          .andExpect(content().string(org.hamcrest.Matchers.containsString("Use light source")));
      http.perform(
              combatAction(bout.url() + "/object-uses", bout.id())
                  .param("actorId", bout.first().toString())
                  .param("itemId", lantern.toString())
                  .param("groundAction", "DROP"))
          .andExpect(status().isSeeOther());
      http.perform(
              combatAction(bout.url() + "/object-uses", bout.id())
                  .param("actorId", bout.first().toString())
                  .param("itemId", lantern.toString())
                  .param("lightAction", "LIGHT")
                  .param("fuelItemId", oil.toString())
                  .accept("application/problem+json"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].field").value("lightFacing"));
      http.perform(
              combatAction(bout.url() + "/object-uses", bout.id())
                  .param("actorId", bout.first().toString())
                  .param("itemId", lantern.toString())
                  .param("lightAction", "LIGHT")
                  .param("lightFacing", "E")
                  .accept("application/problem+json"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].field").value("fuelItemId"));
      http.perform(
              combatAction(bout.url() + "/object-uses", bout.id())
                  .param("actorId", bout.first().toString())
                  .param("itemId", lantern.toString())
                  .param("lightAction", "LIGHT")
                  .param("lightFacing", "E")
                  .param("fuelItemId", oil.toString()))
          .andExpect(status().isSeeOther());
    }
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT quantity FROM inventory_item WHERE id = ?", Integer.class, oil))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT quantity, light_ends_at, light_facing FROM inventory_item WHERE id = ?",
                lantern))
        .containsEntry(
            "light_ends_at", commands.readClock(bout.campaign(), bout.dm()).gameSeconds() + 21600)
        .containsEntry("light_facing", "E")
        .containsEntry("quantity", 1L);
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT sum(quantity) FROM inventory_item
        WHERE ground_encounter_id = ? AND item_key = 'srd-5.1:lantern-bullseye' AND light_ends_at IS NULL
        """,
                Long.class,
                bout.id()))
        .isEqualTo(1L);

    long before = activeLightVersion(bout);
    advanceEnvironmentClock(bout, 359, ClockUnit.MINUTES);
    assertThat(activeLightVersion(bout)).isEqualTo(before);
    advanceEnvironmentClock(bout, 1, ClockUnit.MINUTES);
    assertThat(activeLightVersion(bout)).isEqualTo(before + 1);
    advanceEnvironmentClock(bout, 1, ClockUnit.MINUTES);
    assertThat(activeLightVersion(bout)).isEqualTo(before + 1);
  }

  private static MockMvc lightingMockMvc(
      org.springframework.context.ConfigurableApplicationContext running) {
    return org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(
            (org.springframework.web.context.WebApplicationContext) running)
        .apply(
            org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers
                .springSecurity())
        .build();
  }

  private long activeLightVersion(CombatFixture bout) {
    return jdbcTemplate.queryForObject(
        "SELECT light_version FROM scene WHERE campaign_id = ? AND active",
        Long.class,
        bout.campaign());
  }

  @Test
  void lightCastMakesTheCarrierVisibleAfterMovingBeyondItsOriginalRadius() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "light");
    var scene =
        play.saveScene(
            bout.campaign(),
            bout.dm(),
            combatCampaignEnvelope(bout.campaign(), bout.dm()),
            null,
            new com.github.sbadolankaur.rpg.campaign.application.CampaignPlay.SceneInput(
                "Unlit passage",
                null,
                com.github.sbadolankaur.rpg.campaign.persistence.PlayStore.Light.DARK));
    String scenePath =
        "/campaigns/" + bout.campaign() + "/scenes/" + scene.data().path("sceneId").asString();
    mockMvc
        .perform(action(scenePath + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    UUID wolf = addLairMonster(bout, "srd-5.1:wolf");
    UUID bandit = addLairMonster(bout, "srd-5.1:bandit");
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, wolf, "0,0");
    placeBattleToken(bout, bandit, "11,1");
    placeBattleToken(bout, bout.first(), "1,0");
    placeBattleToken(bout, bout.second(), "20,12");
    forceCombatDice(19, 16, 8, 2);
    submitBout(bout, "/start");

    try (var running = restartWithDice(new EncounterDice(), false, true)) {
      var configured =
          running.getBean(com.github.sbadolankaur.rpg.campaign.application.CampaignSettings.class);
      configured.decide(
          bout.campaign(),
          bout.dm(),
          combatCampaignEnvelope(bout.campaign(), bout.dm()),
          "lightingMode",
          "AUTOMATIC");
      var moves =
          running.getBean(com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.class);
      var combat = running.getBean(EncounterCommands.class);
      var first = mapMove(bout.first(), 7, 0);
      assertThat(
              combat
                  .mapPreview(bout.campaign(), bout.id(), bout.dm(), first)
                  .opportunityAttackers())
          .isEmpty();

      var spells =
          running.getBean(
              com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.class);
      spells.cast(
          bout.campaign(),
          bout.id(),
          bout.dm(),
          testEncounterEnvelope(bout),
          new com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.Cast(
              bout.first(),
              "srd-5.1:light",
              null,
              List.of(),
              null,
              Map.of(),
              Map.of(),
              null,
              null,
              List.of(),
              false,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              itemsLongsword(bout.left()),
              Map.of(),
              Map.of()));
      var pending =
          moves.move(bout.campaign(), bout.id(), bout.dm(), testEncounterEnvelope(bout), first);
      assertThat(pending.data().path("reaction").path("prompt").path("decider").asString())
          .isEqualTo(wolf.toString());
      combat.answer(
          bout.campaign(),
          UUID.fromString(pending.data().path("reactionWindowId").asString()),
          bout.dm(),
          testEncounterEnvelope(bout),
          new ReactionAnswer(AnswerKind.ANSWER, wolf, null, null));

      var encounters =
          running.getBean(com.github.sbadolankaur.rpg.encounter.application.Encounters.class);
      for (int i = 0; i < 4; i++) {
        encounters.endTurn(
            bout.campaign(),
            bout.id(),
            bout.dm(),
            testEncounterEnvelope(bout),
            actingCombatant(bout));
      }
      assertThat(actingCombatant(bout)).isEqualTo(bout.first());
      moves.move(
          bout.campaign(),
          bout.id(),
          bout.dm(),
          testEncounterEnvelope(bout),
          mapMove(bout.first(), 12, 0));
      assertThat(tokenPosition(bout.first())).containsExactly(12, 0);
      assertThat(
              combat
                  .mapPreview(bout.campaign(), bout.id(), bout.dm(), mapMove(bout.first(), 13, 0))
                  .opportunityAttackers())
          .extracting(
              com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.Token::combatantId)
          .containsExactly(bandit);

      long version = activeLightVersion(bout);
      advanceEnvironmentClock(bout, 60, ClockUnit.MINUTES);
      assertThat(activeLightVersion(bout)).isEqualTo(version + 1);
      assertThat(
              combat
                  .mapPreview(bout.campaign(), bout.id(), bout.dm(), mapMove(bout.first(), 13, 0))
                  .opportunityAttackers())
          .isEmpty();
      advanceEnvironmentClock(bout, 1, ClockUnit.MINUTES);
      assertThat(activeLightVersion(bout)).isEqualTo(version + 1);
    }
  }

  @Test
  void darknessOnAGroundedItemMovesWithThePickerAfterRestart() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "darkness");
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    UUID wolf = addLairMonster(bout, "srd-5.1:wolf");
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, wolf, "0,1");
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "1,0");
    forceCombatDice(19, 16, 3);
    submitBout(bout, "/start");
    UUID item = itemsLongsword(bout.left());
    mockMvc
        .perform(
            combatAction(bout.url() + "/object-uses", bout.id())
                .param("actorId", bout.first().toString())
                .param("itemId", item.toString())
                .param("groundAction", "DROP"))
        .andExpect(status().isSeeOther());

    try (var running = restartWithDice(new EncounterDice(), false, true)) {
      var configured =
          running.getBean(com.github.sbadolankaur.rpg.campaign.application.CampaignSettings.class);
      configured.decide(
          bout.campaign(),
          bout.dm(),
          combatCampaignEnvelope(bout.campaign(), bout.dm()),
          "lightingMode",
          "AUTOMATIC");
      var spells =
          running.getBean(
              com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.class);
      spells.cast(
          bout.campaign(),
          bout.id(),
          bout.dm(),
          testEncounterEnvelope(bout),
          new com.github.sbadolankaur.rpg.encounter.application.CombatSpellcasting.Cast(
              bout.first(),
              "srd-5.1:darkness",
              null,
              List.of(),
              null,
              Map.of(),
              Map.of(),
              null,
              null,
              List.of(),
              false,
              null,
              null,
              null,
              null,
              null,
              null,
              null,
              item,
              Map.of(),
              Map.of()));
      assertThat(
              running
                  .getBean(EncounterCommands.class)
                  .mapPreview(bout.campaign(), bout.id(), bout.dm(), mapMove(bout.first(), 2, 0))
                  .opportunityAttackers())
          .isEmpty();
    }
    assertThat(
            jdbcTemplate.queryForMap(
                "SELECT item_id, map_id, point_x FROM spell_light WHERE campaign_id = ?",
                bout.campaign()))
        .containsEntry("item_id", item)
        .containsEntry("point_x", null)
        .containsEntry("map_id", null);

    try (var running = restartWithDice(new EncounterDice(), false, true)) {
      var fighting =
          running.getBean(com.github.sbadolankaur.rpg.encounter.application.Encounters.class);
      fighting.endTurn(
          bout.campaign(), bout.id(), bout.dm(), testEncounterEnvelope(bout), bout.first());
      mockMvc
          .perform(
              combatAction(bout.url() + "/object-uses", bout.id())
                  .param("actorId", bout.second().toString())
                  .param("itemId", item.toString())
                  .param("groundAction", "PICK_UP"))
          .andExpect(status().isSeeOther());
      long before =
          jdbcTemplate.queryForObject(
              "SELECT light_version FROM scene WHERE campaign_id = ? AND active",
              Long.class,
              bout.campaign());
      var moves =
          running.getBean(com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.class);
      var moved =
          moves.move(
              bout.campaign(),
              bout.id(),
              bout.dm(),
              testEncounterEnvelope(bout),
              mapMove(bout.second(), 7, 0));
      assertThat(moved.data().path("outcome").asString()).isEqualTo("moved");
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT light_version FROM scene WHERE campaign_id = ? AND active",
                  Long.class,
                  bout.campaign()))
          .isGreaterThan(before);
      fighting.endTurn(
          bout.campaign(), bout.id(), bout.dm(), testEncounterEnvelope(bout), bout.second());
      fighting.endTurn(bout.campaign(), bout.id(), bout.dm(), testEncounterEnvelope(bout), wolf);
      assertThat(
              running
                  .getBean(EncounterCommands.class)
                  .mapPreview(bout.campaign(), bout.id(), bout.dm(), mapMove(bout.first(), 2, 0))
                  .opportunityAttackers())
          .extracting(
              com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.Token::combatantId)
          .containsExactly(wolf);
    }
  }

  private static com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.Move mapMove(
      UUID actor, int column, int row) {
    return new com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.Move(
        actor, new com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell(column, row));
  }

  private MockHttpServletRequestBuilder zoneCast(CombatFixture bout, String key) {
    return combatAction(bout.url() + "/spells", bout.id())
        .param("actorId", bout.first().toString())
        .param("spellKey", "srd-5.1:" + key);
  }

  private UUID itemsLongsword(UUID character) {
    return jdbcTemplate.queryForObject(
        "SELECT id FROM inventory_item WHERE player_character_id = ? AND item_key = 'srd-5.1:longsword'",
        UUID.class,
        character);
  }

  @Test
  void mappedDirectSpellsUseGridRangeAndRejectDmDistance() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "shocking-grasp");
    UUID adjacent = addLairMonster(bout, "srd-5.1:wolf");
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "2,0");
    placeBattleToken(bout, adjacent, "1,1");
    forceCombatDice(19, 12, 2, 1);
    submitBout(bout, "/start");

    String route = bout.url() + "/spells";
    mockMvc
        .perform(
            combatAction(route, bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:shocking-grasp")
                .param("targetIds", bout.second().toString())
                .param("targetDistanceFeet[" + bout.second() + "]", "5")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("targetDistanceFeet"));

    mockMvc
        .perform(
            combatAction(route, bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:shocking-grasp")
                .param("targetIds", bout.second().toString())
                .accept("application/problem+json"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("TARGET_OUT_OF_RANGE"));

    mockMvc
        .perform(
            combatAction(route, bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:shocking-grasp")
                .param("targetIds", adjacent.toString())
                .header("HX-Request", "true"))
        .andExpect(status().isOk());
  }

  @Test
  void mappedSpellPlacementChecksIntersectionsAndTheCastersFullEdge() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "burning-hands", "lightning-bolt", "thunderwave");
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "1,1");
    placeBattleToken(bout, bout.second(), "3,1");
    forceCombatDice(19, 12, 4, 4, 2);
    submitBout(bout, "/start");
    mockMvc
        .perform(mappedSpell(bout, "burning-hands"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("directionPoint"))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    mockMvc
        .perform(
            mappedSpell(bout, "burning-hands")
                .param("directionPoint[column]", "2")
                .param("directionPoint[row]", "1"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("directionPoint"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            mappedSpell(bout, "lightning-bolt")
                .param("directionPoint[column]", "31")
                .param("directionPoint[row]", "1"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("directionPoint"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            mappedSpell(bout, "thunderwave")
                .param("directionPoint[column]", "5")
                .param("directionPoint[row]", "1"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("directionPoint"));
    mockMvc
        .perform(mappedSpell(bout, "thunderwave"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("cubeCorner"))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    for (String corner : List.of("3,1", "2,2")) {
      mockMvc
          .perform(
              mappedSpell(bout, "thunderwave")
                  .param("cubeCorner[column]", corner.substring(0, 1))
                  .param("cubeCorner[row]", corner.substring(2)))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].field").value("cubeCorner"))
          .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    }
    assertThat(spentSpellSlots(bout.left(), 1)).isZero();
    var response =
        result(
            mockMvc
                .perform(
                    mappedSpell(bout, "thunderwave")
                        .param("cubeCorner[column]", "2")
                        .param("cubeCorner[row]", "1")
                        .accept("text/html")
                        .header("HX-Request", "true"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(response.path("areaCells")).hasSize(9);
    assertThat(response.path("spellSaves")).hasSize(1);
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
  }

  private MockHttpServletRequestBuilder mappedSpell(CombatFixture bout, String key) {
    return combatAction(bout.url() + "/spells", bout.id())
        .param("actorId", bout.first().toString())
        .param("spellKey", "srd-5.1:" + key)
        .param("targetPoint[column]", "2")
        .param("targetPoint[row]", "1")
        .accept("application/problem+json");
  }

  @Test
  void mappedLayOnHandsRequiresTouchBeforeSpendingThePool() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "paladin", 4, "lay-on-hands-pool", 0);
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "2,0");
    forceCombatDice(19, 12);
    submitBout(bout, "/start");

    mockMvc
        .perform(layOnHands(bout, bout.second(), 1).accept("application/problem+json"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("FEATURE_INPUT_INVALID"))
        .andExpect(jsonPath("$.details.field").value("targetId"));
    assertThat(layOnHandsUsed(bout)).isZero();
    mockMvc.perform(layOnHands(bout, bout.first(), 1)).andExpect(status().isSeeOther());
    assertThat(layOnHandsUsed(bout)).isOne();
  }

  @Test
  void mappedSneakAttackFindsAnAllyNextToTheTarget() throws Exception {
    var bout = combatFixture(false);
    stepEightClass(bout, "rogue", 3, null, 0);
    equipDaggers(bout.left(), false);
    UUID wolf = addLairMonster(bout, "srd-5.1:wolf");
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "1,1");
    placeBattleToken(bout, bout.second(), "2,2");
    placeBattleToken(bout, wolf, "2,1");
    forceCombatDice(18, 12, 6, 19, 2, 1, 3);
    submitBout(bout, "/start");

    mockMvc
        .perform(
            combatStrike(
                    bout.url(),
                    commands.newActionId(),
                    combatVersion(bout.id()),
                    bout.first(),
                    wolf,
                    "srd-5.1:dagger")
                .param("enemyNearTarget", "false")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("enemyNearTarget"));
    var hit =
        result(
            mockMvc
                .perform(
                    combatStrike(
                        bout.url(),
                        commands.newActionId(),
                        combatVersion(bout.id()),
                        bout.first(),
                        wolf,
                        "srd-5.1:dagger"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(hit.path("damage").path("piercing").asInt()).isEqualTo(8);
    assertThat(sneakAttackDice()).containsExactly(4);
  }

  @Test
  void mappedFlankingUsesAnAllyAcrossTheTargetsSpace() throws Exception {
    var bout = combatFixture(false);
    UUID wolf = addLairMonster(bout, "srd-5.1:wolf");
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "flanking",
        "ADVANTAGE");
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "1,1");
    placeBattleToken(bout, bout.second(), "3,1");
    placeBattleToken(bout, wolf, "2,1");
    forceCombatDice(18, 12, 6, 19, 19);
    submitBout(bout, "/start");

    var hit =
        result(
            mockMvc
                .perform(
                    combatStrike(
                        bout.url(),
                        commands.newActionId(),
                        combatVersion(bout.id()),
                        bout.first(),
                        wolf,
                        "unarmed"))
                .andExpect(status().isOk())
                .andReturn());
    assertThat(hit.path("rolls").get(0).path("mode").asString()).isEqualTo("ADVANTAGE");
  }

  @Test
  void mappedFallDescendsAcrossTurnsAndResumesAWindowAfterRestart() throws Exception {
    var bout = combatFixture(false);
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "5,5");
    placeBattleToken(bout, bout.second(), "8,8");
    forceCombatDice(19, 12);
    submitBout(bout, "/start");

    var opened = beginMappedFall(bout, 1500, 0);
    assertThat(opened.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("ON_FALL");
    var falling = decideCombatReaction(bout, opened, bout.first(), null).path("fall");
    assertThat(falling.path("state").asString()).isEqualTo("DESCENDING");
    assertThat(falling.path("remainingFeet").asInt()).isEqualTo(1000);
    UUID fall = UUID.fromString(falling.path("fallId").asString());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT cell_column FROM fall_event WHERE id = ?", Integer.class, fall))
        .isEqualTo(5);

    var atTurnEnd = endFixtureTurnForReaction(bout, bout.first());
    assertThat(atTurnEnd.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("ON_FALL");
    UUID window = UUID.fromString(atTurnEnd.path("reactionWindowId").asString());
    var envelope =
        new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
            commands.newActionId(), combatVersion(bout.id()));
    var pass = new ReactionAnswer(AnswerKind.ANSWER, bout.first(), null, null);
    try (var restarted = restartWithDice(new EncounterDice())) {
      var service = restarted.getBean(EncounterCommands.class);
      var descended = service.answer(bout.campaign(), window, bout.dm(), envelope, pass);
      assertThat(descended.data().path("fall").path("remainingFeet").asInt()).isEqualTo(500);
      assertThat(service.answer(bout.campaign(), window, bout.dm(), envelope, pass).data())
          .isEqualTo(descended.data());
    }

    endBoutTurn(bout, bout.second());
    var lastWindow = endFixtureTurnForReaction(bout, bout.first());
    var landed = decideCombatReaction(bout, lastWindow, bout.first(), null).path("fall");
    assertThat(landed.path("state").asString()).isEqualTo("LANDED");
    assertThat(landed.path("remainingFeet").asInt()).isZero();
    assertThat(landed.path("prone").asBoolean()).isFalse();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'FallResolved'",
                Long.class,
                bout.id()))
        .isOne();
  }

  @Test
  void mappedFallCanBeCancelledBeforeTheMoverTakesDamage() throws Exception {
    var bout = combatFixture(false);
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "5,5");
    placeBattleToken(bout, bout.second(), "8,8");
    forceCombatDice(19, 12);
    submitBout(bout, "/start");

    int hp = fighterHp(bout.left());
    var cancelled =
        decideCombatReaction(bout, beginMappedFall(bout, 40, null), bout.first(), "cancel-fall")
            .path("fall");
    assertThat(cancelled.path("state").asString()).isEqualTo("CANCELLED");
    assertThat(fighterHp(bout.left())).isEqualTo(hp);
    assertThat(tokenPosition(bout.first())).containsExactly(5, 5);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'FallResolved'",
                Long.class,
                bout.id()))
        .isZero();
  }

  @Test
  void mappedFallsApplyTheCurrentDescentSettingAtTheNextTurnEnd() throws Exception {
    var bout = combatFixture(false);
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "5,5");
    placeBattleToken(bout, bout.second(), "8,8");
    forceCombatDice(19, 12);
    submitBout(bout, "/start");
    var initial = decideCombatReaction(bout, beginMappedFall(bout, 800, 0), bout.first(), null);
    assertThat(initial.path("fall").path("remainingFeet").asInt()).isEqualTo(300);
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "fallDescentPerRound",
        "100");
    var descent =
        decideCombatReaction(
            bout, endFixtureTurnForReaction(bout, bout.first()), bout.first(), null);
    assertThat(descent.path("fall").path("remainingFeet").asInt()).isEqualTo(200);
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "fallDescentPerRound",
        "0");
    endBoutTurn(bout, bout.second());
    var landed =
        decideCombatReaction(
            bout, endFixtureTurnForReaction(bout, bout.first()), bout.first(), null);
    assertThat(landed.path("fall").path("state").asString()).isEqualTo("LANDED");
    var instant = decideCombatReaction(bout, beginMappedFall(bout, 1500, 0), bout.first(), null);
    assertThat(instant.path("fall").path("state").asString()).isEqualTo("LANDED");
  }

  @Test
  void oneFeatherFallReactionProtectsTwoCreaturesInTheSamePit() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 5, "feather-fall");
    var scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "srd-5.1:simple-pit"))
        .andExpect(status().isSeeOther());
    UUID pit =
        jdbcTemplate.queryForObject(
            "SELECT id FROM hazard_instance WHERE definition_key = 'srd-5.1:simple-pit'",
            UUID.class);
    assignBattleMap(bout, blankGrid(bout));
    placeBattleToken(bout, bout.first(), "5,5");
    placeBattleToken(bout, bout.second(), "8,8");
    forceCombatDice(19, 12);
    submitBout(bout, "/start");

    var opened =
        result(
            mockMvc
                .perform(
                    combatAction(bout.url() + "/hazard-triggers", bout.id())
                        .header("HX-Request", "true")
                        .param("hazardId", pit.toString())
                        .param("targetIds", bout.first().toString(), bout.second().toString()))
                .andExpect(status().isOk())
                .andReturn());
    var feather = decideCombatReaction(bout, opened, bout.first(), null);
    assertThat(feather.path("reaction").path("prompt").path("point").asString())
        .isEqualTo("ON_FALL");
    var first = decideCombatReaction(bout, feather, bout.first(), "srd-5.1:feather-fall/1");
    assertThat(first.path("reaction").path("prompt").path("followUp").asBoolean()).isTrue();
    var second = followUpCombatReaction(bout, first, bout.first(), bout.first().toString());
    var landing = followUpCombatReaction(bout, second, bout.first(), bout.second().toString());
    var resolved = decideCombatReaction(bout, landing, bout.second(), null);
    assertThat(resolved.path("hazard").path("fired").asBoolean()).isTrue();
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT (payload->>'damageDice')::int FROM combat_event
        WHERE encounter_id = ? AND type = 'FallResolved' ORDER BY seq
        """,
                Integer.class,
                bout.id()))
        .containsExactly(0, 0);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM fall_event WHERE encounter_id = ? AND state = 'LANDED'",
                Long.class,
                bout.id()))
        .isEqualTo(2L);
  }

  private tools.jackson.databind.JsonNode beginMappedFall(
      CombatFixture bout, int feet, Integer overrideDice) throws Exception {
    var form =
        combatAction(bout.url() + "/falls", bout.id())
            .header("HX-Request", "true")
            .param("targetId", bout.first().toString())
            .param("distanceFeet", Integer.toString(feet));
    if (overrideDice != null) form.param("overrideDice", overrideDice.toString());
    return result(mockMvc.perform(form).andExpect(status().isOk()).andReturn());
  }

  @Test
  void mappedHazardSquaresArePrivateAndDoNotFireInMilestoneA() throws Exception {
    var bout = combatFixture(false);
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    UUID map = blankGrid(bout);
    String route = scene + "/hazards";
    var placed =
        action(route, "combat-dm", bout.campaign(), bout.dm())
            .param("hazardKey", "srd-5.1:simple-pit")
            .param("mapId", map.toString())
            .param("triggerCells[column]", "1", "2")
            .param("triggerCells[row]", "0", "0");
    mockMvc.perform(placed).andExpect(status().isSeeOther());
    mockMvc.perform(placed).andExpect(status().isSeeOther());
    UUID hazard =
        jdbcTemplate.queryForObject(
            "SELECT id FROM hazard_instance WHERE map_id = ?", UUID.class, map);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT jsonb_array_length(trigger_cells) FROM hazard_instance WHERE id = ?",
                Integer.class,
                hazard))
        .isEqualTo(2);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT trigger_cells = area_cells FROM hazard_instance WHERE id = ?",
                Boolean.class,
                hazard))
        .isTrue();
    mockMvc
        .perform(get(scene).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("data-hazard-map")));
    mockMvc
        .perform(get("/campaigns/" + bout.campaign()).with(user("combat-one")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString(hazard.toString()))))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("data-hazard-map"))));
    UUID player =
        jdbcTemplate.queryForObject(
            "SELECT id FROM app_user WHERE username = 'combat-one'", UUID.class);
    assertThat(play.workspace(bout.campaign(), player).hazards()).isEmpty();
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT count(*) FROM campaign_event WHERE campaign_id = ? AND type = 'HazardPlaced'
          AND audience <> 'DM'
        """,
                Long.class,
                bout.campaign()))
        .isZero();
    assignBattleMap(bout, map);
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "5,5");
    forceCombatDice(19, 12);
    submitBout(bout, "/start");
    mockMvc.perform(mappedMove(bout, "3,0")).andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM hazard_trigger_log WHERE hazard_instance_id = ?",
                Long.class,
                hazard))
        .isZero();
  }

  @Test
  void hazardPlacementRejectsRepeatedSquaresInEitherList() throws Exception {
    var bout = combatFixture(false);
    String route = createSpellScene(bout) + "/hazards";
    UUID map = blankGrid(bout);
    for (String field : List.of("triggerCells", "areaCells")) {
      var request =
          action(route, "combat-dm", bout.campaign(), bout.dm())
              .param("hazardKey", "srd-5.1:simple-pit")
              .param("mapId", map.toString())
              .param(field + "[column]", "01", "1")
              .param(field + "[row]", "0", "0");
      if (field.equals("areaCells")) {
        request.param("triggerCells[column]", "0").param("triggerCells[row]", "0");
      }
      mockMvc
          .perform(request.accept("application/problem+json"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
          .andExpect(jsonPath("$.errors[0].field").value(field))
          .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    }
  }

  @Test
  void mappedHazardPlacementValidatesTheMapAndTriggerSquares() throws Exception {
    var bout = combatFixture(false);
    String route = createSpellScene(bout) + "/hazards";
    UUID map = blankGrid(bout);
    for (String field : List.of("originCell", "directionCell")) {
      mockMvc
          .perform(
              action(route, "combat-dm", bout.campaign(), bout.dm())
                  .param("hazardKey", "srd-5.1:simple-pit")
                  .param("mapId", map.toString())
                  .param("triggerCells[column]", "1")
                  .param("triggerCells[row]", "1")
                  .param(field + "[column]", "1")
                  .param(field + "[row]", "1")
                  .accept("application/problem+json"))
          .andExpect(status().isBadRequest())
          .andExpect(jsonPath("$.errors[0].field").value(field))
          .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    }
    mockMvc
        .perform(
            action(route, "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "srd-5.1:simple-pit")
                .param("triggerCells[column]", "0")
                .param("triggerCells[row]", "0")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("triggerCells"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            action(route, "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "srd-5.1:simple-pit")
                .param("mapId", map.toString())
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("triggerCells"))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    mockMvc
        .perform(
            action(route, "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "srd-5.1:simple-pit")
                .param("mapId", map.toString())
                .param("triggerCells[column]", "30")
                .param("triggerCells[row]", "0")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("triggerCells"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            action(route, "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "srd-5.1:simple-pit")
                .param("mapId", UUID.randomUUID().toString())
                .param("triggerCells[column]", "0")
                .param("triggerCells[row]", "0")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("mapId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
  }

  @Test
  void rollingSphereRollsInitiativeAndContactsOnlyNewOverlaps() throws Exception {
    var bout = combatFixture(false);
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    UUID map = blankGrid(bout);
    mockMvc
        .perform(spherePlacement(bout, scene, map, "0", "0", "5", "0"))
        .andExpect(status().isSeeOther());
    UUID trap =
        jdbcTemplate.queryForObject(
            "SELECT id FROM hazard_instance WHERE map_id = ?", UUID.class, map);
    assignBattleMap(bout, map);
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "3,1");
    forceCombatDice(19, 15);
    submitBout(bout, "/start");
    assertThat(actingCombatant(bout)).isEqualTo(bout.first());
    var playerPage = get("/campaigns/" + bout.campaign()).with(user("combat-one"));
    var trapMarker = org.hamcrest.Matchers.containsString("data-trap-map");
    mockMvc
        .perform(playerPage)
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.not(trapMarker)));
    UUID targetCharacter =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    int targetHp = fighterHp(targetCharacter);
    int initiative =
        jdbcTemplate.queryForObject(
            "SELECT initiative FROM combatant WHERE id = ?", Integer.class, bout.second());
    org.mockito.Mockito.reset(combatDice);
    forceCombatDice(initiative - 8, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1);

    mockMvc
        .perform(
            combatAction(bout.url() + "/hazard-triggers", bout.id())
                .param("hazardId", trap.toString()))
        .andExpect(status().isSeeOther());
    mockMvc.perform(playerPage).andExpect(status().isOk()).andExpect(content().string(trapMarker));
    jdbcTemplate.update(
        "UPDATE scene SET ambient_light = 'DARK' WHERE campaign_id = ? AND active",
        bout.campaign());
    mockMvc
        .perform(playerPage)
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.not(trapMarker)));
    jdbcTemplate.update(
        "UPDATE scene SET ambient_light = 'BRIGHT' WHERE campaign_id = ? AND active",
        bout.campaign());

    mockMvc
        .perform(get(bout.url()).with(user("combat-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Resolve initiative tie")))
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("Trap · Init " + initiative)));
    mockMvc
        .perform(
            combatAction(bout.url() + "/initiative-ties", bout.id())
                .param("order", bout.second().toString(), trap.toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(actingCombatant(bout)).isEqualTo(bout.second());

    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.second().toString()))
        .andExpect(status().isSeeOther());
    assertThat(actingCombatant(bout)).isEqualTo(bout.first());
    var progress =
        new tools.jackson.databind.json.JsonMapper()
            .readTree(
                jdbcTemplate.queryForObject(
                    "SELECT trap_progress::text FROM hazard_instance WHERE id = ?",
                    String.class,
                    trap));
    assertThat(progress.path("position").path("column").asInt()).isEqualTo(12);
    assertThat(progress.path("finished").asBoolean()).isFalse();
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT payload ->> 'targetId' FROM combat_event WHERE encounter_id = ? AND type = 'TrapContact'",
                String.class,
                bout.id()))
        .containsExactly(bout.second().toString());
    assertThat(fighterHp(targetCharacter)).isEqualTo(targetHp - 10);
    assertThat(conditionEffects(targetCharacter)).contains("srd-5.1:prone");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'DiceRolled' AND payload->>'purpose' = 'TrapInitiative'",
                Long.class,
                bout.id()))
        .isEqualTo(1L);

    mockMvc
        .perform(
            combatAction(bout.url() + "/trap-ends", bout.id()).param("hazardId", trap.toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT (trap_progress->>'finished')::boolean FROM hazard_instance WHERE id = ?",
                Boolean.class,
                trap))
        .isTrue();
  }

  @Test
  void rollingSphereTriggeredInASceneWaitsAndJoinsTheNextMappedEncounter() throws Exception {
    var bout = combatFixture(false);
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    UUID map = blankGrid(bout);
    mockMvc
        .perform(spherePlacement(bout, scene, map, "0", "0", "5", "0"))
        .andExpect(status().isSeeOther());
    UUID trap =
        jdbcTemplate.queryForObject(
            "SELECT id FROM hazard_instance WHERE map_id = ?", UUID.class, map);

    forceCombatDice(20, 19, 15);
    mockMvc
        .perform(
            action(scene + "/hazard-triggers", "combat-dm", bout.campaign(), bout.dm())
                .param("hazardId", trap.toString()))
        .andExpect(status().isSeeOther());
    assertThat(rollingSpherePosition(trap)).isZero();
    assertThat(actingCombatant(bout)).isNull();

    assignBattleMap(bout, map);
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "0,5");
    submitBout(bout, "/start");
    assertThat(rollingSpherePosition(trap)).isEqualTo(12);
    assertThat(actingCombatant(bout)).isEqualTo(bout.first());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT (trap_progress->>'initiative')::int FROM hazard_instance WHERE id = ?",
                Integer.class,
                trap))
        .isEqualTo(28);
  }

  @Test
  void rollingSphereStepAutomaticallyTriggersOnceAndResetClearsTheMovingEntry() throws Exception {
    var bout = combatFixture(false);
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    UUID map = blankGrid(bout);
    mockMvc
        .perform(spherePlacement(bout, scene, map, "10", "10", "11", "10"))
        .andExpect(status().isSeeOther());
    UUID trap =
        jdbcTemplate.queryForObject(
            "SELECT id FROM hazard_instance WHERE map_id = ?", UUID.class, map);
    assignBattleMap(bout, map);
    placeBattleToken(bout, bout.first(), "0,1");
    placeBattleToken(bout, bout.second(), "0,5");
    forceCombatDice(19, 15);
    submitBout(bout, "/start");

    var dice = org.mockito.Mockito.mock(EncounterDice.class);
    org.mockito.Mockito.when(dice.nextInt(20)).thenReturn(4);
    try (var running = restartWithDice(dice, true)) {
      var moved =
          running.getBean(com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.class);
      var reply =
          moved.move(
              bout.campaign(),
              bout.id(),
              bout.dm(),
              new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
                  commands.newActionId(), combatVersion(bout.id())),
              new com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.Move(
                  bout.first(), new com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell(1, 1)));
      assertThat(reply.data().path("movement").path("destination").path("column").asInt())
          .isEqualTo(1);
    }
    assertThat(rollingSpherePosition(trap)).isEqualTo(10);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM hazard_trigger_log WHERE hazard_instance_id = ?",
                Long.class,
                trap))
        .isEqualTo(1L);
    mockMvc
        .perform(
            combatAction(bout.url() + "/hazard-checks", bout.id())
                .param("hazardId", trap.toString())
                .param("operation", "RESET"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT state FROM hazard_instance WHERE id = ?", String.class, trap))
        .isEqualTo("DETECTED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT (trap_progress->>'finished')::boolean FROM hazard_instance WHERE id = ?",
                Boolean.class,
                trap))
        .isTrue();
  }

  private int rollingSpherePosition(UUID trap) {
    return jdbcTemplate.queryForObject(
        "SELECT (trap_progress #>> '{position,column}')::int FROM hazard_instance WHERE id = ?",
        Integer.class,
        trap);
  }

  @Test
  void rollingSpherePlacementRequiresAMapAndACompleteStraightTrack() throws Exception {
    var bout = combatFixture(false);
    String scene = createSpellScene(bout);
    UUID map = blankGrid(bout);
    mockMvc
        .perform(
            spherePlacement(bout, scene, null, "0", "0", "5", "0")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("mapId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            spherePlacement(bout, scene, map, "29", "0", "28", "0")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("originCell"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            spherePlacement(bout, scene, map, "0", "0", "2", "1")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("directionCell"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
  }

  private MockHttpServletRequestBuilder spherePlacement(
      CombatFixture bout, String scene, UUID map, String x, String y, String aimX, String aimY) {
    var form =
        action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm())
            .param("hazardKey", "srd-5.1:rolling-sphere")
            .param("originCell[column]", x)
            .param("originCell[row]", y)
            .param("directionCell[column]", aimX)
            .param("directionCell[row]", aimY)
            .param("triggerCells[column]", "1")
            .param("triggerCells[row]", "1");
    if (map != null) form.param("mapId", map.toString());
    return form;
  }

  @Test
  void mappedStepTriggersItsPitOnceAfterAColdReplayWithAutomationDisabled() throws Exception {
    var bout = combatFixture(false);
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    UUID map = blankGrid(bout);
    mockMvc
        .perform(
            action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "srd-5.1:simple-pit")
                .param("mapId", map.toString())
                .param("triggerCells[column]", "1", "2")
                .param("triggerCells[row]", "0", "0"))
        .andExpect(status().isSeeOther());
    UUID hazard =
        jdbcTemplate.queryForObject(
            "SELECT id FROM hazard_instance WHERE map_id = ?", UUID.class, map);
    assignBattleMap(bout, map);
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "5,5");
    forceCombatDice(19, 12, 4);
    submitBout(bout, "/start");

    var envelope =
        new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
            commands.newActionId(), combatVersion(bout.id()));
    var request =
        new com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.Move(
            bout.first(), new com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell(3, 0));
    int hpBefore = fighterHp(bout.left());
    UUID window;
    try (var running = restartWithDice(new EncounterDice(), true)) {
      var movement =
          running.getBean(com.github.sbadolankaur.rpg.encounter.application.MappedEncounters.class);
      var pending = movement.move(bout.campaign(), bout.id(), bout.dm(), envelope, request);
      assertThat(pending.data().path("reaction").path("prompt").path("point").asString())
          .isEqualTo("ON_FALL");
      window = UUID.fromString(pending.data().path("reactionWindowId").asString());
      assertThat(tokenPosition(bout.first())).containsExactly(0, 0);
    }
    mockMvc
        .perform(
            action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm())
                .param("hazardKey", "srd-5.1:simple-pit")
                .param("mapId", map.toString())
                .param("triggerCells[column]", "1")
                .param("triggerCells[row]", "0")
                .accept("application/problem+json"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REACTION_PENDING"));
    mockMvc
        .perform(
            action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm())
                .accept("application/problem+json"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REACTION_PENDING"));
    UUID session = play.workspace(bout.campaign(), bout.dm()).session().id();
    mockMvc
        .perform(
            action(
                    "/campaigns/" + bout.campaign() + "/sessions/" + session + "/end",
                    "combat-dm",
                    bout.campaign(),
                    bout.dm())
                .accept("application/problem+json"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("REACTION_PENDING"));
    // The feature decision is part of the recorded action, even if a restarted server defaults off.
    var answer =
        new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
            commands.newActionId(), combatVersion(bout.id()));
    var pass = new ReactionAnswer(AnswerKind.ANSWER, bout.first(), null, null);
    var landed = combatCommands.answer(bout.campaign(), window, bout.dm(), answer, pass);
    assertThat(landed.data().path("outcome").asString()).isEqualTo("interrupted");
    assertThat(landed.data().path("movement").path("costScaled").asInt()).isEqualTo(100);
    assertThat(tokenPosition(bout.first())).containsExactly(1, 0);
    assertThat(fighterHp(bout.left())).isEqualTo(hpBefore - 4);
    assertThat(combatCommands.answer(bout.campaign(), window, bout.dm(), answer, pass).data())
        .isEqualTo(landed.data());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM hazard_trigger_log WHERE hazard_instance_id = ?",
                Long.class,
                hazard))
        .isOne();
  }

  @Test
  void turnStartHazardsPauseEncounterStartAndTurnAdvanceAndReplayOnce() throws Exception {
    var bout = combatFixture(false);
    pinScenarioPack(bout, BundledPacksFixture.turnStartHazard());
    String scene = createSpellScene(bout);
    mockMvc
        .perform(action(scene + "/activations", "combat-dm", bout.campaign(), bout.dm()))
        .andExpect(status().isSeeOther());
    UUID map = blankGrid(bout);
    for (String cell : List.of("0", "5")) {
      mockMvc
          .perform(
              action(scene + "/hazards", "combat-dm", bout.campaign(), bout.dm())
                  .param("hazardKey", "srd-5.1:turn-start-pit")
                  .param("mapId", map.toString())
                  .param("areaCells[column]", cell)
                  .param("areaCells[row]", cell))
          .andExpect(status().isSeeOther());
    }
    assignBattleMap(bout, map);
    placeBattleToken(bout, bout.first(), "0,0");
    placeBattleToken(bout, bout.second(), "5,5");
    jdbcTemplate.update(
        """
        INSERT INTO queued_creature
          (id, campaign_id, monster_key, creature_count, vanishes, control_until, spell_key, created_at)
        VALUES (?, ?, 'srd-5.1:skeleton', 1, false, 0, 'srd-5.1:animate-dead', now())
        """,
        ServerIds.at(Instant.now()),
        bout.campaign());
    var initiative = org.mockito.Mockito.mock(EncounterDice.class);
    org.mockito.Mockito.when(initiative.nextInt(20)).thenReturn(18, 11, 4);
    int leftHp = fighterHp(bout.left());
    UUID right =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    int rightHp = fighterHp(right);
    UUID firstWindow;
    try (var running = restartWithDice(initiative, true)) {
      var pending =
          running
              .getBean(com.github.sbadolankaur.rpg.encounter.application.Encounters.class)
              .start(
                  bout.campaign(),
                  bout.id(),
                  bout.dm(),
                  testEncounterEnvelope(bout),
                  java.util.Set.of());
      assertThat(pending.data().path("reaction").path("prompt").path("point").asString())
          .isEqualTo("ON_FALL");
      firstWindow = UUID.fromString(pending.data().path("reactionWindowId").asString());
      assertThat(actingCombatant(bout)).isNull();
    }
    forceCombatDice(4, 3);
    var firstEnvelope = testEncounterEnvelope(bout);
    var firstPass = new ReactionAnswer(AnswerKind.ANSWER, bout.first(), null, null);
    var first =
        combatCommands.answer(bout.campaign(), firstWindow, bout.dm(), firstEnvelope, firstPass);
    assertThat(
            combatCommands
                .answer(bout.campaign(), firstWindow, bout.dm(), firstEnvelope, firstPass)
                .data())
        .isEqualTo(first.data());
    assertThat(actingCombatant(bout)).isEqualTo(bout.first());
    assertThat(fighterHp(bout.left())).isEqualTo(leftHp - 4);
    assertThat(fighterHp(right)).isEqualTo(rightHp);
    UUID summoned =
        jdbcTemplate.queryForObject(
            "SELECT id FROM combatant WHERE encounter_id = ? AND created", UUID.class, bout.id());
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT payload->>'combatantId' FROM combat_event WHERE encounter_id = ? AND type = 'DiceRolled' AND payload->>'purpose' = 'Initiative'",
                String.class,
                bout.id()))
        .containsExactlyInAnyOrder(
            bout.first().toString(), bout.second().toString(), summoned.toString());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM queued_creature WHERE campaign_id = ?",
                Long.class,
                bout.campaign()))
        .isZero();

    UUID nextWindow;
    try (var running = restartWithDice(new EncounterDice(), true)) {
      var pending =
          running
              .getBean(com.github.sbadolankaur.rpg.encounter.application.Encounters.class)
              .endTurn(
                  bout.campaign(), bout.id(), bout.dm(), testEncounterEnvelope(bout), bout.first());
      assertThat(pending.data().path("reaction").path("prompt").path("point").asString())
          .isEqualTo("ON_FALL");
      nextWindow = UUID.fromString(pending.data().path("reactionWindowId").asString());
      assertThat(actingCombatant(bout)).isEqualTo(bout.first());
    }
    combatCommands.answer(
        bout.campaign(),
        nextWindow,
        bout.dm(),
        testEncounterEnvelope(bout),
        new ReactionAnswer(AnswerKind.ANSWER, bout.second(), null, null));
    assertThat(actingCombatant(bout)).isEqualTo(bout.second());
    assertThat(fighterHp(right)).isEqualTo(rightHp - 3);
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM hazard_trigger_log", Long.class))
        .isEqualTo(2L);
  }

  private com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope
      testEncounterEnvelope(CombatFixture bout) {
    return new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
        commands.newActionId(), combatVersion(bout.id()));
  }

  private UUID actingCombatant(CombatFixture bout) {
    return jdbcTemplate.queryForObject(
        "SELECT acting_id FROM encounter WHERE id = ?", UUID.class, bout.id());
  }

  private UUID blankGrid(CombatFixture bout) throws Exception {
    var created =
        result(
            mockMvc
                .perform(
                    action(
                            "/campaigns/" + bout.campaign() + "/maps/blank-grids",
                            "combat-dm",
                            bout.campaign(),
                            bout.dm())
                        .param("encounterId", bout.id().toString())
                        .param("name", "Test grid")
                        .param("columns", "30")
                        .param("rows", "20"))
                .andExpect(status().isOk())
                .andExpect(view().name("fragments/battle-map :: map"))
                .andReturn());
    assertThat(created.path("state").asString()).isEqualTo("ready");
    return UUID.fromString(created.path("mapId").asString());
  }

  private void assignBattleMap(CombatFixture bout, UUID map) throws Exception {
    mockMvc
        .perform(
            combatAction(bout.url() + "/map-assignments", bout.id()).param("mapId", map.toString()))
        .andExpect(status().isOk())
        .andExpect(view().name("fragments/battle-map :: map"));
  }

  private void placeBattleToken(CombatFixture bout, UUID combatant, String square)
      throws Exception {
    mockMvc
        .perform(
            combatAction(bout.url() + "/placement/tokens", bout.id())
                .param("combatantId", combatant.toString())
                .param("cell", square))
        .andExpect(status().isOk())
        .andExpect(view().name("fragments/battle-map :: map"));
  }

  private MockHttpServletRequestBuilder mappedMove(CombatFixture bout, String destination) {
    return combatAction(bout.url() + "/moves", bout.id())
        .header("HX-Request", "true")
        .param("actorId", bout.first().toString())
        .param("destination", destination);
  }

  private List<Integer> tokenPosition(UUID combatant) {
    return jdbcTemplate.queryForObject(
        "SELECT cell_column, cell_row FROM combatant WHERE id = ?",
        (row, index) -> List.of(row.getInt(1), row.getInt(2)),
        combatant);
  }

  private void submitBout(CombatFixture bout, String route) throws Exception {
    mockMvc.perform(combatAction(bout.url() + route, bout.id())).andExpect(status().isSeeOther());
  }

  private CombatFixture combatFixture(boolean monsterPack) throws Exception {
    return combatFixture(monsterPack, false);
  }

  private CombatFixture combatFixture(boolean monsterPack, boolean inLair) throws Exception {
    UUID dm = characterAccount("combat-dm", true);
    UUID p1 = characterAccount("combat-one", false);
    UUID p2 = characterAccount("combat-two", false);
    UUID campaign = campaigns.create(dm, "Combat acceptance table").id();
    joinFixture(campaign, p1, p2);
    String base = "/campaigns/" + campaign;
    UUID left = createCombatFighter(base + "/characters", campaign, p1, "combat-one");
    UUID right = createCombatFighter(base + "/characters", campaign, p2, "combat-two");
    if (monsterPack) {
      var pack =
          packLoader.loadFolder(
              java.nio.file.Path.of("src/test/resources/content-fixtures/step7-combat"),
              java.util.List.of());
      contentPacks.seed(pack);
      jdbcTemplate.update(
          """
          INSERT INTO campaign_pack(campaign_id, pack_id, pack_key, position)
          SELECT ?, id, pack_key, 1 FROM content_pack WHERE hash = ?
          """,
          campaign,
          pack.hash());
    }
    play.start(campaign, dm, combatCampaignEnvelope(campaign, dm));
    String url =
        mockMvc
            .perform(
                action(base + "/encounters", "combat-dm", campaign, dm)
                    .param("name", "Acceptance combat")
                    .param("inLair", Boolean.toString(inLair)))
            .andExpect(status().isSeeOther())
            .andReturn()
            .getResponse()
            .getRedirectedUrl();
    UUID id = UUID.fromString(url.substring(url.lastIndexOf('/') + 1));
    for (UUID character : java.util.List.of(left, right)) {
      mockMvc
          .perform(combatAction(url + "/combatants", id).param("characterId", character.toString()))
          .andExpect(status().isSeeOther());
    }
    String entry = "SELECT id FROM combatant WHERE encounter_id = ? AND character_id = ?";
    return new CombatFixture(
        dm,
        campaign,
        url,
        id,
        left,
        jdbcTemplate.queryForObject(entry, UUID.class, id, left),
        jdbcTemplate.queryForObject(entry, UUID.class, id, right));
  }

  private record CombatFixture(
      UUID dm, UUID campaign, String url, UUID id, UUID left, UUID first, UUID second) {}

  private UUID createCombatFighter(String url, UUID campaign, UUID owner, String username)
      throws Exception {
    return createCombatFighter(url, campaign, owner, username, "srd-5.1:defense");
  }

  private UUID createCombatFighter(
      String url, UUID campaign, UUID owner, String username, String style) throws Exception {
    var response =
        mockMvc
            .perform(
                fighterForm(url, username, "review", style)
                    .param("actionId", commands.newActionId().toString())
                    .param(
                        "expectedVersion",
                        String.valueOf(commands.readClock(campaign, owner).version())))
            .andExpect(status().isSeeOther())
            .andReturn();
    String redirect = response.getResponse().getRedirectedUrl();
    return UUID.fromString(redirect.substring(redirect.lastIndexOf('/') + 1));
  }

  private com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope
      combatCampaignEnvelope(UUID campaign, UUID dm) {
    return new com.github.sbadolankaur.rpg.campaign.application.CampaignCommands.Envelope(
        commands.newActionId(), commands.readClock(campaign, dm).version());
  }

  private long combatVersion(UUID encounter) {
    return jdbcTemplate.queryForObject(
        "SELECT version FROM encounter WHERE id = ?", Long.class, encounter);
  }

  private MockHttpServletRequestBuilder combatAction(String url, UUID encounter) {
    return post(url)
        .with(user("combat-dm"))
        .with(csrf())
        .param("actionId", commands.newActionId().toString())
        .param("expectedVersion", String.valueOf(combatVersion(encounter)));
  }

  private MockHttpServletRequestBuilder combatCorrection(
      String url, UUID encounter, UUID target, int amount, String visibility, String reason) {
    return combatAction(url + "/overrides", encounter)
        .param("kind", "set-hit-points")
        .param("combatantId", target.toString())
        .param("amount", String.valueOf(amount))
        .param("reason", reason)
        .param("visibility", visibility)
        .accept("application/problem+json");
  }

  private MockHttpServletRequestBuilder combatStrike(
      String url, UUID id, long version, UUID actor, UUID target, String attack) {
    return post(url + "/attacks")
        .with(user("combat-dm"))
        .with(csrf())
        .header("HX-Request", "true")
        .param("actionId", id.toString())
        .param("expectedVersion", String.valueOf(version))
        .param("actorId", actor.toString())
        .param("targetId", target.toString())
        .param("attackKey", attack);
  }

  private MockHttpServletRequestBuilder fighterForm(String url, String name, String step) {
    return fighterForm(url, name, step, "srd-5.1:defense");
  }

  private MockHttpServletRequestBuilder fighterForm(
      String url, String name, String step, String style) {
    return post(url)
        .with(user(name))
        .with(csrf())
        .param("step", step)
        .param("speciesKey", "srd-5.1:human")
        .param("classKey", "srd-5.1:fighter")
        .param("fightingStyleKey", style)
        .param("abilityMethod", "STANDARD_ARRAY")
        .param("abilityScores", "14", "13", "15", "8", "12", "10")
        .param("skillChoices", "athletics", "perception")
        .param("languageChoices", "elvish")
        .param(
            "equipmentChoices",
            "srd-5.1:fighter-kit-0-0",
            "srd-5.1:fighter-kit-1-0",
            "srd-5.1:fighter-kit-2-0",
            "srd-5.1:fighter-kit-3-0")
        .param("name", "Mira");
  }

  private MockHttpServletRequestBuilder levelAction(
      String sheet, UUID campaign, UUID actor, int tier, String stage, boolean acknowledgeLoss) {
    var request =
        action(sheet + "/level-ups", "player-one", campaign, actor)
            .param("step", stage)
            .param("hitPointMethod", "average");
    if (tier == 3) request.param("subclassKey", "srd-5.1:champion");
    if (tier == 4)
      request
          .param("abilityImprovements[0].ability", "STR")
          .param("abilityImprovements[0].amount", "2");
    if (acknowledgeLoss) request.param("acknowledgeLoss", "true");
    return request;
  }

  @Test
  void anAmmunitionShotSpendsTheStackAndRecoversItOnlyOnceAfterBattle() throws Exception {
    var bout = combatFixture(false);
    UUID bow = UUID.randomUUID();
    UUID arrows = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:shortbow', 1, 'BOTH_HANDS')",
        bow,
        bout.left());
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:arrows', 1, NULL)", arrows, bout.left());
    forceCombatDice(18, 12, 5);
    submitBout(bout, "/start");
    String recovery = bout.url() + "/ammunition-recoveries";
    mockMvc
        .perform(
            action(recovery, "combat-dm", bout.campaign(), bout.dm())
                .param("characterId", bout.left().toString())
                .param("itemId", arrows.toString())
                .accept("application/problem+json"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ENCOUNTER_ACTIVE"));
    mockMvc
        .perform(
            combatAction(bout.url() + "/attacks", bout.id())
                .param("actorId", bout.first().toString())
                .param("targetId", bout.second().toString())
                .param("attackKey", "srd-5.1:shortbow")
                .param("distanceFeet", "20"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM inventory_item WHERE id = ?", Integer.class, arrows))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT payload->>'itemId' FROM combat_event WHERE type = 'AmmunitionSpent' AND encounter_id = ?",
                String.class,
                bout.id()))
        .isEqualTo(arrows.toString());
    submitBout(bout, "/end");
    long before = commands.readClock(bout.campaign(), bout.dm()).gameSeconds();

    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "ammunitionRecovery",
        "NONE");
    mockMvc
        .perform(
            action(recovery, "combat-dm", bout.campaign(), bout.dm())
                .param("characterId", bout.left().toString())
                .param("itemId", arrows.toString()))
        .andExpect(status().isUnprocessableContent());
    settings.decide(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        "ammunitionRecovery",
        "HALF");
    var form =
        action(recovery, "combat-dm", bout.campaign(), bout.dm())
            .param("characterId", bout.left().toString())
            .param("itemId", arrows.toString());
    mockMvc.perform(form).andExpect(status().isSeeOther());
    mockMvc.perform(form).andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT quantity FROM inventory_item WHERE id = ?", Integer.class, arrows))
        .isOne();
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(before + 60);
    mockMvc
        .perform(
            action(recovery, "combat-dm", bout.campaign(), bout.dm())
                .param("characterId", bout.left().toString())
                .param("itemId", arrows.toString()))
        .andExpect(status().isUnprocessableContent());
  }

  @Test
  void anAlchemistsFireFlaskBurnsAtTurnStartAndCanBeExtinguished() throws Exception {
    var bout = combatFixture(false);
    UUID flask = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:alchemists-fire-flask', 1, NULL)",
        flask,
        bout.left());
    forceCombatDice(18, 12, 17, 3, 15);
    submitBout(bout, "/start");
    String objects = bout.url() + "/object-uses";
    mockMvc
        .perform(
            combatAction(objects, bout.id())
                .param("actorId", bout.first().toString())
                .param("itemId", flask.toString())
                .param("targetId", bout.second().toString())
                .param("distanceFeet", "21")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("distanceFeet"));
    mockMvc
        .perform(
            combatAction(objects, bout.id())
                .param("actorId", bout.first().toString())
                .param("itemId", flask.toString())
                .param("targetId", bout.second().toString())
                .param("distanceFeet", "15"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM inventory_item WHERE id = ?", Integer.class, flask))
        .isZero();
    UUID victim =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    int before =
        jdbcTemplate.queryForObject(
            "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, victim);
    mockMvc
        .perform(
            combatAction(bout.url() + "/end-turn", bout.id())
                .param("actorId", bout.first().toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, victim))
        .isEqualTo(before - 3);
    mockMvc
        .perform(
            combatAction(objects, bout.id())
                .param("actorId", bout.second().toString())
                .param("extinguish", "true"))
        .andExpect(status().isSeeOther());
    assertThat(conditionEffects(victim)).doesNotContain("equipment:ongoing:");
  }

  @Test
  void identifyInASceneRevealsTheSelectedStackAndSpendsTheSlot() throws Exception {
    var bout = combatFixture(false);
    makeCaster(bout.left(), "wizard", 1, "identify");
    String scene = createSpellScene(bout) + "/spells";
    UUID bearer =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    UUID unknownRing = storeUnidentifiedRing(bearer);
    mockMvc
        .perform(sceneIdentify(bout, scene).accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("identifyItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    mockMvc
        .perform(
            action(scene, "combat-dm", bout.campaign(), bout.dm())
                .param("casterId", bout.left().toString())
                .param("spellKey", "srd-5.1:detect-magic")
                .param("identifyItemId", unknownRing.toString())
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("identifyItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    UUID otherCampaign = campaigns.create(bout.dm(), "Other campaign").id();
    UUID otherOwner = characterAccount("other-equipment-owner", false);
    joinFixture(otherCampaign, otherOwner);
    UUID otherCharacter =
        createCombatFighter(
            "/campaigns/" + otherCampaign + "/characters",
            otherCampaign,
            otherOwner,
            "other-equipment-owner");
    UUID otherRing = storeUnidentifiedRing(otherCharacter);
    mockMvc
        .perform(
            sceneIdentify(bout, scene)
                .param("identifyItemId", otherRing.toString())
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("identifyItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    assertThat(itemIdentified(otherRing)).isFalse();
    assertThat(spentSpellSlots(bout.left(), 1)).isZero();

    mockMvc
        .perform(sceneIdentify(bout, scene).param("identifyItemId", unknownRing.toString()))
        .andExpect(status().isSeeOther());
    assertThat(itemIdentified(unknownRing)).isTrue();
    assertThat(spentSpellSlots(bout.left(), 1)).isOne();
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(60);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign_event WHERE campaign_id = ? AND type = 'SceneSpellEvent' AND payload->>'eventType' = 'ItemIdentified'",
                Integer.class,
                bout.campaign()))
        .isOne();
    mockMvc
        .perform(
            sceneIdentify(bout, scene)
                .param("identifyItemId", unknownRing.toString())
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("identifyItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));

    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("spellKey", "srd-5.1:identify")
                .param("identifyItemId", unknownRing.toString())
                .accept("application/problem+json"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.code").value("CAST_TIME_TOO_LONG"));
  }

  @Test
  void onlyACompletedShortRestRevealsAStudyItem() throws Exception {
    var bout = combatFixture(false);
    String rests = "/campaigns/" + bout.campaign() + "/rests";
    UUID ring = storeUnidentifiedRing(bout.left());
    UUID anotherBearer =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    UUID anotherRing = storeUnidentifiedRing(anotherBearer);
    mockMvc
        .perform(
            studyRest(bout, rests + "/previews", ring, "long", "480")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("studyItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            studyRest(bout, rests, anotherRing, "short", "60").accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("studyItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            studyRest(bout, rests + "/previews", ring, "short", "40").param("interrupted", "true"))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.containsString(
                        "The interrupted rest will not identify the item")));
    mockMvc
        .perform(
            studyRest(bout, rests, ring, "short", "40")
                .param("interrupted", "true")
                .param("confirmWarnings", "true"))
        .andExpect(status().isOk());
    assertThat(itemIdentified(ring)).isFalse();
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(2_400);

    mockMvc
        .perform(studyRest(bout, rests + "/previews", ring, "short", "60"))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.containsString("Completing the rest identifies")));
    assertThat(itemIdentified(ring)).isFalse();
    var completed = studyRest(bout, rests, ring, "short", "60");
    mockMvc.perform(completed).andExpect(status().isOk());
    mockMvc.perform(completed).andExpect(status().isOk());
    assertThat(itemIdentified(ring)).isTrue();
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(6_000);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign_event WHERE campaign_id = ? AND type = 'ItemIdentified'",
                Integer.class,
                bout.campaign()))
        .isOne();
    mockMvc
        .perform(studyRest(bout, rests, ring, "short", "60").accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("studyItemId"))
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
  }

  private MockHttpServletRequestBuilder sceneIdentify(CombatFixture bout, String url) {
    return action(url, "combat-dm", bout.campaign(), bout.dm())
        .param("casterId", bout.left().toString())
        .param("spellKey", "srd-5.1:identify");
  }

  private MockHttpServletRequestBuilder studyRest(
      CombatFixture bout, String url, UUID item, String kind, String duration) {
    return action(url, "combat-dm", bout.campaign(), bout.dm())
        .param("kind", kind)
        .param("durationMinutes", duration)
        .param("participantIds", bout.left().toString())
        .param("studyItemId[" + bout.left() + "]", item.toString());
  }

  private UUID storeUnidentifiedRing(UUID character) {
    UUID ring = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO inventory_item (id, player_character_id, item_key, quantity, identified)
        VALUES (?, ?, 'srd-5.1:ring-of-protection', 1, FALSE)
        """,
        ring,
        character);
    return ring;
  }

  private boolean itemIdentified(UUID item) {
    return Boolean.TRUE.equals(
        jdbcTemplate.queryForObject(
            "SELECT identified FROM inventory_item WHERE id = ?", Boolean.class, item));
  }

  private UUID throwJavelinAtRustMonster(CombatFixture bout, int priorCorrosion) throws Exception {
    UUID rust = addLairMonster(bout, "srd-5.1:rust-monster");
    UUID javelin = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO inventory_item (id, player_character_id, item_key, quantity, equipment_slot, corrosion) VALUES (?, ?, 'srd-5.1:javelin', 1, 'MAIN_HAND', ?)",
        javelin,
        bout.left(),
        priorCorrosion);
    forceCombatDice(18, 12, 2, 15, 3);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/attacks", bout.id())
                .param("actorId", bout.first().toString())
                .param("targetId", rust.toString())
                .param("attackKey", "srd-5.1:javelin-thrown")
                .param("distanceFeet", "20"))
        .andExpect(status().isSeeOther());
    return javelin;
  }

  @Test
  void aThrownMetalWeaponThatHitsARustMonsterCorrodesWhereItLands() throws Exception {
    var bout = combatFixture(false);
    UUID javelin = throwJavelinAtRustMonster(bout, 0);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT ground_encounter_id FROM inventory_item WHERE id = ?", UUID.class, javelin))
        .isEqualTo(bout.id());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT corrosion FROM inventory_item WHERE id = ?", Integer.class, javelin))
        .isOne();
  }

  @Test
  void aThrownMetalWeaponAtItsCorrosionLimitIsDestroyedAndUndoGivesItBack() throws Exception {
    var bout = combatFixture(false);
    UUID javelin = throwJavelinAtRustMonster(bout, 4);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM inventory_item WHERE id = ?", Integer.class, javelin))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'ItemDestroyed'",
                Integer.class,
                bout.id()))
        .isOne();
    UUID latest =
        encounters.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50).reversible();
    mockMvc
        .perform(
            combatAction(bout.url() + "/overrides", bout.id())
                .param("kind", "undo-last")
                .param("entryId", latest.toString())
                .param("reason", "Rewind the thrown attack"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT player_character_id FROM inventory_item WHERE id = ?", UUID.class, javelin))
        .isEqualTo(bout.left());
  }

  @Test
  void aThrownWeaponLandsOnTheEncounterGroundAndUndoRestoresIt() throws Exception {
    var bout = combatFixture(false);
    UUID javelin = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:javelin', 1, 'MAIN_HAND')",
        javelin,
        bout.left());
    forceCombatDice(18, 12, 17, 3);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/attacks", bout.id())
                .param("actorId", bout.first().toString())
                .param("targetId", bout.second().toString())
                .param("attackKey", "srd-5.1:javelin-thrown")
                .param("distanceFeet", "20"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT ground_encounter_id FROM inventory_item WHERE id = ?", UUID.class, javelin))
        .isEqualTo(bout.id());
    UUID latest =
        encounters.view(bout.campaign(), bout.id(), bout.dm(), Long.MAX_VALUE, 50).reversible();
    mockMvc
        .perform(
            combatAction(bout.url() + "/overrides", bout.id())
                .param("kind", "undo-last")
                .param("entryId", latest.toString())
                .param("reason", "Rewind the thrown attack"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT equipment_slot FROM inventory_item WHERE id = ? AND player_character_id = ?",
                String.class,
                javelin,
                bout.left()))
        .isEqualTo("MAIN_HAND");
  }

  @Test
  void wandCastsMagicMissileWithoutSlotsAndDestroysItOnTheLastChargeRoll() throws Exception {
    var bout = combatFixture(false);
    UUID wand = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO inventory_item(id, player_character_id, item_key, quantity, equipment_slot, charges)
        VALUES (?, ?, 'srd-5.1:wand-of-magic-missiles', 1, 'MAIN_HAND', 3)
        """,
        wand,
        bout.left());
    forceCombatDice(18, 12, 1, 1, 1, 1, 1, 1);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("targetIds", bout.second().toString())
                .param("spellKey", "srd-5.1:magic-missile")
                .param("itemId", wand.toString())
                .param("slotLevel", "4"))
        .andExpect(status().isUnprocessableContent());
    mockMvc
        .perform(
            combatAction(bout.url() + "/spells", bout.id())
                .param("actorId", bout.first().toString())
                .param("targetIds", bout.second().toString())
                .param("spellKey", "srd-5.1:magic-missile")
                .param("itemId", wand.toString())
                .param("slotLevel", "3"))
        .andExpect(status().isSeeOther());
    assertThat(spentSpellSlots(bout.left(), 3)).isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM inventory_item WHERE id = ?", Integer.class, wand))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT payload->>'spent' FROM combat_event WHERE type = 'ItemChargeSpent' AND encounter_id = ?",
                String.class,
                bout.id()))
        .isEqualTo("3");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE encounter_id = ? AND type = 'DamageTaken'",
                Integer.class,
                bout.id()))
        .isEqualTo(5);
  }

  @Test
  void potionUseRequiresTheChosenStackAndSpendsOneUnitWithItsHealing() throws Exception {
    var bout = combatFixture(false);
    UUID potion = UUID.randomUUID();
    jdbcTemplate.update("UPDATE player_character SET hp_current = 1 WHERE id = ?", bout.left());
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:potion-of-healing', 2, NULL)",
        potion,
        bout.left());
    forceCombatDice(18, 12, 2, 3);
    submitBout(bout, "/start");
    String use = bout.url() + "/object-uses";
    mockMvc
        .perform(
            combatAction(use, bout.id())
                .param("actorId", bout.first().toString())
                .param("itemKey", "srd-5.1:potion-of-healing")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("itemId"))
        .andExpect(jsonPath("$.errors[0].code").value("REQUIRED"));
    mockMvc
        .perform(
            combatAction(use, bout.id())
                .param("actorId", bout.first().toString())
                .param("itemKey", "srd-5.1:rope")
                .param("itemId", potion.toString())
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].code").value("INCORRECT"));
    mockMvc
        .perform(
            combatAction(use, bout.id())
                .param("actorId", bout.first().toString())
                .param("itemId", potion.toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT quantity FROM inventory_item WHERE id = ?", Integer.class, potion))
        .isOne();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT hp_current FROM player_character WHERE id = ?", Integer.class, bout.left()))
        .isEqualTo(8);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM combat_event WHERE type = 'ItemConsumed' AND encounter_id = ?",
                Integer.class,
                bout.id()))
        .isOne();
  }

  @Test
  void donningHeavyArmorAdvancesCampaignTimeAndCannotBeChangedDuringCombat() throws Exception {
    var bout = combatFixture(false);
    UUID armor = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO inventory_item VALUES (?, ?, 'srd-5.1:plate', 1, NULL)", armor, bout.left());
    String sheet = "/campaigns/" + bout.campaign() + "/characters/" + bout.left() + "/edits";
    mockMvc
        .perform(
            action(sheet, "combat-dm", bout.campaign(), bout.dm())
                .param("section", "inventory")
                .param("equipment", armor + "=ARMOR"))
        .andExpect(status().isSeeOther());
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(600);
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            action(sheet, "combat-dm", bout.campaign(), bout.dm())
                .param("section", "inventory")
                .accept("application/problem+json"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("ENCOUNTER_ACTIVE"));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT equipment_slot FROM inventory_item WHERE id = ?", String.class, armor))
        .isEqualTo("ARMOR");
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isEqualTo(600);
  }

  @Test
  void shieldEquipInCombatSpendsAnActionAndKeepsTheOtherHandFree() throws Exception {
    var bout = combatFixture(false);
    UUID shield = inventory(bout.left(), "srd-5.1:shield");
    forceCombatDice(18, 12);
    submitBout(bout, "/start");
    mockMvc
        .perform(
            combatAction(bout.url() + "/object-uses", bout.id())
                .param("actorId", bout.first().toString())
                .param("itemId", shield.toString())
                .param("equipmentSlot", "OFF_HAND"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT equipment_slot FROM inventory_item WHERE id = ?", String.class, shield))
        .isEqualTo("OFF_HAND");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT (budget->>'actions')::integer FROM encounter WHERE id = ?",
                Integer.class,
                bout.id()))
        .isZero();
  }

  @Test
  void anEquippedRingAndCloakStackButASecondCopyDoesNot() throws Exception {
    var bout = combatFixture(false);
    String path = "/campaigns/" + bout.campaign() + "/characters/" + bout.left();
    var baseline =
        (com.github.sbadolankaur.rpg.character.application.CharacterSheets.View)
            mockMvc
                .perform(get(path).with(user("combat-one")))
                .andExpect(status().isOk())
                .andReturn()
                .getModelAndView()
                .getModel()
                .get("sheet");
    var definitions =
        Map.of(
            "RING_1",
            "ring-of-protection",
            "RING_2",
            "ring-of-protection",
            "CLOAK",
            "cloak-of-protection");
    for (var placement : definitions.entrySet())
      jdbcTemplate.update(
          """
          INSERT INTO inventory_item(id, player_character_id, item_key, quantity, equipment_slot,
                                     identified, attuned_to)
          VALUES (?, ?, ?, 1, ?, FALSE, ?)
          """,
          UUID.randomUUID(),
          bout.left(),
          "srd-5.1:" + placement.getValue(),
          placement.getKey(),
          bout.left());
    var response =
        mockMvc
            .perform(get(path).with(user("combat-one")))
            .andExpect(status().isOk())
            .andExpect(
                content()
                    .string(
                        org.hamcrest.Matchers.not(
                            org.hamcrest.Matchers.containsString("Ring of Protection"))))
            .andReturn();
    var sheet =
        (com.github.sbadolankaur.rpg.character.application.CharacterSheets.View)
            response.getModelAndView().getModel().get("sheet");
    assertThat(sheet.armorClass()).isEqualTo(baseline.armorClass() + 2);
    for (var ability : com.github.sbadolankaur.rpg.engine.kernel.Ability.values())
      assertThat(sheet.abilities().get(ability).save())
          .isEqualTo(baseline.abilities().get(ability).save() + 2);
  }

  @Test
  void wandCastsInASceneAndRecoversChargesAtTheNextDawn() throws Exception {
    var bout = combatFixture(false);
    String scene = createSpellScene(bout);
    UUID wand = UUID.randomUUID();
    UUID target =
        jdbcTemplate.queryForObject(
            "SELECT character_id FROM combatant WHERE id = ?", UUID.class, bout.second());
    jdbcTemplate.update(
        """
        INSERT INTO inventory_item(id, player_character_id, item_key, quantity, equipment_slot, charges)
        VALUES (?, ?, 'srd-5.1:wand-of-magic-missiles', 1, 'MAIN_HAND', 2)
        """,
        wand,
        bout.left());
    forceCombatDice(1, 1, 1, 4);
    mockMvc
        .perform(
            action(scene + "/spells", "combat-dm", bout.campaign(), bout.dm())
                .param("casterId", bout.left().toString())
                .param("targetIds", target.toString())
                .param("spellKey", "srd-5.1:magic-missile")
                .param("itemId", wand.toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT charges FROM inventory_item WHERE id = ?", Integer.class, wand))
        .isOne();
    assertThat(commands.readClock(bout.campaign(), bout.dm()).gameSeconds()).isZero();
    play.advance(
        bout.campaign(),
        bout.dm(),
        combatCampaignEnvelope(bout.campaign(), bout.dm()),
        24,
        ClockUnit.HOURS);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT charges FROM inventory_item WHERE id = ?", Integer.class, wand))
        .isEqualTo(6);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign_event WHERE campaign_id = ? AND type = 'ItemChargesRestored'",
                Integer.class,
                bout.campaign()))
        .isOne();
    assertThat(spentSpellSlots(bout.left(), 1)).isZero();
  }

  @Test
  void flameTongueUsesABonusActionAddsFireDiceAndGoesOutWhenStowed() throws Exception {
    var bout = combatFixture(false);
    UUID sword = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO inventory_item(id, player_character_id, item_key, quantity, equipment_slot, attuned_to)
        VALUES (?, ?, 'srd-5.1:flame-tongue', 1, 'MAIN_HAND', ?)
        """,
        sword,
        bout.left(),
        bout.left());
    forceCombatDice(18, 12, 17, 4, 3, 4);
    submitBout(bout, "/start");
    String objects = bout.url() + "/object-uses";
    mockMvc
        .perform(
            combatAction(objects, bout.id())
                .param("actorId", bout.first().toString())
                .param("itemId", sword.toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT lit FROM inventory_item WHERE id = ?", Boolean.class, sword))
        .isTrue();
    mockMvc
        .perform(
            combatAction(bout.url() + "/attacks", bout.id())
                .param("actorId", bout.first().toString())
                .param("targetId", bout.second().toString())
                .param("attackKey", "srd-5.1:flame-tongue"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                """
        SELECT (payload->'damage'->>'fire')::integer FROM combat_event
        WHERE encounter_id = ? AND type = 'DamageTaken'
        """,
                Integer.class,
                bout.id()))
        .isEqualTo(7);
    mockMvc
        .perform(
            combatAction(objects, bout.id())
                .param("actorId", bout.first().toString())
                .param("itemId", sword.toString())
                .param("equipmentSlot", "CARRIED"))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT lit FROM inventory_item WHERE id = ?", Boolean.class, sword))
        .isFalse();
  }

  @Test
  void itemReferenceSearchShowsCampaignItemsToTheDmOnly() throws Exception {
    UUID dm = characterAccount("reference-items-dm", true);
    UUID player = characterAccount("reference-items-player", false);
    UUID campaign = campaigns.create(dm, "Equipment reference").id();
    joinFixture(campaign, player);
    String items = "/campaigns/" + campaign + "/rules/items";
    mockMvc
        .perform(get(items).param("q", " FLAIL ").with(user("reference-items-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Flail")))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Longsword"))));
    mockMvc
        .perform(get(items).param("q", "no such item").with(user("reference-items-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("No items found.")));
    mockMvc
        .perform(get(items).param("q", "Flail").with(user("reference-items-player")))
        .andExpect(status().isForbidden());
  }

  @Test
  void onlyTheDmCanOverrideAWornSlotAndTheNoteSurvivesLaterEdits() throws Exception {
    UUID dm = characterAccount("slot-dm", true);
    UUID owner = characterAccount("slot-owner", false);
    UUID campaign = campaigns.create(dm, "Worn-slot table").id();
    joinFixture(campaign, owner);
    String collection = "/campaigns/" + campaign + "/characters";
    UUID character = createCombatFighter(collection, campaign, owner, "slot-owner");
    String edits = collection + "/" + character + "/edits";
    UUID first = storeUnidentifiedRing(character);
    UUID second = storeUnidentifiedRing(character);
    UUID third = storeUnidentifiedRing(character);
    String[] rings = {first + "=RING_1", second + "=RING_2", third + "=RING_2"};
    mockMvc
        .perform(
            action(edits, "slot-owner", campaign, owner)
                .param("section", "inventory")
                .param("equipment", rings)
                .param("slotOverrideNote", "The third ring is allowed"))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            action(edits, "slot-dm", campaign, dm)
                .param("section", "inventory")
                .param("equipment", rings))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(
            action(edits, "slot-dm", campaign, dm)
                .param("section", "inventory")
                .param("equipment", rings)
                .param("slotOverrideNote", "The third ring is allowed"))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(
            action(edits, "slot-owner", campaign, owner)
                .param("section", "inventory")
                .param("equipment", rings))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT slot_override_note FROM inventory_item WHERE player_character_id = ? AND equipment_slot = 'RING_2'",
                String.class,
                character))
        .containsExactlyInAnyOrder(null, "The third ring is allowed");
  }

  @Test
  void unidentifiedItemsStayHiddenFromPlayersUntilTheDmIdentifiesThem() throws Exception {
    UUID dm = characterAccount("equip-dm", true);
    UUID owner = characterAccount("equip-player", false);
    UUID campaign = campaigns.create(dm, "Equipment table").id();
    joinFixture(campaign, owner);
    var created =
        mockMvc
            .perform(
                action("/campaigns/" + campaign + "/characters", "equip-player", campaign, owner)
                    .param("step", "review")
                    .param("speciesKey", "srd-5.1:human")
                    .param("classKey", "srd-5.1:fighter")
                    .param("fightingStyleKey", "srd-5.1:two-weapon-fighting")
                    .param("abilityMethod", "STANDARD_ARRAY")
                    .param("abilityScores", "12", "14", "15", "8", "13", "10")
                    .param("skillChoices", "athletics", "perception")
                    .param("languageChoices", "elvish")
                    .param("equipmentChoices", "srd-5.1:starting-gold")
                    .param("name", "Mira"))
            .andExpect(status().isSeeOther())
            .andReturn();
    String sheet = created.getResponse().getRedirectedUrl();
    UUID character = jdbcTemplate.queryForObject("SELECT id FROM player_character", UUID.class);
    UUID ring = UUID.randomUUID();
    UUID secondRing = UUID.randomUUID();
    for (UUID id : java.util.List.of(ring, secondRing)) {
      jdbcTemplate.update(
          """
          INSERT INTO inventory_item(id, player_character_id, item_key, quantity, identified)
          VALUES (?, ?, 'srd-5.1:ring-of-protection', 1, FALSE)
          """,
          id,
          character);
    }
    String edits = sheet + "/edits";
    var purse =
        jdbcTemplate.queryForMap(
            "SELECT gold, silver, electrum, copper, platinum FROM player_character WHERE id = ?",
            character);

    mockMvc
        .perform(get(sheet).with(user("equip-dm")))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Ring of Protection")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Identify item")));
    mockMvc
        .perform(get(sheet).with(user("equip-player")))
        .andExpect(status().isOk())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString(purse.get("gold") + " gp")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Pay cost")))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Identify item"))))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Attune (1 hour)"))))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Ring of Protection"))))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("ring-of-protection"))));

    mockMvc
        .perform(
            action(edits, "equip-player", campaign, owner)
                .param("section", "attune")
                .param("itemId", ring.toString()))
        .andExpect(status().isSeeOther());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT attuned_to FROM inventory_item WHERE id = ?", UUID.class, ring))
        .isEqualTo(character);
    mockMvc
        .perform(
            action(edits, "equip-player", campaign, owner)
                .param("section", "attune")
                .param("itemId", secondRing.toString())
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest());

    mockMvc
        .perform(
            action(edits, "equip-player", campaign, owner)
                .param("section", "identify")
                .param("itemId", ring.toString())
                .accept("application/problem+json"))
        .andExpect(status().isForbidden());
    mockMvc
        .perform(
            action(edits, "equip-dm", campaign, dm)
                .param("section", "identify")
                .param("itemId", ring.toString()))
        .andExpect(status().isSeeOther());
    mockMvc
        .perform(get(sheet).with(user("equip-player")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Ring of Protection")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("End attunement")));

    mockMvc
        .perform(
            action(edits, "equip-player", campaign, owner)
                .param("section", "study")
                .param("itemId", secondRing.toString()))
        .andExpect(status().isBadRequest());
    assertThat(itemIdentified(secondRing)).isFalse();

    String total =
        "SELECT copper + silver * 10 + electrum * 50 + gold * 100 + platinum * 1000"
            + " FROM player_character";
    long before = jdbcTemplate.queryForObject(total, Long.class);
    mockMvc
        .perform(
            action(edits, "equip-player", campaign, owner)
                .param("section", "pay")
                .param("cost", "150"))
        .andExpect(status().isSeeOther());
    assertThat(jdbcTemplate.queryForObject(total, Long.class)).isEqualTo(before - 150);
    mockMvc
        .perform(
            action(edits, "equip-player", campaign, owner)
                .param("section", "pay")
                .param("cost", "2000000000")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest());
    assertThat(jdbcTemplate.queryForObject(total, Long.class)).isEqualTo(before - 150);
  }

  @Test
  void everyBundledClassCompletesTheEquipmentStepWithItsRealStartingKit() throws Exception {
    UUID dm = characterAccount("kit-dm", true);
    UUID owner = characterAccount("kit-player", false);
    UUID campaign = campaigns.create(dm, "Kit table").id();
    joinFixture(campaign, owner);
    String collection = "/campaigns/" + campaign + "/characters";
    var skills =
        java.util.Map.of(
            "rogue", new String[] {"athletics", "perception", "stealth", "investigation"},
            "bard", new String[] {"athletics", "perception", "performance"},
            "paladin", new String[] {"athletics", "religion"},
            "wizard", new String[] {"arcana", "history"});
    for (var entry : skills.entrySet()) {
      String className = entry.getKey();
      String kit = "srd-5.1:" + className + "-kit-";
      // The page offers no choice for the fixed group, so the kit is the three real choices.
      // A client that still sends the fixed group's only option is accepted as well.
      for (boolean sendsFixedGroup : new boolean[] {false, true}) {
        var request =
            classForm(collection, "kit-player", "equipment", className, entry.getValue())
                .param("equipmentChoices", kit + "0-0", kit + "1-0", kit + "2-0");
        if (sendsFixedGroup) request.param("equipmentChoices", kit + "3-0");
        mockMvc
            .perform(request)
            .andExpect(status().isOk())
            .andExpect(content().string(org.hamcrest.Matchers.containsString("Review character")));
      }
      mockMvc
          .perform(classForm(collection, "kit-player", "background", className, entry.getValue()))
          .andExpect(status().isOk())
          .andExpect(
              content()
                  .string(
                      org.hamcrest.Matchers.allOf(
                          org.hamcrest.Matchers.containsString("Included with your class"),
                          org.hamcrest.Matchers.not(
                              org.hamcrest.Matchers.containsString("value=\"" + kit + "3-0\"")))));
    }
  }

  @Test
  void aWrongChoiceBringsTheSameStepBackWithTheReasonAndTheOtherChoices() throws Exception {
    UUID dm = characterAccount("retry-dm", true);
    UUID owner = characterAccount("retry-player", false);
    UUID campaign = campaigns.create(dm, "Retry table").id();
    joinFixture(campaign, owner);
    String collection = "/campaigns/" + campaign + "/characters";

    // One class skill where the Fighter needs two: the same step returns, nothing is lost.
    mockMvc
        .perform(
            classForm(collection, "retry-player", "background", "fighter", "athletics")
                .param("fightingStyleKey", "srd-5.1:defense")
                .accept(org.springframework.http.MediaType.TEXT_HTML))
        .andExpect(status().isUnprocessableContent())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("Step 4 of 6: Background and skills"),
                        org.hamcrest.Matchers.containsString("Choose exactly 2 class skills."),
                        org.hamcrest.Matchers.matchesPattern(
                            "(?s).*<input[^>]*value=\"athletics\"[^>]*checked[^>]*>.*"))));

    // A client that asks for a problem document still gets the 400 it always did.
    mockMvc
        .perform(
            classForm(collection, "retry-player", "background", "fighter", "athletics")
                .param("fightingStyleKey", "srd-5.1:defense")
                .accept("application/problem+json"))
        .andExpect(status().isBadRequest());

    // Back returns to the previous step with the scores already entered.
    mockMvc
        .perform(
            fighterForm(collection, "retry-player", "background")
                .param("back", "true")
                .accept(org.springframework.http.MediaType.TEXT_HTML))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("Step 3 of 6: Abilities"),
                        org.hamcrest.Matchers.containsString("value=\"14\""))));

    // A fighting style left over from an earlier class pick does not block a class without one.
    mockMvc
        .perform(
            classForm(collection, "retry-player", "abilities", "bard", "athletics")
                .param("fightingStyleKey", "srd-5.1:archery")
                .accept(org.springframework.http.MediaType.TEXT_HTML))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Step 4 of 6")));

    // A missing name is reported on the review step, not as a dead end.
    mockMvc
        .perform(
            action(collection, "retry-player", campaign, owner)
                .param("step", "review")
                .param("speciesKey", "srd-5.1:human")
                .param("classKey", "srd-5.1:fighter")
                .param("fightingStyleKey", "srd-5.1:defense")
                .param("abilityMethod", "STANDARD_ARRAY")
                .param("abilityScores", "14", "13", "15", "8", "12", "10")
                .param("skillChoices", "athletics", "perception")
                .param("languageChoices", "elvish")
                .param("equipmentChoices", "srd-5.1:starting-gold")
                .param("name", " ")
                .accept(org.springframework.http.MediaType.TEXT_HTML))
        .andExpect(status().isUnprocessableContent())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("Step 6 of 6: Review"),
                        org.hamcrest.Matchers.containsString("Enter a name for your character."))));
  }

  private MockHttpServletRequestBuilder classForm(
      String url, String name, String step, String className, String... skills) {
    var request =
        post(url)
            .with(user(name))
            .with(csrf())
            .param("step", step)
            .param("speciesKey", "srd-5.1:human")
            .param("classKey", "srd-5.1:" + className)
            .param("abilityMethod", "STANDARD_ARRAY")
            .param("abilityScores", "14", "13", "15", "8", "12", "10")
            .param("skillChoices", skills)
            .param("languageChoices", "elvish");
    if ("rogue".equals(className)) request.param("expertiseChoices", "athletics", "thieves_tools");
    return request;
  }

  private MockHttpServletRequestBuilder action(
      String url, String username, UUID campaign, UUID actor) {
    return post(url)
        .with(user(username))
        .with(csrf())
        .param("actionId", commands.newActionId().toString())
        .param("expectedVersion", String.valueOf(commands.readClock(campaign, actor).version()));
  }

  private UUID characterAccount(String username, boolean admin) {
    UUID id = ServerIds.at(Instant.now());
    jdbcTemplate.update(
        "INSERT INTO app_user VALUES (?, ?, ?, ?, ?, CURRENT_TIMESTAMP)",
        id,
        username,
        "test-fixture-hash",
        username,
        admin);
    return id;
  }

  private void joinFixture(UUID campaign, UUID... players) {
    for (UUID player : players) {
      jdbcTemplate.update(
          "INSERT INTO campaign_member VALUES (?, ?, 'PLAYER', CURRENT_TIMESTAMP)",
          campaign,
          player);
    }
  }

  private UUID inventory(UUID actor, String key) {
    return jdbcTemplate.queryForObject(
        "SELECT id FROM inventory_item WHERE player_character_id = ? AND item_key = ?",
        UUID.class,
        actor,
        key);
  }

  @Test
  void applicationStartupSeedsFighterContentAndRejectsChangesUnderTheSameVersion()
      throws Exception {
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM content_pack WHERE pack_key = 'srd-5.1' AND version = '0.14.1'",
                Integer.class))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForList(
                """
                SELECT d.key FROM content_definition d JOIN content_pack p ON p.id = d.pack_id
                WHERE d.kind = 'class' AND p.pack_key = 'srd-5.1' AND p.version = '0.14.1'
                """,
                String.class))
        .containsExactlyInAnyOrder(
            "srd-5.1:bard",
            "srd-5.1:cleric",
            "srd-5.1:druid",
            "srd-5.1:fighter",
            "srd-5.1:paladin",
            "srd-5.1:ranger",
            "srd-5.1:rogue",
            "srd-5.1:sorcerer",
            "srd-5.1:warlock",
            "srd-5.1:wizard");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT version FROM content_pack WHERE pack_key = 'srd-5.1' AND version = '0.14.1'",
                String.class))
        .isEqualTo("0.14.1");
    String manifest =
        jdbcTemplate.queryForObject(
            "SELECT manifest::text FROM content_pack WHERE pack_key = 'srd-5.1' AND version = '0.14.1'",
            String.class);
    String notice = contentPacks.notice();
    var changed =
        new ContentPack(
            "srd-5.1",
            "0.14.1",
            "sha256:" + "1".repeat(64),
            "srd-5.1",
            "CC-BY-4.0",
            manifest,
            notice,
            java.util.List.of(),
            java.util.List.of(),
            java.util.List.of());
    assertThatThrownBy(() -> contentPacks.seed(changed))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("differs from the installed hash");
    mockMvc.perform(get("/help")).andExpect(status().is3xxRedirection());
    mockMvc
        .perform(get("/help").with(user("owner")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.containsString("Creative Commons Attribution 4.0")));
  }

  @Test
  void campaignCreationAddsDmAndClockAndReplaysOnlyForTheIssuingSession() throws Exception {
    registerAndReadHash("owner");
    var session = new MockHttpSession();
    var form =
        mockMvc
            .perform(get("/campaigns").with(user("owner")).session(session))
            .andExpect(status().isOk())
            .andReturn();
    UUID token = (UUID) form.getModelAndView().getModel().get("formToken");

    var create =
        mockMvc
            .perform(
                post("/campaigns")
                    .with(csrf())
                    .with(user("owner"))
                    .session(session)
                    .param("name", "Campaign A")
                    .param("formToken", token.toString()))
            .andExpect(status().isSeeOther())
            .andReturn();
    String location = create.getResponse().getRedirectedUrl();
    UUID campaign = jdbcTemplate.queryForObject("SELECT id FROM campaign", UUID.class);
    assertThat(campaign.version()).isEqualTo(7);
    assertThat(location).isEqualTo("/campaigns/" + campaign + "/setup");
    assertThat(jdbcTemplate.queryForObject("SELECT role FROM campaign_member", String.class))
        .isEqualTo("DM");
    assertThat(jdbcTemplate.queryForObject("SELECT game_seconds FROM game_clock", Long.class))
        .isZero();
    long started = System.nanoTime();
    var loaded = contentPacks.open(campaign);
    System.out.printf(
        "Step 5 cold SRD seed load: %.1f ms%n", (System.nanoTime() - started) / 1_000_000.0);
    assertThat(loaded.find("condition", "srd-5.1:prone")).isPresent();
    assertThat(contentPacks.open(campaign)).isSameAs(contentPacks.open(campaign));
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM campaign_pack", Integer.class))
        .isEqualTo(1);

    mockMvc
        .perform(
            post("/campaigns")
                .with(csrf())
                .with(user("owner"))
                .session(session)
                .param("name", "Campaign A")
                .param("formToken", token.toString()))
        .andExpect(status().isSeeOther())
        .andExpect(redirectedUrl(location));
    mockMvc
        .perform(
            post("/campaigns")
                .with(csrf())
                .with(user("owner"))
                .session(session)
                .param("name", "Different name")
                .param("formToken", token.toString()))
        .andExpect(status().isConflict());
    mockMvc
        .perform(
            post("/campaigns")
                .with(csrf())
                .with(user("owner"))
                .param("name", "Campaign A")
                .param("formToken", token.toString()))
        .andExpect(status().isBadRequest());
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM campaign", Integer.class))
        .isEqualTo(1);

    mockMvc.perform(get(location).with(user("owner"))).andExpect(status().isOk());
    mockMvc.perform(get("/campaigns/" + campaign).with(user("owner"))).andExpect(status().isOk());
  }

  @Test
  void anExpiredCampaignFormCannotCreateAndIsRemovedWhenANewFormIsIssued() throws Exception {
    registerAndReadHash("owner");
    var session = new MockHttpSession();
    var form =
        mockMvc
            .perform(get("/campaigns").with(user("owner")).session(session))
            .andExpect(status().isOk())
            .andReturn();
    UUID token = (UUID) form.getModelAndView().getModel().get("formToken");
    jdbcTemplate.update(
        "UPDATE form_token SET issued_at = CURRENT_TIMESTAMP - INTERVAL '25 hours' WHERE token = ?",
        token);

    mockMvc
        .perform(
            post("/campaigns")
                .with(csrf())
                .with(user("owner"))
                .session(session)
                .param("name", "Expired creation")
                .param("formToken", token.toString()))
        .andExpect(status().isBadRequest());
    mockMvc
        .perform(get("/campaigns").with(user("owner")).session(session))
        .andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM form_token WHERE token = ?", Integer.class, token))
        .isZero();
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM campaign", Integer.class))
        .isZero();
  }

  @Test
  void aNonmemberGets404AndDoesNotSeeTheCampaignInTheirList() throws Exception {
    registerAndReadHash("owner");
    UUID owner = jdbcTemplate.queryForObject("SELECT id FROM app_user", UUID.class);
    UUID outsider = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO app_user (id, username, password_hash, display_name, instance_admin, created_at)
        VALUES (?, 'outsider', 'test-hash', 'Outsider', FALSE, CURRENT_TIMESTAMP)
        """,
        outsider);
    UUID campaign = UUID.randomUUID();
    jdbcTemplate.update(
        "INSERT INTO campaign (id, name, created_at) VALUES (?, ?, CURRENT_TIMESTAMP)",
        campaign,
        "Private campaign");
    jdbcTemplate.update("INSERT INTO game_clock (campaign_id) VALUES (?)", campaign);
    jdbcTemplate.update(
        """
        INSERT INTO campaign_member (campaign_id, user_id, role, joined_at)
        VALUES (?, ?, 'DM', CURRENT_TIMESTAMP)
        """,
        campaign,
        owner);

    mockMvc
        .perform(get("/campaigns/" + campaign).with(user("outsider")))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get("/campaigns/" + campaign + "/setup").with(user("outsider")))
        .andExpect(status().isNotFound());
    mockMvc
        .perform(get("/campaigns").with(user("outsider")))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("Private campaign"))));

    jdbcTemplate.update(
        """
        INSERT INTO campaign_member (campaign_id, user_id, role, joined_at)
        VALUES (?, ?, 'PLAYER', CURRENT_TIMESTAMP)
        """,
        campaign,
        outsider);
    mockMvc
        .perform(get("/campaigns/" + campaign).with(user("outsider")))
        .andExpect(status().isOk());
    mockMvc
        .perform(get("/campaigns/" + campaign + "/setup").with(user("outsider")))
        .andExpect(status().isForbidden());
  }

  @Test
  void readinessIsPublicAndReportsDatabaseHealth() throws Exception {
    mockMvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
    mockMvc
        .perform(get("/health"))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json("{\"status\":\"UP\"}", org.springframework.test.json.JsonCompareMode.STRICT));
  }

  @Test
  void inviteIssuedOnceLetsASecondAccountRegisterAndKeepsCampaignsPrivate() throws Exception {
    registerAndReadHash("owner");
    UUID otherCampaign = newCampaign("owner", "Other campaign");
    UUID campaign = newCampaign("owner", "Invite campaign");
    var session = new MockHttpSession();
    String base = "/campaigns/" + campaign;
    var form =
        mockMvc
            .perform(get(base + "/players").with(user("owner")).session(session))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("No invites yet.")))
            .andReturn();
    String token = form.getModelAndView().getModel().get("formToken").toString();
    var issue =
        mockMvc
            .perform(
                post(base + "/invites")
                    .with(user("owner"))
                    .with(csrf())
                    .session(session)
                    .param("formToken", token))
            .andExpect(status().isOk())
            .andReturn();
    String code = (String) issue.getModelAndView().getModel().get("inviteCode");
    assertThat(code.length()).isEqualTo(10);
    assertThat(issue.getResponse().getRedirectedUrl()).isNull();
    // A plain post gets the whole page, with the shell and the code, not a bare fragment.
    assertThat(issue.getResponse().getContentAsString())
        .contains("<html")
        .contains("<main")
        .contains(code);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT octet_length(code_hash) FROM invite", Integer.class))
        .isEqualTo(32);
    mockMvc
        .perform(
            post(base + "/invites")
                .with(user("owner"))
                .with(csrf())
                .session(session)
                .param("formToken", token))
        .andExpect(status().isOk())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("The code was shown once.")))
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(code))));
    // The same post from htmx swaps only the section.
    mockMvc
        .perform(
            post(base + "/invites")
                .with(user("owner"))
                .with(csrf())
                .session(session)
                .header("HX-Request", "true")
                .param("formToken", token))
        .andExpect(status().isOk())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("The code was shown once.")))
        .andExpect(
            content()
                .string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("<html"))));

    var register =
        mockMvc
            .perform(registration("guest", PASSWORD, code))
            .andExpect(status().isSeeOther())
            .andExpect(redirectedUrl("/campaigns"))
            .andReturn();
    var guestSession = (MockHttpSession) register.getRequest().getSession(false);
    mockMvc.perform(get(base).session(guestSession)).andExpect(status().isOk());
    mockMvc
        .perform(get("/campaigns/" + otherCampaign).session(guestSession))
        .andExpect(status().isNotFound());
    mockMvc.perform(get(base + "/players").session(guestSession)).andExpect(status().isForbidden());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT instance_admin FROM app_user WHERE username = 'guest'", Boolean.class))
        .isFalse();
    assertThat(jdbcTemplate.queryForObject("SELECT uses_left FROM invite", Long.class)).isZero();
    mockMvc.perform(registration("third", PASSWORD, code)).andExpect(status().isForbidden());
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM app_user", Long.class))
        .isEqualTo(2);
    var hashes = jdbcTemplate.queryForList("SELECT password_hash FROM app_user", String.class);
    assertThat(hashes.get(0).equals(hashes.get(1))).isFalse();

    var join =
        mockMvc.perform(get("/join").session(guestSession)).andExpect(status().isOk()).andReturn();
    mockMvc
        .perform(
            post("/join")
                .session(guestSession)
                .with(csrf())
                .param("inviteCode", code)
                .param("formToken", join.getModelAndView().getModel().get("formToken").toString()))
        .andExpect(status().isSeeOther())
        .andExpect(redirectedUrl(base));
    assertThat(jdbcTemplate.queryForObject("SELECT uses_left FROM invite", Long.class)).isZero();
  }

  @Test
  void pausedSessionRejectsPlayAndClockRetriesDoNotApplyTwice() throws Exception {
    registerAndReadHash("owner");
    UUID campaign = newCampaign("owner", "Session campaign");
    String base = "/campaigns/" + campaign;
    mockMvc.perform(command(base + "/sessions", 0)).andExpect(status().isOk());
    UUID session = jdbcTemplate.queryForObject("SELECT id FROM game_session", UUID.class);
    mockMvc
        .perform(command(base + "/sessions/" + session + "/pause", 1))
        .andExpect(status().isOk());
    UUID blocked = ServerIds.at(Instant.now());
    mockMvc
        .perform(
            command(base + "/clock/advances", 2, blocked)
                .param("amount", "1")
                .param("unit", "minutes"))
        .andExpect(status().isConflict())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("SESSION_NOT_ACTIVE")));
    assertThat(jdbcTemplate.queryForObject("SELECT game_seconds FROM game_clock", Long.class))
        .isZero();
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM campaign_action", Long.class))
        .isEqualTo(2);

    mockMvc
        .perform(command(base + "/sessions/" + session + "/resume", 2))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            command(base + "/clock/advances", 3, blocked)
                .param("amount", "1")
                .param("unit", "minutes"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            command(base + "/clock/advances", 3, blocked)
                .param("amount", "1")
                .param("unit", "minutes"))
        .andExpect(status().isOk());
    mockMvc
        .perform(
            command(base + "/clock/advances", 3, blocked)
                .param("amount", "2")
                .param("unit", "minutes"))
        .andExpect(status().isConflict())
        .andExpect(
            content().string(org.hamcrest.Matchers.containsString("IDEMPOTENCY_KEY_CONFLICT")));
    assertThat(jdbcTemplate.queryForObject("SELECT game_seconds FROM game_clock", Long.class))
        .isEqualTo(60);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM campaign_event WHERE type = 'ClockAdvanced'", Long.class))
        .isEqualTo(1);
  }

  @Test
  void wizardSkipLeavesInvitesEmptyAndSettingsHaveAnOrderedAuditTrail() throws Exception {
    registerAndReadHash("owner");
    UUID campaign = newCampaign("owner", "House rules campaign");
    String base = "/campaigns/" + campaign;
    mockMvc
        .perform(command(base + "/setup", 0).param("step", "1").param("skip", "true"))
        .andExpect(status().isOk())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                .string("HX-Redirect", base + "/players"));
    mockMvc
        .perform(get(base + "/players").with(user("owner")))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("No invites yet.")));
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM invite", Long.class)).isZero();
    mockMvc.perform(get(base + "/settings").with(user("owner"))).andExpect(status().isOk());

    mockMvc
        .perform(
            command(base + "/settings/criticalDiceMode/decisions", 1).param("value", "UNSUPPORTED"))
        .andExpect(status().isUnprocessableContent());
    mockMvc
        .perform(
            command(base + "/settings/criticalDiceMode/decisions", 1)
                .param("value", "EXTRA_DIE_ONLY"))
        .andExpect(status().isOk());
    mockMvc
        .perform(command(base + "/settings/criticalDiceMode/resets", 2))
        .andExpect(status().isOk());
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT payload->>'newValue' FROM campaign_event WHERE type = 'SettingDecided' ORDER BY seq",
                String.class))
        .containsExactly("EXTRA_DIE_ONLY", "ROLL_AGAIN_ADD");
    assertThat(
            jdbcTemplate.queryForList(
                """
        SELECT settings_read->>'criticalDiceMode' FROM campaign_action
        WHERE kind IN ('SETTING_DECIDE', 'SETTING_RESET') ORDER BY created_at
        """,
                String.class))
        .containsExactly("ROLL_AGAIN_ADD", "EXTRA_DIE_ONLY");
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM campaign_setting", Long.class))
        .isZero();
  }

  private UUID newCampaign(String owner, String name) throws Exception {
    var session = new MockHttpSession();
    var form =
        mockMvc
            .perform(get("/campaigns").with(user(owner)).session(session))
            .andExpect(status().isOk())
            .andReturn();
    mockMvc
        .perform(
            post("/campaigns")
                .with(user(owner))
                .with(csrf())
                .session(session)
                .param("name", name)
                .param("formToken", form.getModelAndView().getModel().get("formToken").toString()))
        .andExpect(status().isSeeOther());
    return jdbcTemplate.queryForObject("SELECT id FROM campaign WHERE name = ?", UUID.class, name);
  }

  @Test
  void sceneActivationIsCampaignScopedAndPlayerRecapKeepsDmNotesPrivate() throws Exception {
    registerAndReadHash("owner");
    UUID foreign = newCampaign("owner", "Foreign campaign");
    UUID campaign = newCampaign("owner", "Scene campaign");
    String base = "/campaigns/" + campaign;
    mockMvc
        .perform(
            command("/campaigns/" + foreign + "/scenes", 0)
                .param("name", "Foreign scene")
                .param("light", "bright"))
        .andExpect(status().isOk());
    UUID foreignScene =
        jdbcTemplate.queryForObject(
            "SELECT id FROM scene WHERE campaign_id = ?", UUID.class, foreign);
    mockMvc.perform(command(base + "/sessions", 0)).andExpect(status().isOk());
    mockMvc
        .perform(
            command(base + "/scenes", 1)
                .param("name", "Public scene")
                .param("notes", "DM secret notes")
                .param("light", "dark"))
        .andExpect(status().isOk());
    UUID scene =
        jdbcTemplate.queryForObject(
            "SELECT id FROM scene WHERE campaign_id = ?", UUID.class, campaign);
    mockMvc
        .perform(command(base + "/scenes/" + scene + "/activations", 2))
        .andExpect(status().isOk());
    mockMvc
        .perform(command(base + "/scenes/" + foreignScene + "/activations", 3))
        .andExpect(status().isNotFound());
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT id FROM scene WHERE campaign_id = ? AND active", UUID.class, campaign))
        .isEqualTo(scene);

    UUID viewer = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO app_user (id, username, password_hash, display_name, instance_admin, created_at)
        VALUES (?, 'viewer', 'test-hash', 'Viewer', FALSE, CURRENT_TIMESTAMP)
        """,
        viewer);
    jdbcTemplate.update(
        """
        INSERT INTO campaign_member (campaign_id, user_id, role, joined_at)
        VALUES (?, ?, 'PLAYER', CURRENT_TIMESTAMP)
        """,
        campaign,
        viewer);
    String playerPage =
        mockMvc
            .perform(get(base).with(user("viewer")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(playerPage)
        .contains("Public scene", "Scene activated")
        .doesNotContain("DM secret notes", "Scene created");
    mockMvc.perform(get(base + "/scenes").with(user("viewer"))).andExpect(status().isForbidden());
    mockMvc
        .perform(
            post(base + "/clock/advances")
                .with(user("viewer"))
                .with(csrf())
                .param("actionId", ServerIds.at(Instant.now()).toString())
                .param("expectedVersion", "3")
                .param("amount", "1")
                .param("unit", "hours"))
        .andExpect(status().isForbidden());
  }

  @Test
  void inviteFailuresUseTheSameErrorAndThrottlingDoesNotConsumeAnInvite() throws Exception {
    registerAndReadHash("owner");
    String base = "/campaigns/" + newCampaign("owner", "Rate limit campaign");
    var session = new MockHttpSession();
    var form =
        mockMvc
            .perform(get(base + "/players").with(user("owner")).session(session))
            .andExpect(status().isOk())
            .andReturn();
    var issue =
        mockMvc
            .perform(
                post(base + "/invites")
                    .with(user("owner"))
                    .with(csrf())
                    .session(session)
                    .param(
                        "formToken", form.getModelAndView().getModel().get("formToken").toString()))
            .andExpect(status().isOk())
            .andReturn();
    String valid = (String) issue.getModelAndView().getModel().get("inviteCode");
    for (int i = 0; i < 10; i++) {
      mockMvc
          .perform(
              registration("another", PASSWORD, "INVALID-CODE")
                  .with(
                      request -> {
                        request.setRemoteAddr("192.0.2.42");
                        return request;
                      }))
          .andExpect(status().isForbidden())
          .andExpect(content().string(org.hamcrest.Matchers.containsString("INVITE_INVALID")));
    }
    mockMvc
        .perform(
            registration("another", PASSWORD, valid)
                .with(
                    request -> {
                      request.setRemoteAddr("192.0.2.42");
                      return request;
                    }))
        .andExpect(status().isTooManyRequests())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                .exists("Retry-After"));
    assertThat(jdbcTemplate.queryForObject("SELECT uses_left FROM invite", Long.class))
        .isEqualTo(1);
  }

  @Test
  void theSetupWizardHasSixStepsAndItsArrowsMoveWithoutLosingAnswers() throws Exception {
    registerAndReadHash("owner");
    UUID campaign = newCampaign("owner", "Setup arrows");
    String base = "/campaigns/" + campaign;
    String first =
        mockMvc
            .perform(get(base + "/setup").with(user("owner")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(first).contains("Step 1 of 6");
    assertThat(arrowDisabled(first, "Previous step")).isTrue();
    assertThat(arrowDisabled(first, "Next step")).isTrue();

    String second = setupAnswer(base, campaign, 1, "ruleset", "SRD_5_1");
    assertThat(second).contains("Step 2 of 6");
    assertThat(arrowDisabled(second, "Previous step")).isFalse();
    assertThat(arrowDisabled(second, "Next step")).isTrue();

    // Forward is refused from a step that has no answer yet.
    mockMvc
        .perform(
            command(base + "/setup", clockVersion(campaign))
                .param("step", "2")
                .param("nav", "next"))
        .andExpect(status().isBadRequest());

    String third = setupAnswer(base, campaign, 2, "distanceMetric", "TRUE_DIAGONAL");
    assertThat(third).contains("Step 3 of 6");

    String back =
        mockMvc
            .perform(
                command(base + "/setup", clockVersion(campaign))
                    .param("step", "3")
                    .param("nav", "previous"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(back).contains("Step 2 of 6");
    assertThat(back).containsPattern("<input[^>]*value=\"TRUE_DIAGONAL\"[^>]*checked[^>]*>");
    assertThat(arrowDisabled(back, "Next step")).isFalse();

    String forward =
        mockMvc
            .perform(
                command(base + "/setup", clockVersion(campaign))
                    .param("step", "2")
                    .param("nav", "next"))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(forward).contains("Step 3 of 6");

    setupAnswer(base, campaign, 3, "restVariant", "STANDARD");
    setupAnswer(base, campaign, 4, "advancement", "MILESTONE");
    String last = setupAnswer(base, campaign, 5, "hitPointMethod", "PLAYER_CHOICE");
    assertThat(last).contains("Step 6 of 6").contains("Finish setup");
    mockMvc
        .perform(
            command(base + "/setup", clockVersion(campaign))
                .param("step", "6")
                .param("monsterHp", "AVERAGE"))
        .andExpect(status().isOk())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                .string("HX-Redirect", base + "/players"));
  }

  @Test
  void theCharacterWizardArrowsMoveOnlyToStepsThatWereReached() throws Exception {
    UUID dm = characterAccount("arrow-dm", true);
    UUID owner = characterAccount("arrow-player", false);
    UUID campaign = campaigns.create(dm, "Arrow table").id();
    joinFixture(campaign, owner);
    String collection = "/campaigns/" + campaign + "/characters";
    var html = org.springframework.http.MediaType.TEXT_HTML;

    String previous =
        mockMvc
            .perform(
                classForm(
                        collection,
                        "arrow-player",
                        "background",
                        "fighter",
                        "athletics",
                        "perception")
                    .param("fightingStyleKey", "srd-5.1:defense")
                    .param("reached", "3")
                    .param("nav", "previous")
                    .accept(html))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(previous)
        .contains("Step 3 of 6: Abilities")
        .contains("name=\"reached\" value=\"3\"");
    assertThat(arrowDisabled(previous, "Previous step")).isFalse();
    assertThat(arrowDisabled(previous, "Next step")).isFalse();

    // Next moves on to the step that was reached, and the first step has no Previous.
    mockMvc
        .perform(
            classForm(collection, "arrow-player", "abilities", "fighter", "athletics", "perception")
                .param("fightingStyleKey", "srd-5.1:defense")
                .param("reached", "3")
                .param("nav", "next")
                .accept(html))
        .andExpect(status().isOk())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Step 4 of 6")));
    String start =
        mockMvc
            .perform(get(collection + "/new").with(user("arrow-player")))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(arrowDisabled(start, "Previous step")).isTrue();
    assertThat(arrowDisabled(start, "Next step")).isTrue();

    // Next does not skip ahead of the furthest step reached, or without a value for it.
    for (String reached : new String[] {"2", null}) {
      var skip =
          classForm(collection, "arrow-player", "abilities", "fighter", "athletics", "perception")
              .param("fightingStyleKey", "srd-5.1:defense")
              .param("nav", "next")
              .accept(html);
      if (reached != null) skip.param("reached", reached);
      mockMvc
          .perform(skip)
          .andExpect(status().isUnprocessableContent())
          .andExpect(content().string(org.hamcrest.Matchers.containsString("Step 3 of 6")));
    }
  }

  @Test
  void theLevelUpArrowsKeepEveryAnswerAndRetryAWrongChoice() throws Exception {
    UUID dm = characterAccount("class-dm", true);
    UUID owner = characterAccount("level-arrow-player", false);
    UUID campaign = campaigns.create(dm, "Level arrows").id();
    joinFixture(campaign, owner);
    String base = "/campaigns/" + campaign + "/characters";
    UUID paladin =
        createClassCharacter(
            base,
            campaign,
            owner,
            "level-arrow-player",
            "paladin",
            new String[] {"athletics", "religion"});
    String levelUps = base + "/" + paladin + "/level-ups";
    grantClassLevel(base + "/" + paladin, campaign, dm);
    var html = org.springframework.http.MediaType.TEXT_HTML;

    String second =
        mockMvc
            .perform(
                action(levelUps, "level-arrow-player", campaign, owner)
                    .param("step", "class")
                    .accept(html))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(second).contains("Step 2 of 4: Hit points").contains("name=\"reached\" value=\"1\"");
    assertThat(arrowDisabled(second, "Previous step")).isFalse();
    assertThat(arrowDisabled(second, "Next step")).isTrue();

    // Back to the first step and forward again keeps the hit point method that was picked.
    String back =
        mockMvc
            .perform(
                action(levelUps, "level-arrow-player", campaign, owner)
                    .param("step", "hit-points")
                    .param("hitPointMethod", "average")
                    .param("reached", "1")
                    .param("nav", "previous")
                    .accept(html))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(back).contains("Step 1 of 4");
    assertThat(back).contains("name=\"hitPointMethod\" value=\"average\"");
    assertThat(arrowDisabled(back, "Next step")).isFalse();

    // A refused step comes back as the same step with a message, not a dead end.
    mockMvc
        .perform(
            action(levelUps, "level-arrow-player", campaign, owner)
                .param("step", "class")
                .param("nav", "next")
                .accept(html))
        .andExpect(status().isUnprocessableContent())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("Step 1 of 4")))
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.containsString(
                        "Your other choices are still filled in.")));
  }

  /** Posts the answer for one setup step and returns the page that comes back. */
  private String setupAnswer(String base, UUID campaign, int step, String key, String value)
      throws Exception {
    return mockMvc
        .perform(
            command(base + "/setup", clockVersion(campaign))
                .param("step", Integer.toString(step))
                .param(key, value))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private long clockVersion(UUID campaign) {
    return jdbcTemplate.queryForObject(
        "SELECT version FROM game_clock WHERE campaign_id = ?", Long.class, campaign);
  }

  /** Whether the step arrow with this accessible name is disabled in the page. */
  private static boolean arrowDisabled(String html, String label) {
    int at = html.indexOf("aria-label=\"" + label + "\"");
    assertThat(at).as("the page has a " + label + " arrow").isPositive();
    int open = html.lastIndexOf("<button", at);
    int close = html.indexOf('>', at);
    return html.substring(open, close).contains("disabled");
  }

  private static MockHttpServletRequestBuilder command(String path, long version) {
    return command(path, version, ServerIds.at(Instant.now()));
  }

  private static MockHttpServletRequestBuilder command(String path, long version, UUID actionId) {
    return post(path)
        .with(user("owner"))
        .with(csrf())
        .header("HX-Request", "true")
        .param("actionId", actionId.toString())
        .param("expectedVersion", Long.toString(version));
  }

  @Test
  void registrationRequiresCsrf() throws Exception {
    mockMvc
        .perform(
            post("/register")
                .param("username", "admin-user")
                .param("displayName", "Instance Admin")
                .param("password", PASSWORD))
        .andExpect(status().isForbidden());
  }

  @Test
  void firstRegistrationCreatesAnAdminAndLaterRegistrationRequiresAnInvite() throws Exception {
    mockMvc
        .perform(registration("Admin_User", PASSWORD, null))
        .andExpect(status().isSeeOther())
        .andExpect(redirectedUrl("/campaigns"));

    Boolean isAdmin =
        jdbcTemplate.queryForObject(
            "SELECT instance_admin FROM app_user WHERE username = ?", Boolean.class, "admin_user");
    String passwordHash =
        jdbcTemplate.queryForObject(
            "SELECT password_hash FROM app_user WHERE username = ?", String.class, "admin_user");

    assertThat(isAdmin).isTrue();
    assertThat(PASSWORD.equals(passwordHash)).isFalse();
    assertThat(passwordEncoder.matches(PASSWORD, passwordHash)).isTrue();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT initialized FROM instance_state WHERE id = 1", Boolean.class))
        .isTrue();

    mockMvc
        .perform(registration("second-user", PASSWORD, null))
        .andExpect(status().isForbidden())
        .andExpect(content().string(org.hamcrest.Matchers.containsString("INVITE_INVALID")));

    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM app_user", Integer.class))
        .isEqualTo(1);
  }

  @Test
  void registeredAdminCanAuthenticateAndAccessTheProtectedHome() throws Exception {
    mockMvc
        .perform(registration("admin_user", PASSWORD, null))
        .andExpect(status().is3xxRedirection());

    mockMvc.perform(get("/")).andExpect(status().is3xxRedirection());

    MvcResult loginResult =
        mockMvc
            .perform(
                post("/login")
                    .with(csrf())
                    .param("username", "ADMIN_USER")
                    .param("password", PASSWORD))
            .andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/campaigns"))
            .andReturn();

    MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);
    assertThat(session).isNotNull();

    mockMvc
        .perform(get("/").session(session))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .string(
                    org.hamcrest.Matchers.containsString(
                        "Instance administrator account is ready.")));
  }

  @Test
  void registrationAndSignInAccept128CharactersWithoutCompositionRules() throws Exception {
    for (String password :
        new String[] {"a".repeat(127) + "Z", "🔑".repeat(127) + "ß", " ".repeat(128)}) {
      resetRegistrationState();
      mockMvc.perform(registration("owner", password, null)).andExpect(status().is3xxRedirection());

      mockMvc
          .perform(
              post("/login").with(csrf()).param("username", "owner").param("password", password))
          .andExpect(redirectedUrl("/campaigns"));
      mockMvc
          .perform(
              post("/login")
                  .with(csrf())
                  .param("username", "owner")
                  .param("password", "wrong password"))
          .andExpect(redirectedUrl("/login?error"));
    }
  }

  @Test
  void registrationRejects129CharactersAsAValidationErrorOnPassword() throws Exception {
    mockMvc
        .perform(registration("owner", "a".repeat(129), null))
        .andExpect(status().isBadRequest())
        .andExpect(
            org.springframework.test.web.servlet.result.MockMvcResultMatchers.model()
                .attributeHasFieldErrors("form", "password"))
        .andExpect(content().string(org.hamcrest.Matchers.containsString("VALIDATION_FAILED")));
    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM app_user", Integer.class))
        .isZero();
  }

  @Test
  void independentlyRegisteredAccountsWithTheSamePasswordHaveDistinctArgon2idHashes()
      throws Exception {
    String first = registerAndReadHash("first");
    resetRegistrationState();
    String second = registerAndReadHash("second");

    assertThat(first.startsWith("$argon2id$v=19$m=19456,t=2,p=1$")).isTrue();
    assertThat(second.startsWith("$argon2id$v=19$m=19456,t=2,p=1$")).isTrue();
    assertThat(first.equals(second)).isFalse();
    assertThat(passwordEncoder.matches(PASSWORD, first)).isTrue();
    assertThat(passwordEncoder.matches(PASSWORD, second)).isTrue();
  }

  private String registerAndReadHash(String username) throws Exception {
    mockMvc.perform(registration(username, PASSWORD, null)).andExpect(status().is3xxRedirection());
    return jdbcTemplate.queryForObject(
        "SELECT password_hash FROM app_user WHERE username = ?", String.class, username);
  }

  @Test
  void invalidRegistrationInputIsRejected() throws Exception {
    mockMvc.perform(registration("x", "short", null)).andExpect(status().isBadRequest());

    assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM app_user", Integer.class))
        .isZero();
  }

  private MockHttpServletRequestBuilder registration(String username, String password, String code)
      throws Exception {
    var session = new MockHttpSession();
    var result =
        mockMvc.perform(get("/register").session(session)).andExpect(status().isOk()).andReturn();
    var form = (RegistrationForm) result.getModelAndView().getModel().get("form");
    var request =
        post("/register")
            .with(csrf())
            .session(session)
            .param("username", username)
            .param("password", password)
            .param("formToken", form.getFormToken().toString());
    if (code != null) {
      request.param("inviteCode", code);
    }
    return request;
  }
}
