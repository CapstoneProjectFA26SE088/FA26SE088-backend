package com.fa26se088.filmlink.service.ai.simulation;

import java.util.Map;

/**
 * Hồ sơ giả lập của một dòng phim (BR-70), dạng đã kiểm của jsonb {@code
 * film_stock_profiles.profile}. Tạo bằng {@link FilmStockProfileParser#parse}.
 *
 * @param monochrome phim đen trắng: chuyển luminance trước đường cong
 * @param curveR điểm điều khiển {@code [in, out]} kênh đỏ, 0..255, {@code in} tăng nghiêm ngặt,
 *     {@code out} không giảm
 * @param curveG như {@code curveR}, kênh lục
 * @param curveB như {@code curveR}, kênh lam
 * @param colorMatrix 3×3, áp sau đường cong
 * @param saturation 1.0 = giữ nguyên
 * @param grainAmount 0..1, độ lệch chuẩn = amount × 128 mức
 * @param grainSize 1..3 px
 * @param halationStrength 0..1, 0 = tắt
 * @param pushPull delta theo stop: đủ ba khoá -1, 1, 2 (stop 0 không đổi)
 */
public record FilmStockProfile(
    boolean monochrome,
    int[][] curveR,
    int[][] curveG,
    int[][] curveB,
    double[][] colorMatrix,
    double saturation,
    double grainAmount,
    int grainSize,
    double halationStrength,
    Map<Integer, PushPullDelta> pushPull) {

  /**
   * Thay đổi LUT khi push/pull.
   *
   * @param contrast hệ số kéo quanh mức 128 ({@code 0.1} = tăng 10%)
   * @param density dịch sáng theo mức 0..255 (dương = sáng hơn)
   */
  public record PushPullDelta(double contrast, double density) {}

  /** Stop 0 trả delta 0; stop khác lấy từ {@link #pushPull}. */
  public PushPullDelta deltaFor(int stops) {
    return stops == 0 ? new PushPullDelta(0, 0) : pushPull.get(stops);
  }
}
