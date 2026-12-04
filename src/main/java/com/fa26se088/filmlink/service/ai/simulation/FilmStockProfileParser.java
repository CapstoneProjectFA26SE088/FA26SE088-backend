package com.fa26se088.filmlink.service.ai.simulation;

import com.fa26se088.filmlink.service.ai.simulation.FilmStockProfile.PushPullDelta;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Đọc và kiểm jsonb {@code film_stock_profiles.profile} thành {@link FilmStockProfile}. Thiếu field,
 * sai kiểu hoặc sai miền → {@link Optional#empty()}; service đổi thành MSG41 (hồ sơ không dùng
 * được), không bao giờ 500.
 *
 * <p>Miền chấp nhận: curves 2..32 điểm 0..255, {@code in} tăng nghiêm ngặt, {@code out} không giảm
 * (đơn điệu); colorMatrix 3×3 trong −4..4; saturation 0..3; grain.amount 0..1, grain.size nguyên
 * 1..3; halation.strength 0..1 (tuỳ chọn, thiếu = 0); pushPull đủ khoá {@code -1}, {@code 1}, {@code
 * 2}, contrast −0.9..1, density −64..64.
 */
public final class FilmStockProfileParser {

  /** Stop push/pull hợp lệ khác 0 (BR-70: −1 … +2). */
  public static final List<Integer> PUSH_PULL_KEYS = List.of(-1, 1, 2);

  private FilmStockProfileParser() {}

  public static Optional<FilmStockProfile> parse(Map<String, Object> json) {
    try {
      return Optional.of(parseStrict(json));
    } catch (InvalidProfileException | ClassCastException | NullPointerException ex) {
      return Optional.empty();
    }
  }

  private static FilmStockProfile parseStrict(Map<String, Object> json) {
    require(json != null, "profile null");
    Object monochrome = json.get("monochrome");
    require(monochrome instanceof Boolean, "monochrome");

    Map<?, ?> curves = (Map<?, ?>) json.get("curves");
    int[][] curveR = curve(curves.get("r"));
    int[][] curveG = curve(curves.get("g"));
    int[][] curveB = curve(curves.get("b"));

    List<?> rows = (List<?>) json.get("colorMatrix");
    require(rows.size() == 3, "colorMatrix rows");
    double[][] matrix = new double[3][3];
    for (int i = 0; i < 3; i++) {
      List<?> row = (List<?>) rows.get(i);
      require(row.size() == 3, "colorMatrix cols");
      for (int j = 0; j < 3; j++) {
        matrix[i][j] = number(row.get(j), -4, 4);
      }
    }

    double saturation = number(json.get("saturation"), 0, 3);

    Map<?, ?> grain = (Map<?, ?>) json.get("grain");
    double grainAmount = number(grain.get("amount"), 0, 1);
    int grainSize = integer(grain.get("size"), 1, 3);

    double halation = 0;
    Object halationJson = json.get("halation");
    if (halationJson != null) {
      halation = number(((Map<?, ?>) halationJson).get("strength"), 0, 1);
    }

    Map<?, ?> pushPullJson = (Map<?, ?>) json.get("pushPull");
    Map<Integer, PushPullDelta> pushPull = new LinkedHashMap<>();
    for (int stop : PUSH_PULL_KEYS) {
      Map<?, ?> delta = (Map<?, ?>) pushPullJson.get(String.valueOf(stop));
      pushPull.put(
          stop,
          new PushPullDelta(
              number(delta.get("contrast"), -0.9, 1.0), number(delta.get("density"), -64, 64)));
    }

    return new FilmStockProfile(
        (Boolean) monochrome,
        curveR,
        curveG,
        curveB,
        matrix,
        saturation,
        grainAmount,
        grainSize,
        halation,
        Map.copyOf(pushPull));
  }

  private static int[][] curve(Object json) {
    List<?> points = (List<?>) json;
    require(points.size() >= 2 && points.size() <= 32, "curve size");
    int[][] result = new int[points.size()][];
    for (int i = 0; i < points.size(); i++) {
      List<?> point = (List<?>) points.get(i);
      require(point.size() == 2, "curve point");
      int in = integer(point.get(0), 0, 255);
      int out = integer(point.get(1), 0, 255);
      if (i > 0) {
        require(in > result[i - 1][0], "curve in not increasing");
        require(out >= result[i - 1][1], "curve not monotonic");
      }
      result[i] = new int[] {in, out};
    }
    return result;
  }

  private static double number(Object value, double min, double max) {
    require(value instanceof Number, "not a number");
    double number = ((Number) value).doubleValue();
    require(Double.isFinite(number) && number >= min && number <= max, "out of range");
    return number;
  }

  private static int integer(Object value, int min, int max) {
    double number = number(value, min, max);
    require(number == Math.rint(number), "not an integer");
    return (int) number;
  }

  private static void require(boolean condition, String reason) {
    if (!condition) {
      throw new InvalidProfileException(reason);
    }
  }

  private static final class InvalidProfileException extends RuntimeException {
    InvalidProfileException(String reason) {
      super(reason, null, false, false);
    }
  }
}
