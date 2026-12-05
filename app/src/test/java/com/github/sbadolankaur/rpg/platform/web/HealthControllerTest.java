package com.github.sbadolankaur.rpg.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.boot.health.actuate.endpoint.CompositeHealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.boot.health.contributor.Status;
import org.springframework.http.HttpStatus;

class HealthControllerTest {
  @Test
  void unavailableReadinessReturnsOnlyThePublicStatus() {
    var endpoint = mock(HealthEndpoint.class);
    var readiness = mock(CompositeHealthDescriptor.class);
    when(endpoint.healthForPath("readiness")).thenReturn(readiness);
    when(readiness.getStatus()).thenReturn(Status.OUT_OF_SERVICE);

    var response = new HealthController(endpoint).status();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(response.getBody()).hasSize(1).containsEntry("status", "DOWN");
  }
}
