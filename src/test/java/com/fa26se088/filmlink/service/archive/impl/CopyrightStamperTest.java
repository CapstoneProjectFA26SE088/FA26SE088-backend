package com.fa26se088.filmlink.service.archive.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fa26se088.filmlink.service.archive.impl.CopyrightStamper.StampedImage;
import com.fa26se088.filmlink.service.archive.impl.CopyrightStamper.UnstampableImageException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.time.Year;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Random;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import org.apache.commons.imaging.Imaging;
import org.apache.commons.imaging.formats.jpeg.JpegImageMetadata;
import org.apache.commons.imaging.formats.tiff.constants.TiffTagConstants;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** BR-69 (F-15): watermark, EXIF/XMP tác giả, SHA-256 của file cuối. Không cần Spring. */
class CopyrightStamperTest {

  private static final String HOLDER = "Nguyễn An";
  private static final Year YEAR = Year.of(2026);
  private static final int GRAY = 0x808080;

  private final CopyrightStamper stamper = new CopyrightStamper();

  @Test
  @DisplayName("Func112-UTCID01 stamp changes only the bottom-right corner and keeps image size")
  void stamp_watermarkChangesBottomRightCorner_sameSize() throws Exception {
    byte[] original = uniformJpeg(800, 600);
    BufferedImage before = ImageIO.read(new ByteArrayInputStream(original));

    StampedImage stamped = stamper.stamp(original, HOLDER, YEAR);
    BufferedImage after = ImageIO.read(new ByteArrayInputStream(stamped.bytes()));

    assertThat(after.getWidth()).isEqualTo(800).isEqualTo(stamped.width());
    assertThat(after.getHeight()).isEqualTo(600).isEqualTo(stamped.height());
    // Góc dưới phải (nửa phải × 15% dưới) khác rõ; góc trên trái chỉ lệch do nén JPEG.
    int changedBottomRight = changedPixels(before, after, 400, 510, 800, 600);
    int changedTopLeft = changedPixels(before, after, 0, 0, 400, 90);
    assertThat(changedBottomRight).isGreaterThan(500);
    assertThat(changedTopLeft).isZero();
  }

  @Test
  @DisplayName("Func112-UTCID02 stamp writes EXIF Artist/Copyright and XMP with Vietnamese name")
  void stamp_writesExifAndXmpWithVietnameseName() throws Exception {
    StampedImage stamped = stamper.stamp(uniformJpeg(800, 600), HOLDER, YEAR);

    JpegImageMetadata metadata = (JpegImageMetadata) Imaging.getMetadata(stamped.bytes());
    assertThat(
            metadata.findExifValueWithExactMatch(TiffTagConstants.TIFF_TAG_ARTIST).getStringValue())
        .isEqualTo("Nguyễn An");
    assertThat(
            metadata
                .findExifValueWithExactMatch(TiffTagConstants.TIFF_TAG_COPYRIGHT)
                .getStringValue())
        .isEqualTo("© 2026 Nguyễn An");
    String xmp = Imaging.getXmpXml(stamped.bytes());
    assertThat(xmp)
        .contains("<dc:creator><rdf:Seq><rdf:li>Nguyễn An</rdf:li></rdf:Seq></dc:creator>")
        .contains("<rdf:li xml:lang=\"x-default\">© 2026 Nguyễn An</rdf:li>");
  }

  @Test
  @DisplayName("Func112-UTCID03 stamp returns the SHA-256 of the final stamped bytes")
  void stamp_sha256IsHashOfFinalBytes() throws Exception {
    byte[] original = uniformJpeg(800, 600);

    StampedImage stamped = stamper.stamp(original, HOLDER, YEAR);

    assertThat(stamped.sha256Hex()).hasSize(64).isEqualTo(sha256(stamped.bytes()));
    assertThat(stamped.sha256Hex()).isNotEqualTo(sha256(original));
  }

  /** Ảnh nhiễu 2048×2048 gần 5 MB: đầu ra ≤ 5 MB, hoặc lỗi TOO_LARGE rõ ràng. */
  @Test
  @DisplayName("Func112-UTCID04 stamp of noisy 2048x2048 near 5 MB stays <= 5 MB or TOO_LARGE")
  void stamp_noisyNear5Mb_staysUnderLimitOrTooLarge() throws Exception {
    byte[] original = noiseJpeg(2048, 2048);
    assertThat((long) original.length).isLessThanOrEqualTo(ArchiveServiceImpl.MAX_SIZE_BYTES);

    try {
      StampedImage stamped = stamper.stamp(original, HOLDER, YEAR);
      assertThat((long) stamped.bytes().length).isLessThanOrEqualTo(ArchiveServiceImpl.MAX_SIZE_BYTES);
      assertThat(stamped.width()).isEqualTo(2048);
      assertThat(stamped.sha256Hex()).isEqualTo(sha256(stamped.bytes()));
    } catch (UnstampableImageException ex) {
      assertThat(ex.reason()).isEqualTo(UnstampableImageException.Reason.TOO_LARGE);
    }
  }

  @Test
  @DisplayName("Func112-UTCID05 stamp of undecodable bytes throws UNDECODABLE")
  void stamp_undecodable_throws() {
    byte[] garbage = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0x00, 0x01, 0x02, 0x03};

    assertThatThrownBy(() -> stamper.stamp(garbage, HOLDER, YEAR))
        .isInstanceOf(UnstampableImageException.class)
        .extracting(ex -> ((UnstampableImageException) ex).reason())
        .isEqualTo(UnstampableImageException.Reason.UNDECODABLE);
  }

  @Test
  @DisplayName("Func112-UTCID06 stamp escapes XML characters of the holder name in XMP")
  void helpers_stripDiacriticsAndEscapeXml() throws Exception {
    assertThat(CopyrightStamper.stripDiacritics("© Nguyễn Đức Đạt · FilmLink"))
        .isEqualTo("© Nguyen Duc Dat · FilmLink");
    assertThat(CopyrightStamper.escapeXml("A & B <\"x\">'")).isEqualTo(
        "A &amp; B &lt;&quot;x&quot;&gt;&apos;");

    StampedImage stamped = stamper.stamp(uniformJpeg(120, 80), "Tom & <Jerry>", YEAR);
    assertThat(Imaging.getXmpXml(stamped.bytes())).contains("Tom &amp; &lt;Jerry&gt;");
  }

  @Test
  @DisplayName("Func112-UTCID07 stamp with null holder name throws NullPointerException")
  void stamp_nullHolderName_throws() throws Exception {
    byte[] original = uniformJpeg(800, 600);

    assertThatThrownBy(() -> stamper.stamp(original, null, YEAR))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("holderName");
  }

  @Test
  @DisplayName("Func112-UTCID08 stamp with null image bytes throws NullPointerException")
  void stamp_nullImage_throws() {
    assertThatThrownBy(() -> stamper.stamp(null, HOLDER, YEAR))
        .isInstanceOf(NullPointerException.class)
        .hasMessage("originalJpeg");
  }

  @Test
  @DisplayName("Func112-UTCID09 stamp of empty byte array throws UNDECODABLE")
  void stamp_emptyBytes_throwsUndecodable() {
    assertThatThrownBy(() -> stamper.stamp(new byte[0], HOLDER, YEAR))
        .isInstanceOf(UnstampableImageException.class)
        .extracting(ex -> ((UnstampableImageException) ex).reason())
        .isEqualTo(UnstampableImageException.Reason.UNDECODABLE);
  }

  @Test
  @DisplayName("Func112-UTCID10 stamp converts a grayscale JPEG and keeps its size")
  void stamp_grayscaleJpegIsConvertedToRgb() throws Exception {
    BufferedImage gray = new BufferedImage(400, 300, BufferedImage.TYPE_BYTE_GRAY);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(gray, "jpg", out);

    StampedImage stamped = stamper.stamp(out.toByteArray(), HOLDER, YEAR);

    assertThat(stamped.width()).isEqualTo(400);
    assertThat(stamped.height()).isEqualTo(300);
    JpegImageMetadata metadata = (JpegImageMetadata) Imaging.getMetadata(stamped.bytes());
    assertThat(
            metadata.findExifValueWithExactMatch(TiffTagConstants.TIFF_TAG_ARTIST).getStringValue())
        .isEqualTo(HOLDER);
  }

  @Test
  @DisplayName("Func112-UTCID11 stamp of a 1x1 pixel image still returns a valid file")
  void stamp_onePixelImage() throws Exception {
    StampedImage stamped = stamper.stamp(uniformJpeg(1, 1), HOLDER, Year.of(2027));

    assertThat(stamped.width()).isEqualTo(1);
    assertThat(stamped.height()).isEqualTo(1);
    assertThat(ImageIO.read(new ByteArrayInputStream(stamped.bytes()))).isNotNull();
    JpegImageMetadata metadata = (JpegImageMetadata) Imaging.getMetadata(stamped.bytes());
    assertThat(
            metadata
                .findExifValueWithExactMatch(TiffTagConstants.TIFF_TAG_COPYRIGHT)
                .getStringValue())
        .isEqualTo("© 2027 Nguyễn An");
  }

  // --- helpers ---

  /** Số điểm ảnh lệch > 40 (tổng 3 kênh) trong vùng [x0, x1) × [y0, y1). */
  private static int changedPixels(
      BufferedImage before, BufferedImage after, int x0, int y0, int x1, int y1) {
    int changed = 0;
    for (int y = y0; y < y1; y++) {
      for (int x = x0; x < x1; x++) {
        int a = before.getRGB(x, y);
        int b = after.getRGB(x, y);
        int diff =
            Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF))
                + Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF))
                + Math.abs((a & 0xFF) - (b & 0xFF));
        if (diff > 40) {
          changed++;
        }
      }
    }
    return changed;
  }

  private static byte[] uniformJpeg(int width, int height) throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        image.setRGB(x, y, GRAY);
      }
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "jpg", out);
    return out.toByteArray();
  }

  /** Nhiễu ngẫu nhiên (seed cố định), encode chất lượng 0.92 rồi hạ dần cho tới khi ≤ 5 MB. */
  private static byte[] noiseJpeg(int width, int height) throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Random random = new Random(69);
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        image.setRGB(x, y, random.nextInt(0x1000000));
      }
    }
    for (float quality : new float[] {0.92f, 0.85f, 0.75f, 0.6f, 0.4f}) {
      byte[] encoded = encode(image, quality);
      if (encoded.length <= ArchiveServiceImpl.MAX_SIZE_BYTES) {
        return encoded;
      }
    }
    throw new IllegalStateException("Không sinh được ảnh nhiễu ≤ 5 MB");
  }

  private static byte[] encode(BufferedImage image, float quality) throws IOException {
    Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
    ImageWriter writer = writers.next();
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (MemoryCacheImageOutputStream output = new MemoryCacheImageOutputStream(out)) {
      writer.setOutput(output);
      ImageWriteParam param = writer.getDefaultWriteParam();
      param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
      param.setCompressionQuality(quality);
      writer.write(null, new IIOImage(image, null, null), param);
    } finally {
      writer.dispose();
    }
    return out.toByteArray();
  }

  private static String sha256(byte[] content) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
  }
}
