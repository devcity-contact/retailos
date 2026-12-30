package com.devcity.retailos.tenancy.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.image.UploadedImage;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.internal.model.StoredLogo;
import com.devcity.retailos.tenancy.internal.repository.LogoRepository;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The business's logo (BIZ-03), printed on receipts and shown in the admin app. A PNG or JPEG of at
 * most 500 KB and 2000 × 2000 pixels: its type comes from its first bytes, never its name, and its
 * header must read as that type. No SVG, which can carry scripts; receipt printers need a bitmap
 * anyway.
 *
 * <p>Checked and cleaned by {@link UploadedImage}, as product images are (CATL-08): the header is
 * read first, so a small file that claims to be huge is refused without being decoded. Then the
 * image is decoded and re-encoded in the same format (security.html, file uploads): what is stored
 * and served is only its pixels, without metadata such as where a photo was taken, and without
 * anything hidden after the image or inside its chunks.
 */
@Service
public class LogoService {

  static final int MAX_BYTES = 500 * 1024;

  /** Small enough to decode safely: at most 16 MB of pixels. */
  static final int MAX_PIXELS_PER_SIDE = 2000;

  private final LogoRepository logos;
  private final AuditApi audit;

  public LogoService(LogoRepository logos, AuditApi audit) {
    this.logos = logos;
    this.audit = audit;
  }

  /** The current shop's logo, with its bytes; empty if it has none. */
  @Transactional(readOnly = true)
  public Optional<StoredLogo> logo() {
    return logos.logo();
  }

  /** The current shop's logo without its bytes, for its address; empty if it has none. */
  @Transactional(readOnly = true)
  public Optional<StoredLogo> details() {
    return logos.details();
  }

  /**
   * Replaces the current shop's logo with the uploaded one re-encoded, audited with its type, size
   * and hash.
   *
   * @throws InvalidRequestException {@code VAL-001} on {@code file}: {@code TOO_BIG} over 500 KB,
   *     before or after re-encoding, or over 2000 pixels a side; {@code IMAGE_TYPE} for anything
   *     but a readable PNG or JPEG
   */
  @Transactional
  public StoredLogo upload(UUID by, byte[] content) {
    if (content.length > MAX_BYTES) {
      throw new InvalidRequestException("file", InvalidField.TOO_BIG, "500 KB");
    }
    String type = typeOf(content);
    checkSize(content, type);
    byte[] clean = reencode(content, type);
    if (clean.length > MAX_BYTES) {
      throw new InvalidRequestException("file", InvalidField.TOO_BIG, "500 KB");
    }
    String sha256 = sha256(clean);
    logos.save(type, clean, sha256, by);
    audit.record(
        AuditEntry.of("tenant.logo_changed", "tenant", currentShop())
            .after(Map.of("contentType", type, "sizeBytes", clean.length, "sha256", sha256)));
    return new StoredLogo(type, null, clean.length, sha256);
  }

  /** {@code image/png} or {@code image/jpeg}, from the first bytes. */
  static String typeOf(byte[] content) {
    return UploadedImage.typeOf(content);
  }

  /** Reads only the header: the image's reader must be its type's, and the size within limits. */
  static void checkSize(byte[] content, String type) {
    UploadedImage.checkSize(content, type, MAX_PIXELS_PER_SIDE);
  }

  /** Decodes the image and encodes its pixels again in the same format, at the same size. */
  static byte[] reencode(byte[] content, String type) {
    return UploadedImage.reencode(content, type, 0);
  }

  private static String sha256(byte[] content) {
    return UploadedImage.sha256(content);
  }

  private static UUID currentShop() {
    return RequestContext.current().map(RequestContext::tenantId).orElseThrow();
  }
}
