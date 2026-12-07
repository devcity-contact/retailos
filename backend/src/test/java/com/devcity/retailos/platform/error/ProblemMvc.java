package com.devcity.retailos.platform.error;

import com.devcity.retailos.platform.error.internal.web.ErrorPageController;
import com.devcity.retailos.platform.i18n.LanguageConfiguration;
import com.devcity.retailos.platform.i18n.Messages;
import com.devcity.retailos.platform.json.JsonConfiguration;
import com.devcity.retailos.platform.web.RequestIdFilter;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.MessageSourceAutoConfiguration;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spring MVC with the real settings (application.yml, JSON, languages, Bean Validation, error
 * handling) but without a server or database, for the error and validation tests.
 */
public final class ProblemMvc {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private ProblemMvc() {}

  public static WebApplicationContextRunner runner(Class<?>... controllers) {
    return new WebApplicationContextRunner()
        .withInitializer(new ConfigDataApplicationContextInitializer())
        .withSystemProperties("spring.profiles.active=test")
        .withConfiguration(
            AutoConfigurations.of(
                JacksonAutoConfiguration.class,
                HttpMessageConvertersAutoConfiguration.class,
                MessageSourceAutoConfiguration.class,
                ValidationAutoConfiguration.class,
                DispatcherServletAutoConfiguration.class,
                WebMvcAutoConfiguration.class))
        .withUserConfiguration(
            JsonConfiguration.class,
            LanguageConfiguration.class,
            Messages.class,
            ProblemWriter.class,
            ApiExceptionHandler.class,
            ErrorPageController.class)
        .withUserConfiguration(controllers);
  }

  /** Sends one request through the request-id filter and Spring MVC. */
  public static void call(
      WebApplicationContextRunner runner,
      RequestBuilder request,
      Consumer<MockHttpServletResponse> check) {
    runner.run(context -> {
      MockMvc mvc =
          MockMvcBuilders.webAppContextSetup((WebApplicationContext) context)
              .addFilters(new RequestIdFilter())
              .build();
      check.accept(mvc.perform(request).andReturn().getResponse());
    });
  }

  public static JsonNode body(MockHttpServletResponse response) {
    try {
      return JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    } catch (UnsupportedEncodingException e) {
      throw new IllegalStateException(e);
    }
  }
}
