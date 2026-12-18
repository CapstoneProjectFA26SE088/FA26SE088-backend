package com.fa26se088.filmlink.utils;

import static com.fa26se088.filmlink.utils.TestImages.BLUE;
import static com.fa26se088.filmlink.utils.TestImages.GREEN;
import static com.fa26se088.filmlink.utils.TestImages.RED;
import static com.fa26se088.filmlink.utils.TestImages.WHITE;
import static com.fa26se088.filmlink.utils.TestImages.corner;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.color.ColorSpace;
import java.awt.color.ICC_ColorSpace;
import java.awt.color.ICC_Profile;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;
import java.util.zip.CRC32;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** NFR-PRI-04: ảnh công khai không còn metadata và được xoay đúng hướng. */
class ImageMetadataUtilsTest {

  private static final long MAX = 10L * 1024 * 1024;

  @Test
  @DisplayName("JPEG có GPS và tên máy ảnh → kết quả không còn EXIF")
  void jpeg_removesGps() throws IOException {
    byte[] source = TestImages.jpegWithExif(1);
    assertThat(TestImages.exifOf(source).getGpsInfo()).isNotNull();

    byte[] result = ImageMetadataUtils.strip(source, MAX);

    assertThat(TestImages.exifOf(result)).isNull();
    assertThat(TestImages.hasMetadata(result)).isFalse();
    assertThat(new String(result, StandardCharsets.ISO_8859_1)).doesNotContain("SecretCamera");
  }

  /** Cột: hướng, màu góc trên trái, trên phải, dưới trái, dưới phải sau khi xoay. */
  @ParameterizedTest
  @CsvSource({
    "1, R, G, B, W",
    "2, G, R, W, B",
    "3, W, B, G, R",
    "4, B, W, R, G",
    "5, R, B, G, W",
    "6, B, R, W, G",
    "7, W, G, B, R",
    "8, G, W, R, B",
    "99, R, G, B, W"
  })
  @DisplayName("Xoay đúng theo từng giá trị Orientation của EXIF")
  void jpeg_appliesOrientation(int orientation, char tl, char tr, char bl, char br)
      throws IOException {
    BufferedImage image =
        TestImages.decode(ImageMetadataUtils.strip(TestImages.jpegWithExif(orientation), MAX));

    boolean swapped = orientation >= 5 && orientation <= 8;
    assertThat(image.getWidth()).isEqualTo(swapped ? 32 : 64);
    assertThat(image.getHeight()).isEqualTo(swapped ? 64 : 32);
    assertThat(corner(image, false, false)).isEqualTo(color(tl));
    assertThat(corner(image, true, false)).isEqualTo(color(tr));
    assertThat(corner(image, false, true)).isEqualTo(color(bl));
    assertThat(corner(image, true, true)).isEqualTo(color(br));
  }

  @Test
  @DisplayName("PNG: bỏ chú thích tEXt, giữ nguyên từng pixel và kênh trong suốt")
  void png_removesTextKeepsPixels() throws IOException {
    BufferedImage image = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
    image.setRGB(1, 2, 0x80123456);
    byte[] source = withPngText(TestImages.encode(image, "png"), "Comment\0SecretPlace");
    assertThat(new String(source, StandardCharsets.ISO_8859_1)).contains("SecretPlace");

    byte[] result = ImageMetadataUtils.strip(source, MAX);

    assertThat(new String(result, StandardCharsets.ISO_8859_1)).doesNotContain("SecretPlace");
    assertThat(TestImages.decode(result).getRGB(1, 2)).isEqualTo(0x80123456);
  }

  @Test
  @DisplayName("Ảnh đen trắng vẫn là ảnh một kênh")
  void gray_staysGray() throws IOException {
    BufferedImage gray = new BufferedImage(16, 16, BufferedImage.TYPE_BYTE_GRAY);
    byte[] result = ImageMetadataUtils.strip(TestImages.encode(gray, "jpeg"), MAX);
    assertThat(TestImages.decode(result).getRaster().getNumBands()).isEqualTo(1);
  }

  @Test
  @DisplayName("JPEG có ICC profile khác sRGB → màu được đổi sang sRGB, không bị lệch")
  void jpeg_convertsIccProfile() throws IOException {
    ICC_Profile linear = ICC_Profile.getInstance(ColorSpace.CS_LINEAR_RGB);
    BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
    for (int i = 0; i < 256; i++) {
      image.setRGB(i % 16, i / 16, 0x404040);
    }
    byte[] source = withIcc(TestImages.encode(image, "jpeg"), linear.getData());

    int red =
        TestImages.decode(ImageMetadataUtils.strip(source, MAX)).getRGB(8, 8) >> 16 & 0xFF;

    float expected =
        new ICC_ColorSpace(linear).toRGB(new float[] {0x40 / 255f, 0x40 / 255f, 0x40 / 255f})[0];
    assertThat(red).isBetween(Math.round(expected * 255) - 4, Math.round(expected * 255) + 4);
  }

  @Test
  @DisplayName("JPEG giảm chất lượng để vừa dung lượng tối đa")
  void jpeg_fitsMaxBytes() throws IOException {
    BufferedImage noise = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
    Random random = new Random(1);
    for (int i = 0; i < 256 * 256; i++) {
      noise.setRGB(i % 256, i / 256, random.nextInt(0x1000000));
    }
    byte[] source = TestImages.encode(noise, "jpeg");
    int best = ImageMetadataUtils.strip(source, MAX).length;
    assertThat(ImageMetadataUtils.strip(source, best - 1L)).hasSizeLessThan(best);
  }

  @Test
  @DisplayName("Không phải ảnh, ảnh hỏng, ảnh khai báo quá nhiều pixel → IOException")
  void invalid() throws IOException {
    byte[] png = TestImages.encode(TestImages.corners(), "png");
    byte[] bomb = png.clone();
    // Rộng, cao nằm ở byte 16..23 (IHDR); sửa lại CRC của IHDR ở byte 29.
    ByteBuffer.wrap(bomb).putInt(16, 100_000).putInt(20, 100_000);
    ByteBuffer.wrap(bomb).putInt(29, crc(Arrays.copyOfRange(bomb, 12, 29)));

    for (byte[] bad :
        new byte[][] {
          "GIF89a".getBytes(StandardCharsets.US_ASCII), new byte[0], Arrays.copyOf(png, 40), bomb
        }) {
      assertThatThrownBy(() -> ImageMetadataUtils.strip(bad, MAX)).isInstanceOf(IOException.class);
    }
  }

  @Test
  @DisplayName("Đúng 25 triệu điểm ảnh → nhận; hơn một cột → từ chối")
  void pixelLimit() throws IOException {
    byte[] atLimit = blankPng(5000, 5000);
    byte[] overLimit = blankPng(5001, 5000);

    assertThat(TestImages.decode(ImageMetadataUtils.strip(atLimit, MAX)).getWidth())
        .isEqualTo(5000);
    assertThatThrownBy(() -> ImageMetadataUtils.strip(overLimit, MAX))
        .isInstanceOf(IOException.class)
        .hasMessage("Image has too many pixels");
  }

  private static byte[] blankPng(int width, int height) throws IOException {
    return TestImages.encode(
        new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY), "png");
  }

  private static int color(char name) {
    return switch (name) {
      case 'R' -> RED;
      case 'G' -> GREEN;
      case 'B' -> BLUE;
      default -> WHITE;
    };
  }

  private static int crc(byte[] bytes) {
    CRC32 crc = new CRC32();
    crc.update(bytes);
    return (int) crc.getValue();
  }

  /** Chèn chunk tEXt ngay sau IHDR (byte 33). */
  private static byte[] withPngText(byte[] png, String text) {
    byte[] typeAndData = ("tEXt" + text).getBytes(StandardCharsets.ISO_8859_1);
    ByteBuffer out = ByteBuffer.allocate(png.length + typeAndData.length + 8);
    out.put(png, 0, 33).putInt(typeAndData.length - 4).put(typeAndData).putInt(crc(typeAndData));
    return out.put(png, 33, png.length - 33).array();
  }

  /** Chèn segment APP2 ICC_PROFILE ngay sau segment APP0 (JFIF). */
  private static byte[] withIcc(byte[] jpeg, byte[] profile) {
    int afterApp0 = 4 + ((jpeg[4] & 0xFF) << 8 | jpeg[5] & 0xFF);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    out.write(jpeg, 0, afterApp0);
    int length = 2 + 12 + 2 + profile.length;
    out.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xE2, (byte) (length >> 8), (byte) length});
    out.writeBytes("ICC_PROFILE\0".getBytes(StandardCharsets.US_ASCII));
    out.writeBytes(new byte[] {1, 1});
    out.writeBytes(profile);
    out.write(jpeg, afterApp0, jpeg.length - afterApp0);
    return out.toByteArray();
  }
}
