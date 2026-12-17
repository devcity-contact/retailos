package com.devcity.retailos.devices.internal.model;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A register app's version, ordered as semantic versioning orders them (DEVC-05): {@code 1.6.0 <
 * 1.7.0-rc.1 < 1.7.0-rc.2 < 1.7.0 < 1.10.0}. A build part ({@code +b.7}) doesn't count.
 *
 * @param preRelease the dot-separated parts after {@code -}, empty for a release
 */
public record AppVersion(int major, int minor, int patch, List<String> preRelease)
    implements Comparable<AppVersion> {

  private static final Pattern FORM =
      Pattern.compile("(\\d{1,4})\\.(\\d{1,4})\\.(\\d{1,4})(?:-([0-9A-Za-z.-]{1,24}))?(?:\\+.*)?");
  private static final Pattern NUMBER = Pattern.compile("\\d{1,9}");

  public AppVersion {
    preRelease = List.copyOf(preRelease);
  }

  /**
   * Reads a version such as {@code 1.6.0} or {@code 1.7.0-rc.1}.
   *
   * @throws IllegalArgumentException if it isn't one
   */
  public static AppVersion parse(String text) {
    Matcher m = text == null ? null : FORM.matcher(text);
    if (m == null || !m.matches()) {
      throw new IllegalArgumentException("not a version such as 1.6.0: " + text);
    }
    return new AppVersion(
        Integer.parseInt(m.group(1)),
        Integer.parseInt(m.group(2)),
        Integer.parseInt(m.group(3)),
        m.group(4) == null ? List.of() : List.of(m.group(4).split("\\.", -1)));
  }

  @Override
  public int compareTo(AppVersion other) {
    int c = Integer.compare(major, other.major);
    if (c == 0) {
      c = Integer.compare(minor, other.minor);
    }
    if (c == 0) {
      c = Integer.compare(patch, other.patch);
    }
    if (c != 0) {
      return c;
    }
    // A pre-release comes before its release.
    if (preRelease.isEmpty() || other.preRelease.isEmpty()) {
      return Boolean.compare(preRelease.isEmpty(), other.preRelease.isEmpty());
    }
    for (int i = 0; i < Math.min(preRelease.size(), other.preRelease.size()); i++) {
      c = comparePart(preRelease.get(i), other.preRelease.get(i));
      if (c != 0) {
        return c;
      }
    }
    return Integer.compare(preRelease.size(), other.preRelease.size());
  }

  /** Numbers by value and before words; words by their characters. */
  private static int comparePart(String a, String b) {
    boolean aNumber = NUMBER.matcher(a).matches();
    boolean bNumber = NUMBER.matcher(b).matches();
    if (aNumber && bNumber) {
      return Integer.compare(Integer.parseInt(a), Integer.parseInt(b));
    }
    if (aNumber != bNumber) {
      return aNumber ? -1 : 1;
    }
    return a.compareTo(b);
  }

  @Override
  public String toString() {
    return major
        + "."
        + minor
        + "."
        + patch
        + (preRelease.isEmpty() ? "" : "-" + String.join(".", preRelease));
  }
}
