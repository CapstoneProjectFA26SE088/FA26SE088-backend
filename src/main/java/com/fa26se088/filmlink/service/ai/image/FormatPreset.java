package com.fa26se088.filmlink.service.ai.image;

import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Optional;

/**
 * Khung ảnh theo khổ phim (F-25, có thể dùng lại ở F-27). Tỉ lệ ghi theo cạnh dài : cạnh ngắn; ảnh
 * dọc thì tỉ lệ đảo theo hướng ảnh.
 *
 * <p>Tên hằng Java không bắt đầu bằng chữ số, nên mã API / DB ({@code 35MM}, {@code 120_645}…) nằm ở
 * {@link #code()}.
 */
public enum FormatPreset {
  /** 35 mm, 36×24 mm → 3:2. */
  F35MM("35MM", 3, 2),
  /** 120 khổ 6×4.5 → 4:3. */
  F120_645("120_645", 4, 3),
  /** 120 khổ 6×6 → 1:1. */
  F120_66("120_66", 1, 1),
  /** 120 khổ 6×7 → 7:6. */
  F120_67("120_67", 7, 6);

  private final String code;
  private final int longSide;
  private final int shortSide;

  FormatPreset(String code, int longSide, int shortSide) {
    this.code = code;
    this.longSide = longSide;
    this.shortSide = shortSide;
  }

  public String code() {
    return code;
  }

  public int longSide() {
    return longSide;
  }

  public int shortSide() {
    return shortSide;
  }

  public static Optional<FormatPreset> fromCode(String code) {
    return Arrays.stream(values()).filter(p -> p.code.equals(code)).findFirst();
  }

  /**
   * Cắt giữa ảnh theo tỉ lệ của khung, giữ hướng (ảnh ngang → rộng : cao = dài : ngắn; ảnh dọc →
   * ngược lại; ảnh vuông coi là ngang). Kết quả là ảnh {@code TYPE_INT_RGB} mới; ảnh đã đúng tỉ lệ
   * thì trả nguyên ảnh.
   */
  public BufferedImage crop(BufferedImage image) {
    int width = image.getWidth();
    int height = image.getHeight();
    boolean landscape = width >= height;
    long ratioW = landscape ? longSide : shortSide;
    long ratioH = landscape ? shortSide : longSide;
    int targetWidth = width;
    int targetHeight = height;
    if (width * ratioH > height * ratioW) {
      targetWidth = (int) Math.max(1, Math.round((double) height * ratioW / ratioH));
    } else if (width * ratioH < height * ratioW) {
      targetHeight = (int) Math.max(1, Math.round((double) width * ratioH / ratioW));
    }
    if (targetWidth == width && targetHeight == height) {
      return image;
    }
    int offsetX = (width - targetWidth) / 2;
    int offsetY = (height - targetHeight) / 2;
    int[] src = ImageCodec.pixels(image);
    BufferedImage result =
        new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
    int[] dst = ImageCodec.pixels(result);
    for (int y = 0; y < targetHeight; y++) {
      System.arraycopy(src, (y + offsetY) * width + offsetX, dst, y * targetWidth, targetWidth);
    }
    return result;
  }
}
