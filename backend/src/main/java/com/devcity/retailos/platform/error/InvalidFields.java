package com.devcity.retailos.platform.error;

import jakarta.validation.ConstraintViolation;
import java.lang.annotation.Annotation;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindingResult;
import org.springframework.validation.Errors;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

/**
 * Turns validation failures into the field errors of a {@code VAL-001} problem (CORE-05).
 *
 * <p>A Bean Validation constraint becomes one of {@link InvalidField#CODES} with its limit, e.g.
 * {@code @Size(min = 2)} on a name sent as {@code "A"} gives {@code TOO_SHORT} with 2. A body
 * Jackson can't read gives the path of the bad value: {@code UNKNOWN_FIELD} or {@code INVALID}.
 * Errors are sorted by field, so the same request always gives the same list.
 */
final class InvalidFields {

  private static final Comparator<InvalidField> ORDER =
      Comparator.comparing(InvalidField::field).thenComparing(InvalidField::code);

  private InvalidFields() {}

  /** {@code @Valid @RequestBody} failed. */
  static List<InvalidField> of(BindingResult result) {
    return sorted(fromErrors(result, ""));
  }

  /** A controller method's parameters failed, e.g. {@code @RequestParam @Max(200) int limit}. */
  static List<InvalidField> of(HandlerMethodValidationException e) {
    List<InvalidField> fields = new ArrayList<>();
    for (ParameterValidationResult result : e.getParameterValidationResults()) {
      if (result instanceof ParameterErrors errors) {
        fields.addAll(fromErrors(errors, bodyOrName(result)));
      } else {
        String name = parameterName(result);
        for (MessageSourceResolvable error : result.getResolvableErrors()) {
          fields.add(fromViolation(name, result.unwrap(error, ConstraintViolation.class)));
        }
      }
    }
    return sorted(fields);
  }

  /**
   * Jackson could not read the body. A value in the wrong form has a path; broken JSON or a
   * repeated field doesn't, and gets no field error (the problem's detail covers it).
   */
  static List<InvalidField> of(HttpMessageNotReadableException e) {
    if (!(e.getCause() instanceof DatabindException cause)) {
      return List.of();
    }
    String path = pathOf(cause);
    if (cause instanceof UnrecognizedPropertyException unknown) {
      String name = unknown.getPropertyName();
      if (!path.equals(name) && !path.endsWith("." + name)) {
        path = path.isEmpty() ? name : path + "." + name;
      }
      return List.of(InvalidField.of(path, InvalidField.UNKNOWN_FIELD));
    }
    return path.isEmpty() ? List.of() : List.of(InvalidField.of(path, InvalidField.INVALID));
  }

  private static List<InvalidField> fromErrors(Errors errors, String prefix) {
    List<InvalidField> fields = new ArrayList<>();
    for (FieldError error : errors.getFieldErrors()) {
      String field = join(prefix, error.getField());
      fields.add(
          error.contains(ConstraintViolation.class)
              ? fromViolation(field, error.unwrap(ConstraintViolation.class))
              : InvalidField.of(field, InvalidField.INVALID));
    }
    for (ObjectError error : errors.getGlobalErrors()) {
      fields.add(
          error.contains(ConstraintViolation.class)
              ? fromViolation(prefix, error.unwrap(ConstraintViolation.class))
              : InvalidField.of(prefix, InvalidField.INVALID));
    }
    return fields;
  }

  /** The code and limit for one broken constraint. Unknown constraints are {@code INVALID}. */
  static InvalidField fromViolation(String field, ConstraintViolation<?> violation) {
    if (violation == null) {
      return InvalidField.of(field, InvalidField.INVALID);
    }
    Annotation annotation = violation.getConstraintDescriptor().getAnnotation();
    Map<String, Object> limits = violation.getConstraintDescriptor().getAttributes();
    Object value = violation.getInvalidValue();
    return switch (annotation.annotationType().getSimpleName()) {
      case "NotNull", "NotBlank", "NotEmpty" -> InvalidField.of(field, InvalidField.REQUIRED);
      case "Size", "Length" -> sizeError(field, value, limits);
      case "Min" -> InvalidField.of(field, InvalidField.TOO_SMALL, text(limits.get("value")));
      case "Max" -> InvalidField.of(field, InvalidField.TOO_BIG, text(limits.get("value")));
      case "DecimalMin" ->
          InvalidField.of(
              field,
              Boolean.FALSE.equals(limits.get("inclusive"))
                  ? InvalidField.TOO_SMALL_EXCLUSIVE
                  : InvalidField.TOO_SMALL,
              text(limits.get("value")));
      case "DecimalMax" ->
          InvalidField.of(
              field,
              Boolean.FALSE.equals(limits.get("inclusive"))
                  ? InvalidField.TOO_BIG_EXCLUSIVE
                  : InvalidField.TOO_BIG,
              text(limits.get("value")));
      case "Positive" -> InvalidField.of(field, InvalidField.TOO_SMALL_EXCLUSIVE, "0");
      case "PositiveOrZero" -> InvalidField.of(field, InvalidField.TOO_SMALL, "0");
      case "Negative" -> InvalidField.of(field, InvalidField.TOO_BIG_EXCLUSIVE, "0");
      case "NegativeOrZero" -> InvalidField.of(field, InvalidField.TOO_BIG, "0");
      case "Email" -> InvalidField.of(field, InvalidField.INVALID_EMAIL);
      default -> InvalidField.of(field, InvalidField.INVALID);
    };
  }

  /** Text is "too short/long", a list is "too few/many items". */
  private static InvalidField sizeError(String field, Object value, Map<String, Object> limits) {
    int min = ((Number) limits.get("min")).intValue();
    int max = ((Number) limits.get("max")).intValue();
    int size = sizeOf(value);
    boolean items = !(value instanceof CharSequence);
    if (size < min) {
      return InvalidField.of(field, items ? InvalidField.TOO_FEW : InvalidField.TOO_SHORT, min);
    }
    return InvalidField.of(field, items ? InvalidField.TOO_MANY : InvalidField.TOO_LONG, max);
  }

  private static int sizeOf(Object value) {
    return switch (value) {
      case CharSequence text -> text.length();
      case Collection<?> items -> items.size();
      case Map<?, ?> items -> items.size();
      case Object[] items -> items.length;
      case null, default -> 0;
    };
  }

  /** A limit as plain text: {@code 0.01}, never {@code 1E-2}. */
  private static String text(Object limit) {
    return limit instanceof String decimal ? new BigDecimal(decimal).toPlainString() : "" + limit;
  }

  /** The path Jackson was at: {@code lines[0].unitPrice}. */
  private static String pathOf(JacksonException e) {
    StringBuilder path = new StringBuilder();
    for (JacksonException.Reference reference : e.getPath()) {
      if (reference.getPropertyName() != null) {
        if (!path.isEmpty()) {
          path.append('.');
        }
        path.append(reference.getPropertyName());
      } else if (reference.getIndex() >= 0) {
        path.append('[').append(reference.getIndex()).append(']');
      }
    }
    return path.toString();
  }

  /** A body's fields have no prefix; any other bean parameter is prefixed with its name. */
  private static String bodyOrName(ParameterValidationResult result) {
    return result.getMethodParameter().hasParameterAnnotation(RequestBody.class)
        ? ""
        : parameterName(result);
  }

  /** The name the client used: {@code limit} for {@code @RequestParam("limit")}. */
  private static String parameterName(ParameterValidationResult result) {
    MethodParameter parameter = result.getMethodParameter();
    String name = null;
    RequestParam param = parameter.getParameterAnnotation(RequestParam.class);
    PathVariable path = parameter.getParameterAnnotation(PathVariable.class);
    RequestHeader header = parameter.getParameterAnnotation(RequestHeader.class);
    if (param != null) {
      name = param.name().isEmpty() ? param.value() : param.name();
    } else if (path != null) {
      name = path.name().isEmpty() ? path.value() : path.name();
    } else if (header != null) {
      name = header.name().isEmpty() ? header.value() : header.name();
    }
    if (name == null || name.isEmpty()) {
      name = parameter.getParameterName();
    }
    if (name == null) {
      name = "";
    }
    if (result.getContainerIndex() != null) {
      return name + "[" + result.getContainerIndex() + "]";
    }
    if (result.getContainerKey() != null) {
      return name + "[" + result.getContainerKey() + "]";
    }
    return name;
  }

  private static String join(String prefix, String field) {
    return prefix.isEmpty() ? field : prefix + "." + field;
  }

  private static List<InvalidField> sorted(List<InvalidField> fields) {
    return fields.stream().sorted(ORDER).toList();
  }
}
