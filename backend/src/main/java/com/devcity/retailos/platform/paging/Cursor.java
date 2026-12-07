package com.devcity.retailos.platform.paging;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The text of a {@code nextCursor} (CORE-06): the sort it was made for and the sort values of the
 * last item on the page, as base64url JSON. Clients treat it as opaque. It holds no tenant or user:
 * the query that reads it is still limited by row-level security, so a changed cursor can only skip
 * rows the caller may see anyway.
 */
final class Cursor {

  /** Longer than any real cursor; a longer one is refused before it is decoded. */
  static final int MAX_LENGTH = 1024;

  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** What a cursor holds: the sort, e.g. {@code -completedAt,-id}, and one value per sort key. */
  record Content(String sort, List<String> after) {}

  private Cursor() {}

  static String encode(String sort, List<String> after) {
    Map<String, Object> content = new LinkedHashMap<>();
    content.put("s", sort);
    content.put("a", after);
    byte[] json = JSON.writeValueAsBytes(content);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(json);
  }

  /** The content, or {@code null} if the text is not a cursor this server made. */
  static Content decode(String text) {
    if (text.length() > MAX_LENGTH) {
      return null;
    }
    try {
      JsonNode root = JSON.readTree(Base64.getUrlDecoder().decode(text));
      JsonNode sort = root.get("s");
      JsonNode after = root.get("a");
      if (sort == null || !sort.isString() || after == null || !after.isArray()) {
        return null;
      }
      List<String> values = new ArrayList<>();
      for (JsonNode value : after) {
        if (!value.isString()) {
          return null;
        }
        values.add(value.asString());
      }
      return new Content(sort.asString(), values);
    } catch (IllegalArgumentException | JacksonException e) {
      return null;
    }
  }
}
