package com.devcity.retailos.platform.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.platform.i18n.Messages;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.MessageSourceAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.support.ResourceBundleMessageSource;

/** AUTN-13: an e-mail's template, text and sender, without a mail server. */
class MailTest {

  static Messages messages() {
    ResourceBundleMessageSource source = new ResourceBundleMessageSource();
    source.setBasename("i18n/messages");
    source.setDefaultEncoding("UTF-8");
    source.setFallbackToSystemLocale(false);
    return new Messages(source);
  }

  @Test
  void aTemplateNameIsLowerCaseWithHyphens() {
    assertThatThrownBy(() -> new Mail("a@b.lk", Locale.ENGLISH, "Password_Reset"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(new Mail("a@b.lk", Locale.ENGLISH, "delivery-check").template())
        .isEqualTo("delivery-check");
  }

  @Test
  void neverShowsTheAddressOrTheValues() {
    Mail mail = new Mail("nimal@shop.lk", Locale.ENGLISH, "delivery-check", "https://secret-link");

    assertThat(mail.toString()).doesNotContain("nimal", "secret").contains("delivery-check");
  }

  @Test
  void theTextIsTheTemplateInTheLanguageThenTheFooter() {
    MailText text =
        MailText.of(
            messages(),
            new Mail("a@b.lk", Locale.forLanguageTag("ta"), "delivery-check", "staging"));

    assertThat(text.subject()).isEqualTo("RetailOS மின்னஞ்சல் சோதனை");
    assertThat(text.body())
        .contains("RetailOS (staging)")
        .contains("\n\n-- \nDevCity வழங்கும் RetailOS");
  }

  @Test
  void aLanguageWithoutABundleGetsEnglish() {
    MailText text =
        MailText.of(messages(), new Mail("a@b.lk", Locale.FRENCH, "delivery-check", "local"));

    assertThat(text.subject()).isEqualTo("RetailOS e-mail check");
  }

  @Test
  void withoutAMailServerNothingIsSent() {
    contextWith()
        .run(context ->
            assertThat(context.getBean(MailSender.class)).isInstanceOf(LogOnlyMailSender.class));
  }

  @Test
  void withAMailServerItGoesOverSmtp() {
    contextWith("retailos.mail.smtp.host=smtp.example.lk")
        .run(context ->
            assertThat(context.getBean(MailSender.class)).isInstanceOf(SmtpMailSender.class));
  }

  static ApplicationContextRunner contextWith(String... properties) {
    return new ApplicationContextRunner()
        .withConfiguration(AutoConfigurations.of(MessageSourceAutoConfiguration.class))
        .withPropertyValues("spring.messages.basename=i18n/messages")
        .withPropertyValues(properties)
        .withBean(Messages.class, MailTest::messages)
        .withUserConfiguration(MailConfiguration.class);
  }
}
