package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.dto.common.profile.PaperSurface;
import com.fa26se088.filmlink.dto.common.profile.PrintProfile;
import com.fa26se088.filmlink.dto.common.profile.ProfileValidator;
import com.fa26se088.filmlink.dto.common.profile.ScanPrintProfile;
import com.fa26se088.filmlink.dto.common.profile.ScanProfile;
import java.math.BigDecimal;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** UC77: server điền "Giữ nguyên" cho trường không đổi (B1-09 review). */
class ScanPrintProfileExplanationsTest {

  @Test
  @DisplayName("B1-09 trường bằng 0 và giấy LUSTRE là \"Giữ nguyên\", trường khác lấy câu của model")
  void explanations_fillsUnchangedFields() {
    ScanPrintProfile profile =
        new ScanPrintProfile(
            new ScanProfile(30, 0, 0, -20, new BigDecimal("0.0")),
            new PrintProfile(0, 0, 0, 10, PaperSurface.LUSTRE));

    Map<String, String> explanations =
        ScanPrintProfileServiceImpl.explanations(
            profile, Map.of("temperature", "Ấm hơn.", "tint", "Model lỡ giải thích."));

    assertThat(explanations).containsOnlyKeys(ProfileValidator.FIELDS);
    assertThat(explanations.get("temperature")).isEqualTo("Ấm hơn.");
    assertThat(explanations.get("contrast")).isEmpty();
    assertThat(explanations.get("yellow")).isEmpty();
    assertThat(explanations.get("tint")).isEqualTo("Giữ nguyên");
    assertThat(explanations.get("density")).isEqualTo("Giữ nguyên");
    assertThat(explanations.get("brightness")).isEqualTo("Giữ nguyên");
    assertThat(explanations.get("paperSurface")).isEqualTo("Giữ nguyên");
  }
}
