package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.dto.ai.request.LabRecommendationRequest;
import com.fa26se088.filmlink.dto.lab.response.CatalogRefResponse;
import com.fa26se088.filmlink.dto.lab.response.FilmLabOfferResponse;
import com.fa26se088.filmlink.service.ai.impl.LabRecommendationScorer.Preferences;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** UC18: các hàm thuần của service gợi ý lab (B1-01). */
class LabRecommendationServiceImplTest {

  private static final CatalogRefResponse F120 = new CatalogRefResponse(2L, "120", "120");
  private static final CatalogRefResponse F135 = new CatalogRefResponse(1L, "135", "35mm");
  private static final CatalogRefResponse E6 = new CatalogRefResponse(20L, "E6", "E-6");
  private static final CatalogRefResponse C41 = new CatalogRefResponse(10L, "C41", "C-41");

  @Test
  @DisplayName("B1-01 nới bán kính một bậc: 5→10, 10→20, 20→50, 30→50, 50→không nới")
  void nextRadius_steps() {
    assertThat(LabRecommendationServiceImpl.nextRadius(5)).isEqualTo(10.0);
    assertThat(LabRecommendationServiceImpl.nextRadius(10)).isEqualTo(20.0);
    assertThat(LabRecommendationServiceImpl.nextRadius(20)).isEqualTo(50.0);
    assertThat(LabRecommendationServiceImpl.nextRadius(30)).isEqualTo(50.0);
    assertThat(LabRecommendationServiceImpl.nextRadius(50)).isNull();
  }

  @Test
  @DisplayName("B1-01 khoá cache: toạ độ làm tròn 3 chữ số, khác bộ lọc là khác khoá")
  void cacheKey_normalized() {
    var a =
        LabRecommendationServiceImpl.cacheKey(
            7L, new LabRecommendationRequest(21.02861, 105.85419, null, 2L, null), 10.0);
    var b =
        LabRecommendationServiceImpl.cacheKey(
            7L, new LabRecommendationRequest(21.02869, 105.85421, null, 2L, null), 10.0);
    var otherFilter =
        LabRecommendationServiceImpl.cacheKey(
            7L, new LabRecommendationRequest(21.02861, 105.85419, null, 1L, null), 10.0);
    var otherUser =
        LabRecommendationServiceImpl.cacheKey(
            8L, new LabRecommendationRequest(21.02861, 105.85419, null, 2L, null), 10.0);

    assertThat(a).isEqualTo(b);
    assertThat(a).isNotEqualTo(otherFilter).isNotEqualTo(otherUser);
  }

  @Test
  @DisplayName("B1-01 nhãn khớp: lấy gói khớp mọi chiều có sở thích; không khớp → null")
  void matchLabel() {
    List<FilmLabOfferResponse> offers =
        List.of(
            new FilmLabOfferResponse(F135, C41, 50_000L, (short) 3),
            new FilmLabOfferResponse(F120, E6, 90_000L, (short) 5));

    assertThat(
            LabRecommendationServiceImpl.matchLabel(
                offers, new Preferences(Set.of(F120.id()), Set.of(E6.id()))))
        .isEqualTo("120 E-6");
    assertThat(
            LabRecommendationServiceImpl.matchLabel(
                offers, new Preferences(Set.of(F135.id()), Set.of())))
        .isEqualTo("35mm");
    assertThat(
            LabRecommendationServiceImpl.matchLabel(
                offers, new Preferences(Set.of(F135.id()), Set.of(E6.id()))))
        .isNull();
    assertThat(LabRecommendationServiceImpl.matchLabel(offers, Preferences.NONE)).isNull();
  }
}
