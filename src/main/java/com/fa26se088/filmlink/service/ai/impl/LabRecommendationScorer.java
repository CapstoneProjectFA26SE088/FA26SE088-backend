package com.fa26se088.filmlink.service.ai.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import java.util.function.ToLongFunction;

/**
 * Điểm gợi ý lab rule-based (UC18, BR-28, BR-43) và câu lý do rule-based. Lớp thuần, tất định,
 * không Spring: cùng input luôn cho cùng điểm và cùng câu.
 *
 * <p>Điểm 0..100 = trung bình có trọng số của các yếu tố có mặt (mỗi yếu tố 0..1). <b>Không</b> có
 * yếu tố hoa hồng (BR-28): input {@link LabInput} không chứa tỉ lệ hoa hồng.
 */
public final class LabRecommendationScorer {

  /** Khớp hồ sơ: lab bán khổ / quy trình user đang lọc hoặc hay dùng. */
  public static final double WEIGHT_PROFILE = 35;

  /** Khoảng cách: tuyến tính trong bán kính, gần hơn điểm cao hơn. Bỏ khi không có toạ độ. */
  public static final double WEIGHT_DISTANCE = 25;

  /** Lab Review: trung bình 1–5 quy về 0..1. */
  public static final double WEIGHT_RATING = 15;

  /** BR-43: tỉ lệ trả đúng hạn 90 ngày. */
  public static final double WEIGHT_ON_TIME = 15;

  /** Lịch sử: user từng có đơn CLOSED ở lab này. */
  public static final double WEIGHT_HISTORY = 10;

  /** Giá trị trung tính khi thiếu dữ liệu (chưa có review, chưa đủ đơn, không có sở thích). */
  public static final double NEUTRAL = 0.5;

  private static final DecimalFormatSymbols VI_SYMBOLS =
      DecimalFormatSymbols.getInstance(Locale.forLanguageTag("vi-VN"));

  private LabRecommendationScorer() {}

  /**
   * Sở thích của user dùng cho yếu tố khớp hồ sơ: bộ lọc đang áp dụng, không có thì khổ / quy
   * trình user đặt nhiều nhất. Tập rỗng = không biết sở thích (trung tính).
   */
  public record Preferences(Set<Long> filmFormatIds, Set<Long> filmProcessIds) {
    public static final Preferences NONE = new Preferences(Set.of(), Set.of());
  }

  /**
   * Tín hiệu của một lab.
   *
   * @param distanceKm {@code null} khi không có toạ độ
   * @param filmFormatIds khổ lab đang bán
   * @param filmProcessIds quy trình lab đang bán
   * @param matchLabel nhãn khổ / quy trình khớp sở thích để đưa vào câu lý do (ví dụ "120 E-6");
   *     {@code null} khi không khớp hoặc không có sở thích
   * @param averageRating 1–5; {@code null} khi chưa có review
   * @param reviewCount số review đang hiển thị
   * @param onTimeRate 0..1; {@code null} khi chưa đủ dữ liệu
   * @param orderedBefore user từng có đơn CLOSED ở lab này
   * @param minPriceVnd giá thấp nhất (chỉ dùng cho câu lý do, không vào điểm)
   */
  public record LabInput(
      long labId,
      Double distanceKm,
      Set<Long> filmFormatIds,
      Set<Long> filmProcessIds,
      String matchLabel,
      Double averageRating,
      long reviewCount,
      Double onTimeRate,
      boolean orderedBefore,
      Long minPriceVnd) {}

  /**
   * Điểm từng yếu tố (0..1) và tổng.
   *
   * @param distance {@code null} khi yếu tố khoảng cách bị bỏ
   * @param score 0..100, làm tròn 1 chữ số thập phân
   */
  public record Breakdown(
      double profile, Double distance, double rating, double onTime, double history, double score) {}

  /**
   * Tính điểm một lab.
   *
   * @param radiusKm bán kính đang dùng (đã nới nếu có); {@code null} thì bỏ yếu tố khoảng cách
   */
  public static Breakdown score(LabInput lab, Preferences preferences, Double radiusKm) {
    double profile =
        (dimension(preferences.filmFormatIds(), lab.filmFormatIds())
                + dimension(preferences.filmProcessIds(), lab.filmProcessIds()))
            / 2;
    Double distance = distanceScore(lab.distanceKm(), radiusKm);
    double rating =
        lab.averageRating() == null ? NEUTRAL : clamp((lab.averageRating() - 1) / 4);
    double onTime = lab.onTimeRate() == null ? NEUTRAL : clamp(lab.onTimeRate());
    double history = lab.orderedBefore() ? 1 : 0;

    double weighted =
        WEIGHT_PROFILE * profile
            + WEIGHT_RATING * rating
            + WEIGHT_ON_TIME * onTime
            + WEIGHT_HISTORY * history;
    double weights = WEIGHT_PROFILE + WEIGHT_RATING + WEIGHT_ON_TIME + WEIGHT_HISTORY;
    if (distance != null) {
      weighted += WEIGHT_DISTANCE * distance;
      weights += WEIGHT_DISTANCE;
    }
    double score =
        BigDecimal.valueOf(100 * weighted / weights).setScale(1, RoundingMode.HALF_UP).doubleValue();
    return new Breakdown(profile, distance, rating, onTime, history, score);
  }

  /** Thứ tự kết quả: điểm giảm dần, hoà thì gần hơn trước (không có khoảng cách xếp sau), rồi id. */
  public static <T> Comparator<T> ranking(
      ToDoubleFunction<T> score,
      Function<T, Double> distanceKm,
      ToLongFunction<T> labId) {
    return Comparator.<T>comparingDouble(item -> -score.applyAsDouble(item))
        .thenComparing(distanceKm, Comparator.nullsLast(Comparator.naturalOrder()))
        .thenComparingLong(labId);
  }

  /**
   * Câu lý do rule-based: ghép tối đa 3 tín hiệu đóng góp điểm nhiều nhất, ví dụ "Cách bạn 2,3 km,
   * xử lý được 120 E-6, 95% đơn trả đúng hạn". Không có tín hiệu nào thì nói giá thấp nhất.
   */
  public static String ruleReason(LabInput lab, Breakdown breakdown) {
    List<Part> parts = new ArrayList<>();
    if (lab.distanceKm() != null) {
      parts.add(
          new Part(
              WEIGHT_DISTANCE * (breakdown.distance() == null ? NEUTRAL : breakdown.distance()),
              "cách bạn " + decimal(lab.distanceKm(), "0.0") + " km"));
    }
    if (lab.matchLabel() != null) {
      parts.add(
          new Part(WEIGHT_PROFILE * breakdown.profile(), "xử lý được " + lab.matchLabel()));
    }
    if (lab.onTimeRate() != null) {
      parts.add(
          new Part(
              WEIGHT_ON_TIME * breakdown.onTime(),
              Math.round(lab.onTimeRate() * 100) + "% đơn trả đúng hạn"));
    }
    if (lab.averageRating() != null) {
      parts.add(
          new Part(
              WEIGHT_RATING * breakdown.rating(),
              "điểm đánh giá "
                  + decimal(lab.averageRating(), "0.0")
                  + "/5 ("
                  + lab.reviewCount()
                  + " đánh giá)"));
    }
    if (lab.orderedBefore()) {
      parts.add(new Part(WEIGHT_HISTORY, "bạn từng đặt đơn ở lab này"));
    }
    List<String> chosen =
        parts.stream()
            .sorted(Comparator.comparingDouble(Part::contribution).reversed())
            .limit(3)
            .map(Part::text)
            .toList();
    String sentence =
        chosen.isEmpty()
            ? "đang nhận đơn, giá từ " + decimal(lab.minPriceVnd(), "#,##0") + " đ"
            : String.join(", ", chosen);
    return Character.toUpperCase(sentence.charAt(0)) + sentence.substring(1);
  }

  /** Một chiều của khớp hồ sơ: không có sở thích → trung tính; lab bán ít nhất một mục → 1. */
  private static double dimension(Set<Long> wanted, Set<Long> offered) {
    if (wanted.isEmpty()) {
      return NEUTRAL;
    }
    return wanted.stream().anyMatch(offered::contains) ? 1 : 0;
  }

  private static Double distanceScore(Double distanceKm, Double radiusKm) {
    if (radiusKm == null || radiusKm <= 0) {
      return null;
    }
    if (distanceKm == null) {
      return 0.0;
    }
    return clamp(1 - distanceKm / radiusKm);
  }

  private static double clamp(double value) {
    return Math.max(0, Math.min(1, value));
  }

  /** Số kiểu Việt Nam (dấu phẩy thập phân); {@code null} → "?". */
  static String decimal(Number value, String pattern) {
    if (value == null) {
      return "?";
    }
    return new DecimalFormat(pattern, VI_SYMBOLS).format(value);
  }

  private record Part(double contribution, String text) {}
}
