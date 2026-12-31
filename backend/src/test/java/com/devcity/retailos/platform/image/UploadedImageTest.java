package com.devcity.retailos.platform.image;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** CATL-08: an image is scaled down to fit, keeping its shape and, for a PNG, its transparency. */
class UploadedImageTest {

  static byte[] image(String format, int width, int height, int type) throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(width, height, type), format, out);
    return out.toByteArray();
  }

  static BufferedImage read(byte[] content) throws Exception {
    return ImageIO.read(new ByteArrayInputStream(content));
  }

  @Test
  void aBigImageIsScaledDownToFitKeepingItsShape() throws Exception {
    byte[] tall = image("jpg", 900, 3000, BufferedImage.TYPE_INT_RGB);

    BufferedImage fitted = read(UploadedImage.reencode(tall, "image/jpeg", 1024));

    assertThat(fitted.getHeight()).isEqualTo(1024);
    assertThat(fitted.getWidth()).isEqualTo(307);
  }

  @Test
  void aSmallImageOrNoLimitKeepsItsSize() throws Exception {
    byte[] small = image("png", 300, 200, BufferedImage.TYPE_INT_RGB);

    assertThat(read(UploadedImage.reencode(small, "image/png", 1024)).getWidth()).isEqualTo(300);
    assertThat(read(UploadedImage.reencode(small, "image/png", 0)).getWidth()).isEqualTo(300);
  }

  @Test
  void aTransparentPngStaysTransparentWhenScaled() throws Exception {
    byte[] clear = image("png", 2048, 2048, BufferedImage.TYPE_INT_ARGB);

    BufferedImage fitted = read(UploadedImage.reencode(clear, "image/png", 1024));

    assertThat(fitted.getWidth()).isEqualTo(1024);
    assertThat(fitted.getColorModel().hasAlpha()).isTrue();
    assertThat(fitted.getRGB(10, 10) >>> 24).isZero();
  }
}
