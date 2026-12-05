package com.devcity.retailos.platform.json;

import com.devcity.retailos.platform.money.Money;
import com.devcity.retailos.platform.money.Quantity;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

/**
 * How the API reads and writes JSON (CORE-02, ../Doc/api.html#conventions).
 *
 * <ul>
 *   <li>{@link Money} is a string with 4 decimal places ({@code "320.0000"}), {@link Quantity} one
 *       with 3 ({@code "1.250"}), any other {@code BigDecimal} a plain string such as {@code
 *       "0.18"}. Never a JSON number (INV-03).
 *   <li>Decimals are read only from strings of plain digits. A JSON number, an exponent ({@code
 *       "1E3"}) or more decimal places than the type holds is refused, never rounded: a client that
 *       sends {@code "1.23456"} as money has a bug the server must not hide.
 *   <li>{@link Instant} is ISO-8601 in UTC with milliseconds ({@code 2026-11-19T04:12:09.120Z}). It
 *       is read from ISO-8601 with a zone or offset; a time without one, or epoch numbers, is
 *       refused. Dates ({@code LocalDate}) are {@code 2026-11-19}.
 *   <li>Commands are strict: an unknown field, a repeated field, or anything after the JSON value
 *       is refused (400), so a typo in a field name never silently drops data.
 * </ul>
 *
 * <p>{@link JsonConfiguration} applies this to Spring's mapper; tests use {@link #configure} too.
 */
public final class JsonSettings {

  /** Plain decimal digits, optionally signed: no exponent, no spaces, at most 40 characters. */
  private static final Pattern DECIMAL = Pattern.compile("-?\\d{1,30}(\\.\\d{1,10})?");

  private static final DateTimeFormatter UTC_MILLIS =
      DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

  private JsonSettings() {}

  /** Adds the RetailOS rules to a mapper builder. */
  public static JsonMapper.Builder configure(JsonMapper.Builder builder) {
    return builder
        .addModule(module())
        .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION);
  }

  /** The serializers and deserializers for money, quantities, decimals and times. */
  public static SimpleModule module() {
    SimpleModule module = new SimpleModule("RetailOS");
    module.addSerializer(Money.class, new ToStringWriter<>());
    module.addSerializer(Quantity.class, new ToStringWriter<>());
    module.addSerializer(BigDecimal.class, new PlainDecimalWriter());
    module.addSerializer(Instant.class, new InstantWriter());
    module.addDeserializer(Money.class, new MoneyReader());
    module.addDeserializer(Quantity.class, new QuantityReader());
    module.addDeserializer(BigDecimal.class, new DecimalReader());
    module.addDeserializer(Instant.class, new InstantReader());
    return module;
  }

  /** Reads a decimal string with at most {@code maxScale} decimal places (-1: any). */
  static BigDecimal readDecimal(
      JsonParser parser, DeserializationContext context, Class<?> type, int maxScale) {
    if (parser.currentToken() != JsonToken.VALUE_STRING) {
      return context.reportInputMismatch(
          type,
          "%s must be a JSON string such as \"320.0000\", never a number (INV-03)",
          label(type));
    }
    String text = parser.getString();
    if (!DECIMAL.matcher(text).matches()) {
      return context.reportInputMismatch(
          type, "%s must be plain decimal digits such as \"320.0000\"", label(type));
    }
    BigDecimal value = new BigDecimal(text);
    if (maxScale >= 0 && value.stripTrailingZeros().scale() > maxScale) {
      return context.reportInputMismatch(
          type, "%s has more than %d decimal places: \"%s\"", label(type), maxScale, text);
    }
    return value;
  }

  private static String label(Class<?> type) {
    return type == BigDecimal.class ? "A decimal" : type.getSimpleName();
  }

  /** Money and Quantity print their own fixed scale. */
  private static final class ToStringWriter<T> extends ValueSerializer<T> {
    @Override
    public void serialize(T value, JsonGenerator generator, SerializationContext context) {
      generator.writeString(value.toString());
    }
  }

  private static final class PlainDecimalWriter extends ValueSerializer<BigDecimal> {
    @Override
    public void serialize(BigDecimal value, JsonGenerator generator, SerializationContext context) {
      generator.writeString(value.toPlainString());
    }
  }

  private static final class InstantWriter extends ValueSerializer<Instant> {
    @Override
    public void serialize(Instant value, JsonGenerator generator, SerializationContext context) {
      generator.writeString(UTC_MILLIS.format(value));
    }
  }

  private static final class MoneyReader extends ValueDeserializer<Money> {
    @Override
    public Money deserialize(JsonParser parser, DeserializationContext context) {
      return Money.of(readDecimal(parser, context, Money.class, Money.SCALE));
    }
  }

  private static final class QuantityReader extends ValueDeserializer<Quantity> {
    @Override
    public Quantity deserialize(JsonParser parser, DeserializationContext context) {
      return Quantity.of(readDecimal(parser, context, Quantity.class, Quantity.SCALE));
    }
  }

  private static final class DecimalReader extends ValueDeserializer<BigDecimal> {
    @Override
    public BigDecimal deserialize(JsonParser parser, DeserializationContext context) {
      return readDecimal(parser, context, BigDecimal.class, -1);
    }
  }

  private static final class InstantReader extends ValueDeserializer<Instant> {
    @Override
    public Instant deserialize(JsonParser parser, DeserializationContext context) {
      if (parser.currentToken() != JsonToken.VALUE_STRING) {
        return context.reportInputMismatch(
            Instant.class,
            "A time must be an ISO-8601 string such as \"2026-11-19T04:12:09.120Z\"");
      }
      try {
        return OffsetDateTime.parse(parser.getString()).toInstant();
      } catch (DateTimeParseException e) {
        return context.reportInputMismatch(
            Instant.class,
            "A time needs its zone, e.g. \"2026-11-19T04:12:09.120Z\" or \"…+05:30\": \"%s\"",
            parser.getString());
      }
    }
  }
}
