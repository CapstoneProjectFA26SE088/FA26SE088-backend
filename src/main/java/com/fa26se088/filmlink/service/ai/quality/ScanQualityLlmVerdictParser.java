package com.fa26se088.filmlink.service.ai.quality;

import com.fa26se088.filmlink.entity.ai.enums.ScanQualityLlmVerdict;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * UC57: đọc JSON {@code {verdict, reason}} LLM vision trả khi xác nhận lại ảnh bị gắn cờ. Lớp thuần.
 * Bất kỳ nội dung nào không đúng dạng đều trả {@link Optional#empty()}, không ném lỗi.
 */
public final class ScanQualityLlmVerdictParser {

  /** Khớp {@code llm_reason varchar(300)}. */
  public static final int REASON_MAX = 300;

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private ScanQualityLlmVerdictParser() {}

  /** @param verdict chỉ {@code CONFIRMED} hoặc {@code DISMISSED} */
  public record LlmVerdict(ScanQualityLlmVerdict verdict, String reason) {}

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
        .map(verdict -> new LlmVerdict(verdict, truncate(reason.stringValue().strip())));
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

  private static String truncate(String text) {
    return text.codePointCount(0, text.length()) <= REASON_MAX
        ? text
        : text.substring(0, text.offsetByCodePoints(0, REASON_MAX));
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
