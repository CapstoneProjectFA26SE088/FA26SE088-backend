package com.fa26se088.filmlink.service.ai.simulation;

import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.simulation.FilmStockProfile.PushPullDelta;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;

/** Ảnh và hồ sơ mẫu tự sinh cho test F-25 (không thêm file ảnh vào repo). */
public final class SimulationTestImages {

  private SimulationTestImages() {}

  /** Gradient ngang/dọc + vài khối màu đặc + một vùng rất sáng (để halation có việc). */
  public static BufferedImage gradientWithBlocks(int width, int height) {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    int[] px = ImageCodec.pixels(image);
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        int r = x * 255 / Math.max(1, width - 1);
        int g = y * 255 / Math.max(1, height - 1);
        int b = 255 - (r + g) / 2;
        px[y * width + x] = ImageCodec.rgb(r, g, b);
      }
    }
    fill(image, width / 10, height / 10, width / 5, height / 5, 0xC0392B);
    fill(image, width / 2, height / 8, width / 6, height / 4, 0x27AE60);
    fill(image, width / 3, height / 2, width / 5, height / 6, 0x2980B9);
    fill(image, width * 3 / 4, height * 2 / 3, width / 8, height / 8, 0xFAFAFA);
    return image;
  }

  public static byte[] jpeg(BufferedImage image) {
    return ImageCodec.encodeJpeg(image, 0.92);
  }

  public static byte[] png(BufferedImage image) {
    try {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      ImageIO.write(image, "png", out);
      return out.toByteArray();
    } catch (IOException ex) {
      throw new IllegalStateException(ex);
    }
  }

  /** jsonb giống hồ sơ Portra 400 trong migration M-09. */
  public static Map<String, Object> portra400Json() {
    return Map.of(
        "monochrome", false,
        "curves",
            Map.of(
                "r", points(0, 14, 64, 72, 128, 136, 192, 198, 255, 250),
                "g", points(0, 12, 64, 68, 128, 131, 192, 194, 255, 248),
                "b", points(0, 16, 64, 66, 128, 124, 192, 186, 255, 240)),
        "colorMatrix",
            List.of(
                List.of(1.04, -0.02, -0.02), List.of(-0.01, 1.00, 0.01), List.of(-0.02, -0.02, 1.04)),
        "saturation", 0.92,
        "grain", Map.of("amount", 0.04, "size", 1),
        "halation", Map.of("strength", 0.3),
        "pushPull",
            Map.of(
                "-1", Map.of("contrast", -0.08, "density", -4),
                "1", Map.of("contrast", 0.10, "density", 6),
                "2", Map.of("contrast", 0.20, "density", 10)));
  }

  public static FilmStockProfile portra400() {
    return FilmStockProfileParser.parse(portra400Json()).orElseThrow();
  }

  /** Hồ sơ trung tính: không đổi tông/màu, không hạt; dùng so sánh. */
  public static FilmStockProfile neutral() {
    int[][] identity = {{0, 0}, {255, 255}};
    return new FilmStockProfile(
        false,
        identity,
        identity,
        identity,
        new double[][] {{1, 0, 0}, {0, 1, 0}, {0, 0, 1}},
        1.0,
        0,
        1,
        0,
        Map.of(
            -1, new PushPullDelta(0, 0), 1, new PushPullDelta(0, 0), 2, new PushPullDelta(0, 0)));
  }

  private static List<List<Integer>> points(int... values) {
    List<List<Integer>> points = new ArrayList<>();
    for (int i = 0; i < values.length; i += 2) {
      points.add(List.of(values[i], values[i + 1]));
    }
    return points;
  }

  private static void fill(BufferedImage image, int x0, int y0, int w, int h, int rgb) {
    int[] px = ImageCodec.pixels(image);
    int width = image.getWidth();
    for (int y = y0; y < Math.min(y0 + h, image.getHeight()); y++) {
      for (int x = x0; x < Math.min(x0 + w, width); x++) {
        px[y * width + x] = rgb;
      }
    }
  }

  /** Trung bình |chênh lệch| mỗi kênh trên vùng [x0, x1) × [y0, y1). */
  public static double meanAbsDiff(
      BufferedImage a, BufferedImage b, int x0, int y0, int x1, int y1) {
    long total = 0;
    long count = 0;
    for (int y = y0; y < y1; y++) {
      for (int x = x0; x < x1; x++) {
        int p = a.getRGB(x, y);
        int q = b.getRGB(x, y);
        total += Math.abs((p >> 16 & 0xFF) - (q >> 16 & 0xFF));
        total += Math.abs((p >> 8 & 0xFF) - (q >> 8 & 0xFF));
        total += Math.abs((p & 0xFF) - (q & 0xFF));
        count += 3;
      }
    }
    return (double) total / count;
  }
}
