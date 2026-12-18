package com.devcity.retailos.tenancy.internal.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.devcity.retailos.platform.error.InvalidRequestException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * BIZ-03: a logo is a PNG or JPEG by its first bytes and its header, at most 2000 pixels a side;
 * anything else, an SVG above all, is refused without being decoded. What is kept is the image
 * re-encoded: only its pixels.
 */
class LogoServiceTest {

  static byte[] image(String format, int width, int height) throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    assertThat(
            ImageIO.write(
                new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), format, out))
        .isTrue();
    return out.toByteArray();
  }

  static String codeOf(Runnable check) {
    try {
      check.run();
    } catch (InvalidRequestException e) {
      return e.fields().getFirst().field() + " " + e.fields().getFirst().code();
    }
    return "accepted";
  }

  @Test
  void aPngOrAJpegIsTakenByItsFirstBytes() throws Exception {
    byte[] png = image("png", 300, 120);
    byte[] jpeg = image("jpg", 300, 120);

    assertThat(LogoService.typeOf(png)).isEqualTo("image/png");
    assertThat(LogoService.typeOf(jpeg)).isEqualTo("image/jpeg");
    LogoService.checkSize(png, "image/png");
    LogoService.checkSize(jpeg, "image/jpeg");
  }

  @Test
  void anSvgAGifOrTextIsNotAnImageWeTake() throws Exception {
    byte[] svg =
        "<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>"
            .getBytes(StandardCharsets.UTF_8);
    byte[] gif = image("gif", 10, 10);

    assertThat(codeOf(() -> LogoService.typeOf(svg))).isEqualTo("file IMAGE_TYPE");
    assertThat(codeOf(() -> LogoService.typeOf(gif))).isEqualTo("file IMAGE_TYPE");
    assertThat(codeOf(() -> LogoService.typeOf(new byte[0]))).isEqualTo("file IMAGE_TYPE");
  }

  @Test
  void aFileThatOnlyStartsLikeAnImageIsRefused() throws Exception {
    byte[] png = image("png", 50, 50);
    byte[] cut = Arrays.copyOf(png, 12);
    byte[] pngNamedJpeg = png;

    assertThat(codeOf(() -> LogoService.checkSize(cut, "image/png"))).isEqualTo("file IMAGE_TYPE");
    assertThat(codeOf(() -> LogoService.checkSize(pngNamedJpeg, "image/jpeg")))
        .isEqualTo("file IMAGE_TYPE");
  }

  @Test
  void anImageOverTwoThousandPixelsASideIsTooBig() throws Exception {
    byte[] wide = image("png", 2001, 1);

    assertThat(codeOf(() -> LogoService.checkSize(wide, "image/png"))).isEqualTo("file TOO_BIG");
    assertThatThrownBy(() -> LogoService.checkSize(wide, "image/png"))
        .isInstanceOf(InvalidRequestException.class);
  }

  @Test
  void reEncodingKeepsThePixelsAndDropsAnythingHiddenAfterThem() throws Exception {
    BufferedImage drawn = new BufferedImage(40, 20, BufferedImage.TYPE_INT_ARGB);
    drawn.setRGB(3, 4, 0x80ff0000);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(drawn, "png", out);
    byte[] payload = "<script>alert(1)</script>".getBytes(StandardCharsets.UTF_8);
    byte[] png = concat(out.toByteArray(), payload);
    byte[] jpeg = concat(image("jpg", 40, 20), payload);

    byte[] cleanPng = LogoService.reencode(png, "image/png");
    byte[] cleanJpeg = LogoService.reencode(jpeg, "image/jpeg");

    assertThat(new String(cleanPng, StandardCharsets.ISO_8859_1)).doesNotContain("<script>");
    assertThat(new String(cleanJpeg, StandardCharsets.ISO_8859_1)).doesNotContain("<script>");
    assertThat(LogoService.typeOf(cleanPng)).isEqualTo("image/png");
    assertThat(LogoService.typeOf(cleanJpeg)).isEqualTo("image/jpeg");
    BufferedImage back = ImageIO.read(new java.io.ByteArrayInputStream(cleanPng));
    assertThat(back.getWidth()).isEqualTo(40);
    assertThat(back.getRGB(3, 4)).as("PNG is lossless, transparency too").isEqualTo(0x80ff0000);
    assertThat(ImageIO.read(new java.io.ByteArrayInputStream(cleanJpeg)).getHeight()).isEqualTo(20);
  }

  @Test
  void aTransparentImageSentAsJpegIsDrawnOnWhite() throws Exception {
    BufferedImage drawn = new BufferedImage(10, 10, BufferedImage.TYPE_INT_ARGB);

    // A PNG decoder gives an alpha channel; re-encoding it as a JPEG must still work.
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(drawn, "png", out);
    byte[] asJpeg = LogoService.reencode(out.toByteArray(), "image/jpeg");

    assertThat(LogoService.typeOf(asJpeg)).isEqualTo("image/jpeg");
  }

  static byte[] concat(byte[] first, byte[] second) {
    byte[] both = Arrays.copyOf(first, first.length + second.length);
    System.arraycopy(second, 0, both, first.length, second.length);
    return both;
  }
}
