package com.fa26se088.filmlink.service.ai.negative;

import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import java.awt.image.BufferedImage;

/**
 * Thống kê dùng chung cho pipeline âm bản (F-27): histogram, phân vị, dải viền. Lớp thuần, tất
 * định: chỉ số nguyên, duyệt tuần tự. {@link #lumaHistogram} cũng dùng cho chấm chất lượng scan
 * (UC57).
 */
public final class ImageStats {

  /** Dải viền: 2% cạnh ngắn, ít nhất {@value #MIN_BORDER_PX} px. */
  static final double BORDER_FRACTION = 0.02;

  static final int MIN_BORDER_PX = 2;

  private ImageStats() {}

  /** Bề rộng dải viền (px) của ảnh. */
  static int borderWidth(BufferedImage image) {
    int shortEdge = Math.min(image.getWidth(), image.getHeight());
    int width = Math.max(MIN_BORDER_PX, (int) Math.round(shortEdge * BORDER_FRACTION));
    return Math.min(width, Math.max(1, shortEdge / 4));
  }

  /** {@code true} nếu điểm {@code (x, y)} nằm trong dải viền rộng {@code border}. */
  static boolean inBorder(int x, int y, int width, int height, int border) {
    return x < border || y < border || x >= width - border || y >= height - border;
  }

  /**
   * Phân vị của histogram 256 mức: giá trị nhỏ nhất {@code v} mà số điểm {@code ≤ v} đạt {@code
   * ceil(fraction × tổng)} (ít nhất 1).
   */
  static int percentile(long[] histogram, double fraction) {
    long total = 0;
    for (long count : histogram) {
      total += count;
    }
    if (total == 0) {
      return 0;
    }
    long target = Math.max(1L, (long) Math.ceil(fraction * total));
    long cumulative = 0;
    for (int v = 0; v < histogram.length; v++) {
      cumulative += histogram[v];
      if (cumulative >= target) {
        return v;
      }
    }
    return histogram.length - 1;
  }

  /** Histogram 256 mức của một kênh: {@code shift} 16 = R, 8 = G, 0 = B. */
  static long[] channelHistogram(BufferedImage image, int shift) {
    long[] histogram = new long[256];
    for (int p : ImageCodec.pixels(image)) {
      histogram[p >> shift & 0xFF]++;
    }
    return histogram;
  }

  /** Histogram 256 mức của luminance Rec.709 ({@link ImageCodec#luma}). */
  public static long[] lumaHistogram(BufferedImage image) {
    long[] histogram = new long[256];
    for (int p : ImageCodec.pixels(image)) {
      histogram[ImageCodec.luma(p)]++;
    }
    return histogram;
  }

  /** Trung vị từng kênh của các điểm trong dải viền, trả {@code 0xRRGGBB}. */
  static int borderMedianRgb(BufferedImage image, int border) {
    long[] red = new long[256];
    long[] green = new long[256];
    long[] blue = new long[256];
    int width = image.getWidth();
    int height = image.getHeight();
    int[] px = ImageCodec.pixels(image);
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        if (inBorder(x, y, width, height, border)) {
          int p = px[y * width + x];
          red[p >> 16 & 0xFF]++;
          green[p >> 8 & 0xFF]++;
          blue[p & 0xFF]++;
        }
      }
    }
    return ImageCodec.rgb(percentile(red, 0.5), percentile(green, 0.5), percentile(blue, 0.5));
  }

  /** Chênh lệch lớn nhất giữa ba kênh của hai màu {@code 0xRRGGBB}. */
  static int colorDistance(int a, int b) {
    int dr = Math.abs((a >> 16 & 0xFF) - (b >> 16 & 0xFF));
    int dg = Math.abs((a >> 8 & 0xFF) - (b >> 8 & 0xFF));
    int db = Math.abs((a & 0xFF) - (b & 0xFF));
    return Math.max(dr, Math.max(dg, db));
  }
}
