package com.fa26se088.filmlink.service.ai.image;

import java.awt.image.BufferedImage;

/**
 * Halation: quầng đỏ quanh vùng rất sáng (đặc trưng phim không có lớp chống loá như CineStill).
 * Tách vùng luminance > {@value #THRESHOLD}, làm mờ bằng box blur hai lần (số nguyên), cộng vào kênh
 * đỏ. Tất định, tuần tự.
 */
public final class Halation {

  public static final int THRESHOLD = 230;

  /** Hệ số cộng vào kênh đỏ khi {@code strength = 1}. */
  static final double RED_GAIN = 0.6;

  private Halation() {}

  /** {@code strength} 0..1; ≤ 0 thì không làm gì. */
  public static void apply(BufferedImage image, double strength) {
    if (strength <= 0) {
      return;
    }
    int width = image.getWidth();
    int height = image.getHeight();
    int[] px = ImageCodec.pixels(image);
    int[] glow = new int[px.length];
    boolean any = false;
    for (int i = 0; i < px.length; i++) {
      int lum = ImageCodec.luma(px[i]);
      if (lum > THRESHOLD) {
        glow[i] = (lum - THRESHOLD) * 10;
        any = true;
      }
    }
    if (!any) {
      return;
    }
    int radius = Math.max(2, Math.round(Math.min(width, height) * 0.012f));
    for (int pass = 0; pass < 2; pass++) {
      glow = blurHorizontal(glow, width, height, radius);
      glow = blurVertical(glow, width, height, radius);
    }
    for (int i = 0; i < px.length; i++) {
      if (glow[i] == 0) {
        continue;
      }
      int p = px[i];
      int red = (p >> 16 & 0xFF) + (int) Math.round(glow[i] * strength * RED_GAIN);
      px[i] = ImageCodec.clamp(red) << 16 | (p & 0xFFFF);
    }
  }

  /** Box blur ngang bán kính {@code radius}, biên lặp lại pixel mép, chia làm tròn. */
  static int[] blurHorizontal(int[] src, int width, int height, int radius) {
    int[] dst = new int[src.length];
    int window = 2 * radius + 1;
    for (int y = 0; y < height; y++) {
      int row = y * width;
      long sum = 0;
      for (int k = -radius; k <= radius; k++) {
        sum += src[row + clampIndex(k, width)];
      }
      for (int x = 0; x < width; x++) {
        dst[row + x] = (int) ((sum + window / 2) / window);
        sum += src[row + clampIndex(x + radius + 1, width)] - src[row + clampIndex(x - radius, width)];
      }
    }
    return dst;
  }

  /** Box blur dọc, như {@link #blurHorizontal}. */
  static int[] blurVertical(int[] src, int width, int height, int radius) {
    int[] dst = new int[src.length];
    int window = 2 * radius + 1;
    for (int x = 0; x < width; x++) {
      long sum = 0;
      for (int k = -radius; k <= radius; k++) {
        sum += src[clampIndex(k, height) * width + x];
      }
      for (int y = 0; y < height; y++) {
        dst[y * width + x] = (int) ((sum + window / 2) / window);
        sum +=
            src[clampIndex(y + radius + 1, height) * width + x]
                - src[clampIndex(y - radius, height) * width + x];
      }
    }
    return dst;
  }

  private static int clampIndex(int index, int length) {
    return index < 0 ? 0 : Math.min(index, length - 1);
  }
}
