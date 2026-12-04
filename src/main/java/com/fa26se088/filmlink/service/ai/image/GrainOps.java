package com.fa26se088.filmlink.service.ai.image;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.SplittableRandom;

/**
 * Hạt phim: nhiễu Gauss cộng như nhau vào ba kênh (nhiễu luminance). Tất định: chỉ dùng {@link
 * SplittableRandom} với seed truyền vào, sinh tuần tự theo thứ tự hàng → cột; <b>không</b> dùng
 * {@code ThreadLocalRandom}, {@code Math.random} hay thời gian.
 */
public final class GrainOps {

  /** Độ lệch chuẩn (mức 0..255) ứng với {@code amount = 1}. */
  public static final double SIGMA_PER_AMOUNT = 128.0;

  private GrainOps() {}

  /**
   * Seed = 8 byte đầu (big-endian) của SHA-256 chuỗi UTF-8 {@code
   * inputSha256|filmStockId|profileVersion|formatPreset|pushPullStops}.
   */
  public static long seed(
      String inputSha256,
      long filmStockId,
      int profileVersion,
      String formatPreset,
      int pushPullStops) {
    String key =
        inputSha256 + "|" + filmStockId + "|" + profileVersion + "|" + formatPreset + "|"
            + pushPullStops;
    byte[] digest = ImageCodec.sha256(key.getBytes(StandardCharsets.UTF_8));
    return ByteBuffer.wrap(digest, 0, Long.BYTES).getLong();
  }

  /**
   * Trường nhiễu {@code gridWidth × gridHeight} giá trị (mức 0..255, đã làm tròn), độ lệch chuẩn
   * {@code amount × 128}, sinh theo hàng. Cùng seed, cùng kích thước → cùng mảng.
   */
  public static int[] noiseField(long seed, int gridWidth, int gridHeight, double amount) {
    SplittableRandom random = new SplittableRandom(seed);
    double sigma = amount * SIGMA_PER_AMOUNT;
    int[] field = new int[gridWidth * gridHeight];
    for (int i = 0; i < field.length; i++) {
      field[i] = (int) Math.round(random.nextGaussian() * sigma);
    }
    return field;
  }

  /**
   * Cộng hạt vào ảnh. {@code size} > 1: nhiễu sinh trên lưới nhỏ hơn {@code size} lần rồi phóng
   * nearest-neighbour (hạt to hơn). {@code amount ≤ 0} thì không làm gì.
   */
  public static void apply(BufferedImage image, double amount, int size, long seed) {
    if (amount <= 0) {
      return;
    }
    int cell = Math.max(1, size);
    int width = image.getWidth();
    int height = image.getHeight();
    int gridWidth = (width + cell - 1) / cell;
    int gridHeight = (height + cell - 1) / cell;
    int[] field = noiseField(seed, gridWidth, gridHeight, amount);
    int[] px = ImageCodec.pixels(image);
    for (int y = 0; y < height; y++) {
      int rowOffset = (y / cell) * gridWidth;
      for (int x = 0; x < width; x++) {
        int noise = field[rowOffset + x / cell];
        int i = y * width + x;
        int p = px[i];
        px[i] =
            ImageCodec.rgb(
                (p >> 16 & 0xFF) + noise, (p >> 8 & 0xFF) + noise, (p & 0xFF) + noise);
      }
    }
  }
}
