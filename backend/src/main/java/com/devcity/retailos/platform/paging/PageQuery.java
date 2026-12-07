package com.devcity.retailos.platform.paging;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One page to read with keyset ("seek") paging (CORE-06): the rows after the last one of the
 * previous page in the chosen order, never {@code OFFSET}, so a page deep in a large table costs
 * the same as the first and a row added meanwhile never shifts the pages.
 *
 * <pre>
 * PageQuery&lt;SaleRow&gt; q = SORTING.query(page);
 * List&lt;SaleRow&gt; rows =
 *     jdbc.sql("select … from sale s where s.branch_id = :branch and " + q.afterCondition()
 *             + " order by " + q.orderBy() + " limit :limit")
 *         .param("branch", branchId)
 *         .params(q.afterParams())
 *         .param("limit", q.fetchSize())
 *         .query(SaleRow.class)
 *         .list();
 * return q.page(rows);
 * </pre>
 *
 * The SQL text holds only columns from the {@link Sorting} allowlist; the cursor's values are
 * always bind parameters ({@code :after0}, {@code :after1} …).
 */
public final class PageQuery<T> {

  private final int limit;
  private final List<Sorting.Key<T>> keys;
  private final String sort;
  private final List<Object> after;

  PageQuery(int limit, List<Sorting.Key<T>> keys, String sort, List<Object> after) {
    this.limit = limit;
    this.keys = keys;
    this.sort = sort;
    this.after = after == null ? null : List.copyOf(after);
  }

  public int limit() {
    return limit;
  }

  /** Rows to fetch: one more than the limit, to know whether another page follows. */
  public int fetchSize() {
    return limit + 1;
  }

  /** The sort in effect, e.g. {@code -completedAt,-id}. */
  public String sort() {
    return sort;
  }

  public boolean isFirstPage() {
    return after == null;
  }

  /** {@code ORDER BY} text, e.g. {@code s.completed_at DESC, s.id DESC}. */
  public String orderBy() {
    return String.join(
        ", ",
        keys.stream()
            .map(key -> key.field().column() + (key.descending() ? " DESC" : " ASC"))
            .toList());
  }

  /**
   * The {@code WHERE} condition for rows after the cursor, or {@code TRUE} on the first page. For
   * {@code -completedAt,-id}: {@code (s.completed_at < :after0 OR (s.completed_at = :after0 AND
   * s.id < :after1))}. It works for any mix of directions.
   */
  public String afterCondition() {
    if (after == null) {
      return "TRUE";
    }
    List<String> alternatives = new ArrayList<>();
    for (int i = 0; i < keys.size(); i++) {
      StringBuilder alternative = new StringBuilder();
      for (int j = 0; j < i; j++) {
        alternative.append(keys.get(j).field().column()).append(" = :after").append(j);
        alternative.append(" AND ");
      }
      Sorting.Key<T> key = keys.get(i);
      alternative
          .append(key.field().column())
          .append(key.descending() ? " < :after" : " > :after")
          .append(i);
      alternatives.add(i == 0 ? alternative.toString() : "(" + alternative + ")");
    }
    return "(" + String.join(" OR ", alternatives) + ")";
  }

  /** The values for {@link #afterCondition()}: {@code after0}, {@code after1} … */
  public Map<String, Object> afterParams() {
    Map<String, Object> params = new LinkedHashMap<>();
    if (after != null) {
      for (int i = 0; i < after.size(); i++) {
        params.put("after" + i, jdbcValue(after.get(i)));
      }
    }
    return params;
  }

  /** The cursor's values in sort order, for a query not written in SQL; null on the first page. */
  public List<Object> afterValues() {
    return after;
  }

  /**
   * The page from the rows fetched with {@link #fetchSize()}: at most {@link #limit()} items, and a
   * cursor after the last one if there were more.
   */
  public Page<T> page(List<T> fetched) {
    if (fetched.size() <= limit) {
      return new Page<>(fetched, null);
    }
    List<T> items = fetched.subList(0, limit);
    T last = items.getLast();
    List<String> values =
        keys.stream().map(key -> key.field().text(key.field().valueOf(last))).toList();
    return new Page<>(items, Cursor.encode(sort, values));
  }

  /** The PostgreSQL driver takes an {@code OffsetDateTime} for a {@code timestamptz}. */
  private static Object jdbcValue(Object value) {
    return value instanceof Instant instant
        ? OffsetDateTime.ofInstant(instant, ZoneOffset.UTC)
        : value;
  }
}
