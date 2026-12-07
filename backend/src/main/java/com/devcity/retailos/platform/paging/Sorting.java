package com.devcity.retailos.platform.paging;

import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * What a list endpoint may be sorted by (CORE-06): an explicit allowlist of API field names, each
 * with its SQL column and how to read it from a row, plus a unique tie-breaker (the id) so the
 * order is always total and keyset paging never skips or repeats a row.
 *
 * <pre>
 * static final Sorting&lt;SaleRow&gt; SORTING =
 *     Sorting.of(SaleRow.class)
 *         .field("completedAt", "s.completed_at", Instant.class, SaleRow::completedAt)
 *         .field("receiptNo", "s.receipt_no", String.class, SaleRow::receiptNo)
 *         .tieBreaker("id", "s.id", UUID.class, SaleRow::id)
 *         .defaultSort("-completedAt");
 * </pre>
 *
 * Only columns that are never {@code NULL} can be sort fields. A sort the list doesn't offer is
 * {@code VAL-001} on {@code sort}, never passed to SQL.
 *
 * @param <T> the row a query returns
 */
public final class Sorting<T> {

  /** At most this many fields in one {@code sort}, besides the tie-breaker. */
  static final int MAX_KEYS = 3;

  private static final Pattern NAME = Pattern.compile("[a-z][A-Za-z0-9]{0,39}");
  private static final Pattern COLUMN = Pattern.compile("([a-z_][a-z0-9_]*\\.)?[a-z_][a-z0-9_]*");
  private static final Set<Class<?>> TYPES =
      Set.of(
          String.class,
          UUID.class,
          Instant.class,
          LocalDate.class,
          BigDecimal.class,
          Long.class,
          Integer.class);

  /** One field the list can be sorted by. */
  record Field<T>(String name, String column, Class<?> type, Function<T, ?> value) {

    Object valueOf(T row) {
      Object value = this.value.apply(row);
      if (value == null) {
        throw new IllegalStateException("Sort field " + name + " is null: it must be NOT NULL");
      }
      return value;
    }

    /** The value as cursor text: {@code toString}, or the plain digits for a decimal. */
    String text(Object value) {
      return value instanceof BigDecimal decimal ? decimal.toPlainString() : value.toString();
    }

    /** The cursor text back as a value; throws if it isn't one. */
    Object parse(String text) {
      if (type == String.class) {
        return text;
      } else if (type == UUID.class) {
        return UUID.fromString(text);
      } else if (type == Instant.class) {
        return Instant.parse(text);
      } else if (type == LocalDate.class) {
        return LocalDate.parse(text);
      } else if (type == BigDecimal.class) {
        return new BigDecimal(text);
      } else if (type == Long.class) {
        return Long.valueOf(text);
      } else {
        return Integer.valueOf(text);
      }
    }
  }

  /** A field and its direction, e.g. {@code -completedAt}. */
  record Key<T>(Field<T> field, boolean descending) {

    @Override
    public String toString() {
      return (descending ? "-" : "") + field.name();
    }
  }

  private final Map<String, Field<T>> fields;
  private final Field<T> tieBreaker;
  private final List<Key<T>> defaultKeys;

  private Sorting(Map<String, Field<T>> fields, Field<T> tieBreaker, String defaultSort) {
    this.fields = Map.copyOf(fields);
    this.tieBreaker = tieBreaker;
    try {
      this.defaultKeys = parse(defaultSort);
    } catch (InvalidRequestException e) {
      throw new IllegalArgumentException("The default sort uses unknown fields: " + defaultSort);
    }
  }

  /** Starts the allowlist for a row type. */
  public static <T> Builder<T> of(Class<T> rowType) {
    Objects.requireNonNull(rowType, "rowType");
    return new Builder<>();
  }

  /**
   * The page the request asks for: its limit, its sort, and where the previous page ended.
   *
   * @throws InvalidRequestException with a field error on {@code sort} or {@code cursor}
   */
  public PageQuery<T> query(PageParams params) {
    List<Key<T>> keys =
        params.sort() == null || params.sort().isBlank() ? defaultKeys : parse(params.sort());
    String sort = describe(keys);
    List<Object> after = params.cursor() == null ? null : after(params.cursor(), sort, keys);
    return new PageQuery<>(params.limitOrDefault(), keys, sort, after);
  }

  /** The sort as text, e.g. {@code -completedAt,-id}: the same sort gives the same text. */
  static <T> String describe(List<Key<T>> keys) {
    return String.join(",", keys.stream().map(Key::toString).toList());
  }

  private List<Key<T>> parse(String sort) {
    List<Key<T>> keys = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    for (String part : sort.split(",", -1)) {
      String item = part.strip();
      boolean descending = item.startsWith("-");
      String name = descending ? item.substring(1) : item;
      Field<T> field = fields.get(name);
      if (field == null || !seen.add(name) || keys.size() == MAX_KEYS) {
        throw new InvalidRequestException("sort", InvalidField.INVALID);
      }
      keys.add(new Key<>(field, descending));
    }
    keys.add(new Key<>(tieBreaker, keys.getLast().descending()));
    return List.copyOf(keys);
  }

  private List<Object> after(String cursor, String sort, List<Key<T>> keys) {
    Cursor.Content content = Cursor.decode(cursor);
    if (content == null || !content.sort().equals(sort) || content.after().size() != keys.size()) {
      throw new InvalidRequestException("cursor", InvalidField.INVALID);
    }
    List<Object> values = new ArrayList<>();
    try {
      for (int i = 0; i < keys.size(); i++) {
        values.add(keys.get(i).field().parse(content.after().get(i)));
      }
    } catch (RuntimeException e) {
      throw new InvalidRequestException("cursor", InvalidField.INVALID);
    }
    return values;
  }

  /** Builds a {@link Sorting}: the fields, then the tie-breaker, then the default sort. */
  public static final class Builder<T> {

    private final Map<String, Field<T>> fields = new LinkedHashMap<>();
    private Field<T> tieBreaker;

    private Builder() {}

    /**
     * A field clients may sort by.
     *
     * @param name the API field name, e.g. {@code completedAt}
     * @param column the SQL column, e.g. {@code s.completed_at}; never from the request
     * @param type String, UUID, Instant, LocalDate, BigDecimal, Long or Integer
     * @param value how to read it from a row
     */
    public <V> Builder<T> field(
        String name, String column, Class<V> type, Function<T, ? extends V> value) {
      Field<T> field = checked(name, column, type, value);
      if (fields.putIfAbsent(name, field) != null) {
        throw new IllegalArgumentException("Sort field " + name + " is listed twice");
      }
      return this;
    }

    /** The unique field that breaks ties, normally the id. It is always the last sort key. */
    public <V> Builder<T> tieBreaker(
        String name, String column, Class<V> type, Function<T, ? extends V> value) {
      tieBreaker = checked(name, column, type, value);
      return this;
    }

    /** The sort when the request has none, e.g. {@code -completedAt}. Finishes the allowlist. */
    public Sorting<T> defaultSort(String sort) {
      if (fields.isEmpty() || tieBreaker == null) {
        throw new IllegalStateException("A sorting needs at least one field and a tie-breaker");
      }
      if (fields.containsKey(tieBreaker.name())) {
        throw new IllegalArgumentException("The tie-breaker is added to every sort by itself");
      }
      return new Sorting<>(fields, tieBreaker, sort);
    }

    private static <T> Field<T> checked(
        String name, String column, Class<?> type, Function<T, ?> value) {
      if (!NAME.matcher(name).matches()) {
        throw new IllegalArgumentException("Not an API field name: " + name);
      }
      if (!COLUMN.matcher(column).matches()) {
        throw new IllegalArgumentException("Not a plain SQL column: " + column);
      }
      if (!TYPES.contains(type)) {
        throw new IllegalArgumentException("Can't sort or page by a " + type.getSimpleName());
      }
      return new Field<>(name, column, type, Objects.requireNonNull(value, "value"));
    }
  }
}
