package com.fa26se088.filmlink.service.ai.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Đọc JSON {@code {filmStock, confidence, styleTags, description}} LLM vision trả cho phân tích ảnh
 * (UC40, BR-67). Lớp thuần, không Spring.
 *
 * <ul>
 *   <li>JSON hỏng, không phải object → {@link Optional#empty()} (processor tính là một lần lỗi).
 *   <li>{@code filmStock}: so khớp không phân biệt hoa thường / khoảng trắng thừa với danh sách tên
 *       đã gửi; không có trong danh sách, {@code null}, rỗng → không gợi ý dòng phim.
 *   <li>{@code confidence}: kẹp 0..1, làm tròn 3 chữ số ({@code numeric(4,3)}); thiếu / không phải số
 *       → 0. Không có dòng phim hợp lệ thì confidence là {@code null}.
 *   <li>{@code styleTags}: chỉ giữ tag thuộc {@link #STYLE_TAGS} (không phân biệt hoa thường), bỏ
 *       trùng, tối đa {@value #MAX_STYLE_TAGS}.
 *   <li>{@code description}: cắt còn {@value #DESCRIPTION_MAX} ký tự; rỗng → {@code null}.
 * </ul>
 */
public final class ImageAnalysisResultParser {

  /** UC40: bộ style tag cố định do server định nghĩa (tiếng Anh ngắn, ổn định cho FE dịch). */
  public static final List<String> STYLE_TAGS =
      List.of(
          "portrait",
          "street",
          "landscape",
          "architecture",
          "night",
          "warm-tone",
          "cool-tone",
          "high-contrast",
          "grainy",
          "black-and-white",
          "pastel",
          "vintage");

  public static final int MAX_STYLE_TAGS = 5;

  public static final int DESCRIPTION_MAX = 200;

  private static final Set<String> STYLE_TAG_SET = Set.copyOf(STYLE_TAGS);

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private ImageAnalysisResultParser() {}

  /**
   * Kết quả đã kiểm.
   *
   * @param filmStockId id dòng phim khớp danh sách; {@code null} nếu không khớp
   * @param confidence độ tin cậy 0..1 của {@code filmStockId}; {@code null} khi không có dòng phim
   * @param styleTags tag thuộc bộ cố định, có thể rỗng
   * @param description mô tả ngắn tiếng Việt, có thể {@code null}
   */
  public record ParsedResult(
      Long filmStockId, BigDecimal confidence, List<String> styleTags, String description) {}

  /** Tag có thuộc bộ cố định không (đúng chữ thường). */
  public static boolean isKnownStyleTag(String tag) {
    return tag != null && STYLE_TAG_SET.contains(tag);
  }

  /**
   * @param content nội dung model trả về
   * @param filmStockIdsByName tên dòng phim đã gửi cho model → id (khoá đã chuẩn hoá bằng {@link
   *     #normalizeName})
   */
  public static Optional<ParsedResult> parse(String content, Map<String, Long> filmStockIdsByName) {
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

    Long filmStockId = null;
    JsonNode stockNode = root.path("filmStock");
    if (stockNode.isString()) {
      filmStockId = filmStockIdsByName.get(normalizeName(stockNode.stringValue()));
    }
    BigDecimal confidence = filmStockId == null ? null : confidence(root.path("confidence"));

    List<String> tags = new ArrayList<>();
    JsonNode tagsNode = root.path("styleTags");
    if (tagsNode.isArray()) {
      Set<String> seen = new LinkedHashSet<>();
      for (JsonNode tagNode : tagsNode) {
        if (!tagNode.isString()) {
          continue;
        }
        String tag = tagNode.stringValue().strip().toLowerCase(Locale.ROOT);
        if (STYLE_TAG_SET.contains(tag) && seen.add(tag) && seen.size() <= MAX_STYLE_TAGS) {
          tags.add(tag);
        }
      }
    }

    JsonNode descriptionNode = root.path("description");
    String description =
        descriptionNode.isString() && !descriptionNode.stringValue().isBlank()
            ? truncate(descriptionNode.stringValue().strip())
            : null;
    return Optional.of(new ParsedResult(filmStockId, confidence, List.copyOf(tags), description));
  }

  /** Chuẩn hoá tên dòng phim để so khớp: chữ thường, gộp khoảng trắng. */
  public static String normalizeName(String name) {
    if (name == null) {
      return "";
    }
    return name.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
  }

  private static BigDecimal confidence(JsonNode node) {
    double value = node != null && node.isNumber() ? node.doubleValue() : 0.0;
    if (Double.isNaN(value)) {
      value = 0.0;
    }
    value = Math.max(0.0, Math.min(1.0, value));
    return BigDecimal.valueOf(value).setScale(3, RoundingMode.HALF_UP);
  }

  private static String truncate(String text) {
    if (text.codePointCount(0, text.length()) <= DESCRIPTION_MAX) {
      return text;
    }
    return text.substring(0, text.offsetByCodePoints(0, DESCRIPTION_MAX));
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
