package com.devcity.retailos.platform.mail;

import com.devcity.retailos.platform.i18n.Messages;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/**
 * The {@link MailSender} for this environment (AUTN-13): SMTP when {@code retailos.mail.smtp.host}
 * is set (Mailpit locally, {@code MAIL_HOST} in production, where it is required), otherwise one
 * that only logs. Our own settings rather than {@code spring.mail.*}, so an empty host means "none"
 * instead of a broken mail server.
 */
@Configuration(proxyBeanMethods = false)
class MailConfiguration {

  private static final Logger log = LoggerFactory.getLogger(MailConfiguration.class);

  @Bean
  MailSender mailSender(
      Messages messages,
      @Value("${retailos.mail.smtp.host:}") String host,
      @Value("${retailos.mail.smtp.port:587}") int port,
      @Value("${retailos.mail.smtp.username:}") String username,
      @Value("${retailos.mail.smtp.password:}") String password,
      @Value("${retailos.mail.smtp.starttls:true}") boolean starttls,
      @Value("${retailos.mail.from:RetailOS <no-reply@retailos.invalid>}") String from) {
    if (host.isBlank()) {
      log.warn("No mail server set (MAIL_HOST): e-mails are logged, not sent.");
      return new LogOnlyMailSender();
    }
    JavaMailSenderImpl smtp = new JavaMailSenderImpl();
    smtp.setHost(host);
    smtp.setPort(port);
    smtp.setDefaultEncoding(StandardCharsets.UTF_8.name());
    if (!username.isBlank()) {
      smtp.setUsername(username);
      smtp.setPassword(password);
      smtp.getJavaMailProperties().put("mail.smtp.auth", "true");
    }
    smtp.getJavaMailProperties().put("mail.smtp.starttls.enable", Boolean.toString(starttls));
    smtp.getJavaMailProperties().put("mail.smtp.starttls.required", Boolean.toString(starttls));
    smtp.getJavaMailProperties().put("mail.smtp.connectiontimeout", "10000");
    smtp.getJavaMailProperties().put("mail.smtp.timeout", "10000");
    smtp.getJavaMailProperties().put("mail.smtp.writetimeout", "10000");
    return new SmtpMailSender(smtp, messages, from);
  }
}
