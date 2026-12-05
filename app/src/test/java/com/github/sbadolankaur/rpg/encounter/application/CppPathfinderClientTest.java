package com.github.sbadolankaur.rpg.encounter.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.github.sbadolankaur.rpg.engine.grid.Adjacency.Cell;
import com.github.sbadolankaur.rpg.engine.grid.CostGrid;
import com.github.sbadolankaur.rpg.engine.grid.DistanceMetric;
import com.github.sbadolankaur.rpg.engine.grid.JavaPathfinder;
import com.github.sbadolankaur.rpg.engine.grid.JavaPathfinder.Query;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class CppPathfinderClientTest {
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Cell START = new Cell(0, 0);
  private static final Cell GOAL = new Cell(2, 0);
  private static final CostGrid GRID = new CostGrid(List.of("111", "111"));
  private static final Query QUERY =
      new Query(GRID, START, DistanceMetric.EQUAL_COST, false, 0, 500, Set.of());

  private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
  private final AtomicReference<Response> response = new AtomicReference<>();
  private final AtomicReference<JsonNode> request = new AtomicReference<>();
  private final AtomicReference<String> authorization = new AtomicReference<>();
  private final AtomicInteger calls = new AtomicInteger();
  private HttpServer server;
  private CppPathfinderClient client;

  @BeforeEach
  void startPeer() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/v1/",
        exchange -> {
          try (exchange) {
            calls.incrementAndGet();
            request.set(JSON.readTree(exchange.getRequestBody()));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            var reply = response.get();
            var body = reply.json().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), body.length);
            exchange.getResponseBody().write(body);
          }
        });
    server.start();
    client =
        new CppPathfinderClient(
            JSON,
            metrics,
            "auto",
            URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
            "test-token");
  }

  @AfterEach
  void stopPeer() {
    client.close();
    server.stop(0);
    metrics.close();
  }

  @Test
  void sendsTheV1RequestAndValidatesTheRouteBeforeUsingIt() {
    response.set(
        new Response(
            200,
            """
        {"found":true,"path":[[0,0],[1,0],[2,0]],"cost":200,"expansions":3,"future":true}
        """));
    assertThat(client.findPath(QUERY, GOAL)).isEqualTo(JavaPathfinder.findPath(QUERY, GOAL));
    assertThat(request.get())
        .isEqualTo(
            JSON.readTree(
                """
        {"geometry":"square","metric":"equal_cost","corners":"forbid_if_blocked","parity":0,
         "width":3,"height":2,"cells":["111","111"],"noStop":[],"start":[0,0],"goal":[2,0],"budget":500}
        """));
    assertThat(authorization.get()).isEqualTo("Bearer test-token");
    assertThat(metrics.get("pathfinder.call.duration").timer().count()).isEqualTo(1);
  }

  @Test
  void aMalformedOrIllegalResponseUsesTheReferenceExactlyOnce() {
    response.set(
        new Response(
            200,
            """
        {"found":true,"path":[[0,0],[2,0]],"cost":200,"expansions":2}
        """));
    assertThat(client.findPath(QUERY, GOAL)).isEqualTo(JavaPathfinder.findPath(QUERY, GOAL));
    assertThat(calls.get()).isEqualTo(1);
    assertThat(metrics.get("pathfinder.contract_violation").counter().count()).isEqualTo(1);
    assertThat(metrics.get("pathfinder.fallback").counter().count()).isEqualTo(1);
  }

  @Test
  void deadlineAndPeerFailureFallBackAndAnOpenCircuitSkipsThePeer() {
    response.set(
        new Response(
            200,
            """
        {"found":false,"reason":"DEADLINE","expansions":10}
        """));
    assertThat(client.findPath(QUERY, GOAL)).isEqualTo(JavaPathfinder.findPath(QUERY, GOAL));
    response.set(
        new Response(
            503,
            """
        {"code":"BUSY"}
        """));
    for (int attempt = 0; attempt < 20; attempt++)
      assertThat(client.findPath(QUERY, GOAL)).isEqualTo(JavaPathfinder.findPath(QUERY, GOAL));
    assertThat(calls.get()).isEqualTo(20);
    assertThat(metrics.get("pathfinder.fallback").counter().count()).isEqualTo(21);
  }

  @Test
  void returnsAuthoritativeNoPathAndKeepsUnsupportedQueriesLocal() {
    response.set(
        new Response(
            200,
            """
        {"found":false,"reason":"NO_PATH_WITHIN_BUDGET","expansions":1}
        """));
    var shortBudget = QUERY.withBudget(0);
    assertThat(client.findPath(shortBudget, GOAL))
        .isEqualTo(JavaPathfinder.findPath(shortBudget, GOAL));
    var directional = QUERY.withStepRule((from, to) -> to.column() <= from.column());
    assertThat(client.findPath(directional, GOAL))
        .isEqualTo(JavaPathfinder.findPath(directional, GOAL));
    var separateWalls =
        new Query(
            new CostGrid(List.of("101", "111")),
            START,
            DistanceMetric.EQUAL_COST,
            false,
            0,
            500,
            Set.of(),
            GRID);
    assertThat(client.findPath(separateWalls, GOAL))
        .isEqualTo(JavaPathfinder.findPath(separateWalls, GOAL));
    assertThat(calls.get()).isEqualTo(1);
  }

  @Test
  void validatesReachShapesAndFallsBackOnAnInconsistentStopCell() {
    response.set(
        new Response(
            200,
            """
        {"width":3,"height":2,"costs":[0,100,200,100,100,200],"stop":["111","111"]}
        """));
    assertThat(client.reach(QUERY)).isEqualTo(JavaPathfinder.reach(QUERY));
    assertThat(request.get().has("goal")).isFalse();
    response.set(
        new Response(
            200,
            """
        {"width":3,"height":2,"costs":[0,100,200,100,100,-1],"stop":["111","111"]}
        """));
    assertThat(client.reach(QUERY)).isEqualTo(JavaPathfinder.reach(QUERY));
    assertThat(metrics.get("pathfinder.contract_violation").counter().count()).isEqualTo(1);
  }

  private record Response(int status, String json) {}
}
