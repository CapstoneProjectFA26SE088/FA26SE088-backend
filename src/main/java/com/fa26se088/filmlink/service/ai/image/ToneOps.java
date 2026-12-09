package com.fa26se088.filmlink.service.ai.image;

import java.awt.image.BufferedImage;

/**
 * Phép biến đổi tông và màu trên ảnh {@code TYPE_INT_RGB}, sửa tại chỗ (F-25; F-27 dùng lại LUT,
 * ma trận màu, monochrome). Lớp thuần, tất định: chỉ số nguyên hoặc {@code double} có kẹp 0..255 và
 * {@link Math#round} rõ ràng, chạy tuần tự (không song song).
 */
public final class ToneOps {

  public static final int LEVELS = 256;

  private ToneOps() {}

  /**
   * LUT 256 mức nội suy tuyến tính từng đoạn qua các điểm điều khiển {@code [in, out]}. Trước điểm
   * đầu / sau điểm cuối giữ phẳng bằng {@code out} của điểm đó.
   *
   * @param points ít nhất 2 điểm, {@code in} tăng dần nghiêm ngặt, giá trị trong 0..255 (người gọi đã
   *     kiểm)
   */
  public static int[] buildLut(int[][] points) {
    int[] lut = new int[LEVELS];
    for (int v = 0; v < LEVELS; v++) {
      lut[v] = ImageCodec.clamp(interpolate(points, v));
    }
    return lut;
  }

  private static int interpolate(int[][] points, int v) {
    if (v <= points[0][0]) {
      return points[0][1];
    }
    for (int i = 1; i < points.length; i++) {
      int x0 = points[i - 1][0];
      int x1 = points[i][0];
      if (v <= x1) {
        int y0 = points[i - 1][1];
        int y1 = points[i][1];
        return (int) Math.round(y0 + (double) (y1 - y0) * (v - x0) / (x1 - x0));
      }
    }
    return points[points.length - 1][1];
  }

  /**
   * Push/pull áp lên LUT: {@code out = 128 + (lut - 128) × (1 + contrast) + density}, kẹp 0..255.
   * {@code contrast = 0}, {@code density = 0} trả LUT giống hệt.
   */
  public static int[] adjust(int[] lut, double contrast, double density) {
    int[] result = new int[LEVELS];
    for (int v = 0; v < LEVELS; v++) {
      result[v] =
          ImageCodec.clamp((int) Math.round(128 + (lut[v] - 128) * (1.0 + contrast) + density));
    }
    return result;
  }

  /** Áp ba LUT cho ba kênh R, G, B. */
  public static void applyLuts(BufferedImage image, int[] lutR, int[] lutG, int[] lutB) {
    int[] px = ImageCodec.pixels(image);
    for (int i = 0; i < px.length; i++) {
      int p = px[i];
      px[i] = lutR[p >> 16 & 0xFF] << 16 | lutG[p >> 8 & 0xFF] << 8 | lutB[p & 0xFF];
    }
  }

  /** Ma trận màu 3×3: {@code [R' G' B'] = M × [R G B]}, làm tròn và kẹp 0..255. */
  public static void applyColorMatrix(BufferedImage image, double[][] m) {
    int[] px = ImageCodec.pixels(image);
    for (int i = 0; i < px.length; i++) {
      int p = px[i];
      int r = p >> 16 & 0xFF;
      int g = p >> 8 & 0xFF;
      int b = p & 0xFF;
      px[i] =
          ImageCodec.rgb(
              (int) Math.round(m[0][0] * r + m[0][1] * g + m[0][2] * b),
              (int) Math.round(m[1][0] * r + m[1][1] * g + m[1][2] * b),
              (int) Math.round(m[2][0] * r + m[2][1] * g + m[2][2] * b));
    }
  }

  /**
   * Bão hoà bằng cách pha với luminance Rec.709: {@code c' = L + (c - L) × saturation}. {@code 1.0}
   * giữ nguyên, {@code 0} thành xám.
   */
  public static void applySaturation(BufferedImage image, double saturation) {
    if (saturation == 1.0) {
      return;
    }
    int[] px = ImageCodec.pixels(image);
    for (int i = 0; i < px.length; i++) {
      int p = px[i];
      int lum = ImageCodec.luma(p);
      int r = p >> 16 & 0xFF;
      int g = p >> 8 & 0xFF;
      int b = p & 0xFF;
      px[i] =
          ImageCodec.rgb(
              (int) Math.round(lum + (r - lum) * saturation),
              (int) Math.round(lum + (g - lum) * saturation),
              (int) Math.round(lum + (b - lum) * saturation));
    }
  }

  /** Đen trắng: cả ba kênh bằng luminance Rec.709 ({@link ImageCodec#luma}). */
  public static void toMonochrome(BufferedImage image) {
    int[] px = ImageCodec.pixels(image);
    for (int i = 0; i < px.length; i++) {
      int lum = ImageCodec.luma(px[i]);
      px[i] = lum << 16 | lum << 8 | lum;
    }
  }
}
