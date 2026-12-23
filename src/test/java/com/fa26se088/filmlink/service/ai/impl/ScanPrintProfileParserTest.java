package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.dto.common.profile.PaperSurface;
import com.fa26se088.filmlink.service.ai.impl.ScanPrintProfileParser.Parsed;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** UC77: đọc JSON profile LLM trả về (B1-09). */
class ScanPrintProfileParserTest {

  static final String VALID =
      """
      {"relevant": true,
       "scan": {"temperature":30,"tint":-5,"saturation":-10,"contrast":-20,"density":0.3},
       "print": {"brightness":5,"cyan":0,"magenta":0,"yellow":10,"paperSurface":"MATTE"},
       "explanations": {"temperature":"Ấm hơn.","contrast":"Tương phản mềm."}}
      """;

  @Test
  @DisplayName("Func111-UTCID01 parse valid JSON reads all values, missing explanation is empty")
  void parse_valid() {
    Optional<Parsed> parsed = ScanPrintProfileParser.parse(VALID);

    assertThat(parsed).isPresent();
    assertThat(parsed.get().relevant()).isTrue();
    assertThat(parsed.get().profile().scan().temperature()).isEqualTo(30);
    assertThat(parsed.get().profile().scan().contrast()).isEqualTo(-20);
    assertThat(parsed.get().profile().scan().density()).isEqualByComparingTo("0.3");
    assertThat(parsed.get().profile().print().yellow()).isEqualTo(10);
    assertThat(parsed.get().profile().print().paperSurface()).isEqualTo(PaperSurface.MATTE);
    assertThat(parsed.get().explanations()).hasSize(10);
    assertThat(parsed.get().explanations().get("temperature")).isEqualTo("Ấm hơn.");
    assertThat(parsed.get().explanations().get("tint")).isEmpty();
  }

  @Test
  @DisplayName("Func111-UTCID02 parse keeps out-of-range value (not clamped) and rounds decimals")
  void parse_keepsOutOfRangeValues() {
    Parsed parsed =
        ScanPrintProfileParser.parse(VALID.replace("\"temperature\":30", "\"temperature\":180.4"))
            .orElseThrow();
    assertThat(parsed.profile().scan().temperature()).isEqualTo(180);
  }

  @Test
  @DisplayName("Func111-UTCID03 parse cuts an explanation longer than 80 chars")
  void parse_truncatesLongExplanation() {
    String longText = "a".repeat(120);
    Parsed parsed =
        ScanPrintProfileParser.parse(VALID.replace("Ấm hơn.", longText)).orElseThrow();
    assertThat(parsed.explanations().get("temperature")).hasSize(80);
  }

  @Test
  @DisplayName("Func111-UTCID04 parse relevant=false skips the rest of the JSON")
  void parse_notRelevant() {
    Parsed parsed = ScanPrintProfileParser.parse("{\"relevant\": false}").orElseThrow();
    assertThat(parsed.relevant()).isFalse();
    assertThat(parsed.profile()).isNull();
  }

  @ParameterizedTest(name = "Func111-UTCID05 [{index}] {0}")
  @ValueSource(
      strings = {
        "not json",
        "{}",
        "[]",
        "{\"relevant\": true}",
        "{\"relevant\": true, \"scan\": {}, \"print\": {}}",
        "{\"relevant\": \"yes\"}"
      })
  @DisplayName("Func111-UTCID05 parse broken or incomplete JSON returns empty (6 inputs)")
  void parse_invalid(String content) {
    assertThat(ScanPrintProfileParser.parse(content)).isEmpty();
  }

  @Test
  @DisplayName("Func111-UTCID06 parse missing density or unknown paperSurface returns empty")
  void parse_missingOrUnknownField() {
    assertThat(ScanPrintProfileParser.parse(VALID.replace(",\"density\":0.3", ""))).isEmpty();
    assertThat(ScanPrintProfileParser.parse(VALID.replace("MATTE", "CANVAS"))).isEmpty();
  }

  @Test
  @DisplayName("Func111-UTCID07 parse JSON wrapped in a ```json code fence")
  void parse_codeFence() {
    assertThat(ScanPrintProfileParser.parse("```json\n" + VALID + "\n```")).isPresent();
  }

  @Test
  @DisplayName("Func111-UTCID08 parse null content returns empty")
  void parse_nullContent() {
    assertThat(ScanPrintProfileParser.parse(null)).isEmpty();
  }

  @Test
  @DisplayName("Func111-UTCID09 parse blank content returns empty")
  void parse_blankContent() {
    assertThat(ScanPrintProfileParser.parse("   ")).isEmpty();
  }

  @Test
  @DisplayName("Func111-UTCID10 parse keeps an explanation of exactly 80 chars")
  void parse_explanationOfExactly80CharsIsKept() {
    String text = "a".repeat(ScanPrintProfileParser.EXPLANATION_MAX);

    Parsed parsed = ScanPrintProfileParser.parse(VALID.replace("Ấm hơn.", text)).orElseThrow();

    assertThat(parsed.explanations().get("temperature")).isEqualTo(text);
  }

  @Test
  @DisplayName("Func111-UTCID11 parse reads paperSurface \" matte \" as MATTE")
  void parse_paperSurfaceIgnoresCaseAndSpaces() {
    Parsed parsed =
        ScanPrintProfileParser.parse(VALID.replace("\"MATTE\"", "\" matte \"")).orElseThrow();

    assertThat(parsed.profile().print().paperSurface()).isEqualTo(PaperSurface.MATTE);
  }

  @Test
  @DisplayName("Func111-UTCID12 parse number written as string \"-5\" returns empty")
  void parse_numberAsStringIsRejected() {
    assertThat(ScanPrintProfileParser.parse(VALID.replace("\"tint\":-5", "\"tint\":\"-5\"")))
        .isEmpty();
  }

  @Test
  @DisplayName("Func111-UTCID13 parse rounds 180.5 up to 181")
  void parse_halfRoundsUp() {
    Parsed parsed =
        ScanPrintProfileParser.parse(VALID.replace("\"temperature\":30", "\"temperature\":180.5"))
            .orElseThrow();

    assertThat(parsed.profile().scan().temperature()).isEqualTo(181);
  }
}
