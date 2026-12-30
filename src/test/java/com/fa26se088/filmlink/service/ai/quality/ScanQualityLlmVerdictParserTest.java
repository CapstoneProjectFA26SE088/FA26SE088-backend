package com.fa26se088.filmlink.service.ai.quality;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.entity.ai.enums.ScanQualityLlmVerdict;
import com.fa26se088.filmlink.service.ai.quality.ScanQualityLlmVerdictParser.LlmVerdict;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** UC57: Func165 parse. */
class ScanQualityLlmVerdictParserTest {

  private static final LlmVerdict DISMISSED =
      new LlmVerdict(ScanQualityLlmVerdict.DISMISSED, "Chỉ là hạt phim.");

  @Test
  @DisplayName("Func165-UTCID01 parse reads a CONFIRMED verdict with surrounding whitespace")
  void parse_confirmed() {
    assertThat(
            ScanQualityLlmVerdictParser.parse(
                " \n {\"verdict\": \"CONFIRMED\", \"reason\": \" Ảnh bị mờ. \"} \n"))
        .contains(new LlmVerdict(ScanQualityLlmVerdict.CONFIRMED, "Ảnh bị mờ."));
  }

  @Test
  @DisplayName("Func165-UTCID02 parse reads JSON wrapped in a json code fence")
  void parse_codeFence() {
    assertThat(
            ScanQualityLlmVerdictParser.parse("```json\n" + json("DISMISSED", "Chỉ là hạt phim.") + "\n```"))
        .contains(DISMISSED);
  }

  @Test
  @DisplayName("Func165-UTCID03 parse rejects an unknown verdict")
  void parse_unknownVerdict() {
    assertThat(ScanQualityLlmVerdictParser.parse(json("UNVERIFIED", "x"))).isEmpty();
  }

  @Test
  @DisplayName("Func165-UTCID04 parse rejects a blank reason")
  void parse_blankReason() {
    assertThat(ScanQualityLlmVerdictParser.parse(json("CONFIRMED", "  "))).isEmpty();
  }

  @Test
  @DisplayName("Func165-UTCID05 parse rejects text that is not JSON")
  void parse_notJson() {
    assertThat(ScanQualityLlmVerdictParser.parse("The scan looks fine.")).isEmpty();
  }

  @Test
  @DisplayName("Func165-UTCID06 parse cuts a 400 character reason to 300")
  void parse_longReason() {
    assertThat(ScanQualityLlmVerdictParser.parse(json("CONFIRMED", "ờ".repeat(400))))
        .hasValueSatisfying(result -> assertThat(result.reason()).isEqualTo("ờ".repeat(300)));
  }

  @Test
  @DisplayName("Func165-UTCID07 parse keeps a 300 character reason unchanged")
  void parse_reasonAtLimit() {
    assertThat(ScanQualityLlmVerdictParser.parse(json("CONFIRMED", "ờ".repeat(300))))
        .hasValueSatisfying(result -> assertThat(result.reason()).isEqualTo("ờ".repeat(300)));
  }

  @Test
  @DisplayName("Func165-UTCID08 parse of null content returns empty")
  void parse_null() {
    assertThat(ScanQualityLlmVerdictParser.parse(null)).isEmpty();
  }

  @Test
  @DisplayName("Func165-UTCID09 parse rejects a JSON array")
  void parse_array() {
    assertThat(ScanQualityLlmVerdictParser.parse("[" + json("CONFIRMED", "x") + "]")).isEmpty();
  }

  private static String json(String verdict, String reason) {
    return "{\"verdict\":\"" + verdict + "\",\"reason\":\"" + reason + "\"}";
  }
}
