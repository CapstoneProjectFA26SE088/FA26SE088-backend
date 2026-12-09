package com.fa26se088.filmlink.service.ai.impl;

import com.fa26se088.filmlink.dto.common.profile.PaperSurface;
import com.fa26se088.filmlink.dto.common.profile.PrintProfile;
import com.fa26se088.filmlink.dto.common.profile.ProfileValidator;
import com.fa26se088.filmlink.dto.common.profile.ScanPrintProfile;
import com.fa26se088.filmlink.dto.common.profile.ScanProfile;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Đọc JSON LLM trả cho profile scan + in (UC77). Lớp thuần, không Spring.
 *
 * <ul>
 *   <li>JSON hỏng, thiếu {@code relevant}, thiếu trường số / {@code paperSurface}, giá trị không
 *       phải số hoặc bề mặt giấy lạ → {@link Optional#empty()} (service coi như LLM lỗi và dùng
 *       profile dự phòng).
 *   <li>{@code relevant = false} → {@link Parsed#relevant()} {@code false}, không đọc phần còn lại.
 *   <li>Số thập phân ở trường nguyên được làm tròn; giá trị <b>chưa</b> kẹp (service kẹp để biết
 *       trường nào bị kẹp).
 *   <li>Model chỉ giải thích trường khác 0 (và giấy khác LUSTRE); giải thích thiếu → chuỗi rỗng,
 *       service điền "Giữ nguyên" cho trường không đổi. Dài hơn {@value #EXPLANATION_MAX} ký tự →
 *       cắt.
 * </ul>
 */
public final class ScanPrintProfileParser {

  /** Mỗi câu giải thích tối đa 80 ký tự (giảm token output để kịp 5 giây). */
  public static final int EXPLANATION_MAX = 80;

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private ScanPrintProfileParser() {}

  /**
   * Kết quả đọc.
   *
   * @param relevant mô tả có nói về màu / look hay không
   * @param profile giá trị chưa kẹp; {@code null} khi {@code relevant = false}
   * @param explanations trường → câu giải thích (đủ 10 trường); rỗng khi {@code relevant = false}
   */
  public record Parsed(
      boolean relevant, ScanPrintProfile profile, Map<String, String> explanations) {}

  /** Đọc nội dung trả về của model; {@code empty} khi không dùng được. */
  public static Optional<Parsed> parse(String content) {
    if (content == null || content.isBlank()) {
      return Optional.empty();
    }
    JsonNode root;
    try {
      root = JSON.readTree(stripCodeFence(content));
    } catch (JacksonException ex) {
      return Optional.empty();
    }
    if (root == null || !root.isObject() || !root.path("relevant").isBoolean()) {
      return Optional.empty();
    }
    if (!root.path("relevant").booleanValue()) {
      return Optional.of(new Parsed(false, null, Map.of()));
    }
    JsonNode scan = root.path("scan");
    JsonNode print = root.path("print");
    if (!scan.isObject() || !print.isObject()) {
      return Optional.empty();
    }
    Integer temperature = intValue(scan.path(ProfileValidator.TEMPERATURE));
    Integer tint = intValue(scan.path(ProfileValidator.TINT));
    Integer saturation = intValue(scan.path(ProfileValidator.SATURATION));
    Integer contrast = intValue(scan.path(ProfileValidator.CONTRAST));
    JsonNode densityNode = scan.path(ProfileValidator.DENSITY);
    Integer brightness = intValue(print.path(ProfileValidator.BRIGHTNESS));
    Integer cyan = intValue(print.path(ProfileValidator.CYAN));
    Integer magenta = intValue(print.path(ProfileValidator.MAGENTA));
    Integer yellow = intValue(print.path(ProfileValidator.YELLOW));
    PaperSurface paperSurface = paperSurface(print.path(ProfileValidator.PAPER_SURFACE));
    if (temperature == null
        || tint == null
        || saturation == null
        || contrast == null
        || !densityNode.isNumber()
        || brightness == null
        || cyan == null
        || magenta == null
        || yellow == null
        || paperSurface == null) {
      return Optional.empty();
    }
    BigDecimal density = densityNode.decimalValue();
    ScanPrintProfile profile =
        new ScanPrintProfile(
            new ScanProfile(temperature, tint, saturation, contrast, density),
            new PrintProfile(brightness, cyan, magenta, yellow, paperSurface));
    return Optional.of(new Parsed(true, profile, explanations(root.path("explanations"))));
  }

  private static Map<String, String> explanations(JsonNode node) {
    Map<String, String> explanations = new LinkedHashMap<>();
    for (String field : ProfileValidator.FIELDS) {
      JsonNode value = node.isObject() ? node.path(field) : null;
      String text = value != null && value.isString() ? value.stringValue().strip() : "";
      explanations.put(field, truncate(text));
    }
    return Collections.unmodifiableMap(explanations);
  }

  /** Cắt theo code point để không tách đôi ký tự ngoài BMP. */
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

  private static PaperSurface paperSurface(JsonNode node) {
    if (node == null || !node.isString()) {
      return null;
    }
    try {
      return PaperSurface.valueOf(node.stringValue().strip().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return null;
    }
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
