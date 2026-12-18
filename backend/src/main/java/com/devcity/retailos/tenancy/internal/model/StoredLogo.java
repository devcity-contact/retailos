package com.devcity.retailos.tenancy.internal.model;

/**
 * The business's logo (BIZ-03, dd:tenant_logo).
 *
 * @param contentType {@code image/png} or {@code image/jpeg}
 * @param content the image, or {@code null} where only its details were read
 * @param sha256 the content's SHA-256, hex: the ETag and the logo URL's version
 */
public record StoredLogo(String contentType, byte[] content, int sizeBytes, String sha256) {

  /** The address the admin app and registers fetch it from, versioned so caches see a new one. */
  public String url() {
    return "/api/v1/tenant/logo?v=" + sha256.substring(0, 16);
  }

  @Override
  public String toString() {
    return "StoredLogo[" + contentType + ", " + sizeBytes + " bytes]";
  }
}
