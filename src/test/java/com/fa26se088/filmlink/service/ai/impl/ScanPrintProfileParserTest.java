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
  @DisplayName("B1-09 JSON đúng: đọc đủ giá trị, giải thích thiếu thành chuỗi rỗng")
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
  @DisplayName("B1-09 giá trị ngoài khoảng giữ nguyên (chưa kẹp), số thập phân được làm tròn")
  void parse_keepsOutOfRangeValues() {
    Parsed parsed =
        ScanPrintProfileParser.parse(VALID.replace("\"temperature\":30", "\"temperature\":180.4"))
            .orElseThrow();
    assertThat(parsed.profile().scan().temperature()).isEqualTo(180);
  }

  @Test
  @DisplayName("B1-09 giải thích dài hơn 80 ký tự bị cắt")
  void parse_truncatesLongExplanation() {
    String longText = "a".repeat(120);
    Parsed parsed =
        ScanPrintProfileParser.parse(VALID.replace("Ấm hơn.", longText)).orElseThrow();
    assertThat(parsed.explanations().get("temperature")).hasSize(80);
  }

  @Test
  @DisplayName("B1-09 relevant = false: không đọc phần còn lại")
  void parse_notRelevant() {
    Parsed parsed = ScanPrintProfileParser.parse("{\"relevant\": false}").orElseThrow();
    assertThat(parsed.relevant()).isFalse();
    assertThat(parsed.profile()).isNull();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "not json",
        "{}",
        "[]",
        "{\"relevant\": true}",
        "{\"relevant\": true, \"scan\": {}, \"print\": {}}",
        "{\"relevant\": \"yes\"}"
      })
  @DisplayName("B1-09 JSON hỏng hoặc thiếu trường → rỗng (service dùng dự phòng)")
  void parse_invalid(String content) {
    assertThat(ScanPrintProfileParser.parse(content)).isEmpty();
  }

  @Test
  @DisplayName("B1-09 thiếu density hoặc paperSurface lạ → rỗng")
  void parse_missingOrUnknownField() {
    assertThat(ScanPrintProfileParser.parse(VALID.replace(",\"density\":0.3", ""))).isEmpty();
    assertThat(ScanPrintProfileParser.parse(VALID.replace("MATTE", "CANVAS"))).isEmpty();
  }

  @Test
  @DisplayName("B1-09 JSON bọc trong khối ```json vẫn đọc được")
  void parse_codeFence() {
    assertThat(ScanPrintProfileParser.parse("```json\n" + VALID + "\n```")).isPresent();
  }
}
