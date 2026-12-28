package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.fa26se088.filmlink.dto.ai.response.LabRecommendationCriteriaResponse;
import com.fa26se088.filmlink.dto.ai.response.RecommendationCriterionCode;
import com.fa26se088.filmlink.dto.ai.response.RecommendationCriterionDescriptionResponse;
import com.fa26se088.filmlink.dto.ai.response.RecommendationCriterionResponse;
import com.fa26se088.filmlink.service.ai.impl.LabRecommendationCriteria.PreferenceSource;
import com.fa26se088.filmlink.service.ai.impl.LabRecommendationCriteria.ProfileContext;
import com.fa26se088.filmlink.service.ai.impl.LabRecommendationScorer.Breakdown;
import com.fa26se088.filmlink.service.ai.impl.LabRecommendationScorer.LabInput;
import com.fa26se088.filmlink.service.ai.impl.LabRecommendationScorer.Preferences;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** UC18, N-04 (A3): criteria[] giải thích điểm gợi ý và nội dung endpoint /criteria. */
class LabRecommendationCriteriaTest {

  private static final long F135 = 1L;
  private static final long F120 = 2L;
  private static final long C41 = 10L;
  private static final long E6 = 20L;
  private static final Map<Long, String> FORMATS = Map.of(F135, "35mm", F120, "120");
  private static final Map<Long, String> PROCESSES = Map.of(C41, "C-41", E6, "E-6");
  private static final Preferences WANTS_120_E6 = new Preferences(Set.of(F120), Set.of(E6));
  private static final ProfileContext FROM_FILTER =
      context(PreferenceSource.FILTER, PreferenceSource.FILTER);
  private static final ProfileContext FROM_HISTORY =
      context(PreferenceSource.HISTORY, PreferenceSource.HISTORY);

  @Test
  @DisplayName("Func108-UTCID01 explain with coordinates: 5 criteria, weights 100, points = score")
  void explain_withCoordinates() {
    LabInput lab = lab(2.34, 4.6, 0.92, true);
    List<RecommendationCriterionResponse> criteria =
        explain(lab, WANTS_120_E6, FROM_FILTER, 10.0);

    assertThat(criteria)
        .extracting(RecommendationCriterionResponse::code)
        .containsExactly(
            RecommendationCriterionCode.PROFILE_MATCH,
            RecommendationCriterionCode.DISTANCE,
            RecommendationCriterionCode.RATING,
            RecommendationCriterionCode.ON_TIME,
            RecommendationCriterionCode.ORDER_HISTORY);
    assertThat(criteria)
        .extracting(RecommendationCriterionResponse::label)
        .containsExactly(
            "Khớp nhu cầu", "Khoảng cách", "Đánh giá của khách", "Trả đúng hạn", "Bạn từng đặt");
    assertThat(criteria)
        .extracting(RecommendationCriterionResponse::weight)
        .containsExactly(35.0, 25.0, 15.0, 15.0, 10.0);
    assertThat(criteria)
        .extracting(RecommendationCriterionResponse::effectiveWeight)
        .containsExactly(35.0, 25.0, 15.0, 15.0, 10.0);
    assertThat(criteria)
        .extracting(RecommendationCriterionResponse::value)
        .containsExactly(1.0, 0.77, 0.9, 0.92, 1.0);
    // 25 × 0,766 = 19,15 → 19,2: points tính từ value chưa làm tròn.
    assertThat(criteria)
        .extracting(RecommendationCriterionResponse::points)
        .containsExactly(35.0, 19.2, 13.5, 13.8, 10.0);
    assertThat(criteria).allMatch(RecommendationCriterionResponse::included);
    assertThat(criteria).noneMatch(RecommendationCriterionResponse::neutral);
    assertThat(criteria)
        .extracting(RecommendationCriterionResponse::evidence)
        .containsExactly(
            "Bán khổ 120 và quy trình E-6 bạn đang tìm",
            "Cách bạn 2,3 km trong bán kính 10 km",
            "4,6/5 từ 12 đánh giá",
            "92% đơn trả đúng hạn trong 90 ngày",
            "Bạn từng hoàn tất đơn ở lab này");
    assertPointsMatchScore(lab, WANTS_120_E6, 10.0);
  }

  @Test
  @DisplayName("Func108-UTCID02 explain without coordinates drops DISTANCE, reweights (35/75=46.7)")
  void explain_withoutCoordinates() {
    LabInput lab = lab(null, 4.6, 0.92, false);
    List<RecommendationCriterionResponse> criteria =
        explain(lab, WANTS_120_E6, FROM_FILTER, null);

    assertThat(criteria.get(1))
        .isEqualTo(
            new RecommendationCriterionResponse(
                RecommendationCriterionCode.DISTANCE,
                "Khoảng cách",
                25,
                false,
                null,
                null,
                null,
                false,
                "Không dùng vì bạn chưa chia sẻ vị trí"));
    assertThat(criteria)
        .extracting(RecommendationCriterionResponse::effectiveWeight)
        .containsExactly(46.7, null, 20.0, 20.0, 13.3);
    assertPointsMatchScore(lab, WANTS_120_E6, null);
  }

  @Test
  @DisplayName("Func108-UTCID03 explain points stay within 0.2 of score for all data combinations")
  void points_alwaysMatchScore() {
    List<Preferences> preferences =
        List.of(
            Preferences.NONE,
            WANTS_120_E6,
            new Preferences(Set.of(F120), Set.of()),
            new Preferences(Set.of(F135), Set.of()),
            new Preferences(Set.of(F120), Set.of(C41)),
            new Preferences(Set.of(F135), Set.of(C41)));
    for (Preferences preference : preferences) {
      for (int rating = 100; rating <= 500; rating += 7) {
        for (int onTime = 0; onTime <= 100; onTime += 9) {
          for (int distance = 0; distance <= 1000; distance += 83) {
            boolean ordered = (rating + onTime + distance) % 2 == 0;
            assertPointsMatchScore(
                lab(distance / 100.0, rating / 100.0, onTime / 100.0, ordered), preference, 10.0);
          }
          assertPointsMatchScore(
              lab(null, rating / 100.0, onTime / 100.0, rating % 2 == 0), preference, null);
        }
      }
    }
  }

  @Test
  @DisplayName("Func108-UTCID04 explain no review and no on-time data: RATING, ON_TIME neutral")
  void explain_missingRatingAndOnTime_neutral() {
    List<RecommendationCriterionResponse> criteria =
        explain(lab(2.0, null, null, false), WANTS_120_E6, FROM_FILTER, 10.0);

    RecommendationCriterionResponse rating = criteria.get(2);
    assertThat(rating.neutral()).isTrue();
    assertThat(rating.value()).isEqualTo(0.5);
    assertThat(rating.evidence()).isEqualTo("Chưa có đánh giá: dùng mức trung tính");
    RecommendationCriterionResponse onTime = criteria.get(3);
    assertThat(onTime.neutral()).isTrue();
    assertThat(onTime.value()).isEqualTo(0.5);
    assertThat(onTime.evidence()).isEqualTo("Chưa đủ đơn để tính: dùng mức trung tính");
  }

  @Test
  @DisplayName("Func108-UTCID05 explain with unknown preference: PROFILE_MATCH neutral")
  void profile_noPreference_neutral() {
    RecommendationCriterionResponse profile = profile(Preferences.NONE, FROM_HISTORY);

    assertThat(profile.neutral()).isTrue();
    assertThat(profile.value()).isEqualTo(0.5);
    assertThat(profile.evidence())
        .isEqualTo("Chưa biết nhu cầu của bạn (chưa lọc, chưa có đơn): dùng mức trung tính");
  }

  @Test
  @DisplayName("Func108-UTCID06 explain PROFILE_MATCH names the source: filter, history or both")
  void profile_sources() {
    assertThat(profile(WANTS_120_E6, FROM_FILTER).evidence())
        .isEqualTo("Bán khổ 120 và quy trình E-6 bạn đang tìm");
    assertThat(profile(WANTS_120_E6, FROM_HISTORY).evidence())
        .isEqualTo("Bán khổ 120 và quy trình E-6 bạn hay đặt");
    assertThat(
            profile(WANTS_120_E6, context(PreferenceSource.FILTER, PreferenceSource.HISTORY))
                .evidence())
        .isEqualTo("Bán khổ 120 bạn đang tìm và quy trình E-6 bạn hay đặt");
  }

  @Test
  @DisplayName("Func108-UTCID07 explain PROFILE_MATCH partial, none, and unnamed id not shown")
  void profile_partialAndNoMatch() {
    RecommendationCriterionResponse partial =
        profile(new Preferences(Set.of(F120), Set.of(C41)), FROM_HISTORY);
    assertThat(partial.value()).isEqualTo(0.5);
    assertThat(partial.neutral()).isFalse();
    assertThat(partial.evidence()).isEqualTo("Bán khổ 120, không có quy trình C-41 bạn hay đặt");

    assertThat(
            profile(
                    new Preferences(Set.of(F120), Set.of(C41)),
                    context(PreferenceSource.FILTER, PreferenceSource.HISTORY))
                .evidence())
        .isEqualTo("Bán khổ 120 bạn đang tìm, không có quy trình C-41 bạn hay đặt");

    RecommendationCriterionResponse none =
        profile(new Preferences(Set.of(F135), Set.of(C41)), FROM_HISTORY);
    assertThat(none.value()).isZero();
    assertThat(none.neutral()).isFalse();
    assertThat(none.evidence()).isEqualTo("Không bán khổ/quy trình bạn hay đặt");

    assertThat(profile(new Preferences(Set.of(F120), Set.of(99L)), FROM_HISTORY).evidence())
        .isEqualTo("Bán khổ 120, không có quy trình bạn hay đặt");
  }

  @Test
  @DisplayName("Func108-UTCID08 explain only format known: process part uses neutral level")
  void profile_oneDimensionUnknown() {
    RecommendationCriterionResponse profile =
        profile(new Preferences(Set.of(F120), Set.of()), FROM_FILTER);

    assertThat(profile.value()).isEqualTo(0.75);
    assertThat(profile.neutral()).isFalse();
    assertThat(profile.evidence())
        .isEqualTo(
            "Bán khổ 120 bạn đang tìm; chưa biết quy trình bạn cần nên phần đó dùng mức trung"
                + " tính");
  }

  @Test
  @DisplayName("Func108-UTCID09 explain both sold but in different packages says so in evidence")
  void profile_matchedInDifferentPackages() {
    LabInput lab =
        new LabInput(
            1, 2.0, Set.of(F120, F135), Set.of(E6, C41), null, 4.0, 3, 0.9, false, 50_000L);

    RecommendationCriterionResponse profile =
        explain(lab, WANTS_120_E6, FROM_HISTORY, 10.0).getFirst();

    assertThat(profile.value()).isEqualTo(1.0);
    assertThat(profile.evidence())
        .isEqualTo("Bán khổ 120 và quy trình E-6 bạn hay đặt (ở các gói khác nhau)");
  }

  @Test
  @DisplayName("Func108-UTCID10 explain ORDER_HISTORY is 1 or 0 and never neutral")
  void orderHistory() {
    RecommendationCriterionResponse ordered =
        explain(lab(2.0, 4.0, 0.9, true), WANTS_120_E6, FROM_FILTER, 10.0).getLast();
    RecommendationCriterionResponse never =
        explain(lab(2.0, 4.0, 0.9, false), WANTS_120_E6, FROM_FILTER, 10.0).getLast();

    assertThat(ordered.value()).isEqualTo(1.0);
    assertThat(ordered.neutral()).isFalse();
    assertThat(never.value()).isZero();
    assertThat(never.points()).isZero();
    assertThat(never.neutral()).isFalse();
    assertThat(never.evidence()).isEqualTo("Bạn chưa có đơn hoàn tất ở lab này");
  }

  @Test
  @DisplayName("Func108-UTCID11 explain is deterministic for the same input")
  void explain_isDeterministic() {
    LabInput lab = lab(2.34, 4.6, 0.92, true);

    assertThat(explain(lab, WANTS_120_E6, FROM_FILTER, 10.0))
        .isEqualTo(explain(lab, WANTS_120_E6, FROM_FILTER, 10.0));
  }

  @Test
  @DisplayName("Func108-UTCID12 explain lab without coordinates: DISTANCE 0 with evidence")
  void explain_labWithoutCoordinates() {
    RecommendationCriterionResponse distance =
        explain(lab(null, 4.0, 0.9, false), WANTS_120_E6, FROM_FILTER, 10.0).get(1);

    assertThat(distance.included()).isTrue();
    assertThat(distance.value()).isEqualTo(0.0);
    assertThat(distance.points()).isEqualTo(0.0);
    assertThat(distance.evidence())
        .isEqualTo("Lab chưa có toạ độ nên không tính được khoảng cách");
  }

  @Test
  @DisplayName(
      "Func108-UTCID13 explain lab exactly at radius edge: DISTANCE value and points 0")
  void explain_labAtRadiusEdge() {
    LabInput lab = lab(10.0, 4.0, 0.9, false);
    RecommendationCriterionResponse distance =
        explain(lab, WANTS_120_E6, FROM_FILTER, 10.0).get(1);

    assertThat(distance.value()).isEqualTo(0.0);
    assertThat(distance.points()).isEqualTo(0.0);
    assertThat(distance.evidence()).isEqualTo("Cách bạn 10,0 km trong bán kính 10 km");
    assertPointsMatchScore(lab, WANTS_120_E6, 10.0);
  }

  @Test
  @DisplayName(
      "Func108-UTCID14 explain nothing sold with mixed sources names both wanted items")
  void explain_noMatchWithMixedSources() {
    RecommendationCriterionResponse profile =
        profile(
            new Preferences(Set.of(F135), Set.of(C41)),
            context(PreferenceSource.FILTER, PreferenceSource.HISTORY));

    assertThat(profile.value()).isZero();
    assertThat(profile.neutral()).isFalse();
    assertThat(profile.evidence())
        .isEqualTo("Không bán khổ 35mm bạn đang tìm và quy trình C-41 bạn hay đặt");
  }

  @Test
  @DisplayName("Func108-UTCID15 explain on-time rate 0% gives ON_TIME 0, not neutral")
  void explain_zeroOnTimeRate() {
    RecommendationCriterionResponse onTime =
        explain(lab(2.0, 4.0, 0.0, false), WANTS_120_E6, FROM_FILTER, 10.0).get(3);

    assertThat(onTime.value()).isEqualTo(0.0);
    assertThat(onTime.points()).isEqualTo(0.0);
    assertThat(onTime.neutral()).isFalse();
    assertThat(onTime.evidence()).isEqualTo("0% đơn trả đúng hạn trong 90 ngày");
  }

  @Test
  @DisplayName("UC18 N-04 /criteria: trọng số và mức trung tính lấy từ scorer, đủ 5 mô tả")
  void describe_usesScorerConstants() {
    LabRecommendationCriteriaResponse response = LabRecommendationCriteria.describe();

    assertThat(response.criteria())
        .extracting(RecommendationCriterionDescriptionResponse::code)
        .containsExactly(RecommendationCriterionCode.values());
    assertThat(response.criteria())
        .extracting(RecommendationCriterionDescriptionResponse::weight)
        .containsExactly(
            LabRecommendationScorer.WEIGHT_PROFILE,
            LabRecommendationScorer.WEIGHT_DISTANCE,
            LabRecommendationScorer.WEIGHT_RATING,
            LabRecommendationScorer.WEIGHT_ON_TIME,
            LabRecommendationScorer.WEIGHT_HISTORY);
    assertThat(response.neutralValue()).isEqualTo(LabRecommendationScorer.NEUTRAL);
    assertThat(response.neutralRule()).contains("tiêu chí lấy 0,5 để");
    assertThat(response.criteria()).noneMatch(item -> item.description().isBlank());
    assertThat(response.criteria().get(3).description())
        .endsWith(
            "Cần ít nhất 3 đơn tới hạn trong 90 ngày, ít hơn thì dùng mức trung tính 0,5.");
    assertThat(response.hardFilters())
        .contains(
            "Trong bán kính tìm; không còn lab thì tự nới một bậc lên mức kế tiếp (10 → 20 → 50"
                + " km)");
  }

  // --- helpers ---

  /** Lab bán 120 / E-6. */
  private static LabInput lab(
      Double distanceKm, Double rating, Double onTime, boolean orderedBefore) {
    return new LabInput(
        1,
        distanceKm,
        Set.of(F120),
        Set.of(E6),
        "120 E-6",
        rating,
        rating == null ? 0 : 12,
        onTime,
        orderedBefore,
        90_000L);
  }

  private static ProfileContext context(PreferenceSource format, PreferenceSource process) {
    return new ProfileContext(format, process, FORMATS, PROCESSES);
  }

  private static RecommendationCriterionResponse profile(
      Preferences preferences, ProfileContext context) {
    return explain(lab(2.0, 4.0, 0.9, false), preferences, context, 10.0).getFirst();
  }

  private static List<RecommendationCriterionResponse> explain(
      LabInput lab, Preferences preferences, ProfileContext context, Double radiusKm) {
    Breakdown breakdown = LabRecommendationScorer.score(lab, preferences, radiusKm);
    return LabRecommendationCriteria.explain(lab, breakdown, preferences, context, radiusKm);
  }

  private static void assertPointsMatchScore(
      LabInput lab, Preferences preferences, Double radiusKm) {
    List<RecommendationCriterionResponse> criteria =
        explain(lab, preferences, FROM_FILTER, radiusKm);
    double weights =
        criteria.stream()
            .map(RecommendationCriterionResponse::effectiveWeight)
            .filter(Objects::nonNull)
            .mapToDouble(Double::doubleValue)
            .sum();
    double points =
        criteria.stream()
            .map(RecommendationCriterionResponse::points)
            .filter(Objects::nonNull)
            .mapToDouble(Double::doubleValue)
            .sum();
    assertThat(weights).isCloseTo(100.0, within(1e-6));
    assertThat(points)
        .as("%s %s", lab, preferences)
        .isCloseTo(
            LabRecommendationScorer.score(lab, preferences, radiusKm).score(), within(0.2 + 1e-6));
  }
}
