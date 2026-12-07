package com.fa26se088.filmlink.service.ai.negative;

import com.fa26se088.filmlink.entity.ai.enums.NegativeFilmType;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import java.awt.image.BufferedImage;

/**
 * BR-72 bước 1 (Report 4 §3.11): ảnh có phải âm bản không. Lớp thuần, tất định.
 *
 * <p>Hai tín hiệu:
 *
 * <ol>
 *   <li><b>Viền</b> (dải {@link ImageStats#borderWidth} quanh ảnh): âm bản có viền nền phim sáng
 *       (cam với C-41, trong / xám nhạt với đen trắng). Slide E-6 (phần phim chưa phơi sáng của
 *       phim dương bản là màu đen) và ảnh in viền tối có viền <b>tối</b> → luôn {@code POSITIVE}.
 *   <li><b>Nội dung</b>:
 *       <ul>
 *         <li>C-41: trong 1% điểm sáng nhất (luminance), trung bình kênh có {@code R − B ≥}
 *             {@value #ORANGE_MIN_RED_MINUS_BLUE}, {@code R ≥ G ≥ B} và {@code G ≤}
 *             {@value #ORANGE_MAX_GREEN_TO_RED}{@code × R} (mặt nạ cam ở vùng ít đậm nhất). Vùng
 *             sáng của ảnh dương bản thường gần trung tính (trời, mây, da sáng), nên không đạt.
 *         <li>Đen trắng: histogram độ sáng bị đảo, phần sáng chiếm ưu thế: trung vị luminance phần
 *             trong ≥ {@value #BW_MIN_MEDIAN_LUMA}, hoặc ≥ {@value
 *             #BW_MIN_MEDIAN_LUMA_WITH_BRIGHT_BORDER} khi viền sáng (≥ {@value
 *             #BRIGHT_BORDER_LUMA}). Ảnh màu mà Photographer chọn đen trắng vẫn xét theo luật này
 *             (không từ chối vì có màu).
 *       </ul>
 * </ol>
 *
 * <p>Ngưỡng chọn cho ảnh chụp điện thoại / scan tại nhà thông thường; là heuristic, có thể nhận sai
 * ở ca biên (ảnh dương bản hoàng hôn rất cam không viền; ảnh in đen trắng có viền trắng).
 */
public final class NegativeDetector {

  /** Viền có luminance trung bình dưới mức này là viền tối (slide E-6, ảnh in viền đen). */
  public static final double DARK_BORDER_LUMA = 60;

  /** Viền có luminance trung bình từ mức này trở lên là viền sáng (nền phim âm bản). */
  public static final double BRIGHT_BORDER_LUMA = 150;

  /** Tỉ lệ điểm sáng nhất dùng để đo mặt nạ cam. */
  public static final double TOP_FRACTION = 0.01;

  /** C-41: {@code mean(R) − mean(B)} tối thiểu của 1% điểm sáng nhất (thang 0..255). */
  public static final double ORANGE_MIN_RED_MINUS_BLUE = 40;

  /** C-41: {@code mean(G) / mean(R)} tối đa của 1% điểm sáng nhất (mặt nạ cam làm G thấp hơn R). */
  public static final double ORANGE_MAX_GREEN_TO_RED = 0.92;

  /** Đen trắng: trung vị luminance phần trong tối thiểu khi không có viền sáng. */
  public static final int BW_MIN_MEDIAN_LUMA = 128;

  /** Đen trắng: trung vị luminance phần trong tối thiểu khi viền sáng. */
  public static final int BW_MIN_MEDIAN_LUMA_WITH_BRIGHT_BORDER = 100;

  private NegativeDetector() {}

  /** Kết luận. */
  public enum Verdict {
    NEGATIVE,
    POSITIVE
  }

  /**
   * Kết luận kèm số đo (để log và giải thích ngưỡng).
   *
   * @param borderLuma luminance trung bình của dải viền
   * @param topRed trung bình R của 1% điểm sáng nhất
   * @param topGreen trung bình G của 1% điểm sáng nhất
   * @param topBlue trung bình B của 1% điểm sáng nhất
   * @param medianLuma trung vị luminance phần trong (bỏ dải viền)
   */
  public record Detection(
      Verdict verdict,
      double borderLuma,
      double topRed,
      double topGreen,
      double topBlue,
      int medianLuma) {}

  /** BR-72: xem Javadoc của lớp. */
  public static Detection check(BufferedImage image, NegativeFilmType filmType) {
    int width = image.getWidth();
    int height = image.getHeight();
    int border = ImageStats.borderWidth(image);
    int[] px = ImageCodec.pixels(image);

    long borderSum = 0;
    long borderCount = 0;
    long[] innerLuma = new long[256];
    long[] allLuma = new long[256];
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        int luma = ImageCodec.luma(px[y * width + x]);
        allLuma[luma]++;
        if (ImageStats.inBorder(x, y, width, height, border)) {
          borderSum += luma;
          borderCount++;
        } else {
          innerLuma[luma]++;
        }
      }
    }
    double borderLuma = borderCount == 0 ? 0 : (double) borderSum / borderCount;
    int medianLuma =
        ImageStats.percentile(hasAny(innerLuma) ? innerLuma : allLuma, 0.5);

    // 1% điểm sáng nhất: ngưỡng luminance là phân vị 99%.
    int threshold = ImageStats.percentile(allLuma, 1.0 - TOP_FRACTION);
    long red = 0;
    long green = 0;
    long blue = 0;
    long count = 0;
    for (int p : px) {
      if (ImageCodec.luma(p) >= threshold) {
        red += p >> 16 & 0xFF;
        green += p >> 8 & 0xFF;
        blue += p & 0xFF;
        count++;
      }
    }
    double topRed = (double) red / count;
    double topGreen = (double) green / count;
    double topBlue = (double) blue / count;

    Verdict verdict;
    if (borderLuma < DARK_BORDER_LUMA) {
      verdict = Verdict.POSITIVE;
    } else if (filmType == NegativeFilmType.C41) {
      boolean orange =
          topRed - topBlue >= ORANGE_MIN_RED_MINUS_BLUE
              && topRed >= topGreen
              && topGreen >= topBlue
              && topGreen <= ORANGE_MAX_GREEN_TO_RED * topRed;
      verdict = orange ? Verdict.NEGATIVE : Verdict.POSITIVE;
    } else {
      boolean brightBorder = borderLuma >= BRIGHT_BORDER_LUMA;
      boolean lightDominant =
          medianLuma >= BW_MIN_MEDIAN_LUMA
              || (brightBorder && medianLuma >= BW_MIN_MEDIAN_LUMA_WITH_BRIGHT_BORDER);
      verdict = lightDominant ? Verdict.NEGATIVE : Verdict.POSITIVE;
    }
    return new Detection(verdict, borderLuma, topRed, topGreen, topBlue, medianLuma);
  }

  private static boolean hasAny(long[] histogram) {
    for (long count : histogram) {
      if (count > 0) {
        return true;
      }
    }
    return false;
  }
}
