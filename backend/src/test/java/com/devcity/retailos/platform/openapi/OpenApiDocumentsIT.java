package com.devcity.retailos.platform.openapi;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CORE-11: the OpenAPI documents in {@code backend/openapi/} are the ones the application serves.
 * The TypeScript client ({@code packages/api-client}) is generated from those files, and CI checks
 * them for breaking changes against the base branch (INV-13).
 *
 * <p>After changing an endpoint, write the new documents and commit them with the change:
 *
 * <pre>./gradlew test --tests '*OpenApiDocumentsIT' -PupdateOpenApi</pre>
 *
 * Then regenerate the client: {@code pnpm --filter @retailos/api-client generate}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class OpenApiDocumentsIT {

  /** The committed documents, one per API group: {@code <group>.json}. */
  static final Path DOCUMENTS = Path.of("openapi");

  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** Two-space indent and {@code "name": value}, as JSON.stringify(document, null, 2) writes. */
  private static final DefaultPrettyPrinter LAYOUT =
      new DefaultPrettyPrinter(
              Separators.createDefaultInstance()
                  .withObjectNameValueSpacing(Separators.Spacing.AFTER)
                  .withObjectEmptySeparator("")
                  .withArrayEmptySeparator(""))
          .withObjectIndenter(new DefaultIndenter("  ", "\n"))
          .withArrayIndenter(new DefaultIndenter("  ", "\n"));

  @Container @ServiceConnection
  static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

  @LocalServerPort int port;

  @ParameterizedTest
  @ValueSource(strings = {OpenApiConfiguration.API_GROUP, OpenApiConfiguration.SYNC_GROUP})
  void theCommittedDocumentIsTheServedOne(String group) throws Exception {
    JsonNode served = served(group);
    Path committed = DOCUMENTS.resolve(group + ".json");

    if (Boolean.getBoolean("retailos.openapi.update")) {
      Files.createDirectories(DOCUMENTS);
      Files.writeString(committed, text(served), StandardCharsets.UTF_8);
    }

    assertThat(Files.exists(committed))
        .as(
            "%s is missing: run ./gradlew test --tests '*OpenApiDocumentsIT' -PupdateOpenApi",
            committed)
        .isTrue();
    assertThat(JSON.readTree(Files.readString(committed, StandardCharsets.UTF_8)))
        .as(
            "%s is out of date: run ./gradlew test --tests '*OpenApiDocumentsIT' -PupdateOpenApi,"
                + " then pnpm --filter @retailos/api-client generate, and commit both",
            committed)
        .isEqualTo(served);
  }

  private JsonNode served(String group) throws IOException, InterruptedException {
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpResponse<String> response =
          client.send(
              HttpRequest.newBuilder(
                      URI.create("http://localhost:" + port + "/v3/api-docs/" + group))
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      assertThat(response.statusCode()).isEqualTo(200);
      return JSON.readTree(response.body());
    }
  }

  /** With LF line ends on every system, as .gitattributes keeps them in git. */
  private static String text(JsonNode document) {
    return JSON.writer().with(LAYOUT).writeValueAsString(document) + "\n";
  }
}
