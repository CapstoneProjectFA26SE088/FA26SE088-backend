package com.fa26se088.filmlink.service.ai.impl;

import com.fa26se088.filmlink.dto.ai.response.LabRecommendationCriteriaResponse;
import com.fa26se088.filmlink.dto.ai.response.RecommendationCriterionCode;
import com.fa26se088.filmlink.dto.ai.response.RecommendationCriterionDescriptionResponse;
import com.fa26se088.filmlink.dto.ai.response.RecommendationCriterionResponse;
import com.fa26se088.filmlink.service.ai.impl.LabRecommendationScorer.Breakdown;
import com.fa26se088.filmlink.service.ai.impl.LabRecommendationScorer.LabInput;
import com.fa26se088.filmlink.service.ai.impl.LabRecommendationScorer.Preferences;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * UC18 (N-04): giải thích điểm gợi ý lab. Lớp thuần, tất định, không Spring, không I/O: chỉ trình
 * bày lại {@link Breakdown} mà {@link LabRecommendationScorer} đã tính, không chấm lại.
 */
public final class LabRecommendationCriteria {

  private static final String NEUTRAL_SUFFIX = "dùng mức trung tính";

  private LabRecommendationCriteria() {}

  /** Nguồn của một sở thích (khổ hoặc quy trình). */
  public enum PreferenceSource {
    /** Bộ lọc đang áp dụng. */
    FILTER("bạn đang tìm"),
    /** Loại user đặt nhiều nhất. */
    HISTORY("bạn hay đặt");

    private final String phrase;

    PreferenceSource(String phrase) {
      this.phrase = phrase;
    }
  }

  /**
   * Thông tin chỉ để viết câu {@code evidence} của {@code PROFILE_MATCH}, không ảnh hưởng điểm.
   *
   * @param formatNames tên khổ theo id; thiếu tên thì câu không nêu tên (không hiện id)
   * @param processNames tên quy trình theo id
   */
  public record ProfileContext(
      PreferenceSource formatSource,
      PreferenceSource processSource,
      Map<Long, String> formatNames,
      Map<Long, String> processNames) {}

  /**
   * Năm tiêu chí của một lab, đúng thứ tự {@link RecommendationCriterionCode}.
   *
   * @param breakdown kết quả {@link LabRecommendationScorer#score} của đúng {@code lab}, {@code
   *     preferences} và {@code radiusKm} này
   */
  public static List<RecommendationCriterionResponse> explain(
      LabInput lab,
      Breakdown breakdown,
      Preferences preferences,
      ProfileContext context,
      Double radiusKm) {
    boolean hasDistance = breakdown.distance() != null;
    double totalWeight =
        LabRecommendationScorer.WEIGHT_PROFILE
            + LabRecommendationScorer.WEIGHT_RATING
            + LabRecommendationScorer.WEIGHT_ON_TIME
            + LabRecommendationScorer.WEIGHT_HISTORY
            + (hasDistance ? LabRecommendationScorer.WEIGHT_DISTANCE : 0);
    boolean noPreference =
        preferences.filmFormatIds().isEmpty() && preferences.filmProcessIds().isEmpty();
    return List.of(
        criterion(
            RecommendationCriterionCode.PROFILE_MATCH,
            breakdown.profile(),
            totalWeight,
            noPreference,
            profileEvidence(lab, preferences, context)),
        criterion(
            RecommendationCriterionCode.DISTANCE,
            breakdown.distance(),
            totalWeight,
            false,
            distanceEvidence(lab, hasDistance, radiusKm)),
        criterion(
            RecommendationCriterionCode.RATING,
            breakdown.rating(),
            totalWeight,
            lab.averageRating() == null,
            lab.averageRating() == null
                ? "Chưa có đánh giá: " + NEUTRAL_SUFFIX
                : LabRecommendationScorer.decimal(lab.averageRating(), "0.0")
                    + "/5 từ "
                    + lab.reviewCount()
                    + " đánh giá"),
        criterion(
            RecommendationCriterionCode.ON_TIME,
            breakdown.onTime(),
            totalWeight,
            lab.onTimeRate() == null,
            lab.onTimeRate() == null
                ? "Chưa đủ đơn để tính: " + NEUTRAL_SUFFIX
                : Math.round(lab.onTimeRate() * 100) + "% đơn trả đúng hạn trong 90 ngày"),
        criterion(
            RecommendationCriterionCode.ORDER_HISTORY,
            breakdown.history(),
            totalWeight,
            false,
            lab.orderedBefore()
                ? "Bạn từng hoàn tất đơn ở lab này"
                : "Bạn chưa có đơn hoàn tất ở lab này"));
  }

  /** Mô tả cách chấm; trọng số và mức trung tính lấy từ {@link LabRecommendationScorer}. */
  public static LabRecommendationCriteriaResponse describe() {
    String neutral = LabRecommendationScorer.decimal(LabRecommendationScorer.NEUTRAL, "0.##");
    return new LabRecommendationCriteriaResponse(
        "0–100",
        true,
        List.of(
            description(
                RecommendationCriterionCode.PROFILE_MATCH,
                "Lab có bán khổ phim và quy trình bạn đang lọc (không lọc thì lấy loại bạn đặt"
                    + " nhiều nhất). Khớp cả hai = 1, khớp một = 0,5, không khớp = 0. Chỉ biết"
                    + " một trong hai thì phần chưa biết tính "
                    + neutral
                    + " rồi lấy trung bình."),
            description(
                RecommendationCriterionCode.DISTANCE,
                "Giảm đều theo khoảng cách: 1 − khoảng cách / bán kính tìm. Ngay chỗ bạn = 1, ở"
                    + " mép bán kính = 0."),
            description(
                RecommendationCriterionCode.RATING,
                "Điểm trung bình các đánh giá đang hiển thị, quy về 0–1: (trung bình − 1) / 4."
                    + " 5 sao = 1, 1 sao = 0. Đánh giá bị ẩn hoặc gỡ không được tính."),
            // Số 3 và 90 ngày: LabPerformanceReader.ON_TIME_MIN_ORDERS, ON_TIME_WINDOW (domain lab,
            // package-private). Đổi ở đó thì sửa câu này.
            description(
                RecommendationCriterionCode.ON_TIME,
                "Tỉ lệ đơn lab trả đúng hạn trong 90 ngày gần nhất: 100% = 1, 0% = 0. Cần ít nhất"
                    + " 3 đơn tới hạn trong 90 ngày, ít hơn thì dùng mức trung tính "
                    + neutral
                    + "."),
            description(
                RecommendationCriterionCode.ORDER_HISTORY,
                "Bạn từng có đơn đã hoàn tất ở lab này = 1, chưa có = 0.")),
        LabRecommendationScorer.NEUTRAL,
        "Thiếu dữ liệu (chưa có review, chưa đủ đơn, chưa biết nhu cầu) thì tiêu chí lấy "
            + neutral
            + " để lab mới không bị phạt.",
        "Không có vị trí thì bỏ tiêu chí khoảng cách và chia lại trọng số các tiêu chí còn lại.",
        List.of(
            "Chỉ lab đang hiển thị công khai: đã duyệt, đang nhận đơn, đủ máy, có gói có giá"
                + " (BR-34)",
            "Đúng khổ phim và quy trình bạn đang lọc",
            "Trong bán kính tìm; không còn lab thì tự nới một bậc lên mức kế tiếp (10 → 20 → 50"
                + " km)"),
        List.of("Lab nợ hoa hồng quá hạn hoặc đang bị chế tài (BR-11)"),
        List.of(
            "Mức hoa hồng lab trả cho nền tảng (BR-28)", "Quảng cáo/ưu tiên trả phí: chưa có"),
        "Bằng điểm thì lab gần hơn đứng trước.",
        "AI chỉ viết câu lý do dễ đọc dựa trên các số liệu trên; AI không chấm điểm và không đổi"
            + " thứ tự. AI lỗi thì dùng câu lý do tự sinh (MSG29).");
  }

  private static double weightOf(RecommendationCriterionCode code) {
    return switch (code) {
      case PROFILE_MATCH -> LabRecommendationScorer.WEIGHT_PROFILE;
      case DISTANCE -> LabRecommendationScorer.WEIGHT_DISTANCE;
      case RATING -> LabRecommendationScorer.WEIGHT_RATING;
      case ON_TIME -> LabRecommendationScorer.WEIGHT_ON_TIME;
      case ORDER_HISTORY -> LabRecommendationScorer.WEIGHT_HISTORY;
    };
  }

  private static RecommendationCriterionDescriptionResponse description(
      RecommendationCriterionCode code, String text) {
    return new RecommendationCriterionDescriptionResponse(code, code.label(), weightOf(code), text);
  }

  /**
   * {@code points} tính từ số chưa làm tròn rồi mới làm tròn, để tổng bám sát {@code score}.
   *
   * @param value {@code null} khi tiêu chí bị bỏ
   */
  private static RecommendationCriterionResponse criterion(
      RecommendationCriterionCode code,
      Double value,
      double totalWeight,
      boolean neutral,
      String evidence) {
    double weight = weightOf(code);
    if (value == null) {
      return new RecommendationCriterionResponse(
          code, code.label(), weight, false, null, null, null, false, evidence);
    }
    return new RecommendationCriterionResponse(
        code,
        code.label(),
        weight,
        true,
        round(100 * weight / totalWeight, 1),
        round(value, 2),
        round(100 * weight * value / totalWeight, 1),
        neutral,
        evidence);
  }

  private static String distanceEvidence(LabInput lab, boolean hasDistance, Double radiusKm) {
    if (!hasDistance) {
      return "Không dùng vì bạn chưa chia sẻ vị trí";
    }
    if (lab.distanceKm() == null) {
      return "Lab chưa có toạ độ nên không tính được khoảng cách";
    }
    return "Cách bạn "
        + LabRecommendationScorer.decimal(lab.distanceKm(), "0.0")
        + " km trong bán kính "
        + LabRecommendationScorer.decimal(radiusKm, "0.#")
        + " km";
  }

  /** Câu cho khớp hồ sơ: phần nào khớp, phần nào không, phần nào chưa biết, và nguồn sở thích. */
  private static String profileEvidence(
      LabInput lab, Preferences preferences, ProfileContext context) {
    Wanted format =
        Wanted.of(
            "khổ",
            preferences.filmFormatIds(),
            lab.filmFormatIds(),
            context.formatNames(),
            context.formatSource());
    Wanted process =
        Wanted.of(
            "quy trình",
            preferences.filmProcessIds(),
            lab.filmProcessIds(),
            context.processNames(),
            context.processSource());
    if (format == null && process == null) {
      return "Chưa biết nhu cầu của bạn (chưa lọc, chưa có đơn): " + NEUTRAL_SUFFIX;
    }
    if (format == null || process == null) {
      Wanted known = format == null ? process : format;
      return (known.matched() ? "Bán " : "Không bán ")
          + known.withSource()
          + "; chưa biết "
          + (format == null ? "khổ" : "quy trình")
          + " bạn cần nên phần đó "
          + NEUTRAL_SUFFIX;
    }

    boolean sameSource = format.source() == process.source();
    if (format.matched() && process.matched()) {
      // Điểm chấm khổ và quy trình riêng: lab có thể bán cả hai nhưng ở hai gói khác nhau.
      return "Bán "
          + (sameSource ? format.text() : format.withSource())
          + " và "
          + process.withSource()
          + (lab.matchLabel() == null ? " (ở các gói khác nhau)" : "");
    }
    if (!format.matched() && !process.matched()) {
      return sameSource
          ? "Không bán khổ/quy trình " + format.source().phrase
          : "Không bán " + format.withSource() + " và " + process.withSource();
    }
    Wanted sold = format.matched() ? format : process;
    Wanted missing = format.matched() ? process : format;
    return "Bán "
        + (sameSource ? sold.text() : sold.withSource())
        + ", không có "
        + missing.withSource();
  }

  private static double round(double value, int scale) {
    return BigDecimal.valueOf(value).setScale(scale, RoundingMode.HALF_UP).doubleValue();
  }

  /**
   * Một chiều sở thích đã biết.
   *
   * @param text "khổ 120", hoặc chỉ "khổ" khi không có tên
   */
  private record Wanted(String text, boolean matched, PreferenceSource source) {

    /** {@code null} khi chưa biết sở thích ở chiều này. */
    static Wanted of(
        String noun,
        Set<Long> wanted,
        Set<Long> offered,
        Map<Long, String> names,
        PreferenceSource source) {
      if (wanted.isEmpty()) {
        return null;
      }
      boolean matched = wanted.stream().anyMatch(offered::contains);
      String name =
          wanted.stream()
              .filter(id -> !matched || offered.contains(id))
              .sorted()
              .map(names::get)
              .filter(Objects::nonNull)
              .collect(Collectors.joining(", "));
      return new Wanted(name.isEmpty() ? noun : noun + " " + name, matched, source);
    }

    String withSource() {
      return text + " " + source.phrase;
    }
  }
}
