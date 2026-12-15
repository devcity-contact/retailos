package com.devcity.retailos.platform.mail;

import com.devcity.retailos.platform.i18n.Messages;

/**
 * An e-mail's subject and body from its template (AUTN-13): {@code mail.<template>.subject} and
 * {@code mail.<template>.body} in the recipient's language, then {@code mail.footer}.
 *
 * @param subject the subject line
 * @param body the plain-text body, with the footer
 */
record MailText(String subject, String body) {

  static MailText of(Messages messages, Mail mail) {
    String prefix = "mail." + mail.template() + ".";
    return new MailText(
        messages.get(mail.language(), prefix + "subject", mail.args()),
        messages.get(mail.language(), prefix + "body", mail.args())
            + "\n\n-- \n"
            + messages.get(mail.language(), "mail.footer"));
  }
}
