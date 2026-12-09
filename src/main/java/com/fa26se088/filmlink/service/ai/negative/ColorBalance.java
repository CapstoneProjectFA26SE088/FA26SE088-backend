package com.fa26se088.filmlink.service.ai.negative;

import com.fa26se088.filmlink.dto.common.profile.PrintProfile;
import com.fa26se088.filmlink.dto.common.profile.ProfileValidator;
import com.fa26se088.filmlink.dto.common.profile.ScanPrintProfile;
import com.fa26se088.filmlink.dto.common.profile.ScanProfile;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.image.ToneOps;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;

/**
 * BR-72 bước 4: áp cân bằng màu {@code temperature} / {@code tint} lên ảnh trung tính. Lớp thuần,
 * tất định (LUT 256 mức).
 *
 * <p>Cùng khoảng và đơn vị với {@code scan.temperature} / {@code scan.tint} của profile F-26 ({@link
 * ProfileValidator#SCAN_MIN}..{@link ProfileValidator#SCAN_MAX}), để FE dùng chung slider. Mỗi đơn
 * vị đổi hệ số kênh {@value #GAIN_PER_UNIT}:
 *
 * <ul>
 *   <li>{@code temperature} (âm = lạnh / xanh, dương = ấm / vàng): R × {@code (1 + k·t)}, B × {@code
 *       (1 − k·t)}; {@code +100} → R × 1,30, B × 0,70.
 *   <li>{@code tint} (âm = xanh lá, dương = hồng / magenta): G × {@code (1 − k·m)}.
 * </ul>
 *
 * <p>{@code (0, 0)} trả ảnh giống hệt từng điểm ảnh.
 */
public final class ColorBalance {

  /** Đổi hệ số kênh cho mỗi đơn vị temperature / tint. */
  public static final double GAIN_PER_UNIT = 0.003;

  private ColorBalance() {}

  /** Cặp giá trị cân bằng màu đã kẹp. */
  public record Values(int temperature, int tint) {

    public static final Values NEUTRAL = new Values(0, 0);
  }

  /**
   * BR-71 / BR-72: kẹp {@code temperature} và {@code tint} vào khoảng scan của F-26 bằng {@link
   * ProfileValidator#clamp}.
   */
  public static Values clamp(int temperature, int tint) {
    ScanPrintProfile clamped =
        ProfileValidator.clamp(
            new ScanPrintProfile(
                new ScanProfile(temperature, tint, 0, 0, BigDecimal.ZERO), (PrintProfile) null));
    return new Values(clamped.scan().temperature(), clamped.scan().tint());
  }

  /** Áp cân bằng (đã kẹp) lên bản sao của {@code image}; không sửa {@code image}. */
  public static BufferedImage apply(BufferedImage image, Values values) {
    Values clamped = clamp(values.temperature(), values.tint());
    BufferedImage result = ImageCodec.toRgb(image);
    if (clamped.temperature() == 0 && clamped.tint() == 0) {
      return result;
    }
    double t = GAIN_PER_UNIT * clamped.temperature();
    double m = GAIN_PER_UNIT * clamped.tint();
    ToneOps.applyLuts(result, gainLut(1.0 + t), gainLut(1.0 - m), gainLut(1.0 - t));
    return result;
  }

  private static int[] gainLut(double gain) {
    int[] lut = new int[ToneOps.LEVELS];
    for (int v = 0; v < ToneOps.LEVELS; v++) {
      lut[v] = ImageCodec.clamp((int) Math.round(v * gain));
    }
    return lut;
  }
}
