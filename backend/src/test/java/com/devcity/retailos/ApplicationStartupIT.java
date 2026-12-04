package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;

import com.devcity.retailos.platform.i18n.Messages;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * SET-03: the application starts against an empty PostgreSQL 18 and serves requests on virtual
 * threads. SET-14: a request's {@code Accept-Language} picks the language of server messages.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
@Import({ApplicationStartupIT.ThreadProbe.class, ApplicationStartupIT.MessageProbe.class})
class ApplicationStartupIT {

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  @Autowired JdbcClient jdbc;

  @LocalServerPort int port;

  @Test
  void startsAgainstAnEmptyPostgres18Database() {
    String version = jdbc.sql("show server_version").query(String.class).single();
    Integer tables =
        jdbc.sql("select count(*) from information_schema.tables where table_schema = 'public'")
            .query(Integer.class)
            .single();

    assertThat(version).startsWith("18");
    assertThat(tables).isZero();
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
}
