package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

import com.fa26se088.filmlink.service.ai.impl.LabRecommendationScorer.Breakdown;
import com.fa26se088.filmlink.service.ai.impl.LabRecommendationScorer.LabInput;
import com.fa26se088.filmlink.service.ai.impl.LabRecommendationScorer.Preferences;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** UC18, BR-28, BR-43: điểm gợi ý rule-based tất định và câu lý do rule-based (B1-01). */
class LabRecommendationScorerTest {

  private static final long F120 = 2L;
  private static final long F135 = 1L;
  private static final long E6 = 20L;
  private static final long C41 = 10L;

  private static LabInput lab(
      long id, Double distanceKm, Double rating, Double onTime, boolean orderedBefore) {
    return new LabInput(
        id,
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

  @Test
  @DisplayName("B1-01 điểm tối đa: khớp hồ sơ, sát nhà, 5 sao, 100% đúng hạn, từng đặt → 100")
  void score_perfect_is100() {
    Breakdown breakdown =
        LabRecommendationScorer.score(
            lab(1, 0.0, 5.0, 1.0, true), new Preferences(Set.of(F120), Set.of(E6)), 10.0);

    assertThat(breakdown.score()).isEqualTo(100.0);
  }

  @Test
  @DisplayName("B1-01 điểm thấp nhất: không khớp, ở mép bán kính, 1 sao, 0% đúng hạn → 0")
  void score_worst_is0() {
    LabInput worst =
        new LabInput(1, 10.0, Set.of(F135), Set.of(C41), null, 1.0, 3, 0.0, false, 50_000L);

    Breakdown breakdown =
        LabRecommendationScorer.score(worst, new Preferences(Set.of(F120), Set.of(E6)), 10.0);

    assertThat(breakdown.score()).isEqualTo(0.0);
    assertThat(breakdown.distance()).isEqualTo(0.0);
  }

  @Test
  @DisplayName("B1-01 thiếu dữ liệu: chưa review, chưa đủ đơn, không sở thích → trung tính 0,5")
  void score_missingData_isNeutral() {
    Breakdown breakdown =
        LabRecommendationScorer.score(lab(1, 5.0, null, null, false), Preferences.NONE, 10.0);

    assertThat(breakdown.profile()).isEqualTo(0.5);
    assertThat(breakdown.rating()).isEqualTo(0.5);
    assertThat(breakdown.onTime()).isEqualTo(0.5);
    assertThat(breakdown.distance()).isEqualTo(0.5);
    // (35*0.5 + 25*0.5 + 15*0.5 + 15*0.5 + 10*0) / 100 * 100 = 45
    assertThat(breakdown.score()).isEqualTo(45.0);
  }

  @Test
  @DisplayName("B1-01 không có toạ độ: bỏ yếu tố khoảng cách, điểm chia trên 75 trọng số còn lại")
  void score_withoutCoordinates_dropsDistance() {
    Breakdown breakdown =
        LabRecommendationScorer.score(
            lab(1, null, 5.0, 1.0, true), new Preferences(Set.of(F120), Set.of(E6)), null);

    assertThat(breakdown.distance()).isNull();
    assertThat(breakdown.score()).isEqualTo(100.0);
  }

  @Test
  @DisplayName("B1-01 khoảng cách tuyến tính trong bán kính: gần hơn điểm cao hơn")
  void score_distanceIsLinear() {
    Preferences preferences = new Preferences(Set.of(F120), Set.of(E6));
    Breakdown near = LabRecommendationScorer.score(lab(1, 2.0, 4.0, 0.9, false), preferences, 10.0);
    Breakdown far = LabRecommendationScorer.score(lab(2, 8.0, 4.0, 0.9, false), preferences, 10.0);

    assertThat(near.distance()).isEqualTo(0.8);
    assertThat(far.distance()).isCloseTo(0.2, offset(1e-9));
    assertThat(near.score()).isGreaterThan(far.score());
  }

  @Test
  @DisplayName("B1-01 tất định: cùng input gọi nhiều lần cho cùng điểm và cùng câu lý do")
  void score_isDeterministic() {
    LabInput input = lab(7, 2.34, 4.5, 0.95, false);
    Preferences preferences = new Preferences(Set.of(F120), Set.of(E6));
    Breakdown first = LabRecommendationScorer.score(input, preferences, 10.0);
    String reason = LabRecommendationScorer.ruleReason(input, first);

    for (int i = 0; i < 20; i++) {
      Breakdown again = LabRecommendationScorer.score(input, preferences, 10.0);
      assertThat(again).isEqualTo(first);
      assertThat(LabRecommendationScorer.ruleReason(input, again)).isEqualTo(reason);
    }
  }

  @Test
  @DisplayName("B1-01 BR-28 điểm không dùng hoa hồng: input không có hoa hồng, hai lab như nhau bằng điểm")
  void score_hasNoCommissionFactor() {
    // LabInput không có trường tỉ lệ hoa hồng: hai lab chỉ khác hoa hồng là hai input giống hệt.
    assertThat(LabInput.class.getRecordComponents())
        .extracting(component -> component.getName().toLowerCase())
        .noneMatch(name -> name.contains("commission"));
    Preferences preferences = new Preferences(Set.of(F120), Set.of(E6));

    Breakdown labWithHighCommission =
        LabRecommendationScorer.score(lab(1, 3.0, 4.0, 0.9, false), preferences, 10.0);
    Breakdown labWithZeroCommission =
        LabRecommendationScorer.score(lab(2, 3.0, 4.0, 0.9, false), preferences, 10.0);

    assertThat(labWithHighCommission.score()).isEqualTo(labWithZeroCommission.score());
  }

  @Test
  @DisplayName("B1-01 xếp hạng: điểm giảm dần, hoà thì gần hơn trước, rồi id nhỏ trước")
  void ranking_scoreThenDistanceThenId() {
    record Row(long id, double score, Double distance) {}
    List<Row> rows =
        new ArrayList<>(
            List.of(
                new Row(5, 70, 3.0),
                new Row(4, 80, 9.0),
                new Row(3, 70, 1.0),
                new Row(2, 70, 1.0),
                new Row(1, 70, null)));

    rows.sort(LabRecommendationScorer.ranking(Row::score, Row::distance, Row::id));

    assertThat(rows).extracting(Row::id).containsExactly(4L, 2L, 3L, 5L, 1L);
  }

  @Test
  @DisplayName("B1-01 câu rule-based: ghép 3 tín hiệu mạnh nhất, số kiểu Việt Nam")
  void ruleReason_strongestSignals() {
    LabInput input = lab(1, 2.34, 4.5, 0.95, false);
    Breakdown breakdown =
        LabRecommendationScorer.score(input, new Preferences(Set.of(F120), Set.of(E6)), 10.0);

    String reason = LabRecommendationScorer.ruleReason(input, breakdown);

    assertThat(reason).isEqualTo("Xử lý được 120 E-6, cách bạn 2,3 km, 95% đơn trả đúng hạn");
  }

  @Test
  @DisplayName("B1-01 câu rule-based không có tín hiệu nào: nói giá thấp nhất")
  void ruleReason_noSignals_mentionsPrice() {
    LabInput input =
        new LabInput(1, null, Set.of(F135), Set.of(C41), null, null, 0, null, false, 45_000L);
    Breakdown breakdown = LabRecommendationScorer.score(input, Preferences.NONE, null);

    assertThat(LabRecommendationScorer.ruleReason(input, breakdown))
        .isEqualTo("Đang nhận đơn, giá từ 45.000 đ");
  }
}
