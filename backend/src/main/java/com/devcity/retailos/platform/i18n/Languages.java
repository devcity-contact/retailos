package com.devcity.retailos.platform.i18n;

import java.util.List;
import java.util.Locale;

/** The languages RetailOS speaks (SET-14). English is the default and the fallback. */
public final class Languages {

  /** English: the base bundle, {@code messages.properties}. */
  public static final Locale ENGLISH = Locale.ENGLISH;

  /** Sinhala: {@code messages_si.properties}. */
  public static final Locale SINHALA = Locale.of("si");

  /** Tamil: {@code messages_ta.properties}. */
  public static final Locale TAMIL = Locale.of("ta");

  /** Every supported language, default first. */
  public static final List<Locale> SUPPORTED = List.of(ENGLISH, SINHALA, TAMIL);

  /** Used when a request asks for no supported language, and outside a request. */
  public static final Locale DEFAULT = ENGLISH;

  private Languages() {}
}
