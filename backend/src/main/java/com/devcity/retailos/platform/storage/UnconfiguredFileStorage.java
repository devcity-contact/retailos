package com.devcity.retailos.platform.storage;

import java.net.URI;
import java.util.Optional;

/** Storage when no bucket is set ({@code S3_BUCKET}), as in tests: every call is refused. */
final class UnconfiguredFileStorage implements FileStorage {

  private static IllegalStateException none() {
    return new IllegalStateException("No file storage set (S3_BUCKET)");
  }

  @Override
  public void put(String key, byte[] content, String contentType) {
    throw none();
  }

  @Override
  public Optional<byte[]> get(String key) {
    throw none();
  }

  @Override
  public void delete(String key) {
    throw none();
  }

  @Override
  public URI link(String key) {
    throw none();
  }
}
