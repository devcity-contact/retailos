package com.devcity.retailos.platform.i18n;

import java.util.Locale;
import java.util.Optional;
import org.springframework.context.MessageSource;
import org.springframework.context.NoSuchMessageException;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Component;

/**
 * Looks up server messages (errors, e-mails) in English, Sinhala or Tamil (SET-14).
 *
 * <p>A key missing from the bundles throws {@link NoSuchMessageException}: every key must be in all
 * three files, which {@code MessageBundlesTest} checks.
 */
@Component
public class Messages {

  private final MessageSource messageSource;

  public Messages(MessageSource messageSource) {
    this.messageSource = messageSource;
  }

  /**
   * In the current request's language (from {@code Accept-Language}), or English outside a request.
   *
   * @param key the message key, e.g. {@code error.AUTH-003.title}
   * @param args values for the message's {@code {0}}, {@code {1}}… placeholders
   */
  public String get(String key, Object... args) {
    return get(currentLanguage(), key, args);
  }

  /**
   * In a given language, for messages that don't answer a request, such as an e-mail in the
   * language its recipient chose.
   */
  public String get(Locale language, String key, Object... args) {
    return messageSource.getMessage(key, args, language);
  }

  /**
   * A message that may not exist, such as the optional {@code error.<CODE>.detail}: empty instead
   * of throwing when the key is missing.
   */
  public Optional<String> find(Locale language, String key, Object... args) {
    return Optional.ofNullable(messageSource.getMessage(key, args, null, language));
  }

  /** The current request's language, or {@link Languages#DEFAULT} outside a request. */
  public static Locale currentLanguage() {
    LocaleContext context = LocaleContextHolder.getLocaleContext();
    Locale locale = context == null ? null : context.getLocale();
    return locale == null ? Languages.DEFAULT : locale;
  }
}
