package com.devcity.retailos.platform.storage;

import java.net.URI;
import java.time.Duration;
import java.util.Optional;

/**
 * The current shop's files in object storage (CATL-07): product images, catalog snapshots, exports.
 * Keys are relative to the shop, as {@link StorageKeys} checks them; the call needs a shop in the
 * {@link com.devcity.retailos.platform.web.RequestContext}, from the token or a job's run.
 */
public interface FileStorage {

  /** How long a signed link opens its file (security.html#tenant-isolation). */
  Duration LINK_LIFETIME = Duration.ofMinutes(5);

  /**
   * Stores a file, replacing one with the same key.
   *
   * @param key the shop's own key, e.g. {@code products/0190…/image.jpg}
   * @param contentType what the file is, e.g. {@code image/jpeg}, sent back with it
   */
  void put(String key, byte[] content, String contentType);

  /** The file's bytes; empty when the shop has no such file. */
  Optional<byte[]> get(String key);

  /** Removes the file; nothing happens when there is none. */
  void delete(String key);

  /**
   * A link that opens the file for {@link #LINK_LIFETIME}, for a browser or a register. Check the
   * caller's permission before asking for one: the link needs no token.
   */
  URI link(String key);
}
