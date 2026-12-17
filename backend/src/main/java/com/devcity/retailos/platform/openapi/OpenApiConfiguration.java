package com.devcity.retailos.platform.openapi;

import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.money.Quantity;
import com.devcity.retailos.platform.web.ExpectedVersion;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.ArraySchema;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.servers.Server;
import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springdoc.core.models.GroupedOpenApi;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.JsonNode;

/**
 * The OpenAPI documents (CORE-10, ../Doc/api.html#openapi). springdoc writes one per group from the
 * controllers:
 *
 * <ul>
 *   <li>{@value #API_GROUP}: {@code /v3/api-docs/api}, the admin and register REST API under {@code
 *       /api/v1};
 *   <li>{@value #SYNC_GROUP}: {@code /v3/api-docs/sync}, register sync under {@code /sync/v1}.
 * </ul>
 *
 * Any other path, such as {@code /error}, is in neither. The documents say what the JSON really
 * looks like, so the generated client (CORE-11) gets the types right:
 *
 * <ul>
 *   <li>{@link Money}, {@link Quantity} and {@code BigDecimal} are strings of plain digits, never
 *       numbers (INV-03, CORE-02).
 *   <li>Every operation's {@code default} response is a {@code Problem} ({@code
 *       application/problem+json}, CORE-04), with {@code errors} for a validation failure.
 * </ul>
 *
 * Swagger UI shows the documents only in local and staging; production serves neither
 * (application-*.yml).
 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfiguration {

  public static final String API_GROUP = "api";
  public static final String SYNC_GROUP = "sync";

  static final String PROBLEM = "Problem";
  static final String FIELD_ERROR = "FieldError";

  static {
    SpringDocUtils.getConfig()
        .replaceWithSchema(
            Money.class, decimal("An amount of money with up to 4 decimal places.", 4, "320.0000"))
        .replaceWithSchema(
            Quantity.class, decimal("A quantity with up to 3 decimal places.", 3, "1.250"))
        .replaceWithSchema(BigDecimal.class, decimal("A decimal number.", 10, "0.18"))
        .replaceWithSchema(
            JsonNode.class,
            new Schema<>()
                .types(
                    new LinkedHashSet<>(
                        List.of("object", "array", "string", "number", "boolean", "null")))
                .additionalProperties(true)
                .description("Any JSON, as stored: an object, a list or a single value."))
        .replaceWithSchema(
            ExpectedVersion.class,
            new StringSchema()
                .pattern("^\"\\d{1,18}\"$")
                .example("\"3\"")
                .description(
                    "The ETag of the version the change was made from (CORE-07): a mismatch is"
                        + " 412 REQ-006, none 428 REQ-007."));
  }

  @Bean
  GroupedOpenApi apiGroup() {
    return group(
        API_GROUP,
        "/api/v1/**",
        "RetailOS API",
        "The admin and register REST API: catalog, sales, stock, customers and settings.");
  }

  @Bean
  GroupedOpenApi syncGroup() {
    return group(
        SYNC_GROUP,
        "/sync/v1/**",
        "RetailOS sync API",
        "How registers push their sales and pull master data.");
  }

  private static GroupedOpenApi group(String name, String paths, String title, String description) {
    return GroupedOpenApi.builder()
        .group(name)
        .pathsToMatch(paths)
        .addOpenApiCustomizer(common(title, description))
        .addOperationCustomizer(problemResponse())
        .build();
  }

  /** The document's title and the shared {@code Problem} schemas. */
  private static OpenApiCustomizer common(String title, String description) {
    return openApi -> {
      openApi.info(new Info().title(title).description(description).version("v1"));
      // Relative: the client sets the host, and the document is the same on every server.
      openApi.servers(List.of(new Server().url("/")));
      if (openApi.getComponents() == null) {
        openApi.components(new Components());
      }
      openApi
          .getComponents()
          .addSchemas(PROBLEM, problemSchema())
          .addSchemas(FIELD_ERROR, fieldErrorSchema());
    };
  }

  /** Every operation can fail with a Problem: an operation that lists its own errors keeps them. */
  private static OperationCustomizer problemResponse() {
    return (operation, handler) -> {
      if (operation.getResponses() == null) {
        operation.responses(new ApiResponses());
      }
      operation
          .getResponses()
          .computeIfAbsent(
              "default",
              status ->
                  new ApiResponse()
                      .description("The request failed: Problem Details (RFC 9457).")
                      .content(
                          new Content()
                              .addMediaType(
                                  org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                                  new MediaType().schema(reference(PROBLEM)))));
      return operation;
    };
  }

  /** What {@code ProblemWriter} sends (CORE-04, ../Doc/api.html#errors). */
  static Schema<?> problemSchema() {
    return required(List.of("type", "title", "status", "code"))
        .description("An error response: RFC 9457 Problem Details with a stable code.")
        .addProperty("type", new StringSchema().example("urn:retailos:error:VAL-001").format("uri"))
        .addProperty("title", new StringSchema().description("In the caller's language."))
        .addProperty("status", new IntegerSchema().example(400))
        .addProperty("detail", new StringSchema().description("In the caller's language."))
        .addProperty(
            "instance", new StringSchema().description("The path, without the query string."))
        .addProperty(
            "code",
            new StringSchema()
                .description("The stable error code to act on; the title and detail may change.")
                .example("VAL-001"))
        .addProperty(
            "requestId",
            new StringSchema().description("The X-Request-Id of the request, for support."))
        .addProperty(
            "errors",
            new ArraySchema()
                .items(reference(FIELD_ERROR))
                .description("For VAL-001: what is wrong with each field."));
  }

  static Schema<?> fieldErrorSchema() {
    return required(List.of("field", "code", "message"))
        .addProperty(
            "field",
            new StringSchema().description("Path of the field.").example("lines[0].quantity"))
        .addProperty("code", new StringSchema().example("TOO_SMALL"))
        .addProperty("message", new StringSchema().description("In the caller's language."));
  }

  private static ObjectSchema required(List<String> fields) {
    ObjectSchema schema = new ObjectSchema();
    schema.setRequired(fields);
    return schema;
  }

  private static Schema<?> decimal(String description, int places, String example) {
    return new StringSchema()
        .description(description + " A string, never a JSON number.")
        .pattern("^-?\\d{1,30}(\\.\\d{1," + places + "})?$")
        .example(example);
  }

  private static Schema<?> reference(String schema) {
    return new Schema<>().$ref("#/components/schemas/" + schema);
  }
}
