package com.fa26se088.filmlink.service.ai.impl;

import com.fa26se088.filmlink.service.ai.negative.ColorBalance;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Đọc JSON {@code {temperature, tint, explanation}} LLM trả cho gợi ý cân bằng màu (UC78, BR-72).
 * Lớp thuần, không Spring.
 *
 * <ul>
 *   <li>JSON hỏng, không phải object, thiếu {@code temperature} hoặc {@code tint}, hoặc không phải
 *       số → {@link Optional#empty()} (service dùng grey-world + MSG29).
 *   <li>Số thập phân làm tròn, rồi kẹp -100..100 ({@link ColorBalance#clamp}).
 *   <li>{@code explanation} thiếu / rỗng → {@value #DEFAULT_EXPLANATION}; dài hơn {@value
 *       #EXPLANATION_MAX} ký tự → cắt.
 * </ul>
 */
public final class ColorBalanceSuggestionParser {

  public static final int EXPLANATION_MAX = 160;

  public static final String DEFAULT_EXPLANATION = "AI gợi ý cân bằng màu cho ảnh đã đảo.";

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private ColorBalanceSuggestionParser() {}

  /** Gợi ý đã kẹp kèm câu giải thích. */
  public record Suggestion(ColorBalance.Values values, String explanation) {}

  /** Đọc nội dung trả về của model; {@code empty} khi không dùng được. */
  public static Optional<Suggestion> parse(String content) {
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
    Integer temperature = intValue(root.path("temperature"));
    Integer tint = intValue(root.path("tint"));
    if (temperature == null || tint == null) {
      return Optional.empty();
    }
    JsonNode explanationNode = root.path("explanation");
    String explanation =
        explanationNode.isString() && !explanationNode.stringValue().isBlank()
            ? truncate(explanationNode.stringValue().strip())
            : DEFAULT_EXPLANATION;
    return Optional.of(new Suggestion(ColorBalance.clamp(temperature, tint), explanation));
  }

  private static String truncate(String text) {
    if (text.codePointCount(0, text.length()) <= EXPLANATION_MAX) {
      return text;
    }
    return text.substring(0, text.offsetByCodePoints(0, EXPLANATION_MAX));
  }

  /** Số (nguyên hoặc thập phân, làm tròn); số quá lớn được chặn ở biên {@code int}. */
  private static Integer intValue(JsonNode node) {
    if (node == null || !node.isNumber()) {
      return null;
    }
    double value = node.doubleValue();
    if (Double.isNaN(value)) {
      return null;
    }
    long rounded = Math.round(value);
    return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, rounded));
  }

  /** Bỏ khối {@code ```json ... ```} nếu model lỡ bọc JSON. */
  private static String stripCodeFence(String content) {
    String text = content.strip();
    if (!text.startsWith("```")) {
      return text;
    }
    int firstNewline = text.indexOf('\n');
    int lastFence = text.lastIndexOf("```");
    if (firstNewline < 0 || lastFence <= firstNewline) {
      return text;
    }
    return text.substring(firstNewline + 1, lastFence).strip();
  }
}
