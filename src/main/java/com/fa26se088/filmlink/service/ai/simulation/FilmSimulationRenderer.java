package com.fa26se088.filmlink.service.ai.simulation;

import com.fa26se088.filmlink.service.ai.image.FormatPreset;
import com.fa26se088.filmlink.service.ai.image.GrainOps;
import com.fa26se088.filmlink.service.ai.image.Halation;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.image.ImageLabel;
import com.fa26se088.filmlink.service.ai.image.ToneOps;
import com.fa26se088.filmlink.service.ai.simulation.FilmStockProfile.PushPullDelta;
import java.awt.image.BufferedImage;

/**
 * BR-70 (UC76, F-25): áp hồ sơ dòng phim lên ảnh. Tất định trên cùng JVM: không mô hình sinh ảnh,
 * không LLM, không song song, hạt theo seed.
 *
 * <p>Thứ tự cố định: resize (cạnh dài ≤ {@value #MAX_EDGE_PX}) → crop khung → đen trắng (nếu có) →
 * đường cong + push/pull → ma trận màu → bão hoà → halation → hạt → nhãn. Decode và encode JPEG do
 * người gọi làm ({@link ImageCodec}).
 */
public final class FilmSimulationRenderer {

  public static final int MAX_EDGE_PX = 2048;

  public static final String LABEL_PREFIX = "SIMULATION · ";

  private FilmSimulationRenderer() {}

  /**
   * @param decoded ảnh đã decode ({@code TYPE_INT_RGB}); không bị sửa (gọi nhiều lần trên cùng ảnh
   *     được)
   * @param pushPullStops −1 … +2 (người gọi đã kiểm)
   * @param seed seed hạt ({@link GrainOps#seed})
   * @param labelText nhãn đầy đủ; {@code null} = không vẽ nhãn (dùng để so sánh trong test)
   * @return ảnh kết quả {@code TYPE_INT_RGB}
   */
  public static BufferedImage render(
      BufferedImage decoded,
      FilmStockProfile profile,
      FormatPreset preset,
      int pushPullStops,
      long seed,
      String labelText) {
    BufferedImage image = ImageCodec.resizeToMaxEdge(decoded, MAX_EDGE_PX);
    image = preset.crop(image);
    if (image == decoded) {
      image = ImageCodec.toRgb(decoded);
    }
    if (profile.monochrome()) {
      ToneOps.toMonochrome(image);
    }
    PushPullDelta delta = profile.deltaFor(pushPullStops);
    ToneOps.applyLuts(
        image,
        lut(profile.curveR(), delta),
        lut(profile.curveG(), delta),
        lut(profile.curveB(), delta));
    ToneOps.applyColorMatrix(image, profile.colorMatrix());
    ToneOps.applySaturation(image, profile.saturation());
    Halation.apply(image, profile.halationStrength());
    GrainOps.apply(image, profile.grainAmount(), profile.grainSize(), seed);
    if (labelText != null) {
      ImageLabel.draw(image, labelText);
    }
    return image;
  }

  /** Nhãn "SIMULATION · {manufacturer} {stockName}". */
  public static String labelText(String filmStockName) {
    return LABEL_PREFIX + filmStockName;
  }

  private static int[] lut(int[][] curve, PushPullDelta delta) {
    return ToneOps.adjust(ToneOps.buildLut(curve), delta.contrast(), delta.density());
  }
}
