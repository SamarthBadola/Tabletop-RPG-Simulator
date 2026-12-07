package com.github.sbadolankaur.rpg.encounter.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@EnabledIfEnvironmentVariable(named = "PATHFINDER_CONTRACT_URL", matches = "http://.+")
class PathfinderHttpContractIT {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final URI SERVICE =
      URI.create(System.getenv().getOrDefault("PATHFINDER_CONTRACT_URL", "http://127.0.0.1"));
  private static final HttpClient HTTP =
      HttpClient.newBuilder()
          .version(HttpClient.Version.HTTP_1_1)
          .connectTimeout(Duration.ofSeconds(2))
          .build();

  @TestFactory
  List<DynamicTest> runsEverySharedFixtureAgainstTheBuiltService() throws IOException {
    var tests = new ArrayList<DynamicTest>();
    try (var cases = Files.list(Path.of("..", "pathfinder", "contract", "cases"))) {
      for (var path : cases.filter(file -> file.toString().endsWith(".json")).sorted().toList()) {
        var fixture = JSON.readTree(Files.readString(path));
        tests.add(DynamicTest.dynamicTest(fixture.path("name").asString(), () -> verify(fixture)));
      }
    }
    assertThat(tests).hasSizeGreaterThanOrEqualTo(60);
    return tests;
  }

  private static void verify(JsonNode fixture) throws IOException, InterruptedException {
    String method = fixture.path("method").asString("POST");
    var request =
        HttpRequest.newBuilder(SERVICE.resolve(fixture.path("endpoint").asString()))
            .timeout(Duration.ofSeconds(5))
            .header("Content-Type", "application/json");
    if (!fixture.path("config").has("token"))
      request.header("Authorization", "Bearer contract-test");
    fixture
        .path("headers")
        .properties()
        .forEach(entry -> request.setHeader(entry.getKey(), entry.getValue().asString()));
    request.method(
        method,
        "GET".equals(method)
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(body(fixture)));

    var got = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
    var expected = fixture.path("expect");
    assertThat(got.statusCode()).isEqualTo(expected.path("status").asInt());
    var response = JSON.readTree(got.body());
    var expectedBody = expected.path("body");
    if (got.statusCode() == 200) {
      assertThat(response).isEqualTo(expectedBody);
    } else {
      assertThat(response.path("code")).isEqualTo(expectedBody.path("code"));
      if (expectedBody.has("pointer"))
        assertThat(response.path("pointer")).isEqualTo(expectedBody.path("pointer"));
    }
  }

  private static String body(JsonNode fixture) {
    var generator = fixture.path("request_generator");
    if (generator.isObject())
      return generator.path("repeat").asString().repeat(generator.path("times").asInt());
    var request = fixture.path("request");
    return request.isString() ? request.asString() : JSON.writeValueAsString(request);
  }
}
