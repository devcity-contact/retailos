package com.devcity.retailos.platform.image;

import com.devcity.retailos.platform.error.InvalidField;
import com.devcity.retailos.platform.error.InvalidRequestException;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/**
 * Checks and cleans an uploaded image (security.html, file uploads): a PNG or JPEG by its first
 * bytes, never its name; its header read first, so a small file that claims to be huge is refused
 * without being decoded; then decoded and encoded again in the same format, only its pixels kept.
 * Every refusal is a field error on {@code file}: {@code IMAGE_TYPE} or {@code TOO_BIG}.
 */
public final class UploadedImage {

  private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
  private static final byte[] JPEG = {(byte) 0xff, (byte) 0xd8, (byte) 0xff};

  private UploadedImage() {}

  /**
   * {@code image/png} or {@code image/jpeg}, from the first bytes.
   *
   * @throws InvalidRequestException {@code IMAGE_TYPE} for anything else
   */
  public static String typeOf(byte[] content) {
    if (startsWith(content, PNG)) {
      return "image/png";
    }
    if (startsWith(content, JPEG)) {
      return "image/jpeg";
    }
    throw new InvalidRequestException("file", InvalidField.IMAGE_TYPE);
  }

  /**
   * Reads only the header: the image's reader must be its type's, and each side at most {@code
   * maxSide} pixels.
   *
   * @throws InvalidRequestException {@code IMAGE_TYPE}, or {@code TOO_BIG} naming the limit
   */
  public static void checkSize(byte[] content, String type, int maxSide) {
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
        if (width > maxSide || height > maxSide) {
          throw new InvalidRequestException(
              "file", InvalidField.TOO_BIG, maxSide + " × " + maxSide + " pixels");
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

  /**
   * Decodes the image and encodes its pixels again in the same format, scaled down to fit {@code
   * fitWithin} pixels a side when it is bigger (0 keeps its size). A JPEG has no transparency, so
   * one decoded with an alpha channel is drawn onto white first.
   *
   * @throws InvalidRequestException {@code IMAGE_TYPE} for an image the JDK can't decode, such as a
   *     CMYK JPEG
   */
  public static byte[] reencode(byte[] content, String type, int fitWithin) {
    BufferedImage image;
    try {
      image = ImageIO.read(new ByteArrayInputStream(content));
    } catch (IOException | RuntimeException e) {
      throw new InvalidRequestException("file", InvalidField.IMAGE_TYPE);
    }
    if (image == null) {
      throw new InvalidRequestException("file", InvalidField.IMAGE_TYPE);
    }
    boolean jpeg = !type.equals("image/png");
    int width = image.getWidth();
    int height = image.getHeight();
    if (fitWithin > 0 && (width > fitWithin || height > fitWithin)) {
      double scale = Math.min((double) fitWithin / width, (double) fitWithin / height);
      width = Math.max(1, (int) Math.round(width * scale));
      height = Math.max(1, (int) Math.round(height * scale));
    }
    if (width != image.getWidth() || (jpeg && image.getColorModel().hasAlpha())) {
      int kind =
          jpeg || !image.getColorModel().hasAlpha()
              ? BufferedImage.TYPE_INT_RGB
              : BufferedImage.TYPE_INT_ARGB;
      BufferedImage drawn = new BufferedImage(width, height, kind);
      Graphics2D canvas = drawn.createGraphics();
      try {
        canvas.setRenderingHint(
            RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        canvas.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        canvas.drawImage(image, 0, 0, width, height, jpeg ? Color.WHITE : null, null);
      } finally {
        canvas.dispose();
      }
      image = drawn;
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try {
      if (!ImageIO.write(image, jpeg ? "jpg" : "png", out)) {
        throw new InvalidRequestException("file", InvalidField.IMAGE_TYPE);
      }
    } catch (IOException e) {
      throw new InvalidRequestException("file", InvalidField.IMAGE_TYPE);
    }
    return out.toByteArray();
  }

  /** The SHA-256 of the bytes, in lower-case hex. */
  public static String sha256(byte[] content) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is always available", e);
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
}
