package com.devcity.retailos.platform.web;

import com.devcity.retailos.platform.error.CommonError;
import com.devcity.retailos.platform.error.DomainException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The version a client last read, from its {@code If-Match} header (CORE-07). Every {@code PUT} and
 * {@code PATCH} takes one, so two people editing the same thing can't silently overwrite each
 * other:
 *
 * <pre>
 * &#64;PutMapping("/{id}")
 * ResponseEntity&lt;PriceListView&gt; update(
 *     &#64;PathVariable UUID id,
 *     &#64;RequestHeader(HttpHeaders.IF_MATCH) ExpectedVersion expected,
 *     &#64;Valid &#64;RequestBody PriceListChange change) {
 *   PriceList saved = service.update(id, expected, change);
 *   return ETags.ok(PriceListView.of(saved), saved.version());
 * }
 * </pre>
 *
 * The service calls {@link #check} with the stored version before changing anything, and the update
 * itself is conditional ({@code … where id = :id and version = :expected}, or JPA's
 * {@code @Version}), so a change between the check and the write also fails. Either way the client
 * gets {@code 412 REQ-006}. A missing header is {@code 428 REQ-007}.
 *
 * @param version the {@code version} column the client's copy came from
 */
public record ExpectedVersion(long version) {

  /** One strong ETag, as {@link ETags#of} writes it: {@code "3"}. */
  private static final Pattern ETAG = Pattern.compile("\"(\\d{1,18})\"");

  public ExpectedVersion {
    if (version < 0) {
      throw new IllegalArgumentException("A version is never negative");
    }
  }

  /**
   * Reads an {@code If-Match} header; Spring calls this for {@code @RequestHeader(IF_MATCH)}. Only
   * one strong ETag is accepted: not {@code *} (it would match any version), not a weak {@code
   * W/"3"} (If-Match compares strongly), not a list. Anything else is {@code VAL-001} on {@code
   * If-Match}.
   */
  public static ExpectedVersion valueOf(String ifMatch) {
    Matcher etag = ETAG.matcher(ifMatch == null ? "" : ifMatch.strip());
    if (!etag.matches()) {
      throw new IllegalArgumentException("If-Match must be one ETag such as \"3\"");
    }
    return new ExpectedVersion(Long.parseLong(etag.group(1)));
  }

  public boolean matches(long current) {
    return version == current;
  }

  /**
   * Refuses the change if the stored version moved on since the client read it.
   *
   * @throws DomainException {@code 412 REQ-006}
   */
  public void check(long current) {
    if (!matches(current)) {
      throw new DomainException(CommonError.CHANGED);
    }
  }
}
