package com.devcity.retailos.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * CORE-14: liveness and readiness answer on the management port with only UP or DOWN; readiness
 * goes DOWN when the database stops answering, liveness doesn't; the public port has no Actuator
 * endpoint, and the management port has no other endpoint than health.
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    // A stopped database is noticed in 2 seconds instead of the default 30.
    properties = "spring.datasource.hikari.connection-timeout=2000")
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class HealthChecksIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  @LocalServerPort int port;

  @LocalManagementPort int managementPort;

  @Test
  @Order(1)
  void healthIsOnItsOwnPort() {
    assertThat(managementPort).isNotEqualTo(port);
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"liveness", "readiness"})
  @Order(2)
  void answersUpWithNoDetails(String probe) throws Exception {
    HttpResponse<String> response = get(managementPort, "/actuator/health/" + probe);

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEqualTo("{\"status\":\"UP\"}");
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(strings = {"/actuator/health", "/actuator/health/readiness", "/actuator"})
  @Order(3)
  void thePublicPortHasNoActuator(String path) throws Exception {
    HttpResponse<String> response = get(port, path);

    assertThat(response.statusCode()).isEqualTo(404);
    assertThat(response.body()).doesNotContain("UP");
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(
      strings = {
        "/actuator/env",
        "/actuator/beans",
        "/actuator/configprops",
        "/actuator/heapdump",
        "/actuator/loggers",
        "/actuator/metrics",
        "/actuator/info"
      })
  @Order(4)
  void theManagementPortHasNothingButHealth(String path) throws Exception {
    assertThat(get(managementPort, path).statusCode()).isEqualTo(404);
  }

  @Test
  @Order(5)
  void readinessGoesDownWithTheDatabaseAndLivenessStaysUp() throws Exception {
    postgres.stop();

    await().until(() -> get(managementPort, "/actuator/health/readiness").statusCode() == 503);
    HttpResponse<String> readiness = get(managementPort, "/actuator/health/readiness");
    HttpResponse<String> liveness = get(managementPort, "/actuator/health/liveness");

    assertThat(readiness.body()).isEqualTo("{\"status\":\"DOWN\"}");
    assertThat(liveness.statusCode()).isEqualTo(200);
  }

  static HttpResponse<String> get(int port, String path) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
          HttpResponse.BodyHandlers.ofString());
    }
  }
}
