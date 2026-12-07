package com.devcity.retailos.platform.paging;

import java.util.List;
import java.util.function.Function;

/**
 * One page of a list (CORE-06), as JSON {@code {"items": […], "nextCursor": "…"}}. {@code
 * nextCursor} is {@code null} on the last page; otherwise the client sends it back as {@code
 * ?cursor=} to get the next page.
 */
public record Page<T>(List<T> items, String nextCursor) {

  public Page {
    items = List.copyOf(items);
  }

  public boolean isLast() {
    return nextCursor == null;
  }

  /** The same page with each item turned into what the API returns, e.g. a row into a view. */
  public <R> Page<R> map(Function<? super T, ? extends R> mapper) {
    return new Page<>(items.stream().<R>map(mapper).toList(), nextCursor);
  }
}
