package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** UC18: đọc JSON lý do LLM trả cho gợi ý lab (B1-01). */
class LabRecommendationReasonParserTest {

  private static final List<Long> SENT = List.of(11L, 12L);

  @Test
  @DisplayName("B1-01 JSON đúng: đủ lý do cho mọi lab đã gửi")
  void parse_valid() {
    Optional<Map<Long, String>> parsed =
        LabRecommendationReasonParser.parse(
            """
            {"reasons":[{"labId":12,"reason":"Gần nhà, xử lý 120 E-6."},
                        {"labId":11,"reason":" Đánh giá cao, trả đúng hạn. "}]}
            """,
            SENT);

    assertThat(parsed).isPresent();
    assertThat(parsed.get())
        .containsEntry(11L, "Đánh giá cao, trả đúng hạn.")
        .containsEntry(12L, "Gần nhà, xử lý 120 E-6.");
  }

  @Test
  @DisplayName("B1-01 thiếu labId của một lab đã gửi → không dùng được (dự phòng)")
  void parse_missingLab_isEmpty() {
    assertThat(
            LabRecommendationReasonParser.parse(
                "{\"reasons\":[{\"labId\":11,\"reason\":\"Gần nhà.\"}]}", SENT))
        .isEmpty();
  }

  @Test
  @DisplayName("B1-01 labId lạ bị bỏ qua, labId lặp giữ mục đầu")
  void parse_unknownAndDuplicateIds() {
    Optional<Map<Long, String>> parsed =
        LabRecommendationReasonParser.parse(
            """
            {"reasons":[{"labId":99,"reason":"Lab không có trong danh sách."},
                        {"labId":11,"reason":"Câu đầu."},
                        {"labId":11,"reason":"Câu sau."},
                        {"labId":12,"reason":"Câu cho 12."}]}
            """,
            SENT);

    assertThat(parsed).isPresent();
    assertThat(parsed.get()).containsOnlyKeys(11L, 12L).containsEntry(11L, "Câu đầu.");
  }

  @Test
  @DisplayName("B1-01 câu quá 120 ký tự bị cắt, kết thúc bằng dấu …")
  void parse_tooLong_isShortened() {
    String longReason = "Lab rất tốt ".repeat(20);
    Optional<Map<Long, String>> parsed =
        LabRecommendationReasonParser.parse(
            "{\"reasons\":[{\"labId\":11,\"reason\":\""
                + longReason
                + "\"},{\"labId\":12,\"reason\":\"Ngắn.\"}]}",
            SENT);

    assertThat(parsed).isPresent();
    String shortened = parsed.get().get(11L);
    assertThat(shortened.codePointCount(0, shortened.length()))
        .isLessThanOrEqualTo(LabRecommendationReasonParser.REASON_MAX);
    assertThat(shortened).endsWith("…");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "not json",
        "{\"reason\":\"x\"}",
        "{\"reasons\":{}}",
        "{\"reasons\":[{\"labId\":\"11\",\"reason\":\"x\"},{\"labId\":12,\"reason\":\"y\"}]}",
        "{\"reasons\":[{\"labId\":11,\"reason\":\"  \"},{\"labId\":12,\"reason\":\"y\"}]}"
      })
  @DisplayName("B1-01 JSON sai / labId không phải số / lý do rỗng → không dùng được")
  void parse_invalid_isEmpty(String content) {
    assertThat(LabRecommendationReasonParser.parse(content, SENT)).isEmpty();
  }

  @Test
  @DisplayName("B1-01 JSON bọc trong khối ```json vẫn đọc được")
  void parse_codeFence() {
    String fenced =
        "```json\n{\"reasons\":[{\"labId\":11,\"reason\":\"A.\"},{\"labId\":12,\"reason\":\"B.\"}]}\n```";

    assertThat(LabRecommendationReasonParser.parse(fenced, SENT)).isPresent();
  }
}
