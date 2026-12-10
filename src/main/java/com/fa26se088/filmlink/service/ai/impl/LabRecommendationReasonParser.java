package com.fa26se088.filmlink.service.ai.impl;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Đọc JSON lý do LLM trả cho gợi ý lab (UC18): {@code {"reasons":[{"labId":1,"reason":"..."}]}}.
 * Lớp thuần, không Spring.
 *
 * <ul>
 *   <li>JSON hỏng, không có mảng {@code reasons} → {@link Optional#empty()}.
 *   <li>Mục có {@code labId} không nằm trong danh sách đã gửi, không phải số, hoặc lý do rỗng → bỏ
 *       qua mục đó. {@code labId} lặp lại → giữ mục đầu.
 *   <li>Lý do dài hơn {@value #REASON_MAX} ký tự → cắt, thêm "…".
 *   <li>Thiếu lý do cho bất kỳ lab nào đã gửi → {@link Optional#empty()} (service dùng câu
 *       rule-based cho cả danh sách, {@code fallback = true}).
 * </ul>
 *
 * <p>Parser chỉ trả map {@code labId → câu}: thứ tự và điểm do server quyết, LLM không đổi được
 * (BR-28).
 */
public final class LabRecommendationReasonParser {

  /** UC18: mỗi câu lý do tối đa 120 ký tự. */
  public static final int REASON_MAX = 120;

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private LabRecommendationReasonParser() {}

  /**
   * Đọc nội dung model trả.
   *
   * @param content nội dung trả lời của model
   * @param expectedLabIds id các lab đã gửi cho model
   * @return {@code labId → câu lý do} đủ mọi lab đã gửi; {@code empty} khi không dùng được
   */
  public static Optional<Map<Long, String>> parse(String content, Collection<Long> expectedLabIds) {
    if (content == null || content.isBlank() || expectedLabIds.isEmpty()) {
      return Optional.empty();
    }
    JsonNode root;
    try {
      root = JSON.readTree(stripCodeFence(content));
    } catch (JacksonException ex) {
      return Optional.empty();
    }
    if (root == null || !root.path("reasons").isArray()) {
      return Optional.empty();
    }
    Map<Long, String> reasons = new LinkedHashMap<>();
    for (JsonNode entry : root.path("reasons")) {
      JsonNode labIdNode = entry.path("labId");
      JsonNode reasonNode = entry.path("reason");
      if (!labIdNode.isIntegralNumber() || !reasonNode.isString()) {
        continue;
      }
      long labId = labIdNode.longValue();
      String reason = reasonNode.stringValue().strip();
      if (!expectedLabIds.contains(labId) || reason.isEmpty() || reasons.containsKey(labId)) {
        continue;
      }
      reasons.put(labId, shorten(reason));
    }
    if (!reasons.keySet().containsAll(expectedLabIds)) {
      return Optional.empty();
    }
    return Optional.of(reasons);
  }

  /** Cắt theo code point để không vỡ ký tự tiếng Việt tổ hợp / emoji. */
  static String shorten(String reason) {
    if (reason.codePointCount(0, reason.length()) <= REASON_MAX) {
      return reason;
    }
    return reason.substring(0, reason.offsetByCodePoints(0, REASON_MAX - 1)).strip() + "…";
  }

  /** Model đôi khi bọc JSON trong khối ```json ... ``` dù đã ép JSON object. */
  private static String stripCodeFence(String content) {
    String trimmed = content.strip();
    if (!trimmed.startsWith("```")) {
      return trimmed;
    }
    int firstNewline = trimmed.indexOf('\n');
    int lastFence = trimmed.lastIndexOf("```");
    if (firstNewline < 0 || lastFence <= firstNewline) {
      return trimmed;
    }
    return trimmed.substring(firstNewline + 1, lastFence).strip();
  }
}
