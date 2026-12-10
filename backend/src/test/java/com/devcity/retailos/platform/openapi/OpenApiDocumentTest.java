package com.devcity.retailos.platform.openapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.devcity.retailos.platform.error.ProblemMvc;
import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.money.Quantity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.configuration.SpringDocSpecPropertiesConfiguration;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.core.properties.SwaggerUiConfigProperties;
import org.springdoc.core.properties.SwaggerUiOAuthProperties;
import org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springdoc.webmvc.ui.SwaggerConfig;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * CORE-10: one OpenAPI document per API group, with money as strings and Problem Details for
 * errors; Swagger UI only in local and staging.
 */
class OpenApiDocumentTest {

  record LineView(Money unitPrice, Quantity quantity, BigDecimal taxRate) {}

  record NoteCommand(@NotBlank String text) {}

  /** Test-only endpoints, one per group and one outside them. */
  @RestController
  static class Probes {

    @GetMapping("/api/v1/test-lines")
    LineView line() {
      return new LineView(Money.of("320.0000"), Quantity.of("1.250"), new BigDecimal("0.18"));
    }

    @PostMapping("/api/v1/test-notes")
    String note(@Valid @RequestBody NoteCommand note) {
      return note.text();
    }

    @PostMapping("/sync/v1/test-push")
    String push() {
      return "pushed";
    }

    @GetMapping("/internal/test-hidden")
    String hidden() {
      return "hidden";
    }
  }

  static WebApplicationContextRunner runner(String profile) {
    return ProblemMvc.runner(Probes.class, OpenApiConfiguration.class)
        .withSystemProperties("spring.profiles.active=" + profile)
        .withConfiguration(
            AutoConfigurations.of(
                ConfigurationPropertiesAutoConfiguration.class,
                SpringDocConfiguration.class,
                SpringDocConfigProperties.class,
                SpringDocSpecPropertiesConfiguration.class,
                SpringDocWebMvcConfiguration.class,
                MultipleOpenApiSupportConfiguration.class,
                SwaggerConfig.class,
                SwaggerUiConfigProperties.class,
                SwaggerUiOAuthProperties.class));
  }

  private static JsonNode document(String group) {
    List<JsonNode> documents = new ArrayList<>();
    ProblemMvc.call(
        runner("test"),
        get("/v3/api-docs/" + group),
        response -> {
          assertThat(response.getStatus()).isEqualTo(200);
          documents.add(ProblemMvc.body(response));
        });
    return documents.getFirst();
  }

  private static List<String> names(JsonNode object) {
    return object.properties().stream().map(Map.Entry::getKey).toList();
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource({
    "api,  RetailOS API,      /api/v1/test-lines /api/v1/test-notes",
    "sync, RetailOS sync API, /sync/v1/test-push"
  })
  void eachGroupHasItsOwnPaths(String group, String title, String paths) {
    JsonNode document = document(group);

    assertThat(document.get("info").get("title").asString()).isEqualTo(title);
    assertThat(document.get("info").get("version").asString()).isEqualTo("v1");
    assertThat(document.get("servers").get(0).get("url").asString()).isEqualTo("/");
    assertThat(names(document.get("paths"))).containsExactly(paths.split(" "));
  }

  @Test
  void moneyQuantitiesAndDecimalsAreStrings() {
    JsonNode line = document("api").get("components").get("schemas").get("LineView");

    JsonNode fields = line.get("properties");
    assertThat(fields.get("unitPrice").get("type").asString()).isEqualTo("string");
    assertThat(fields.get("unitPrice").get("pattern").asString())
        .isEqualTo("^-?\\d{1,30}(\\.\\d{1,4})?$");
    assertThat(fields.get("unitPrice").get("example").asString()).isEqualTo("320.0000");
    assertThat(fields.get("quantity").get("type").asString()).isEqualTo("string");
    assertThat(fields.get("quantity").get("pattern").asString())
        .isEqualTo("^-?\\d{1,30}(\\.\\d{1,3})?$");
    assertThat(fields.get("taxRate").get("type").asString()).isEqualTo("string");
  }

  @Test
  void everyOperationCanFailWithAProblem() {
    JsonNode document = document("api");

    JsonNode failure =
        document.get("paths").get("/api/v1/test-notes").get("post").get("responses").get("default");
    assertThat(
            failure
                .get("content")
                .get("application/problem+json")
                .get("schema")
                .get("$ref")
                .asString())
        .isEqualTo("#/components/schemas/Problem");
    JsonNode problem = document.get("components").get("schemas").get("Problem");
    assertThat(names(problem.get("properties")))
        .contains("type", "title", "status", "detail", "instance", "code", "requestId", "errors");
    assertThat(problem.get("properties").get("errors").get("items").get("$ref").asString())
        .isEqualTo("#/components/schemas/FieldError");
  }

  @ParameterizedTest(name = "{0}: {1} {2}")
  @CsvSource({
    "local,   /swagger-ui.html, 302",
    "staging, /swagger-ui.html, 302",
    "test,    /swagger-ui.html, 404",
    "prod,    /swagger-ui.html, 404",
    "prod,    /v3/api-docs/api, 404",
  })
  void swaggerUiOnlyInLocalAndStaging(String profile, String path, int status) {
    ProblemMvc.call(
        runner(profile), get(path), response -> assertThat(response.getStatus()).isEqualTo(status));
  }
}
