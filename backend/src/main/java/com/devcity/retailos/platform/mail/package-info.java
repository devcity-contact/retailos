/**
 * Sending e-mail (AUTN-13, ../Doc/tech-stack.html#services): the {@link
 * com.devcity.retailos.platform.mail.MailSender} port, so the provider can change without the code
 * that sends.
 *
 * <ul>
 *   <li>Each e-mail is a template in the server's message bundles: {@code mail.<template>.subject}
 *       and {@code mail.<template>.body} in {@code messages.properties}, {@code _si} and {@code
 *       _ta}, with {@code {0}}, {@code {1}}… for the values it is sent with, and {@code
 *       mail.footer} below every body. Plain text, in the recipient's language, falling back to
 *       English.
 *   <li>Over SMTP: Mailpit on your computer (docker compose, read them at http://localhost:8025), a
 *       transactional provider's SMTP in production ({@code MAIL_HOST}, {@code MAIL_PORT}, {@code
 *       MAIL_USERNAME}, {@code MAIL_PASSWORD}, {@code MAIL_FROM}, required there). {@code
 *       MAIL_PASSWORD} is a secret, so it has no default: set it empty for a server without one, as
 *       staging's compose does. Without a host, as in tests and on staging until it has a provider,
 *       nothing is sent and a line is logged.
 *   <li>Sending can fail or be slow: send from an {@code @ApplicationModuleListener} after the
 *       change is committed, so a failure is retried from the outbox and never holds up a request.
 *   <li>Never log an address or a body: they are personal data and can hold links that sign in.
 * </ul>
 */
package com.devcity.retailos.platform.mail;
