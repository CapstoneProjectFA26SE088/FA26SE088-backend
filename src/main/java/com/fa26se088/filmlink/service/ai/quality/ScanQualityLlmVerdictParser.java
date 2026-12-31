package com.fa26se088.filmlink.service.ai.quality;

import com.fa26se088.filmlink.entity.ai.enums.ScanQualityLlmVerdict;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * UC57: đọc JSON {@code {scene, subjectDetailVisible, lookIntentional, verdict, reason}} LLM vision
 * trả khi xác nhận lại ảnh bị gắn cờ. Lớp thuần, không ném lỗi. Chỉ {@code verdict} và {@code reason}
 * là bắt buộc: thiếu hoặc sai thì trả {@link Optional#empty()}. Trường còn lại sai kiểu coi như không
 * có.
 */
public final class ScanQualityLlmVerdictParser {

  /** Khớp {@code llm_reason varchar(300)}. */
  public static final int REASON_MAX = 300;

  static final int SCENE_MAX = 200;

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private ScanQualityLlmVerdictParser() {}

  /**
   * Câu trả lời của LLM.
   *
   * @param verdict chỉ {@code CONFIRMED} hoặc {@code DISMISSED}
   * @param scene mô tả chủ thể và ánh sáng, tiếng Anh; {@code null} nếu LLM không trả
   * @param subjectDetailVisible chủ thể chính nhìn rõ chi tiết; {@code null} nếu LLM không trả
   * @param lookIntentional vùng tối / sáng / nhoè là chủ ý; {@code null} nếu LLM không trả
   */
  public record LlmVerdict(
      ScanQualityLlmVerdict verdict,
      String reason,
      String scene,
      Boolean subjectDetailVisible,
      Boolean lookIntentional) {}

  public static Optional<LlmVerdict> parse(String content) {
    if (content == null || content.isBlank()) {
      return Optional.empty();
    }
    JsonNode root;
    try {
      root = JSON.readTree(stripCodeFence(content));
    } catch (JacksonException ex) {
      return Optional.empty();
    }
    if (root == null || !root.isObject()) {
      return Optional.empty();
    }
    JsonNode reason = root.path("reason");
    if (!reason.isString() || reason.stringValue().isBlank()) {
      return Optional.empty();
    }
    return verdict(root.path("verdict"))
        .map(
            verdict ->
                new LlmVerdict(
                    verdict,
                    truncate(reason.stringValue().strip(), REASON_MAX),
                    scene(root.path("scene")),
                    booleanOrNull(root.path("subjectDetailVisible")),
                    booleanOrNull(root.path("lookIntentional"))));
  }

  private static Optional<ScanQualityLlmVerdict> verdict(JsonNode node) {
    if (!node.isString()) {
      return Optional.empty();
    }
    return switch (node.stringValue().strip()) {
      case "CONFIRMED" -> Optional.of(ScanQualityLlmVerdict.CONFIRMED);
      case "DISMISSED" -> Optional.of(ScanQualityLlmVerdict.DISMISSED);
      default -> Optional.empty();
    };
  }

  private static String scene(JsonNode node) {
    return node.isString() && !node.stringValue().isBlank()
        ? truncate(node.stringValue().strip(), SCENE_MAX)
        : null;
  }

  private static Boolean booleanOrNull(JsonNode node) {
    return node.isBoolean() ? node.booleanValue() : null;
  }

  private static String truncate(String text, int max) {
    return text.codePointCount(0, text.length()) <= max
        ? text
        : text.substring(0, text.offsetByCodePoints(0, max));
  }

  /** Bỏ khối {@code ```json ... ```} nếu model lỡ bọc JSON. */
  private static String stripCodeFence(String content) {
    String text = content.strip();
    int firstNewline = text.indexOf('\n');
    int lastFence = text.lastIndexOf("```");
    if (!text.startsWith("```") || firstNewline < 0 || lastFence <= firstNewline) {
      return text;
    }
    return text.substring(firstNewline + 1, lastFence).strip();
  }
}
