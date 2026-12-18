package com.devcity.retailos.tenancy.internal.service;

import com.devcity.retailos.audit.AuditApi;
import com.devcity.retailos.audit.AuditEntry;
import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import com.devcity.retailos.platform.web.RequestContext;
import com.devcity.retailos.tenancy.internal.model.StoredLogo;
import com.devcity.retailos.tenancy.internal.repository.LogoRepository;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The business's logo (BIZ-03), printed on receipts and shown in the admin app. A PNG or JPEG of at
 * most 500 KB and 4000 × 4000 pixels: its type comes from its first bytes, never its name, and its
 * header must read as that type. No SVG, which can carry scripts; receipt printers need a bitmap
 * anyway. Only the header is read, so a small file that claims to be huge is refused without being
 * decoded.
 */
@Service
public class LogoService {

  static final int MAX_BYTES = 500 * 1024;
  static final int MAX_PIXELS_PER_SIDE = 4000;

  private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
  private static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff};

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
   * Replaces the current shop's logo, audited with its type, size and hash.
   *
   * @throws InvalidRequestException {@code VAL-001} on {@code file}: {@code TOO_BIG} over 500 KB or
   *     4000 pixels a side; {@code IMAGE_TYPE} for anything but a readable PNG or JPEG
   */
  @Transactional
  public StoredLogo upload(UUID by, byte[] content) {
    if (content.length > MAX_BYTES) {
      throw new InvalidRequestException("file", InvalidField.TOO_BIG, "500 KB");
    }
    String type = typeOf(content);
    checkSize(content, type);
    String sha256 = sha256(content);
    logos.save(type, content, sha256, by);
    audit.record(
        AuditEntry.of("tenant.logo_changed", "tenant", currentShop())
            .after(Map.of("contentType", type, "sizeBytes", content.length, "sha256", sha256)));
    return new StoredLogo(type, null, content.length, sha256);
  }

  /** {@code image/png} or {@code image/jpeg}, from the first bytes. */
  static String typeOf(byte[] content) {
    if (startsWith(content, PNG)) {
      return "image/png";
    }
    if (startsWith(content, JPEG)) {
      return "image/jpeg";
    }
    throw new InvalidRequestException("file", InvalidField.IMAGE_TYPE);
  }

  /** Reads only the header: the image's reader must be its type's, and the size within limits. */
  static void checkSize(byte[] content, String type) {
    String format = type.equals("image/png") ? "png" : "jpeg";
    try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(content))) {
      Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
      if (!readers.hasNext()) {
        throw new InvalidRequestException("file", InvalidField.IMAGE_TYPE);
      }
      ImageReader reader = readers.next();
      try {
        if (!reader.getFormatName().equalsIgnoreCase(format)) {
          throw new InvalidRequestException("file", InvalidField.IMAGE_TYPE);
        }
        reader.setInput(in, true, true);
        int width = reader.getWidth(0);
        int height = reader.getHeight(0);
        if (width < 1 || height < 1) {
          throw new InvalidRequestException("file", InvalidField.IMAGE_TYPE);
        }
        if (width > MAX_PIXELS_PER_SIDE || height > MAX_PIXELS_PER_SIDE) {
          throw new InvalidRequestException("file", InvalidField.TOO_BIG, "4000 × 4000 pixels");
        }
      } finally {
        reader.dispose();
      }
    } catch (IOException | RuntimeException e) {
      if (e instanceof InvalidRequestException refused) {
        throw refused;
      }
      throw new InvalidRequestException("file", InvalidField.IMAGE_TYPE);
    }
  }

  private static boolean startsWith(byte[] content, byte[] prefix) {
    if (content.length < prefix.length) {
      return false;
    }
    for (int i = 0; i < prefix.length; i++) {
      if (content[i] != prefix[i]) {
        return false;
      }
    }
    return true;
  }

  private static String sha256(byte[] content) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is always available", e);
    }
  }

  private static UUID currentShop() {
    return RequestContext.current().map(RequestContext::tenantId).orElseThrow();
  }
}
