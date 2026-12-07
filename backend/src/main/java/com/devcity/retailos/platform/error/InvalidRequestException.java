package com.devcity.retailos.platform.error;

import java.util.List;

/**
 * A request value that only code can check is wrong (CORE-06), such as a sort field outside the
 * endpoint's list or a cursor that was changed: {@code throw new InvalidRequestException("sort",
 * InvalidField.INVALID)}. It becomes {@code VAL-001} with these field errors, like a broken Bean
 * Validation constraint.
 */
public class InvalidRequestException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final transient List<InvalidField> fields;

  public InvalidRequestException(List<InvalidField> fields) {
    super("VAL-001", null, false, false);
    this.fields = List.copyOf(fields);
  }

  public InvalidRequestException(String field, String code, Object... args) {
    this(List.of(InvalidField.of(field, code, args)));
  }

  public List<InvalidField> fields() {
    return fields;
  }
}
