package com.fa26se088.filmlink.service.ai.negative;

import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;

/**
 * Ảnh mẫu tự sinh cho test F-27 (không thêm file ảnh vào repo). Mọi ảnh tạo tất định từ toạ độ.
 *
 * <ul>
 *   <li>{@link #positive}: ảnh màu thường: trời xanh (30% trên), cây xanh đậm (50%), đất nâu (20%
 *       dưới), một mảng da người.
 *   <li>{@link #negC41}: đảo {@code positive}, nhân mặt nạ cam (R 1,0 · G 0,65 · B 0,4), thêm viền
 *       nền phim cam chưa phơi sáng.
 *   <li>{@link #negBw}: xám → đảo, viền sáng (nền phim trong).
 *   <li>{@link #slideE6}: {@code positive} + viền đen dày (phim dương bản).
 * </ul>
 */
public final class NegativeTestImages {

  /** Mặt nạ cam C-41 dùng để tạo âm bản giả. */
  public static final double[] ORANGE_MASK = {1.0, 0.65, 0.4};

  private NegativeTestImages() {}

  /** Ảnh dương bản màu {@code width × height}. */
  public static BufferedImage positive(int width, int height) {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    int[] px = ImageCodec.pixels(image);
    int skyEnd = height * 30 / 100;
    int treeEnd = height * 80 / 100;
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        int texture = (x * 7 + y * 13) % 21 - 10;
        int rgb;
        if (y < skyEnd) {
          int t = y * 50 / Math.max(1, skyEnd);
          rgb = ImageCodec.rgb(200 - t + texture / 2, 220 - t / 2, 250 - t / 3);
        } else if (y < treeEnd) {
          rgb = ImageCodec.rgb(50 + texture, 85 + texture, 40 + texture / 2);
        } else {
          rgb = ImageCodec.rgb(95 + texture, 72 + texture, 50 + texture);
        }
        px[y * width + x] = rgb;
      }
    }
    // Mảng da người giữa ảnh.
    int faceX = width * 2 / 5;
    int faceY = height * 40 / 100;
    for (int y = faceY; y < faceY + height / 5; y++) {
      for (int x = faceX; x < faceX + width / 6; x++) {
        int texture = (x * 3 + y * 5) % 11 - 5;
        px[y * width + x] = ImageCodec.rgb(222 + texture, 178 + texture, 148 + texture);
      }
    }
    return image;
  }

  /** Âm bản C-41 giả từ {@code positive}, viền nền cam rộng 6% cạnh ngắn. */
  public static BufferedImage negC41(BufferedImage positive) {
    int border = Math.max(4, Math.min(positive.getWidth(), positive.getHeight()) * 6 / 100);
    int base =
        ImageCodec.rgb(
            (int) Math.round(255 * ORANGE_MASK[0]),
            (int) Math.round(255 * ORANGE_MASK[1]),
            (int) Math.round(255 * ORANGE_MASK[2]));
    return withBorder(positive, border, base, NegativeTestImages::invertWithMask);
  }

  /** Âm bản đen trắng giả: xám → đảo, viền sáng (235) rộng 6% cạnh ngắn. */
  public static BufferedImage negBw(BufferedImage positive) {
    int border = Math.max(4, Math.min(positive.getWidth(), positive.getHeight()) * 6 / 100);
    return withBorder(
        positive,
        border,
        ImageCodec.rgb(235, 235, 235),
        p -> {
          int inverted = 255 - ImageCodec.luma(p);
          return ImageCodec.rgb(inverted, inverted, inverted);
        });
  }

  /** Slide E-6: {@code positive} với viền đen (20) rộng 8% cạnh ngắn. */
  public static BufferedImage slideE6(BufferedImage positive) {
    int border = Math.max(4, Math.min(positive.getWidth(), positive.getHeight()) * 8 / 100);
    return withBorder(positive, border, ImageCodec.rgb(20, 20, 20), p -> p);
  }

  public static byte[] jpeg(BufferedImage image) {
    return ImageCodec.encodeJpeg(image, 0.95);
  }

  public static byte[] png(BufferedImage image) {
    return write(image, "png");
  }

  /** TIFF không nén bằng writer có sẵn của JDK. */
  public static byte[] tiff(BufferedImage image) {
    return write(image, "tiff");
  }

  private static int invertWithMask(int p) {
    int r = 255 - (p >> 16 & 0xFF);
    int g = 255 - (p >> 8 & 0xFF);
    int b = 255 - (p & 0xFF);
    return ImageCodec.rgb(
        (int) Math.round(r * ORANGE_MASK[0]),
        (int) Math.round(g * ORANGE_MASK[1]),
        (int) Math.round(b * ORANGE_MASK[2]));
  }

  private interface PixelOp {
    int apply(int pixel);
  }

  private static BufferedImage withBorder(
      BufferedImage source, int border, int borderRgb, PixelOp op) {
    int width = source.getWidth() + 2 * border;
    int height = source.getHeight() + 2 * border;
    BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    int[] dst = ImageCodec.pixels(result);
    int[] src = ImageCodec.pixels(source);
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        int sx = x - border;
        int sy = y - border;
        boolean inside = sx >= 0 && sy >= 0 && sx < source.getWidth() && sy < source.getHeight();
        dst[y * width + x] = inside ? op.apply(src[sy * source.getWidth() + sx]) : borderRgb;
      }
    }
    return result;
  }

  private static byte[] write(BufferedImage image, String format) {
    try {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      if (!ImageIO.write(image, format, out)) {
        throw new IllegalStateException("No ImageIO writer for " + format);
      }
      return out.toByteArray();
    } catch (IOException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
