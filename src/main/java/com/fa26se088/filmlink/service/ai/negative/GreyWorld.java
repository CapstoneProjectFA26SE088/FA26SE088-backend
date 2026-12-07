package com.fa26se088.filmlink.service.ai.negative;

import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import java.awt.image.BufferedImage;

/**
 * BR-72 bước 4 phương án (b): cân bằng trắng tự động <b>grey-world</b> khi LLM không khả dụng (kèm
 * MSG29). Giả định trung bình cả ảnh là xám trung tính, rồi tìm {@code temperature} / {@code tint}
 * của {@link ColorBalance} đưa ba trung bình kênh về bằng nhau. Lớp thuần, tất định.
 *
 * <p>Với {@code k =} {@link ColorBalance#GAIN_PER_UNIT} và trung bình kênh {@code R̄, Ḡ, B̄}:
 *
 * <ul>
 *   <li>{@code a = (B̄ − R̄) / (B̄ + R̄)} sao cho {@code R̄(1 + a) = B̄(1 − a)}; {@code temperature =
 *       round(a / k)}.
 *   <li>{@code tint = round((1 − R̄(1 + a) / Ḡ) / k)} sao cho G khớp hai kênh kia.
 * </ul>
 *
 * Kết quả kẹp về khoảng của F-26 ({@link ColorBalance#clamp}).
 */
public final class GreyWorld {

  private GreyWorld() {}

  /** Gợi ý grey-world cho ảnh trung tính. Ảnh đen hoàn toàn ở một kênh → {@code (0, 0)}. */
  public static ColorBalance.Values suggest(BufferedImage image) {
    long red = 0;
    long green = 0;
    long blue = 0;
    for (int p : ImageCodec.pixels(image)) {
      red += p >> 16 & 0xFF;
      green += p >> 8 & 0xFF;
      blue += p & 0xFF;
    }
    if (red == 0 || green == 0 || blue == 0) {
      return ColorBalance.Values.NEUTRAL;
    }
    double a = (double) (blue - red) / (blue + red);
    double balancedRed = red * (1.0 + a);
    double k = ColorBalance.GAIN_PER_UNIT;
    int temperature = (int) Math.round(a / k);
    int tint = (int) Math.round((1.0 - balancedRed / green) / k);
    return ColorBalance.clamp(temperature, tint);
  }
}
