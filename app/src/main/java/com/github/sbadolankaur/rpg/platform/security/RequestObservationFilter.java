package com.github.sbadolankaur.rpg.platform.security;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

final class RequestObservationFilter extends OncePerRequestFilter {
  private static final Logger LOG = LoggerFactory.getLogger(RequestObservationFilter.class);
  private static final Pattern TRACE_PARENT =
      Pattern.compile("[a-f0-9]{2}-([a-f0-9]{32})-[a-f0-9]{16}-[a-f0-9]{2}");
  private static final Pattern REQUEST_ID =
      Pattern.compile(
          "[a-fA-F0-9]{8}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{4}-[a-fA-F0-9]{12}");
  private final MeterRegistry meters;

  RequestObservationFilter(MeterRegistry meters) {
    this.meters = meters;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    long start = System.nanoTime();
    String trace = traceId(request);
    response.setHeader("X-Request-Id", trace);
    try (var scope = MDC.putCloseable("trace_id", trace)) {
      try {
        chain.doFilter(request, response);
      } finally {
        log(request, response, System.nanoTime() - start);
      }
    }
  }

  private void log(HttpServletRequest request, HttpServletResponse response, long nanos) {
    Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
    String outcome = Integer.toString(response.getStatus());
    boolean denied = response.getStatus() == 403 || response.getStatus() == 429;
    var entry = denied ? LOG.atWarn() : LOG.atInfo();
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    entry
        .addKeyValue("event", "http.request_completed")
        .addKeyValue("method", request.getMethod())
        .addKeyValue("route", route == null ? "unmatched" : route.toString())
        .addKeyValue("status", response.getStatus())
        .addKeyValue("duration_ms", TimeUnit.NANOSECONDS.toMillis(nanos));
    if (authentication != null && authentication.getPrincipal() instanceof AppUserPrincipal user) {
      entry.addKeyValue("principal_id", user.getId());
    }
    if (request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE)
        instanceof Map<?, ?> ids) {
      addUuid(entry, "campaign_id", ids.get("campaignId"));
      addUuid(entry, "encounter_id", ids.get("encounterId"));
    }
    entry.log("HTTP request completed");
    if (denied) {
      meters.counter("security.requests.denied", "status", outcome).increment();
    }
  }

  private static String traceId(HttpServletRequest request) {
    String parent = request.getHeader("traceparent");
    if (parent != null) {
      var match = TRACE_PARENT.matcher(parent);
      if (match.matches() && !match.group(1).equals("0".repeat(32))) {
        return match.group(1);
      }
    }
    String id = request.getHeader("X-Request-Id");
    return id != null && REQUEST_ID.matcher(id).matches() ? id : UUID.randomUUID().toString();
  }

  private static void addUuid(org.slf4j.spi.LoggingEventBuilder entry, String name, Object input) {
    if (input instanceof String id && REQUEST_ID.matcher(id).matches()) {
      entry.addKeyValue(name, id);
    }
  }
}
