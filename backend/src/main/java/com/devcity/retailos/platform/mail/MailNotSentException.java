package com.devcity.retailos.platform.mail;

/** The mail server refused an e-mail or couldn't be reached (AUTN-13). */
public class MailNotSentException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public MailNotSentException(String message, Throwable cause) {
    super(message, cause);
  }
}
