package com.fa26se088.filmlink.service.ai.quality;

import com.fa26se088.filmlink.entity.ai.enums.ExposureAssessment;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.negative.ImageStats;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * UC57, BR-30: chấm độ nét, phơi sáng và độ phân giải của một Preview Scan bằng thuật toán cổ điển.
 * Lớp thuần, không trạng thái, không sửa ảnh đầu vào. Đầu vào sai ném {@link
 * IllegalArgumentException}.
 *
 * <p>Giới hạn: Preview Scan có cạnh dài ≤ 2048 px và file gốc nằm ở link ngoài, nên tiêu chí độ
 * phân giải chỉ phát hiện preview quá nhỏ, không chứng minh file gốc đạt độ phân giải của gói.
 */
public final class ScanQualityCalculator {

  /** Luma từ mức này trở xuống là bết tối. */
  static final int DARK_LUMA_MAX = 5;

  /** Luma từ mức này trở lên là cháy sáng. */
  static final int BRIGHT_LUMA_MIN = 250;

  /** Phần viền bỏ đi ở mỗi cạnh (mép phim đen / trắng). */
  static final double BORDER_CROP_FRACTION = 0.05;

  /** Cạnh nhỏ nhất còn áp được kernel Laplacian 3×3. */
  static final int MIN_EDGE_PX = 3;

  /** Giá trị lớn nhất của cột {@code sharpness_score numeric(10,2)}. */
  static final BigDecimal MAX_SHARPNESS = new BigDecimal("99999999.99");

  private ScanQualityCalculator() {}

  /** Số đo phơi sáng của một ảnh. */
  public record ExposureMeasurement(
      ExposureAssessment assessment, double darkPct, double brightPct, double meanLuma) {}

  /**
   * UC57, BR-30: chấm một ảnh. Thu về cạnh dài {@code analysisEdgePx} (không phóng to), bỏ viền 5%
   * mỗi cạnh, rồi đo độ nét và phơi sáng.
   *
   * <p>Ảnh ít chi tiết ({@code lumaStdDev < lowDetailStdDev}, ví dụ trời hoặc sương) gần như không có
   * cạnh nên điểm Laplacian luôn thấp: không kết luận mờ, các tiêu chí khác vẫn chấm.
   *
   * @param widthPx chiều rộng gốc của Preview Scan (trước khi thu nhỏ)
   * @param heightPx chiều cao gốc của Preview Scan
   */
  public static ScanQualityResult assess(
      BufferedImage image, int widthPx, int heightPx, ScanQualityThresholds thresholds) {
    requireImage(image);
    requireThresholds(thresholds);
    boolean resolutionSufficient =
        resolutionSufficient(widthPx, heightPx, thresholds.minLongEdgePx());
    BufferedImage measured =
        cropBorder(
            ImageCodec.resizeToMaxEdge(ImageCodec.toRgb(image), thresholds.analysisEdgePx()));
    BigDecimal sharpness = sharpness(measured);
    BigDecimal lumaStdDev = lumaStdDev(measured);
    boolean lowDetail = lumaStdDev.compareTo(thresholds.lowDetailStdDev()) < 0;
    boolean blurry = !lowDetail && sharpness.compareTo(thresholds.minSharpness()) < 0;
    ExposureMeasurement exposure = exposure(measured, thresholds);
    boolean warning =
        blurry || exposure.assessment() != ExposureAssessment.CORRECT || !resolutionSufficient;
    return new ScanQualityResult(
        sharpness,
        blurry,
        exposure.assessment(),
        resolutionSufficient,
        warning,
        exposure.darkPct(),
        exposure.brightPct(),
        exposure.meanLuma(),
        lumaStdDev,
        lowDetail);
  }

  /** UC57: độ lệch chuẩn tổng thể của luma (0–127.5), làm tròn 2 chữ số (HALF_UP). */
  public static BigDecimal lumaStdDev(BufferedImage image) {
    requireImage(image);
    long[] histogram = ImageStats.lumaHistogram(ImageCodec.toRgb(image));
    long total = 0;
    long sum = 0;
    long sumOfSquares = 0;
    for (int luma = 0; luma < histogram.length; luma++) {
      total += histogram[luma];
      sum += luma * histogram[luma];
      sumOfSquares += (long) luma * luma * histogram[luma];
    }
    double mean = (double) sum / total;
    double variance = Math.max(0.0, (double) sumOfSquares / total - mean * mean);
    return BigDecimal.valueOf(Math.sqrt(variance)).setScale(2, RoundingMode.HALF_UP);
  }

  /**
   * UC57: phương sai tổng thể của Laplacian {@code [0,1,0; 1,−4,1; 0,1,0]} trên luma, bỏ viền 1 px,
   * làm tròn 2 chữ số (HALF_UP). Ảnh nhỏ hơn 3×3 → {@code 0.00}.
   */
  public static BigDecimal sharpness(BufferedImage image) {
    requireImage(image);
    int width = image.getWidth();
    int height = image.getHeight();
    if (width < MIN_EDGE_PX || height < MIN_EDGE_PX) {
      return BigDecimal.ZERO.setScale(2);
    }
    int[] luma = ImageCodec.pixels(ImageCodec.toRgb(image));
    for (int i = 0; i < luma.length; i++) {
      luma[i] = ImageCodec.luma(luma[i]);
    }
    long sum = 0;
    long sumOfSquares = 0;
    for (int y = 1; y < height - 1; y++) {
      for (int x = 1; x < width - 1; x++) {
        int i = y * width + x;
        int laplacian = luma[i - width] + luma[i - 1] + luma[i + 1] + luma[i + width] - 4 * luma[i];
        sum += laplacian;
        sumOfSquares += (long) laplacian * laplacian;
      }
    }
    double count = (double) (width - 2) * (height - 2);
    double mean = sum / count;
    double variance = Math.max(0.0, sumOfSquares / count - mean * mean);
    return BigDecimal.valueOf(variance).setScale(2, RoundingMode.HALF_UP).min(MAX_SHARPNESS);
  }

  /**
   * UC57: phơi sáng theo histogram luma. Thiếu sáng khi % điểm bết tối ≥ ngưỡng hoặc luma trung bình
   * dưới mức tối thiểu; thừa sáng tương tự ở phía sáng. Cả hai cùng đúng → bên có tỉ lệ clip lớn
   * hơn, bằng nhau → {@code UNDEREXPOSED}.
   */
  public static ExposureMeasurement exposure(
      BufferedImage image, ScanQualityThresholds thresholds) {
    requireImage(image);
    requireThresholds(thresholds);
    long[] histogram = ImageStats.lumaHistogram(ImageCodec.toRgb(image));
    long total = 0;
    long dark = 0;
    long bright = 0;
    long lumaSum = 0;
    for (int luma = 0; luma < histogram.length; luma++) {
      long count = histogram[luma];
      total += count;
      lumaSum += luma * count;
      if (luma <= DARK_LUMA_MAX) {
        dark += count;
      }
      if (luma >= BRIGHT_LUMA_MIN) {
        bright += count;
      }
    }
    double darkPct = 100.0 * dark / total;
    double brightPct = 100.0 * bright / total;
    double mean = (double) lumaSum / total;
    boolean under = darkPct >= thresholds.clippedMaxPercent() || mean < thresholds.meanLumaMin();
    boolean over = brightPct >= thresholds.clippedMaxPercent() || mean > thresholds.meanLumaMax();
    ExposureAssessment assessment;
    if (under && over) {
      assessment =
          brightPct > darkPct ? ExposureAssessment.OVEREXPOSED : ExposureAssessment.UNDEREXPOSED;
    } else if (under) {
      assessment = ExposureAssessment.UNDEREXPOSED;
    } else if (over) {
      assessment = ExposureAssessment.OVEREXPOSED;
    } else {
      assessment = ExposureAssessment.CORRECT;
    }
    return new ExposureMeasurement(assessment, darkPct, brightPct, mean);
  }

  /** UC57: cạnh dài của Preview Scan (kích thước gốc) đạt {@code minLongEdgePx}. */
  public static boolean resolutionSufficient(int widthPx, int heightPx, int minLongEdgePx) {
    if (widthPx < 0 || heightPx < 0) {
      throw new IllegalArgumentException(
          "Kích thước ảnh không được âm: " + widthPx + "×" + heightPx);
    }
    return Math.max(widthPx, heightPx) >= minLongEdgePx;
  }

  /** Bỏ 5% mỗi cạnh (ít nhất 1 px); phần còn lại nhỏ hơn 3×3 thì giữ cả ảnh. */
  private static BufferedImage cropBorder(BufferedImage image) {
    int marginX = Math.max(1, (int) (image.getWidth() * BORDER_CROP_FRACTION));
    int marginY = Math.max(1, (int) (image.getHeight() * BORDER_CROP_FRACTION));
    int width = image.getWidth() - 2 * marginX;
    int height = image.getHeight() - 2 * marginY;
    if (width < MIN_EDGE_PX || height < MIN_EDGE_PX) {
      return image;
    }
    return image.getSubimage(marginX, marginY, width, height);
  }

  private static void requireImage(BufferedImage image) {
    if (image == null) {
      throw new IllegalArgumentException("Thiếu ảnh cần chấm.");
    }
  }

  private static void requireThresholds(ScanQualityThresholds thresholds) {
    if (thresholds == null
        || thresholds.minSharpness() == null
        || thresholds.lowDetailStdDev() == null) {
      throw new IllegalArgumentException("Thiếu ngưỡng chấm chất lượng scan.");
    }
  }
}
