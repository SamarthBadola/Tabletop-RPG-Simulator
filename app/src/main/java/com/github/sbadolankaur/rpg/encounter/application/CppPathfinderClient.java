package com.github.sbadolankaur.rpg.encounter.application;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.JavaPathfinder;
import com.github.sbadolankaur.rpg.engine.grid.JavaPathfinder.PathResult;
import com.github.sbadolankaur.rpg.engine.grid.JavaPathfinder.Query;
import com.github.sbadolankaur.rpg.engine.grid.JavaPathfinder.ReachResult;
import com.github.sbadolankaur.rpg.engine.grid.JavaPathfinder.Reason;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import jakarta.annotation.PreDestroy;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@Component
final class CppPathfinderClient {
  private static final Logger LOG = LoggerFactory.getLogger(CppPathfinderClient.class);
  private static final Duration CALL_TIMEOUT = Duration.ofMillis(250);
  private static final int MAX_RESPONSE_BYTES = 1_048_576;
  private static final int MAX_EXPANSIONS = 100_000;
  private final HttpClient http =
      HttpClient.newBuilder()
          .version(HttpClient.Version.HTTP_1_1)
          .connectTimeout(Duration.ofMillis(100))
          .build();
  private final CircuitBreaker breaker =
      CircuitBreaker.of(
          "pathfinder",
          CircuitBreakerConfig.custom()
              .slidingWindowSize(20)
              .minimumNumberOfCalls(20)
              .failureRateThreshold(50)
              .slowCallRateThreshold(80)
              .slowCallDurationThreshold(Duration.ofMillis(200))
              .waitDurationInOpenState(Duration.ofSeconds(10))
              .permittedNumberOfCallsInHalfOpenState(3)
              .build());
  private final JsonMapper json;
  private final URI origin;
  private final String token;
  private final boolean remote;
  private final Timer duration;
  private final Counter fallbacks;
  private final Counter violations;

  CppPathfinderClient(
      JsonMapper json,
      MeterRegistry meters,
      @Value("${pathfinder.mode:auto}") String mode,
      @Value("${pathfinder.url:}") URI origin,
      @Value("${pathfinder.token:}") String token) {
    this.json = json;
    this.origin = origin;
    this.token = token;
    boolean configured = origin != null && !origin.toString().isBlank();
    if (configured
        && (!List.of("http", "https").contains(origin.getScheme())
            || origin.getHost() == null
            || origin.getUserInfo() != null
            || origin.getQuery() != null
            || origin.getFragment() != null))
      throw new IllegalArgumentException("PATHFINDER_URL must be an HTTP origin");
    this.remote =
        switch (mode.toLowerCase(Locale.ROOT)) {
          case "java" -> false;
          case "auto" -> configured;
          case "cpp" -> {
            if (!configured) throw new IllegalArgumentException("CPP mode needs PATHFINDER_URL");
            yield true;
          }
          default -> throw new IllegalArgumentException("Unsupported PATHFINDER_MODE");
        };
    duration = meters.timer("pathfinder.call.duration");
    fallbacks = meters.counter("pathfinder.fallback");
    violations = meters.counter("pathfinder.contract_violation");
    Gauge.builder("pathfinder.breaker.state", breaker, value -> value.getState().getOrder())
        .register(meters);
  }

  @PreDestroy
  void close() {
    http.shutdownNow();
  }

  boolean remoteEnabled() {
    return remote;
  }

  boolean healthy() {
    if (!remote) {
      return false;
    }
    var check = HttpRequest.newBuilder(origin.resolve("/healthz")).timeout(CALL_TIMEOUT);
    if (!token.isBlank()) {
      check.header("Authorization", "Bearer " + token);
    }
    try {
      return http.send(check.GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode()
          == 200;
    } catch (java.io.IOException unavailable) {
      return false;
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  boolean accepts(Query query) {
    return remote && query.supportsSharedContract();
  }

  PathResult findPath(Query query, Cell goal) {
    if (!accepts(query) || !query.grid().contains(goal))
      return JavaPathfinder.findPath(query, goal);
    var body = request(query);
    body.set("goal", json.valueToTree(coordinate(goal)));
    return call(
        "/v1/path",
        body,
        reply -> path(query, goal, reply),
        () -> JavaPathfinder.findPath(query, goal));
  }

  ReachResult reach(Query query) {
    if (!accepts(query)) return JavaPathfinder.reach(query);
    return call(
        "/v1/reach",
        request(query),
        reply -> reachResult(query, reply),
        () -> JavaPathfinder.reach(query));
  }

  private ObjectNode request(Query query) {
    var body = json.createObjectNode();
    body.put("geometry", "square");
    body.put("metric", query.metric().name().toLowerCase(Locale.ROOT));
    body.put("corners", query.allowCorners() ? "allow" : "forbid_if_blocked");
    body.put("parity", query.parity());
    body.put("width", query.grid().width());
    body.put("height", query.grid().height());
    body.set("cells", json.valueToTree(query.grid().rows()));
    body.set(
        "noStop",
        json.valueToTree(
            query.noStop().stream()
                .sorted(Comparator.comparingInt(Cell::row).thenComparingInt(Cell::column))
                .map(CppPathfinderClient::coordinate)
                .toList()));
    body.set("start", json.valueToTree(coordinate(query.start())));
    return body.put("budget", query.budget());
  }

  private <T> T call(
      String endpoint, ObjectNode body, Function<JsonNode, T> decode, Supplier<T> reference) {
    String traceId = MDC.get("trace_id");
    String requestId = traceId == null ? UUID.randomUUID().toString() : traceId;
    try {
      return breaker.executeSupplier(
          () ->
              duration.record(
                  () -> {
                    var response = send(endpoint, body, requestId);
                    try {
                      var reply = json.readTree(response);
                      require(reply != null && reply.isObject());
                      return decode.apply(reply);
                    } catch (IllegalArgumentException
                        | tools.jackson.core.JacksonException invalid) {
                      throw new ContractViolation("Invalid pathfinder response");
                    }
                  }));
    } catch (ContractViolation violation) {
      violations.increment();
      LOG.error(
          "pathfinder.contract_violation requestId={} route={} reason={}",
          requestId,
          endpoint,
          violation.getMessage());
    } catch (PeerFailure | CallNotPermittedException unavailable) {
      LOG.debug("pathfinder.unavailable requestId={} route={}", requestId, endpoint);
    }
    fallbacks.increment();
    return reference.get();
  }

  private byte[] send(String endpoint, ObjectNode payload, String requestId) {
    var request =
        HttpRequest.newBuilder(origin.resolve(endpoint))
            .timeout(CALL_TIMEOUT)
            .header("Content-Type", "application/json")
            .header("X-Request-Id", requestId)
            .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(payload)));
    if (!token.isBlank()) request.header("Authorization", "Bearer " + token);
    var content = new ByteArrayOutputStream();
    var response =
        http.sendAsync(
            request.build(),
            HttpResponse.BodyHandlers.ofByteArrayConsumer(
                part ->
                    part.ifPresent(
                        bytes -> {
                          if (bytes.length > MAX_RESPONSE_BYTES - content.size())
                            throw new ContractViolation("Pathfinder response too large");
                          content.writeBytes(bytes);
                        })));
    try {
      int status = response.get(CALL_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS).statusCode();
      if (status >= 400 && status < 500) throw new ContractViolation("HTTP " + status);
      if (status != 200) throw new PeerFailure();
      return content.toByteArray();
    } catch (InterruptedException interrupted) {
      response.cancel(true);
      Thread.currentThread().interrupt();
      throw new PeerFailure();
    } catch (TimeoutException timeout) {
      response.cancel(true);
      throw new PeerFailure();
    } catch (ExecutionException failure) {
      if (failure.getCause() instanceof ContractViolation invalid) throw invalid;
      throw new PeerFailure();
    }
  }

  private static PathResult path(Query query, Cell goal, JsonNode reply) {
    var found = reply.path("found");
    require(found.isBoolean());
    int expansions = integer(reply.path("expansions"), 0, MAX_EXPANSIONS);
    if (!found.asBoolean()) {
      var reason = Reason.valueOf(reply.path("reason").asString());
      if (reason == Reason.DEADLINE) throw new PeerFailure();
      return new PathResult(List.of(), 0, expansions, reason);
    }
    var cells = reply.path("path");
    require(cells.isArray() && !cells.isEmpty() && cells.size() <= MAX_EXPANSIONS);
    var path = new ArrayList<Cell>(cells.size());
    for (var cell : cells.values()) {
      require(cell.isArray() && cell.size() == 2);
      path.add(
          new Cell(
              integer(cell.get(0), 0, query.grid().width() - 1),
              integer(cell.get(1), 0, query.grid().height() - 1)));
    }
    int cost = integer(reply.path("cost"), 0, query.budget());
    require(
        goal.equals(path.getLast())
            && expansions > 0
            && cost == JavaPathfinder.validate(query, path).cost());
    return new PathResult(path, cost, expansions, null);
  }

  private static ReachResult reachResult(Query query, JsonNode reply) {
    int width = query.grid().width();
    int height = query.grid().height();
    require(
        integer(reply.path("width"), 1, width) == width
            && integer(reply.path("height"), 1, height) == height);
    var costs = reply.path("costs");
    var stop = reply.path("stop");
    require(
        costs.isArray()
            && costs.size() == width * height
            && stop.isArray()
            && stop.size() == height);
    var distances = new ArrayList<Integer>(width * height);
    var stops = new ArrayList<String>(height);
    for (int row = 0; row < height; row++) {
      var line = stop.get(row);
      require(line.isString() && line.asString().length() == width);
      String stopsInRow = line.asString();
      stops.add(stopsInRow);
      for (int column = 0; column < width; column++) {
        var cell = new Cell(column, row);
        int cost = integer(costs.get(row * width + column), -1, query.budget());
        boolean start = cell.equals(query.start());
        boolean passable = query.grid().multiplier(cell) > 0;
        boolean canStop = start || cost >= 0 && !query.noStop().contains(cell);
        require(
            (start ? cost == 0 : cost != 0 && (passable || cost == -1))
                && stopsInRow.charAt(column) == (canStop ? '1' : '0'));
        distances.add(cost);
      }
    }
    return new ReachResult(width, height, distances, stops);
  }

  private static List<Integer> coordinate(Cell cell) {
    return List.of(cell.column(), cell.row());
  }

  private static int integer(JsonNode value, int min, int max) {
    require(value.isIntegralNumber() && value.canConvertToInt());
    int result = value.asInt();
    require(result >= min && result <= max);
    return result;
  }

  private static void require(boolean condition) {
    if (!condition) throw new ContractViolation("Invalid pathfinder response");
  }

  private static final class ContractViolation extends RuntimeException {
    ContractViolation(String message) {
      super(message);
    }
  }

  private static final class PeerFailure extends RuntimeException {}
}
