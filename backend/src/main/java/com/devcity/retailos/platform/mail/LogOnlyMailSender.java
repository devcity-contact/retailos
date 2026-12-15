package com.devcity.retailos.platform.mail;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Where no mail server is set (tests, and staging until it has a provider): sends nothing and logs
 * which template would have gone, never the address or the text (AUTN-13).
 */
public class LogOnlyMailSender implements MailSender {

  private static final Logger log = LoggerFactory.getLogger(LogOnlyMailSender.class);

  @Override
  public void send(Mail mail) {
    log.info("No MAIL_HOST set: e-mail not sent: {}", mail);
  }
}
