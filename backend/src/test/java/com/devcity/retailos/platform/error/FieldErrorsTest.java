package com.devcity.retailos.platform.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.devcity.retailos.platform.money.Money;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * CORE-05: Bean Validation on request bodies and parameters gives {@code VAL-001} with one field
 * error per problem: the path the admin forms use, a stable code and a message in the caller's
 * language.
 */
class FieldErrorsTest {

  @RestController
  static class SupplierController {

    record Address(@NotBlank String city) {}

    record Line(
        @NotBlank String sku, @Min(1) @Max(1000) Integer cases, @Positive Money unitPrice) {}

    record NewSupplier(
        @NotBlank @Size(min = 2, max = 40) String name,
        @Email String email,
        @NotNull @Valid Address address,
        @NotNull @Size(min = 1, max = 3) List<@Valid Line> lines,
        @DecimalMin("0.01") BigDecimal creditLimit,
        @Positive Integer leadDays,
        @Pattern(regexp = "\\d{9}-\\d{4}") String vatNumber) {}

    @PostMapping("/test/suppliers")
    String create(@Valid @RequestBody NewSupplier supplier) {
      return supplier.name();
    }

    @GetMapping("/test/suppliers")
    String list(@RequestParam @Min(1) @Max(200) int limit) {
      return "limit=" + limit;
    }

    @GetMapping("/test/device")
    String device(@RequestHeader("X-Device-Id") String device) {
      return device;
    }
  }

  static final String VALID_LINE = "{\"sku\": \"SKU-1\", \"cases\": 2, \"unitPrice\": \"320.5\"}";

  final WebApplicationContextRunner runner = ProblemMvc.runner(SupplierController.class);

  void call(RequestBuilder request, Consumer<MockHttpServletResponse> check) {
    ProblemMvc.call(runner, request, check);
  }

  static MockHttpServletRequestBuilder postSupplier(String json) {
    return post("/test/suppliers").contentType("application/json").content(json);
  }

  /** Each field error as "field code message", in the order the response lists them. */
  static List<String> errors(MockHttpServletResponse response) {
    JsonNode body = ProblemMvc.body(response);
    assertThat(response.getStatus()).isEqualTo(400);
    assertThat(body.get("code").asString()).isEqualTo("VAL-001");
    List<String> errors = new ArrayList<>();
    for (JsonNode error : body.get("errors")) {
      errors.add(
          error.get("field").asString()
              + " "
              + error.get("code").asString()
              + " "
              + error.get("message").asString());
    }
    return errors;
  }

  @Test
  void listsEveryBrokenConstraintWithItsPathCodeAndMessage() {
    call(
        postSupplier(
            """
            {"name": "A", "email": "not-an-e-mail", "address": {"city": ""},
             "lines": [{"sku": "", "cases": 0, "unitPrice": "1"}],
             "creditLimit": "0", "leadDays": 0, "vatNumber": "12"}
            """),
        response ->
            assertThat(errors(response))
                .containsExactly(
                    "address.city REQUIRED Required",
                    "creditLimit TOO_SMALL Must be at least 0.01",
                    "email INVALID_EMAIL Enter an e-mail address like name@example.lk",
                    "leadDays TOO_SMALL_EXCLUSIVE Must be more than 0",
                    "lines[0].cases TOO_SMALL Must be at least 1",
                    "lines[0].sku REQUIRED Required",
                    "name TOO_SHORT Use at least 2 characters",
                    "vatNumber INVALID Check this value"));
  }

  @Test
  void countsCharactersInTextAndItemsInLists() {
    call(
        postSupplier(
            "{\"name\": \""
                + "x".repeat(41)
                + "\", \"address\": {\"city\": \"Kandy\"}, \"lines\": []}"),
        response ->
            assertThat(errors(response))
                .containsExactly(
                    "lines TOO_FEW Add at least 1 item",
                    "name TOO_LONG Use at most 40 characters"));
  }

  @Test
  void aMissingObjectIsRequired() {
    call(
        postSupplier("{\"name\": \"Lanka Traders\", \"lines\": [" + VALID_LINE + "]}"),
        response -> assertThat(errors(response)).containsExactly("address REQUIRED Required"));
  }

  @Test
  void aValidBodyPasses() {
    call(
        postSupplier(
            "{\"name\": \"Lanka Traders\", \"email\": \"orders@lanka.lk\","
                + " \"address\": {\"city\": \"Kandy\"}, \"lines\": ["
                + VALID_LINE
                + "], \"creditLimit\": \"5000\", \"leadDays\": 3, \"vatNumber\":"
                + " \"114128890-7000\"}"),
        response -> {
          assertThat(response.getStatus()).isEqualTo(200);
        });
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "si | lines TOO_MANY උපරිම අයිතම 3ක් එක් කරන්න",
        "ta | lines TOO_MANY அதிகபட்சம் 3 பொருட்களைச் சேர்க்கவும்"
      })
  void answersInTheCallersLanguage(String language, String expected) {
    String line = VALID_LINE;
    call(
        postSupplier(
                "{\"name\": \"Lanka Traders\", \"address\": {\"city\": \"Kandy\"}, \"lines\": ["
                    + String.join(",", line, line, line, line)
                    + "]}")
            .header("Accept-Language", language),
        response -> assertThat(errors(response)).containsExactly(expected));
  }

  @Test
  void usesTheSingularForOne() {
    call(
        postSupplier(
                "{\"name\": \"Lanka Traders\", \"address\": {\"city\": \"Kandy\"}, \"lines\": []}")
            .header("Accept-Language", "ta"),
        response ->
            assertThat(errors(response))
                .containsExactly("lines TOO_FEW குறைந்தது 1 பொருளைச் சேர்க்கவும்"));
  }

  @Test
  void checksConstraintsOnMoney() {
    call(
        postSupplier(
            "{\"name\": \"Lanka Traders\", \"address\": {\"city\": \"Kandy\"},"
                + " \"lines\": [{\"sku\": \"SKU-1\", \"cases\": 1, \"unitPrice\": \"0\"}]}"),
        response ->
            assertThat(errors(response))
                .containsExactly("lines[0].unitPrice TOO_SMALL_EXCLUSIVE Must be more than 0"));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "too big            | /test/suppliers?limit=500 | limit TOO_BIG Must be at most 200",
        "too small          | /test/suppliers?limit=0   | limit TOO_SMALL Must be at least 1",
        "not a number       | /test/suppliers?limit=ten | limit INVALID Check this value",
        "missing            | /test/suppliers           | limit REQUIRED Required",
        "a missing header   | /test/device              | X-Device-Id REQUIRED Required"
      })
  void checksParametersAndHeaders(String what, String path, String expected) {
    call(get(path), response -> assertThat(errors(response)).as(what).containsExactly(expected));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "an unknown field     | {\"name\": \"A\", \"qty\": 2}                                      "
            + "  | qty UNKNOWN_FIELD This field is not accepted here",
        "an unknown nested field | {\"address\": {\"city\": \"Kandy\", \"town\": \"x\"}}"
            + "             | address.town UNKNOWN_FIELD This field is not accepted here",
        "money as a number    | {\"lines\": [{\"unitPrice\": 320.5}]}"
            + "                         | lines[0].unitPrice INVALID Check this value",
        "money too large      | {\"lines\": [{\"unitPrice\": \"1000000000000000\"}]}"
            + "           | lines[0].unitPrice INVALID Check this value",
        "text for a number    | {\"lines\": [{\"cases\": \"many\"}]}"
            + "                          | lines[0].cases INVALID Check this value"
      })
  void anUnreadableValueNamesItsPath(String what, String json, String expected) {
    call(
        postSupplier(json),
        response -> assertThat(errors(response)).as(what).containsExactly(expected));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "broken JSON     | {\"name\": ",
        "a repeated field | {\"name\": \"A\", \"name\": \"B\"}"
      })
  void brokenJsonHasNoFieldToPointAt(String what, String json) {
    call(
        postSupplier(json),
        response -> {
          assertThat(errors(response)).as(what).isEmpty();
          assertThat(ProblemMvc.body(response).get("detail").asString()).isNotBlank();
        });
  }
}
