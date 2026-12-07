package com.fa26se088.filmlink.service.ai.negative;

import com.fa26se088.filmlink.entity.ai.enums.NegativeFilmType;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.image.ToneOps;
import java.awt.image.BufferedImage;

/**
 * BR-72 bước 3 (Report 4 §3.11): đảo âm bản thành ảnh dương bản <b>trung tính</b> (chưa cân bằng
 * màu). Lớp thuần, tất định: mọi phép tính là LUT 256 mức dựng từ histogram số nguyên, {@code
 * double} chỉ dùng trong công thức LUT với {@link Math#round} rõ ràng; không {@code Random}, không
 * đọc thời gian, chạy tuần tự.
 *
 * <ul>
 *   <li><b>C-41</b>: màu nền phim {@code base} lấy từ viền chưa phơi sáng ({@link FrameDetector}),
 *       không có thì là phân vị {@value #BASE_PERCENTILE} của từng kênh. Với từng kênh: {@code n =
 *       min(v / base, 1)} (chia cho màu nền = bỏ mặt nạ cam), đảo {@code 1 − n}, rồi kéo giãn tuyến
 *       tính để phân vị {@value #LOW_PERCENTILE} → 0 và phân vị {@value #HIGH_PERCENTILE} → 255.
 *       Kéo giãn riêng từng kênh cũng cân lại ba lớp màu.
 *   <li><b>Đen trắng</b>: luminance Rec.709, đảo {@code 255 − L}, kéo giãn giữa hai phân vị như
 *       trên; ba kênh bằng nhau.
 * </ul>
 */
public final class NegativeInverter {

  /** Phân vị kênh dùng làm màu nền phim khi không tìm được viền. */
  public static final double BASE_PERCENTILE = 0.995;

  /** Phân vị kéo về 0 sau khi đảo. */
  public static final double LOW_PERCENTILE = 0.005;

  /** Phân vị kéo về 255 sau khi đảo. */
  public static final double HIGH_PERCENTILE = 0.995;

  private NegativeInverter() {}

  /**
   * Đảo ảnh (không sửa {@code negative}).
   *
   * @param negative ảnh âm bản đã cắt khung, {@code TYPE_INT_RGB}
   * @param baseRgb màu nền phim {@code 0xRRGGBB} từ viền; {@code -1} nếu không có (chỉ dùng cho
   *     C-41)
   * @return ảnh dương bản trung tính mới, {@code TYPE_INT_RGB}
   */
  public static BufferedImage invert(
      BufferedImage negative, NegativeFilmType filmType, int baseRgb) {
    BufferedImage result = ImageCodec.toRgb(negative);
    if (filmType == NegativeFilmType.BW) {
      ToneOps.toMonochrome(result);
      int[] lut = buildLut(ImageStats.channelHistogram(result, 0), 255.0);
      ToneOps.applyLuts(result, lut, lut, lut);
      return result;
    }
    int[][] channelLuts = new int[3][];
    for (int channel = 0; channel < 3; channel++) {
      int shift = 16 - 8 * channel;
      long[] histogram = ImageStats.channelHistogram(result, shift);
      int base =
          baseRgb >= 0
              ? baseRgb >> shift & 0xFF
              : ImageStats.percentile(histogram, BASE_PERCENTILE);
      channelLuts[channel] = buildLut(histogram, Math.max(1, base));
    }
    ToneOps.applyLuts(result, channelLuts[0], channelLuts[1], channelLuts[2]);
    return result;
  }

  /**
   * LUT của một kênh: {@code f(v) = 1 − min(v / base, 1)}, kéo giãn {@code [f(vHigh), f(vLow)]} →
   * {@code [0, 255]} với {@code vLow}, {@code vHigh} là phân vị thấp / cao của kênh gốc ({@code f}
   * giảm dần nên đầu mút đổi chỗ). Khoảng quá hẹp (&lt; 1 mức) thì chỉ đảo, không kéo giãn.
   */
  static int[] buildLut(long[] histogram, double base) {
    int low = ImageStats.percentile(histogram, LOW_PERCENTILE);
    int high = ImageStats.percentile(histogram, HIGH_PERCENTILE);
    double from = inverted(high, base);
    double to = inverted(low, base);
    double range = to - from;
    int[] lut = new int[ToneOps.LEVELS];
    for (int v = 0; v < ToneOps.LEVELS; v++) {
      double value = inverted(v, base);
      double scaled = range * 255.0 < 1.0 ? value * 255.0 : (value - from) / range * 255.0;
      lut[v] = ImageCodec.clamp((int) Math.round(scaled));
    }
    return lut;
  }

  private static double inverted(int value, double base) {
    return 1.0 - Math.min(value / base, 1.0);
  }
}
