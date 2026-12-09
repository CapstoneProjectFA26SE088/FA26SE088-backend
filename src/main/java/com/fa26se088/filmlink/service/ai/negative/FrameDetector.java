package com.fa26se088.filmlink.service.ai.negative;

import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import java.awt.image.BufferedImage;

/**
 * BR-72 bước 2 (Report 4 §3.11): tìm khung ảnh bằng biên nền phim. Lớp thuần, tất định.
 *
 * <ol>
 *   <li>Màu nền phim = trung vị từng kênh của dải viền ({@link ImageStats#borderWidth}). Dải viền
 *       phải đồng màu: ≥ {@value #MIN_UNIFORM_BORDER} số điểm cách màu nền ≤ {@value #TOLERANCE}
 *       (chênh lệch lớn nhất giữa các kênh); không thì không có viền nền phim → dùng cả ảnh.
 *   <li>Từ mỗi cạnh quét vào trong từng hàng / cột: còn ≥ {@value #MIN_BASE_LINE} số điểm gần màu
 *       nền thì hàng / cột đó là nền phim, cắt bỏ. Mỗi cạnh cắt tối đa {@value #MAX_CUT_FRACTION}
 *       cạnh ảnh.
 *   <li>Cạnh nào cắt được thì cắt thêm {@value #INSET_FRACTION} cạnh ảnh (ít nhất 1 px) để bỏ dải
 *       chuyển mềm giữa nền phim và hình.
 *   <li>Phần còn lại nhỏ hơn {@value #MIN_REMAINING_FRACTION} mỗi chiều, hoặc không cạnh nào cắt
 *       được → không chắc → dùng cả ảnh, {@code detected = false} (UC78: không chặn).
 * </ol>
 */
public final class FrameDetector {

  /** Khoảng cách màu tối đa (thang 0..255, kênh lệch nhiều nhất) để coi là màu nền phim. */
  public static final int TOLERANCE = 40;

  /** Tỉ lệ điểm gần màu nền tối thiểu trong dải viền để coi viền là nền phim. */
  public static final double MIN_UNIFORM_BORDER = 0.6;

  /** Tỉ lệ điểm gần màu nền tối thiểu để một hàng / cột là nền phim. */
  public static final double MIN_BASE_LINE = 0.8;

  /** Mỗi cạnh cắt tối đa phần này của chiều tương ứng. */
  public static final double MAX_CUT_FRACTION = 0.25;

  /** Cắt thêm phần này vào trong sau khi gặp hình. */
  public static final double INSET_FRACTION = 0.01;

  /** Phần còn lại tối thiểu theo mỗi chiều. */
  public static final double MIN_REMAINING_FRACTION = 0.5;

  private FrameDetector() {}

  /**
   * Vùng khung.
   *
   * @param detected {@code true} nếu đã cắt được viền nền phim
   * @param baseRgb màu nền phim {@code 0xRRGGBB} khi {@code detected}; {@code -1} nếu không có
   */
  public record Frame(int x, int y, int width, int height, boolean detected, int baseRgb) {

    /** Cắt ảnh theo khung (bản sao {@code TYPE_INT_RGB}); cả ảnh thì trả nguyên ảnh. */
    public BufferedImage crop(BufferedImage image) {
      if (x == 0 && y == 0 && width == image.getWidth() && height == image.getHeight()) {
        return image;
      }
      BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
      int[] src = ImageCodec.pixels(image);
      int[] dst = ImageCodec.pixels(result);
      int sourceWidth = image.getWidth();
      for (int row = 0; row < height; row++) {
        System.arraycopy(src, (y + row) * sourceWidth + x, dst, row * width, width);
      }
      return result;
    }
  }

  /** BR-72: xem Javadoc của lớp. */
  public static Frame detect(BufferedImage image) {
    int width = image.getWidth();
    int height = image.getHeight();
    Frame whole = new Frame(0, 0, width, height, false, -1);
    int border = ImageStats.borderWidth(image);
    int base = ImageStats.borderMedianRgb(image, border);
    int[] px = ImageCodec.pixels(image);

    long near = 0;
    long total = 0;
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        if (ImageStats.inBorder(x, y, width, height, border)) {
          total++;
          if (ImageStats.colorDistance(px[y * width + x], base) <= TOLERANCE) {
            near++;
          }
        }
      }
    }
    if (total == 0 || near < MIN_UNIFORM_BORDER * total) {
      return whole;
    }

    int maxCutX = (int) (width * MAX_CUT_FRACTION);
    int maxCutY = (int) (height * MAX_CUT_FRACTION);
    int top = 0;
    while (top < maxCutY && isBaseRow(px, width, top, base)) {
      top++;
    }
    int bottom = 0;
    while (bottom < maxCutY && isBaseRow(px, width, height - 1 - bottom, base)) {
      bottom++;
    }
    int left = 0;
    while (left < maxCutX && isBaseColumn(px, width, height, left, base)) {
      left++;
    }
    int right = 0;
    while (right < maxCutX && isBaseColumn(px, width, height, width - 1 - right, base)) {
      right++;
    }
    if (top + bottom + left + right == 0) {
      return whole;
    }
    int insetX = Math.max(1, (int) Math.round(width * INSET_FRACTION));
    int insetY = Math.max(1, (int) Math.round(height * INSET_FRACTION));
    top = top == 0 ? 0 : top + insetY;
    bottom = bottom == 0 ? 0 : bottom + insetY;
    left = left == 0 ? 0 : left + insetX;
    right = right == 0 ? 0 : right + insetX;
    int frameWidth = width - left - right;
    int frameHeight = height - top - bottom;
    if (frameWidth < width * MIN_REMAINING_FRACTION
        || frameHeight < height * MIN_REMAINING_FRACTION) {
      return whole;
    }
    return new Frame(left, top, frameWidth, frameHeight, true, base);
  }

  private static boolean isBaseRow(int[] px, int width, int y, int base) {
    int near = 0;
    int offset = y * width;
    for (int x = 0; x < width; x++) {
      if (ImageStats.colorDistance(px[offset + x], base) <= TOLERANCE) {
        near++;
      }
    }
    return near >= MIN_BASE_LINE * width;
  }

  private static boolean isBaseColumn(int[] px, int width, int height, int x, int base) {
    int near = 0;
    for (int y = 0; y < height; y++) {
      if (ImageStats.colorDistance(px[y * width + x], base) <= TOLERANCE) {
        near++;
      }
    }
    return near >= MIN_BASE_LINE * height;
  }
}
