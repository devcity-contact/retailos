package com.devcity.retailos.platform.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.devcity.retailos.platform.error.internal.web.ErrorPageController;
import com.devcity.retailos.platform.i18n.LanguageConfiguration;
import com.devcity.retailos.platform.i18n.Messages;
import com.devcity.retailos.platform.json.JsonConfiguration;
import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.web.RequestIdFilter;
import com.devcity.retailos.platform.web.RequestIds;
import jakarta.servlet.RequestDispatcher;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.MessageSourceAutoConfiguration;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * CORE-04: every error is Problem Details with a stable code, the request id and text in the
 * caller's language, and never an exception message. Runs Spring MVC with the real settings
 * (application.yml, JSON, languages) but without a server or database.
 */
class ProblemResponsesTest {

  /** A module's codes, as an enum like {@code SalesError} would declare them. */
  enum TestError implements ErrorCode {
    PERMISSION("AUTH-003", HttpStatus.FORBIDDEN),
    STOCK("INV-004", HttpStatus.CONFLICT);

    private final String code;
    private final HttpStatus status;

    TestError(String code, HttpStatus status) {
      this.code = code;
      this.status = status;
    }

    @Override
    public String code() {
      return code;
    }

    @Override
    public HttpStatus status() {
      return status;
    }
  }

  @RestController
  static class ProbeController {

    @GetMapping("/test/refund")
    String refund() {
      throw new DomainException(TestError.PERMISSION, "refund.create");
    }

    @GetMapping("/test/stock")
    String stock() {
      throw new DomainException(TestError.STOCK);
    }

    @GetMapping("/test/bug")
    String bug() {
      throw new IllegalStateException("select pin_hash from app_user where phone = '0771234567'");
    }

    @GetMapping("/test/page")
    String page(@RequestParam int size) {
      return "size=" + size;
    }

    @GetMapping("/test/line")
    Line line() {
      return new Line(Money.of("320.5"));
    }

    @PostMapping("/test/price")
    String price(@RequestBody Line line) {
      return line.unitPrice().toString();
    }

    record Line(Money unitPrice) {}
  }

  final WebApplicationContextRunner runner =
      new WebApplicationContextRunner()
          .withInitializer(new ConfigDataApplicationContextInitializer())
          .withSystemProperties("spring.profiles.active=test")
          .withConfiguration(
              AutoConfigurations.of(
                  JacksonAutoConfiguration.class,
                  HttpMessageConvertersAutoConfiguration.class,
                  MessageSourceAutoConfiguration.class,
                  DispatcherServletAutoConfiguration.class,
                  WebMvcAutoConfiguration.class))
          .withUserConfiguration(
              JsonConfiguration.class,
              LanguageConfiguration.class,
              Messages.class,
              ProblemWriter.class,
              ApiExceptionHandler.class,
              ErrorPageController.class,
              ProbeController.class);

  final JsonMapper json = JsonMapper.builder().build();

  void call(RequestBuilder request, Consumer<MockHttpServletResponse> check) {
    runner.run(context -> {
      MockMvc mvc =
          MockMvcBuilders.webAppContextSetup((WebApplicationContext) context)
              .addFilters(new RequestIdFilter())
              .build();
      check.accept(mvc.perform(request).andReturn().getResponse());
    });
  }

  JsonNode body(MockHttpServletResponse response) {
    try {
      return json.readTree(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    } catch (java.io.UnsupportedEncodingException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  void aRefusedRuleIsProblemDetailsWithItsCodeAndDetail() {
    call(
        get("/test/refund"),
        response -> {
          assertThat(response.getStatus()).isEqualTo(403);
          assertThat(response.getContentType()).isEqualTo("application/problem+json");
          JsonNode body = body(response);
          assertThat(body.get("type").asString()).isEqualTo("urn:retailos:error:AUTH-003");
          assertThat(body.get("title").asString()).isEqualTo("Permission denied");
          assertThat(body.get("status").asInt()).isEqualTo(403);
          assertThat(body.get("detail").asString()).isEqualTo("Missing permission: refund.create");
          assertThat(body.get("instance").asString()).isEqualTo("/test/refund");
          assertThat(body.get("code").asString()).isEqualTo("AUTH-003");
          assertThat(body.get("requestId").asString())
              .isNotBlank()
              .isEqualTo(response.getHeader(RequestIds.HEADER));
        });
  }

  @Test
  void aCodeWithoutADetailHasNoDetail() {
    call(
        get("/test/stock"),
        response -> {
          assertThat(response.getStatus()).isEqualTo(409);
          assertThat(body(response).get("title").asString()).isEqualTo("Not enough stock");
          assertThat(body(response).has("detail")).isFalse();
        });
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "si-LK | අවසර නැත          | අවසරය නැත: refund.create",
        "ta    | அனுமதி மறுக்கப்பட்டது | அனுமதி இல்லை: refund.create",
        "fr    | Permission denied | Missing permission: refund.create"
      })
  void answersInTheCallersLanguage(String language, String title, String detail) {
    call(
        get("/test/refund").header("Accept-Language", language),
        response -> {
          JsonNode body = body(response);
          assertThat(body.get("title").asString()).isEqualTo(title);
          assertThat(body.get("detail").asString()).isEqualTo(detail);
          assertThat(body.get("code").asString()).isEqualTo("AUTH-003");
        });
  }

  @Test
  void aBugIsSys001WithoutTheExceptionText() {
    call(
        get("/test/bug"),
        response -> {
          assertThat(response.getStatus()).isEqualTo(500);
          assertThat(response.getContentType()).isEqualTo("application/problem+json");
          JsonNode body = body(response);
          assertThat(body.get("code").asString()).isEqualTo("SYS-001");
          assertThat(body.get("detail").asString()).contains("request id");
          String text = body.toString();
          assertThat(text)
              .doesNotContain("select", "pin_hash", "0771234567", "IllegalState", "Exception")
              .doesNotContain("at com.devcity");
        });
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "money as a number  | {\"unitPrice\": 320.5}",
        "an unknown field   | {\"unitPrice\": \"320.5\", \"qty\": \"2\"}",
        "broken JSON        | {\"unitPrice\": ",
        "money too large    | {\"unitPrice\": \"1000000000000000\"}"
      })
  void anUnreadableBodyIsVal001(String what, String content) {
    call(
        post("/test/price").contentType("application/json").content(content),
        response -> {
          assertThat(response.getStatus()).as(what).isEqualTo(400);
          JsonNode body = body(response);
          assertThat(body.get("code").asString()).isEqualTo("VAL-001");
          assertThat(body.get("title").asString()).isEqualTo("Some fields are not valid");
          assertThat(body.toString()).doesNotContain("320.5", "qty", "Jackson", "Exception");
        });
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "a missing parameter     | /test/page         | 400 | VAL-001",
        "a parameter not a number | /test/page?size=ten | 400 | VAL-001",
        "an unknown path         | /test/nothing      | 404 | REQ-001"
      })
  void aRequestSpringCannotRouteGetsItsCode(String what, String path, int status, String code) {
    call(
        get(path),
        response -> {
          assertThat(response.getStatus()).as(what).isEqualTo(status);
          assertThat(response.getContentType()).isEqualTo("application/problem+json");
          assertThat(body(response).get("code").asString()).isEqualTo(code);
          assertThat(body(response).get("instance").asString()).doesNotContain("?");
        });
  }

  @Test
  void aWrongMethodIsReq002WithTheAllowedMethods() {
    call(
        post("/test/stock"),
        response -> {
          assertThat(response.getStatus()).isEqualTo(405);
          assertThat(body(response).get("code").asString()).isEqualTo("REQ-002");
          assertThat(response.getHeader("Allow")).contains("GET");
        });
  }

  @Test
  void aBodyThatIsNotJsonIsReq005() {
    call(
        post("/test/price").contentType("text/plain").content("320.5"),
        response -> {
          assertThat(response.getStatus()).isEqualTo(415);
          assertThat(body(response).get("code").asString()).isEqualTo("REQ-005");
        });
  }

  @Test
  void aFormatWeCannotAnswerInIsReq003AndStillJson() {
    call(
        get("/test/line").accept("application/xml"),
        response -> {
          assertThat(response.getStatus()).isEqualTo(406);
          assertThat(response.getContentType()).isEqualTo("application/problem+json");
          assertThat(body(response).get("code").asString()).isEqualTo("REQ-003");
        });
  }

  @Test
  void keepsThePlainRequestIdTheClientSent() {
    call(
        get("/test/stock").header(RequestIds.HEADER, "01JDEV-abc.123"),
        response -> {
          assertThat(response.getHeader(RequestIds.HEADER)).isEqualTo("01JDEV-abc.123");
          assertThat(body(response).get("requestId").asString()).isEqualTo("01JDEV-abc.123");
        });
  }

  @Test
  void replacesARequestIdThatCouldForgeLogLines() {
    String forged = "x\" level=ERROR msg=\"forged";
    call(
        get("/test/stock").header(RequestIds.HEADER, forged),
        response -> {
          String id = response.getHeader(RequestIds.HEADER);
          assertThat(id).isNotEqualTo(forged).matches("[0-9a-f-]{36}");
          assertThat(body(response).get("requestId").asString()).isEqualTo(id);
        });
  }

  @ParameterizedTest(name = "forwarded with {0}")
  @CsvSource({"500, SYS-001", "413, REQ-004", "404, REQ-001", "503, SYS-002", "418, SYS-001"})
  void theErrorPageAnswersForFailuresOutsideTheControllers(int status, String code) {
    call(
        get("/error")
            .requestAttr(RequestDispatcher.ERROR_STATUS_CODE, status)
            .requestAttr(RequestDispatcher.ERROR_REQUEST_URI, "/sync/v1/push")
            .requestAttr(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException("secret")),
        response -> {
          JsonNode body = body(response);
          assertThat(body.get("code").asString()).isEqualTo(code);
          assertThat(body.get("instance").asString()).isEqualTo("/sync/v1/push");
          assertThat(body.toString()).doesNotContain("secret");
          assertThat(response.getContentType()).isEqualTo("application/problem+json");
        });
  }

  @Test
  void aFilterWritesTheSameProblemDirectly() {
    runner.run(context -> {
      MockHttpServletRequest request = new MockHttpServletRequest("POST", "/sync/v1/push");
      request.addHeader("Accept-Language", "si");
      MockHttpServletResponse response = new MockHttpServletResponse();

      context.getBean(ProblemWriter.class).write(request, response, TestError.PERMISSION, "sync");

      assertThat(response.getStatus()).isEqualTo(403);
      assertThat(response.getContentType()).startsWith("application/problem+json");
      JsonNode body = body(response);
      assertThat(body.get("code").asString()).isEqualTo("AUTH-003");
      assertThat(body.get("title").asString()).isEqualTo("අවසර නැත");
      assertThat(body.get("detail").asString()).isEqualTo("අවසරය නැත: sync");
      assertThat(body.get("instance").asString()).isEqualTo("/sync/v1/push");
    });
  }

  @Test
  void theErrorPageCalledDirectlyIsNotFound() {
    call(
        get("/error"),
        response -> {
          assertThat(response.getStatus()).isEqualTo(404);
          assertThat(body(response).get("code").asString()).isEqualTo("REQ-001");
        });
  }
}
