package com.devcity.retailos.platform.storage;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Optional;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * {@link FileStorage} over an S3-compatible service (CATL-07): AWS S3, Cloudflare R2, Backblaze B2,
 * DigitalOcean Spaces; SeaweedFS locally and on staging. One private bucket; each shop's files
 * under its prefix ({@link StorageKeys}).
 */
final class S3FileStorage implements FileStorage, AutoCloseable {

  /** The readiness check's limit: a slow storage counts as down. */
  static final Duration CHECK_TIMEOUT = Duration.ofSeconds(3);

  private final S3Client s3;
  private final S3Presigner presigner;
  private final String bucket;

  S3FileStorage(S3Client s3, S3Presigner presigner, String bucket) {
    this.s3 = s3;
    this.presigner = presigner;
    this.bucket = bucket;
  }

  @Override
  public void put(String key, byte[] content, String contentType) {
    String full = StorageKeys.ofCurrentShop(key);
    s3.putObject(
        request ->
            request
                .bucket(bucket)
                .key(full)
                .contentType(contentType)
                .contentLength((long) content.length),
        RequestBody.fromBytes(content));
  }

  @Override
  public Optional<byte[]> get(String key) {
    String full = StorageKeys.ofCurrentShop(key);
    try {
      return Optional.of(
          s3.getObjectAsBytes(request -> request.bucket(bucket).key(full)).asByteArray());
    } catch (NoSuchKeyException e) {
      return Optional.empty();
    }
  }

  @Override
  public void delete(String key) {
    String full = StorageKeys.ofCurrentShop(key);
    s3.deleteObject(request -> request.bucket(bucket).key(full));
  }

  @Override
  public URI link(String key) {
    String full = StorageKeys.ofCurrentShop(key);
    try {
      return presigner
          .presignGetObject(request ->
              request
                  .signatureDuration(LINK_LIFETIME)
                  .getObjectRequest(get -> get.bucket(bucket).key(full)))
          .url()
          .toURI();
    } catch (URISyntaxException e) {
      throw new IllegalStateException("The storage gave a link that isn't a URI", e);
    }
  }

  /** Closes the connections, when the application stops. */
  @Override
  public void close() {
    presigner.close();
    s3.close();
  }

  /** Whether the bucket answers, for the readiness check. */
  boolean reachable() {
    try {
      s3.headBucket(request ->
          request
              .bucket(bucket)
              .overrideConfiguration(
                  o -> o.apiCallTimeout(CHECK_TIMEOUT).apiCallAttemptTimeout(CHECK_TIMEOUT)));
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }
}
