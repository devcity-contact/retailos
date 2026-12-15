package com.devcity.retailos.platform.mail;

/**
 * Sends e-mail (AUTN-13): the port the rest of the application uses, whatever the provider.
 * Implemented by {@link SmtpMailSender}, or by {@link LogOnlyMailSender} where no mail server is
 * set.
 */
public interface MailSender {

  /**
   * Sends the e-mail now.
   *
   * @throws MailNotSentException the mail server refused it or couldn't be reached; send from a
   *     listener, so the outbox tries again
   */
  void send(Mail mail);
}
