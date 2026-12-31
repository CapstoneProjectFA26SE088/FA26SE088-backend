package com.fa26se088.filmlink.service.ai.quality;

import java.awt.image.BufferedImage;
import java.util.Random;
import java.util.function.IntBinaryOperator;

/** Ảnh mẫu xám dựng trong code cho test UC57. */
public final class ScanQualityTestImages {

  private ScanQualityTestImages() {}

  /** Ảnh xám với luma của từng điểm do {@code lumaAt(x, y)} trả về. */
  public static BufferedImage gray(int width, int height, IntBinaryOperator lumaAt) {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        image.setRGB(x, y, lumaAt.applyAsInt(x, y) * 0x010101);
      }
    }
    return image;
  }

  public static BufferedImage uniform(int width, int height, int luma) {
    return gray(width, height, (x, y) -> luma);
  }

  public static BufferedImage checkerboard(int width, int height, int cell, int dark, int light) {
    return gray(width, height, (x, y) -> (x / cell + y / cell) % 2 == 0 ? dark : light);
  }

  /** {@code percent}% cột bên trái có luma {@code left}, phần còn lại {@code right}. */
  public static BufferedImage split(int percent, int left, int right) {
    return gray(100, 40, (x, y) -> x < percent ? left : right);
  }

  /** Dốc sáng 64 → 191 theo chiều ngang: phơi sáng đúng nhưng không có cạnh nét. */
  public static BufferedImage gradient(int width, int height) {
    return gray(width, height, (x, y) -> 64 + 127 * x / (width - 1));
  }

  /** Dốc sáng {@code from} → {@code to} theo chiều ngang: có tương phản nhưng không có cạnh nét. */
  public static BufferedImage gradient(int width, int height, int from, int to) {
    return gray(width, height, (x, y) -> from + (to - from) * x / (width - 1));
  }

  /** Nền trơn {@code luma} có nhiễu ngẫu nhiên cố định ±{@code amplitude}, giống trời có hạt phim. */
  public static BufferedImage noisy(int width, int height, int luma, int amplitude) {
    Random random = new Random(57);
    return gray(width, height, (x, y) -> luma + random.nextInt(2 * amplitude + 1) - amplitude);
  }

  /** Viền đen rộng {@code fraction} mỗi cạnh quanh nền {@code luma}. */
  public static BufferedImage blackBorder(int width, int height, double fraction, int luma) {
    int mx = (int) (width * fraction);
    int my = (int) (height * fraction);
    return gray(
        width,
        height,
        (x, y) -> x < mx || y < my || x >= width - mx || y >= height - my ? 0 : luma);
  }

  /** Làm mờ box blur bán kính {@code radius}. */
  public static BufferedImage boxBlur(BufferedImage source, int radius) {
    int width = source.getWidth();
    int height = source.getHeight();
    return gray(
        width,
        height,
        (x, y) -> {
          int sum = 0;
          int count = 0;
          for (int v = Math.max(0, y - radius); v <= Math.min(height - 1, y + radius); v++) {
            for (int u = Math.max(0, x - radius); u <= Math.min(width - 1, x + radius); u++) {
              sum += source.getRGB(u, v) & 0xFF;
              count++;
            }
          }
          return sum / count;
        });
  }
}
