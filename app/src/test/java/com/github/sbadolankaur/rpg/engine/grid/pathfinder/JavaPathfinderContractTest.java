package com.github.sbadolankaur.rpg.engine.grid.pathfinder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The shared contract corpus (spec 12): the Java reference must give the same answer as the C++
 * service for every case in /pathfinder/contract/cases. Cases about HTTP (headers, methods, body
 * size, malformed JSON, types) belong to the service and are skipped here.
 */
class JavaPathfinderContractTest {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Path CASES = Path.of("..", "pathfinder", "contract", "cases");

  static Stream<Path> cases() throws IOException {
    assertThat(CASES).as("the contract corpus").isDirectory();
    try (var files = Files.list(CASES)) {
      return files.filter(file -> file.toString().endsWith(".json")).sorted().toList().stream()
          .filter(JavaPathfinderContractTest::isEngineCase);
    }
  }

  private static boolean isEngineCase(Path file) {
    var node = read(file);
    int status = node.get("expect").get("status").asInt();
    boolean plain =
        node.get("request").isObject()
            && !node.has("config")
            && !node.has("headers")
            && !node.has("method");
    return plain && (status == 200 || status == 422);
  }

  private static JsonNode read(Path file) {
    try {
      return JSON.readTree(Files.readString(file));
    } catch (IOException e) {
      throw new IllegalStateException(file.toString(), e);
    }
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  void theJavaReferenceGivesTheExpectedAnswer(Path file) {
    var node = read(file);
    boolean path = "/v1/path".equals(node.get("endpoint").asString());
    @SuppressWarnings("unchecked")
    Map<String, Object> body = JSON.convertValue(node.get("request"), Map.class);
    var expect = node.get("expect");
    if (expect.get("status").asInt() == 422) {
      assertThatThrownBy(() -> PathRequest.parse(body, path))
          .isInstanceOfSatisfying(
              InvalidRequestException.class,
              error -> {
                var pointer = expect.get("body").get("pointer");
                if (pointer != null) assertThat(error.pointer()).startsWith(pointer.asString());
              });
      return;
    }
    var request = PathRequest.parse(body, path);
    var actual =
        path
            ? pathBody(JavaPathfinder.path(request, Limits.standard(() -> 0L)))
            : reachBody(JavaPathfinder.reach(request));
    assertThat(actual).isEqualTo(expect.get("body"));
  }

  private static JsonNode pathBody(PathResult result) {
    var out = JSON.createObjectNode();
    out.put("found", result.found());
    if (result.found()) {
      var cells = out.putArray("path");
      for (var cell : result.path()) cells.addArray().add(cell.x()).add(cell.y());
      out.put("cost", result.cost());
    } else {
      out.put("reason", result.reason());
    }
    out.put("expansions", result.expansions());
    return out;
  }

  private static JsonNode reachBody(ReachResult result) {
    var out = JSON.createObjectNode();
    out.put("width", result.width());
    out.put("height", result.height());
    var costs = out.putArray("costs");
    for (int cost : result.costs()) costs.add(cost);
    var stop = out.putArray("stop");
    for (var row : List.copyOf(result.stop())) stop.add(row);
    return out;
  }
}
