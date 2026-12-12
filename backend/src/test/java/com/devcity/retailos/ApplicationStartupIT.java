package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.i18n.Messages;
import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.money.Quantity;
import com.devcity.retailos.platform.time.BusinessCalendar;
import jakarta.servlet.Filter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * SET-03: the application starts against an empty PostgreSQL 18 and serves requests on virtual
 * threads. SET-14: a request's {@code Accept-Language} picks the language of server messages.
 * CORE-02: request and response bodies follow the JSON settings (decimals as strings, strict).
 * CORE-03: database connections work in UTC and keep times to the microsecond. CORE-04: errors from
 * a controller, an unknown path or a servlet filter are Problem Details with the request id.
 * CORE-05: a bad command's error names the field that is wrong. CORE-08: log lines carry the
 * request id, even for a failure the container forwards to the error page. CORE-09: log lines are
 * JSON, with phone numbers masked. CORE-10: the OpenAPI document of each API group. CORE-12 and
 * CORE-13: the outbox and job lock tables exist (from the first migration, DB-01).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@Import({
  ApplicationStartupIT.ThreadProbe.class,
  ApplicationStartupIT.MessageProbe.class,
  ApplicationStartupIT.JsonProbe.class,
  ApplicationStartupIT.ErrorProbe.class,
  ApplicationStartupIT.LogProbe.class
})
@ExtendWith(OutputCaptureExtension.class)
class ApplicationStartupIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  @Autowired JdbcClient jdbc;

  @Autowired BusinessCalendar calendar;

  @LocalServerPort int port;

  @Test
  void startsAgainstAnEmptyPostgres18Database() {
    String version = jdbc.sql("show server_version").query(String.class).single();
    List<String> tables =
        jdbc.sql("select table_name from information_schema.tables where table_schema = 'public'")
            .query(String.class)
            .list();

    assertThat(version).startsWith("18");
    // An empty database is migrated on start (DB-01): the platform tables (the outbox, CORE-12; the
    // job locks, CORE-13; Flyway's history) and the store-and-staff tables (DB-04). MigrationsIT
    // and StoreAndStaffSchemaIT check them in detail.
    assertThat(tables)
        .contains("event_publication", "shedlock", "flyway_schema_history", "tenant", "audit_log");
  }

  @Test
  void storesTimesInUtcToTheMicrosecond() {
    Instant now = calendar.now();

    String sessionZone = jdbc.sql("show timezone").query(String.class).single();
    OffsetDateTime stored =
        jdbc.sql("select cast(:at as timestamptz)")
            .param("at", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
            .query(OffsetDateTime.class)
            .single();

    assertThat(sessionZone).isEqualTo("UTC");
    assertThat(stored.toInstant()).isEqualTo(now);
    assertThat(calendar.zone()).isEqualTo(ZoneId.of("Asia/Colombo"));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({"api, RetailOS API", "sync, RetailOS sync API"})
  void servesTheOpenApiDocumentOfEachGroup(String group, String title) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpResponse<String> response =
          client.send(
              HttpRequest.newBuilder(
                      URI.create("http://localhost:" + port + "/v3/api-docs/" + group))
                  .build(),
              HttpResponse.BodyHandlers.ofString());

      assertThat(response.statusCode()).isEqualTo(200);
      JsonNode document = JsonMapper.builder().build().readTree(response.body());
      assertThat(document.get("info").get("title").asString()).isEqualTo(title);
      assertThat(document.get("openapi").asString()).startsWith("3.1");
    }
  }

  @Test
  void handlesRequestsOnVirtualThreads() throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpResponse<String> response =
          client.send(
              HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/test/thread"))
                  .build(),
              HttpResponse.BodyHandlers.ofString());

      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(response.body()).isEqualTo("virtual=true");
    }
  }

  @ParameterizedTest(name = "Accept-Language: {0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "              | Permission denied",
        "si-LK         | අවසර නැත",
        "ta-LK, en;q=0.8 | அனுமதி மறுக்கப்பட்டது",
        "fr            | Permission denied"
      })
  void answersInTheRequestedLanguage(String acceptLanguage, String expected) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/test/message"));
    if (acceptLanguage != null) {
      request.header("Accept-Language", acceptLanguage);
    }
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpResponse<String> response =
          client.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

      assertThat(response.statusCode()).isEqualTo(200);
      assertThat(response.body()).isEqualTo(expected);
    }
  }

  private HttpResponse<String> postJson(String path, String body) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(body))
              .build(),
          HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
  }

  @Test
  void readsAndWritesDecimalsAsStringsAndTimesInUtc() throws Exception {
    HttpResponse<String> response =
        postJson(
            "/test/json",
            "{\"unitPrice\":\"320.5\",\"quantity\":\"2\",\"at\":\"2026-11-19T09:42:09.12+05:30\"}");

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body())
        .isEqualTo(
            "{\"unitPrice\":\"320.5000\",\"quantity\":\"2.000\",\"lineAmount\":\"641.0000\","
                + "\"at\":\"2026-11-19T04:12:09.120Z\"}");
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "an unknown field   |"
            + " {\"unitPrice\":\"1\",\"quantity\":\"1\",\"at\":\"2026-11-19T04:12:09Z\",\"note\":\"x\"}"
            + " | note | UNKNOWN_FIELD",
        "money as a number  |"
            + " {\"unitPrice\":1.5,\"quantity\":\"1\",\"at\":\"2026-11-19T04:12:09Z\"}"
            + " | unitPrice | INVALID",
        "a time with no zone |"
            + " {\"unitPrice\":\"1\",\"quantity\":\"1\",\"at\":\"2026-11-19T04:12:09\"}"
            + " | at | INVALID"
      })
  void refusesABadCommand(String what, String body, String field, String code) throws Exception {
    HttpResponse<String> response = postJson("/test/json", body);
    JsonNode problem = JsonMapper.builder().build().readTree(response.body());

    assertThat(response.statusCode()).as(what).isEqualTo(400);
    assertThat(problem.get("code").asString()).isEqualTo("VAL-001");
    assertThat(problem.get("errors")).hasSize(1);
    assertThat(problem.get("errors").get(0).get("field").asString()).isEqualTo(field);
    assertThat(problem.get("errors").get(0).get("code").asString()).isEqualTo(code);
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "an unknown path               | /test/nothing        | 404 | REQ-001",
        "a bug in a controller         | /test/bug            | 500 | SYS-001",
        "an exception in a servlet filter | /test/filter-failure | 500 | SYS-001"
      })
  void everyErrorIsProblemDetailsWithTheRequestId(String what, String path, int status, String code)
      throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpResponse<String> response =
          client.send(
              HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
              HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      JsonNode body = JsonMapper.builder().build().readTree(response.body());

      assertThat(response.statusCode()).as(what).isEqualTo(status);
      assertThat(response.headers().firstValue("Content-Type"))
          .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
      assertThat(body.get("code").asString()).isEqualTo(code);
      assertThat(body.get("instance").asString()).isEqualTo(path);
      assertThat(response.headers().firstValue("X-Request-Id"))
          .hasValue(body.get("requestId").asString());
      assertThat(response.body()).doesNotContain("secret", "Exception", "trace");
    }
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "a controller          | /test/log            | it-log-1    | probe log line",
        "the error page        | /test/filter-failure | it-filter-1 | failed outside the"
            + " controllers"
      })
  void logLinesCarryTheRequestId(
      String where, String path, String requestId, String line, CapturedOutput output)
      throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
              .header("X-Request-Id", requestId)
              .build(),
          HttpResponse.BodyHandlers.ofString());
    }

    assertThat(output.getOut().lines().filter(text -> text.contains(line)))
        .as(where)
        .isNotEmpty()
        .allSatisfy(text -> {
          JsonNode json = JsonMapper.builder().build().readTree(text);
          assertThat(json.get("msg").asString()).contains(line);
          assertThat(json.get("requestId").asString()).isEqualTo(requestId);
          assertThat(json.get("traceId").asString()).hasSize(32);
        });
  }

  @Test
  void logLinesAreMasked(CapturedOutput output) throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      client.send(
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/test/log")).build(),
          HttpResponse.BodyHandlers.ofString());
    }

    assertThat(output.getOut()).contains("probe log line for ***567").doesNotContain("0771234567");
  }

  /** Test-only endpoint that reports the kind of thread serving the request. */
  @TestConfiguration
  @RestController
  static class ThreadProbe {

    @GetMapping("/test/thread")
    String thread() {
      return "virtual=" + Thread.currentThread().isVirtual();
    }
  }

  /** Test-only endpoint that answers with a message in the request's language (SET-14). */
  @TestConfiguration
  @RestController
  static class MessageProbe {

    private final Messages messages;

    MessageProbe(Messages messages) {
      this.messages = messages;
    }

    @GetMapping(value = "/test/message", produces = "text/plain;charset=UTF-8")
    String message() {
      return messages.get("error.AUTH-003.title");
    }
  }

  /** Test-only endpoint that echoes a sale line through Spring's JSON settings (CORE-02). */
  @TestConfiguration
  @RestController
  static class JsonProbe {

    record LineCommand(Money unitPrice, Quantity quantity, Instant at) {}

    record LineView(Money unitPrice, Quantity quantity, Money lineAmount, Instant at) {}

    @PostMapping("/test/json")
    LineView echo(@RequestBody LineCommand line) {
      return new LineView(
          line.unitPrice(), line.quantity(), line.unitPrice().times(line.quantity()), line.at());
    }
  }

  /** Test-only failures: a bug in a controller and an exception in a servlet filter (CORE-04). */
  @TestConfiguration
  @RestController
  static class ErrorProbe {

    @GetMapping("/test/bug")
    String bug() {
      throw new IllegalStateException("secret: select pin_hash from app_user");
    }

    @Bean
    FilterRegistrationBean<Filter> failingFilter() {
      FilterRegistrationBean<Filter> registration =
          new FilterRegistrationBean<>((request, response, chain) -> {
            throw new IllegalStateException("secret filter failure");
          });
      registration.addUrlPatterns("/test/filter-failure");
      return registration;
    }
  }

  /** Test-only endpoint that writes one log line, with a phone number (CORE-08, CORE-09). */
  @TestConfiguration
  @RestController
  static class LogProbe {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(LogProbe.class);

    @GetMapping("/test/log")
    String log() {
      log.info("probe log line for {}", "0771234567");
      return "logged";
    }
  }
}
