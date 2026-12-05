package com.devcity.retailos.platform.json;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.platform.money.Money;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.exc.UnrecognizedPropertyException;
import tools.jackson.databind.json.JsonMapper;

/**
 * CORE-02: Spring's own JSON mapper, the one every controller uses, follows {@link JsonSettings},
 * even where Spring Boot's defaults differ (Boot ignores unknown fields; we refuse them).
 */
class JsonConfigurationTest {

  record Command(Money amount) {}

  private final ApplicationContextRunner context =
      new ApplicationContextRunner()
          .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
          .withUserConfiguration(JsonConfiguration.class);

  @Test
  void springsMapperWritesMoneyAsAString() {
    context.run(spring -> {
      JsonMapper json = spring.getBean(JsonMapper.class);
      assertThat(json.writeValueAsString(new Command(Money.of("320"))))
          .isEqualTo("{\"amount\":\"320.0000\"}");
    });
  }

  @Test
  void springsMapperRefusesUnknownFields() {
    context.run(spring -> {
      JsonMapper json = spring.getBean(JsonMapper.class);
      assertThatThrownBy(
              () -> json.readValue("{\"amount\":\"1.0000\",\"amout\":\"2\"}", Command.class))
          .isInstanceOf(UnrecognizedPropertyException.class);
    });
  }

  @Test
  void withoutOurSettingsSpringBootWouldIgnoreThem() {
    new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
        .run(spring -> {
          JsonMapper json = spring.getBean(JsonMapper.class);
          assertThat(json.readValue("{\"amout\":\"2\"}", Command.class).amount()).isNull();
        });
  }
}
