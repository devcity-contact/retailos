package com.devcity.retailos.platform.mail;

import com.devcity.retailos.platform.i18n.Messages;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

/**
 * Sends e-mail over SMTP (AUTN-13): plain text in UTF-8, so Sinhala and Tamil arrive as written,
 * with the recipient's language in {@code Content-Language}.
 */
public class SmtpMailSender implements MailSender {

  private static final Logger log = LoggerFactory.getLogger(SmtpMailSender.class);

  private final JavaMailSender smtp;
  private final Messages messages;
  private final String from;

  public SmtpMailSender(JavaMailSender smtp, Messages messages, String from) {
    this.smtp = smtp;
    this.messages = messages;
    this.from = from;
  }

  @Override
  public void send(Mail mail) {
    MailText text = MailText.of(messages, mail);
    try {
      MimeMessage message = smtp.createMimeMessage();
      MimeMessageHelper helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
      helper.setFrom(from);
      helper.setTo(mail.to());
      helper.setSubject(text.subject());
      helper.setText(text.body(), false);
      message.setHeader("Content-Language", mail.language().toLanguageTag());
      smtp.send(message);
      log.info("E-mail sent: {}", mail);
    } catch (MessagingException | MailException e) {
      // The exception can name the address; only the template goes into the message.
      throw new MailNotSentException("E-mail not sent: " + mail, e);
    }
  }
}
