package com.fa26se088.filmlink.service.ai.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** B1-08: các bước thuần của pipeline ảnh dùng chung (F-25, F-27). */
class ImagePipelineTest {

  @Test
  @DisplayName("B1-08 LUT nội suy tuyến tính đi qua đúng các điểm điều khiển")
  void lutPassesThroughControlPoints() {
    int[][] points = {{0, 10}, {64, 70}, {128, 134}, {255, 250}};

    int[] lut = ToneOps.buildLut(points);

    assertThat(lut).hasSize(256);
    assertThat(lut[0]).isEqualTo(10);
    assertThat(lut[64]).isEqualTo(70);
    assertThat(lut[128]).isEqualTo(134);
    assertThat(lut[255]).isEqualTo(250);
    // giữa 0 và 64: 10 + 60 × 32/64 = 40
    assertThat(lut[32]).isEqualTo(40);
    for (int v = 1; v < 256; v++) {
      assertThat(lut[v]).isGreaterThanOrEqualTo(lut[v - 1]);
    }
  }

  @Test
  @DisplayName("B1-08 push/pull bằng 0 giữ nguyên LUT, contrast kéo quanh 128, density dịch sáng")
  void pushPullAdjustsAroundMidGrey() {
    int[] identity = ToneOps.buildLut(new int[][] {{0, 0}, {255, 255}});

    assertThat(ToneOps.adjust(identity, 0, 0)).isEqualTo(identity);
    int[] contrasted = ToneOps.adjust(identity, 0.5, 0);
    assertThat(contrasted[128]).isEqualTo(128);
    assertThat(contrasted[64]).isEqualTo(32);
    assertThat(contrasted[255]).isEqualTo(255);
    assertThat(ToneOps.adjust(identity, 0, 10)[100]).isEqualTo(110);
  }

  @Test
  @DisplayName("B1-08 crop đúng tỉ lệ khung cho ảnh ngang và ảnh dọc, cắt giữa ảnh")
  void cropKeepsOrientation() {
    BufferedImage landscape = blank(3000, 3000);
    BufferedImage portrait = blank(2000, 3000);
    BufferedImage wide = blank(4000, 2000);

    BufferedImage landscape35 = FormatPreset.F35MM.crop(landscape);
    assertThat(landscape35.getWidth()).isEqualTo(3000);
    assertThat(landscape35.getHeight()).isEqualTo(2000);

    BufferedImage portrait645 = FormatPreset.F120_645.crop(portrait);
    assertThat(portrait645.getWidth()).isEqualTo(2000);
    assertThat(portrait645.getHeight()).isEqualTo(2667);

    BufferedImage portrait35 = FormatPreset.F35MM.crop(portrait);
    assertThat(portrait35).isSameAs(portrait);

    BufferedImage square = FormatPreset.F120_66.crop(wide);
    assertThat(square.getWidth()).isEqualTo(2000);
    assertThat(square.getHeight()).isEqualTo(2000);

    BufferedImage six7 = FormatPreset.F120_67.crop(wide);
    assertThat(six7.getWidth()).isEqualTo(2333);
    assertThat(six7.getHeight()).isEqualTo(2000);

    // Cắt giữa: pixel đánh dấu ở tâm ảnh gốc nằm ở tâm ảnh cắt.
    BufferedImage marked = blank(4000, 2000);
    ImageCodec.pixels(marked)[1000 * 4000 + 2000] = 0xFF0000;
    BufferedImage cropped = FormatPreset.F120_66.crop(marked);
    assertThat(ImageCodec.pixels(cropped)[1000 * 2000 + 1000]).isEqualTo(0xFF0000);
  }

  @Test
  @DisplayName("B1-08 resize thu nhỏ về cạnh dài 2048 và không phóng to ảnh nhỏ")
  void resizeNeverUpscales() {
    BufferedImage small = blank(800, 600);
    assertThat(ImageCodec.resizeToMaxEdge(small, 2048)).isSameAs(small);

    BufferedImage large = blank(3000, 2000);
    BufferedImage resized = ImageCodec.resizeToMaxEdge(large, 2048);
    assertThat(resized.getWidth()).isEqualTo(2048);
    assertThat(resized.getHeight()).isEqualTo(1365);

    BufferedImage tall = blank(1000, 4096);
    BufferedImage tallResized = ImageCodec.resizeToMaxEdge(tall, 2048);
    assertThat(tallResized.getWidth()).isEqualTo(500);
    assertThat(tallResized.getHeight()).isEqualTo(2048);
  }

  @Test
  @DisplayName("B1-08 hạt: cùng seed cho cùng mảng nhiễu, khác seed cho mảng khác")
  void grainIsSeeded() {
    long seed = GrainOps.seed("a".repeat(64), 2L, 1, "35MM", 1);
    assertThat(GrainOps.seed("a".repeat(64), 2L, 1, "35MM", 1)).isEqualTo(seed);
    assertThat(GrainOps.seed("a".repeat(64), 2L, 1, "35MM", 2)).isNotEqualTo(seed);

    int[] first = GrainOps.noiseField(seed, 300, 200, 0.1);
    int[] second = GrainOps.noiseField(seed, 300, 200, 0.1);
    assertThat(first).isEqualTo(second);
    assertThat(GrainOps.noiseField(seed + 1, 300, 200, 0.1)).isNotEqualTo(first);

    BufferedImage a = flat(400, 300, 0x808080);
    BufferedImage b = flat(400, 300, 0x808080);
    GrainOps.apply(a, 0.1, 2, seed);
    GrainOps.apply(b, 0.1, 2, seed);
    assertThat(ImageCodec.pixels(a)).isEqualTo(ImageCodec.pixels(b));
    // size 2: hai pixel cạnh nhau trong cùng ô lưới có cùng nhiễu.
    assertThat(ImageCodec.pixels(a)[0]).isEqualTo(ImageCodec.pixels(a)[1]);
  }

  @Test
  @DisplayName("B1-08 đen trắng dùng luminance Rec.709, ma trận đơn vị giữ nguyên ảnh")
  void monochromeAndIdentityMatrix() {
    BufferedImage image = flat(4, 4, 0xFF0000);
    ToneOps.toMonochrome(image);
    // 0.2126 × 255 = 54.2 → 54
    assertThat(ImageCodec.pixels(image)[0]).isEqualTo(54 << 16 | 54 << 8 | 54);

    BufferedImage colour = flat(4, 4, 0x336699);
    ToneOps.applyColorMatrix(colour, new double[][] {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}});
    assertThat(ImageCodec.pixels(colour)[0]).isEqualTo(0x336699);
  }

  @Test
  @DisplayName("B1-08 file không phải JPG/PNG hoặc > 10 MB bị từ chối MSG08")
  void decodeRejectsInvalidFiles() {
    assertThatThrownBy(() -> ImageCodec.decode("not an image".getBytes(StandardCharsets.UTF_8)))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
              assertThat(ex.getProperties()).containsEntry("messageCode", "MSG08");
              assertThat(ex.getProperties()).containsEntry("field", "file");
            });
    byte[] tooLarge = new byte[(int) ImageCodec.MAX_INPUT_BYTES + 1];
    tooLarge[0] = (byte) 0xFF;
    tooLarge[1] = (byte) 0xD8;
    tooLarge[2] = (byte) 0xFF;
    assertThatThrownBy(() -> ImageCodec.decode(tooLarge))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("10 MB");
    byte[] brokenJpeg = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 1, 2, 3};
    assertThatThrownBy(() -> ImageCodec.decode(brokenJpeg))
        .isInstanceOf(BusinessException.class);
  }

  private static BufferedImage blank(int width, int height) {
    return new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
  }

  private static BufferedImage flat(int width, int height, int rgb) {
    BufferedImage image = blank(width, height);
    Arrays.fill(ImageCodec.pixels(image), rgb);
    return image;
  }
}
