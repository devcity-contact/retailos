package com.devcity.retailos.iam.internal.service;

import com.devcity.retailos.platform.error.InvalidField;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * What a staff PIN may be (AUTN-16, ../Doc/security.html#authn): 4 to 6 digits, and not one that is
 * guessed first: every digit the same (1111), a run up or down (1234, 6543), or two digits taking
 * turns (1212). A PIN only works on an enrolled register, which locks after 5 wrong tries, so these
 * rules and the lockout together keep a guess slow.
 */
@Component
public class PinPolicy {

  public static final int MIN_DIGITS = 4;
  public static final int MAX_DIGITS = 6;

  /** What is wrong with the PIN, as field errors on {@code field}; empty when it may be used. */
  public List<InvalidField> check(String field, String pin) {
    if (pin == null || pin.isEmpty()) {
      return List.of(InvalidField.of(field, InvalidField.REQUIRED));
    }
    if (!pin.matches("\\d{" + MIN_DIGITS + "," + MAX_DIGITS + "}")) {
      return List.of(InvalidField.of(field, InvalidField.PIN_FORMAT));
    }
    return tooSimple(pin)
        ? List.of(InvalidField.of(field, InvalidField.PIN_TOO_SIMPLE))
        : List.of();
  }

  static boolean tooSimple(String pin) {
    boolean same = true;
    boolean up = true;
    boolean down = true;
    boolean takingTurns = pin.charAt(0) != pin.charAt(1);
    for (int i = 1; i < pin.length(); i++) {
      int step = pin.charAt(i) - pin.charAt(i - 1);
      same &= step == 0;
      up &= step == 1;
      down &= step == -1;
      takingTurns &= pin.charAt(i) == pin.charAt(i % 2);
    }
    return same || up || down || takingTurns;
  }
}
