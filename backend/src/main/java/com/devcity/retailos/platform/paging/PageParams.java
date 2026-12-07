package com.devcity.retailos.platform.paging;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * The paging query parameters every list endpoint takes (CORE-06): {@code
 * ?limit=50&cursor=…&sort=-completedAt}. Bound from the query string:
 *
 * <pre>
 * &#64;GetMapping
 * Page&lt;SaleView&gt; list(&#64;Valid PageParams page) {
 *   PageQuery&lt;SaleRow&gt; query = SORTING.query(page);
 *   …
 * }
 * </pre>
 *
 * @param limit how many items, 1 to {@value #MAX_LIMIT}; {@value #DEFAULT_LIMIT} when not sent
 * @param cursor the {@code nextCursor} of the previous page; none for the first page
 * @param sort a field from the endpoint's {@link Sorting}, {@code -} first for newest or largest
 *     first, e.g. {@code -completedAt}; the endpoint's default when not sent
 */
public record PageParams(
    @Min(1) @Max(MAX_LIMIT) Integer limit,
    @Size(max = Cursor.MAX_LENGTH) String cursor,
    @Size(max = 200) String sort) {

  public static final int DEFAULT_LIMIT = 50;
  public static final int MAX_LIMIT = 200;

  /** The limit to use: the one sent, or {@value #DEFAULT_LIMIT}. */
  public int limitOrDefault() {
    return limit == null ? DEFAULT_LIMIT : limit;
  }
}
