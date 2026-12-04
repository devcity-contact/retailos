package com.devcity.retailos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.platform.i18n.LanguageConfiguration;
import com.devcity.retailos.platform.i18n.Languages;
import com.devcity.retailos.platform.i18n.Messages;
import java.util.Locale;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.MessageSourceAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.LocaleResolver;

/**
 * SET-14: {@code Accept-Language} picks English, Sinhala or Tamil, and messages come from the
 * matching bundle with English as the fallback. Uses the real application.yml settings.
 */
class LanguageSelectionTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner()
          .withInitializer(new ConfigDataApplicationContextInitializer())
          .withSystemProperties("spring.profiles.active=test")
          .withConfiguration(AutoConfigurations.of(MessageSourceAutoConfiguration.class))
          .withUserConfiguration(LanguageConfiguration.class, Messages.class);

  @AfterEach
  void clearRequestLanguage() {
    LocaleContextHolder.resetLocaleContext();
  }

  @ParameterizedTest(name = "Accept-Language: {0}")
  @CsvSource(
      delimiter = '|',
      value = {
        "                               | en",
        "si                             | si",
        "si-LK                          | si",
        "ta-LK, en;q=0.8                | ta",
        "en-US                          | en",
        "fr                             | en",
        "fr, ta;q=0.5                   | ta",
        "de-DE, si;q=0.9, en;q=0.8      | si",
        "en;q=0.3, ta;q=0.9             | ta"
      })
  void picksASupportedLanguageFromTheHeader(String acceptLanguage, String expected) {
    runner.run(context -> {
      MockHttpServletRequest request = new MockHttpServletRequest();
      if (acceptLanguage != null) {
        request.addHeader("Accept-Language", acceptLanguage);
      }

      Locale language = context.getBean(LocaleResolver.class).resolveLocale(request);

      assertThat(language.toLanguageTag()).isEqualTo(expected);
    });
  }

  @Test
  void looksUpEachLanguageWithItsArguments() {
    runner.run(context -> {
      Messages messages = context.getBean(Messages.class);
      String key = "error.AUTH-003.detail";

      assertThat(messages.get(Languages.ENGLISH, key, "refund.create"))
          .isEqualTo("Missing permission: refund.create");
      assertThat(messages.get(Languages.SINHALA, key, "refund.create"))
          .isEqualTo("අවසරය නැත: refund.create");
      assertThat(messages.get(Languages.TAMIL, key, "refund.create"))
          .isEqualTo("அனுமதி இல்லை: refund.create");
    });
  }

  @Test
  void anUnsupportedLanguageGetsEnglishEvenOnASinhalaServer() {
    Locale serverLanguage = Locale.getDefault();
    Locale.setDefault(Languages.SINHALA);
    try {
      runner.run(context ->
          assertThat(context.getBean(Messages.class).get(Locale.FRENCH, "error.AUTH-003.title"))
              .isEqualTo("Permission denied"));
    } finally {
      Locale.setDefault(serverLanguage);
    }
  }

  @Test
  void usesTheRequestLanguageAndEnglishOutsideARequest() {
    runner.run(context -> {
      Messages messages = context.getBean(Messages.class);

      assertThat(Messages.currentLanguage()).isEqualTo(Languages.DEFAULT);
      assertThat(messages.get("error.INV-004.title")).isEqualTo("Not enough stock");

      LocaleContextHolder.setLocale(Languages.TAMIL);
      assertThat(messages.get("error.INV-004.title")).isEqualTo("போதுமான கையிருப்பு இல்லை");
    });
  }

  @Test
  void anUnknownKeyFailsLoudly() {
    runner.run(context ->
        assertThatThrownBy(() -> context.getBean(Messages.class).get("error.NOPE-999.title"))
            .isInstanceOf(NoSuchMessageException.class));
  }
}
