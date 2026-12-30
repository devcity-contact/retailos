package com.devcity.retailos.catalog.internal.model;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Reads a GS1 element string (CATL-06, F-101, F-204, US-05): what a GS1 DataMatrix, QR code or
 * GS1-128 holds. It is a run of fields, each an application identifier (AI) and its data: (01) the
 * GTIN, (17) the expiry, (10) the batch, (21) the serial. A field of variable length ends at a
 * group separator (U+001D, the scanner's FNC1) or at the end. Scanners send it raw, often after a
 * symbology prefix ({@code ]d2}), and people write it with brackets: {@code (01)…(17)…(10)…}; both
 * are read.
 *
 * <p>The register reads scans with its own parser (REGC-04); both pass {@code
 * shared/test-vectors/gs1.json} (ADR-012). Change the vectors first.
 */
public final class Gs1 {

  /** The group separator, which ends a field of variable length. */
  public static final char GS = '\u001d';

  /** Symbology identifiers a scanner may put first: DataMatrix, QR, GS1-128, DataBar, DotCode. */
  private static final List<String> PREFIXES = List.of("]d2", "]Q3", "]C1", "]e0", "]J1");

  /** GS1's character set 82, the characters an alphanumeric field may hold. */
  private static final Pattern CSET82 = Pattern.compile("[!\"%&'()*+,\\-./0-9:;<=>?A-Z_a-z]+");

  private static final Pattern DIGITS = Pattern.compile("\\d+");
  private static final Pattern GTIN_THEN_MORE = Pattern.compile("01\\d{14}.+", Pattern.DOTALL);

  /** An AI this parser knows, and how long its data is. */
  private record Ai(int min, int max, boolean numeric, Kind kind) {

    boolean fixed() {
      return min == max;
    }
  }

  private enum Kind {
    PLAIN,
    CHECKED,
    DATE
  }

  /** The AIs read; GS1's AIs are prefix-free, so the first match of 2, 3 or 4 digits is the AI. */
  private static final Map<String, Ai> AIS = new LinkedHashMap<>();

  static {
    AIS.put("00", new Ai(18, 18, true, Kind.CHECKED)); // SSCC
    AIS.put("01", new Ai(14, 14, true, Kind.CHECKED)); // GTIN
    AIS.put("02", new Ai(14, 14, true, Kind.CHECKED)); // GTIN of the contents
    AIS.put("10", new Ai(1, 20, false, Kind.PLAIN)); // batch or lot
    for (String date : List.of("11", "12", "13", "15", "16", "17")) {
      AIS.put(date, new Ai(6, 6, true, Kind.DATE)); // production … expiry date, YYMMDD
    }
    AIS.put("20", new Ai(2, 2, true, Kind.PLAIN)); // variant
    AIS.put("21", new Ai(1, 20, false, Kind.PLAIN)); // serial
    AIS.put("22", new Ai(1, 20, false, Kind.PLAIN)); // consumer product variant
    AIS.put("30", new Ai(1, 8, true, Kind.PLAIN)); // count of items
    AIS.put("37", new Ai(1, 8, true, Kind.PLAIN)); // count of trade items
    for (String ai : List.of("240", "241", "250", "251", "400", "401")) {
      AIS.put(ai, new Ai(1, 30, false, Kind.PLAIN));
    }
    for (int ai = 410; ai <= 414; ai++) {
      AIS.put(Integer.toString(ai), new Ai(13, 13, true, Kind.CHECKED)); // GLNs
    }
    for (int ai = 710; ai <= 715; ai++) {
      AIS.put(Integer.toString(ai), new Ai(1, 20, false, Kind.PLAIN)); // national healthcare no.
    }
    for (int ai = 3100; ai <= 3699; ai++) {
      AIS.put(Integer.toString(ai), new Ai(6, 6, true, Kind.PLAIN)); // weights and measures
    }
    AIS.put("7003", new Ai(10, 10, true, Kind.PLAIN)); // expiry date and time
    for (int ai = 90; ai <= 99; ai++) {
      AIS.put(Integer.toString(ai), new Ai(1, 90, false, Kind.PLAIN)); // agreed between partners
    }
  }

  private Gs1() {}

  public enum Problem {
    /** A field too long, too short or empty, a character it can't hold, an AI twice. */
    FORMAT,
    /** A GTIN (or SSCC, GLN) whose last digit doesn't match the rest. */
    CHECK_DIGIT,
    /** A date field that isn't a date. */
    DATE,
    /**
     * An AI this parser doesn't know: its data's length is unknown, so nothing after it is read.
     */
    UNKNOWN_AI
  }

  /**
   * What {@link #parse} read.
   *
   * @param ais every field by its AI, in the order scanned, data as written; empty with a problem
   * @param expiry AI 17 as a date: day 00 is the month's last day
   */
  public record Parsed(Map<String, String> ais, LocalDate expiry, Problem problem) {

    public boolean ok() {
      return problem == null;
    }

    public String gtin() {
      return ais.get("01");
    }

    public String batch() {
      return ais.get("10");
    }

    public String serial() {
      return ais.get("21");
    }

    static Parsed refused(Problem problem) {
      return new Parsed(Map.of(), null, problem);
    }
  }

  /**
   * Whether a scan is a GS1 element string, not a plain barcode: it starts with a GS1 symbology
   * prefix, a bracketed AI or a group separator, holds a group separator, or is a GTIN with more
   * after it. A plain 14-digit GTIN is not.
   */
  public static boolean isElementString(String data) {
    if (data == null || data.isEmpty()) {
      return false;
    }
    if (PREFIXES.stream().anyMatch(data::startsWith) || data.indexOf(GS) >= 0) {
      return true;
    }
    String s = data.strip();
    return (s.length() > 1 && s.charAt(0) == '(' && Character.isDigit(s.charAt(1)))
        || GTIN_THEN_MORE.matcher(s).matches();
  }

  /**
   * Reads a GS1 element string, raw or with brackets.
   *
   * @param today the date that decides a date field's century, as GS1 does: a year 51 or more ahead
   *     of today's is in the last century, 50 or more back in the next; empty reads every year as
   *     20YY, for a check that keeps only the GTIN
   */
  public static Parsed parse(String data, LocalDate today) {
    String s = data == null ? "" : data;
    for (String prefix : PREFIXES) {
      if (s.startsWith(prefix)) {
        s = s.substring(prefix.length());
        break;
      }
    }
    s = trimSeparators(s);
    if (s.isEmpty()) {
      return Parsed.refused(Problem.FORMAT);
    }
    Map<String, String> ais = new LinkedHashMap<>();
    Problem problem = s.charAt(0) == '(' ? bracketed(s, ais) : raw(s, ais);
    if (problem != null) {
      return Parsed.refused(problem);
    }
    LocalDate expiry = null;
    for (Map.Entry<String, String> field : ais.entrySet()) {
      Ai ai = AIS.get(field.getKey());
      if (ai.kind() == Kind.CHECKED && !BarcodeFormat.checkDigitOk(field.getValue())) {
        return Parsed.refused(Problem.CHECK_DIGIT);
      }
      if (ai.kind() == Kind.DATE) {
        LocalDate date = date(field.getValue(), today);
        if (date == null) {
          return Parsed.refused(Problem.DATE);
        }
        if (field.getKey().equals("17")) {
          expiry = date;
        }
      }
    }
    return new Parsed(Collections.unmodifiableMap(ais), expiry, null);
  }

  private static String trimSeparators(String s) {
    int start = 0;
    int end = s.length();
    while (start < end && (s.charAt(start) == GS || Character.isWhitespace(s.charAt(start)))) {
      start++;
    }
    while (end > start && (s.charAt(end - 1) == GS || Character.isWhitespace(s.charAt(end - 1)))) {
      end--;
    }
    return s.substring(start, end);
  }

  /** Fields one after another; a variable one ends at a group separator or the end. */
  private static Problem raw(String s, Map<String, String> ais) {
    int i = 0;
    while (i < s.length()) {
      if (s.charAt(i) == GS) {
        i++;
        continue;
      }
      String key = aiAt(s, i);
      if (key == null) {
        return Character.isDigit(s.charAt(i)) ? Problem.UNKNOWN_AI : Problem.FORMAT;
      }
      Ai ai = AIS.get(key);
      i += key.length();
      String value;
      if (ai.fixed()) {
        if (i + ai.max() > s.length()) {
          return Problem.FORMAT;
        }
        value = s.substring(i, i + ai.max());
        i += ai.max();
      } else {
        int end = s.indexOf(GS, i);
        end = end < 0 ? s.length() : end;
        value = s.substring(i, end);
        i = end;
      }
      Problem problem = put(ais, key, ai, value);
      if (problem != null) {
        return problem;
      }
    }
    return null;
  }

  private static String aiAt(String s, int i) {
    for (int n = 2; n <= 4 && i + n <= s.length(); n++) {
      String key = s.substring(i, i + n);
      if (AIS.containsKey(key)) {
        return key;
      }
    }
    return null;
  }

  /** {@code (AI)data(AI)data}, with spaces allowed around each part, as printed under a code. */
  private static Problem bracketed(String s, Map<String, String> ais) {
    int i = 0;
    while (i < s.length()) {
      if (Character.isWhitespace(s.charAt(i))) {
        i++;
        continue;
      }
      int close = s.indexOf(')', i);
      if (s.charAt(i) != '(' || close < 0) {
        return Problem.FORMAT;
      }
      String key = s.substring(i + 1, close).strip();
      if (!DIGITS.matcher(key).matches() || key.length() < 2 || key.length() > 4) {
        return Problem.FORMAT;
      }
      Ai ai = AIS.get(key);
      if (ai == null) {
        return Problem.UNKNOWN_AI;
      }
      int next = s.indexOf('(', close + 1);
      next = next < 0 ? s.length() : next;
      Problem problem = put(ais, key, ai, s.substring(close + 1, next).strip());
      if (problem != null) {
        return problem;
      }
      i = next;
    }
    return null;
  }

  private static Problem put(Map<String, String> ais, String key, Ai ai, String value) {
    boolean fits =
        value.length() >= ai.min()
            && value.length() <= ai.max()
            && (ai.numeric() ? DIGITS : CSET82).matcher(value).matches();
    if (!fits || ais.containsKey(key)) {
      return Problem.FORMAT;
    }
    ais.put(key, value);
    return null;
  }

  /** YYMMDD as a date, or empty for one that isn't; day 00 is the month's last day. */
  static LocalDate date(String yymmdd, LocalDate today) {
    int yy = Integer.parseInt(yymmdd.substring(0, 2));
    int month = Integer.parseInt(yymmdd.substring(2, 4));
    int day = Integer.parseInt(yymmdd.substring(4, 6));
    if (month < 1 || month > 12) {
      return null;
    }
    int year = 2000 + yy;
    if (today != null) {
      int century = today.getYear() / 100 * 100;
      int ahead = yy - today.getYear() % 100;
      year = century + yy + (ahead >= 51 ? -100 : ahead <= -50 ? 100 : 0);
    }
    YearMonth yearMonth = YearMonth.of(year, month);
    if (day == 0) {
      return yearMonth.atEndOfMonth();
    }
    return day <= yearMonth.lengthOfMonth() ? yearMonth.atDay(day) : null;
  }
}
