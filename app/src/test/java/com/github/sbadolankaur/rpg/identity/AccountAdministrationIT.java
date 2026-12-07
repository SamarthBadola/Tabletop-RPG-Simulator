package com.github.sbadolankaur.rpg.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.RpgApplication;
import com.github.sbadolankaur.rpg.identity.application.RegistrationService;
import com.github.sbadolankaur.rpg.platform.account.AccountAdministration;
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
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
// The container stops with the class. Closing the context with it stops the session cleanup job
// from trying, once a minute, to reach a database that is gone.
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AccountAdministrationIT {
  private static final String INSTANCE_KEY =
      HexFormat.of().formatHex(new SecureRandom().generateSeed(32));
  @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16.15");

  @DynamicPropertySource
  static void database(DynamicPropertyRegistry properties) {
    properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    properties.add("spring.datasource.username", POSTGRES::getUsername);
    properties.add("spring.datasource.password", POSTGRES::getPassword);
    properties.add("app.instance-key", () -> INSTANCE_KEY);
  }

  @Autowired private RegistrationService registration;
  @Autowired private JdbcTemplate jdbc;
  @LocalServerPort private int port;

  @Test
  void administersAccountsWithOneTimePasswordsAndRevokesSessions() throws Exception {
    String initialPassword = UUID.randomUUID().toString();
    String finalPassword = UUID.randomUUID().toString();
    assertThat(registration.tryFirstAccount("testadmin", null, initialPassword)).isTrue();
    UUID target = registration.registerInvited("testplayer", null, initialPassword);
    UUID adminId =
        jdbc.queryForObject("SELECT id FROM app_user WHERE username = 'testadmin'", UUID.class);

    var administrator = browser();
    var player = browser();
    var otherDevice = browser();
    assertThat(login(administrator, "testadmin", initialPassword).statusCode()).isEqualTo(303);
    assertThat(login(player, "testplayer", initialPassword).statusCode()).isEqualTo(303);
    assertThat(login(otherDevice, "testplayer", initialPassword).statusCode()).isEqualTo(303);
    assertThat(get(player, "/admin/status").statusCode()).isEqualTo(403);
    assertThat(get(player, "/actuator/prometheus").statusCode()).isEqualTo(403);
    var metrics =
        administrator.send(
            request("/actuator/prometheus").setHeader("Accept", "text/plain").GET().build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(metrics.statusCode()).isEqualTo(200);
    assertThat(metrics.body())
        .contains("http_server_requests_seconds_count", "pathfinder_fallback_total");
    assertThat(get(player, "/admin/users").statusCode()).isEqualTo(403);
    assertThat(get(administrator, "/admin/status").body())
        .contains("Using the Java pathfinder")
        .doesNotContain("Java runtime");
    assertThat(get(administrator, "/admin/status?details=true").body()).contains("Java runtime");
    assertThat(get(player, "/about").body()).contains("Rules attribution");
    assertThat(get(player, "/account").body()).contains("Active sessions", "Other session");

    var users = get(administrator, "/admin/users?q=testplayer&size=1");
    assertThat(users.statusCode()).isEqualTo(200);
    assertThat(users.body()).contains("Reset password").doesNotContain(">testadmin</th>");
    String csrf = input(users.body(), "_csrf");
    assertThat(
            post(administrator, "/admin/users/" + adminId + "/deactivations", Map.of("_csrf", csrf))
                .statusCode())
        .isEqualTo(409);
    String resetPath = "/admin/users/" + target + "/password-resets";
    var fields = Map.of("_csrf", csrf, "formToken", input(users.body(), "formToken"));
    var reset = post(administrator, resetPath, fields, true);
    assertThat(reset.statusCode()).isEqualTo(200);
    assertThat(reset.headers().firstValue("Cache-Control")).contains("no-store");
    var temp = Pattern.compile("<code>([2-9A-HJ-NP-Z]{16})</code>").matcher(reset.body());
    assertThat(temp.find()).isTrue();
    String temporary = temp.group(1);
    assertThat(temp.find()).isFalse();
    var replay = post(administrator, resetPath, fields, true);
    assertThat(replay.body()).contains("was shown once").doesNotContain(temporary);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM account_admin_event", Integer.class))
        .isEqualTo(1);
    assertThat(get(player, "/campaigns").statusCode()).isEqualTo(302);
    assertThat(get(otherDevice, "/campaigns").statusCode()).isEqualTo(302);
    assertThat(
            login(player, "testplayer", initialPassword)
                .headers()
                .firstValue("Location")
                .orElseThrow())
        .endsWith("/login?error");

    var signedIn = login(player, "testplayer", temporary);
    assertThat(signedIn.headers().firstValue("Location")).contains("/account");
    assertThat(get(player, "/campaigns").statusCode()).isEqualTo(303);
    var account = get(player, "/account");
    assertThat(account.body())
        .contains("Set a new password to continue")
        .doesNotContain("Active sessions");
    var changed =
        post(
            player,
            "/account/password",
            Map.of(
                "_csrf",
                input(account.body(), "_csrf"),
                "currentPassword",
                temporary,
                "newPassword",
                finalPassword));
    assertThat(changed.statusCode()).isEqualTo(303);
    assertThat(get(player, "/campaigns").statusCode()).isEqualTo(200);
    assertThat(login(otherDevice, "testplayer", finalPassword).statusCode()).isEqualTo(303);
    assertThat(
            post(
                    administrator,
                    "/admin/users/" + target + "/deactivations",
                    Map.of("_csrf", csrf),
                    true)
                .body())
        .contains("Deactivated");
    assertThat(get(player, "/campaigns").statusCode()).isEqualTo(302);
    assertThat(get(otherDevice, "/campaigns").statusCode()).isEqualTo(302);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM account_admin_event", Integer.class))
        .isEqualTo(2);
    assertThat(
            login(player, "testplayer", finalPassword)
                .headers()
                .firstValue("Location")
                .orElseThrow())
        .endsWith("/login?error");

    String recoveredPassword = UUID.randomUUID().toString();
    try (var recovery =
        new SpringApplicationBuilder(RpgApplication.class)
            .web(WebApplicationType.NONE)
            .run(
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword(),
                "--app.instance-key=" + INSTANCE_KEY)) {
      recovery.getBean(AccountAdministration.class).recoverAdministrator(recoveredPassword);
    }
    assertThat(get(administrator, "/admin/users").headers().firstValue("Location"))
        .hasValueSatisfying(location -> assertThat(location).endsWith("/login"));
    assertThat(login(administrator, "testadmin", initialPassword).headers().firstValue("Location"))
        .contains("/login?error");
    assertThat(login(administrator, "testadmin", recoveredPassword).statusCode()).isEqualTo(303);
    assertThat(get(administrator, "/admin/status").statusCode()).isEqualTo(200);
  }

  private HttpResponse<String> login(HttpClient client, String username, String password)
      throws Exception {
    var login = get(client, "/login");
    return post(
        client,
        "/login",
        Map.of("_csrf", input(login.body(), "_csrf"), "username", username, "password", password));
  }

  private HttpClient browser() {
    return HttpClient.newBuilder()
        .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL))
        .connectTimeout(Duration.ofSeconds(10))
        .build();
  }

  private HttpResponse<String> get(HttpClient client, String path) throws Exception {
    return client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> post(HttpClient client, String path, Map<String, String> values)
      throws Exception {
    return post(client, path, values, false);
  }

  private HttpResponse<String> post(
      HttpClient client, String path, Map<String, String> values, boolean fragment)
      throws Exception {
    String form =
        values.entrySet().stream()
            .map(
                entry ->
                    entry.getKey()
                        + "="
                        + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
            .collect(Collectors.joining("&"));
    return client.send(
        request(path)
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("HX-Request", Boolean.toString(fragment))
            .POST(HttpRequest.BodyPublishers.ofString(form))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
        .header("Accept", "text/html")
        .timeout(Duration.ofSeconds(15));
  }

  private static String input(String body, String name) {
    var inputs = Pattern.compile("<input\\b[^>]*>").matcher(body);
    while (inputs.find()) {
      if (inputs.group().contains("name=\"" + name + "\"")) {
        var value = Pattern.compile("value=\"([^\"]+)\"").matcher(inputs.group());
        if (value.find()) {
          return value.group(1);
        }
      }
    }
    throw new AssertionError("Form input is missing: " + name);
  }
}
