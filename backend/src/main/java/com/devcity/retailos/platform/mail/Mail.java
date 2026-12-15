package com.devcity.retailos.platform.mail;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * One e-mail to one person (AUTN-13): a template from the message bundles, in their language.
 *
 * @param to the address
 * @param language the recipient's language; English when the bundles have no text for it
 * @param template the template's name: {@code mail.<template>.subject} and {@code .body}
 * @param args the values for the template's {@code {0}}, {@code {1}}…
 */
public record Mail(String to, Locale language, String template, Object... args) {

  public Mail {
    Objects.requireNonNull(to, "to");
    Objects.requireNonNull(language, "language");
    Objects.requireNonNull(template, "template");
    if (!template.matches("[a-z][a-z0-9-]*")) {
      throw new IllegalArgumentException("A template name is lower case with hyphens: " + template);
    }
    args = args == null ? new Object[0] : args.clone();
  }

  @Override
  public Object[] args() {
    return args.clone();
  }

  @Override
  public boolean equals(Object other) {
    return other instanceof Mail that
        && to.equals(that.to)
        && language.equals(that.language)
        && template.equals(that.template)
        && Arrays.equals(args, that.args);
  }

  @Override
  public int hashCode() {
    return Objects.hash(to, language, template, Arrays.hashCode(args));
  }

  @Override
  public String toString() {
    // Never the address or the values: personal data, and maybe a link that signs in.
    return "Mail[template=" + template + ", language=" + language + "]";
  }
}
