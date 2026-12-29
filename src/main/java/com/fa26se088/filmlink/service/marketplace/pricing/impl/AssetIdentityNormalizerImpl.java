package com.fa26se088.filmlink.service.marketplace.pricing.impl;

import com.fa26se088.filmlink.service.marketplace.pricing.AssetIdentityNormalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Triển khai Layer 1 (V4 Algo 1): bộ lọc từ khóa nhiễu, chuẩn hóa model, danh sách máy ống kính cố
 * định (fixed-lens whitelist) và phát hiện combo.
 */
@Component
public class AssetIdentityNormalizerImpl implements AssetIdentityNormalizer {

  private static final List<String> NEGATIVE_KEYWORDS =
      List.of(
          "camcorder",
          "handycam",
          "máy quay",
          "may quay",
          "video camera",
          "minidv",
          "boya",
          "rode",
          "microphone",
          "thu âm",
          "thu am",
          "sxs",
          "lexar",
          "sd card",
          "cf card",
          "thẻ nhớ",
          "the nho",
          "tripod",
          "chân máy",
          "chan may",
          "projector",
          "máy chiếu",
          "may chieu",
          "charger",
          "r2cr5",
          "bộ sạc",
          "bo sac",
          "cục sạc",
          "cuc sac",
          "sạc pin",
          "sac pin",
          "pin sạc",
          "pin sac");

  private static final Pattern STANDALONE_MIC_PATTERN =
      Pattern.compile("(?i)(^|\\W)mic(\\W|$)");

  private static final List<String> FIXED_LENS_WHITELIST_KEYS =
      List.of(
          "KONICAC35EF",
          "C35EF",
          "CANONETQL17",
          "CANONETQL17GIII",
          "QL17GIII",
          "NIKONONETOUCH200",
          "ONETOUCH200",
          "OLYMPUSMJU",
          "OLYMPUSXA",
          "ROLLEI35",
          "YASHICAELECTRO35");

  private static final List<String> COMBO_KEYWORDS =
      List.of("đi kèm", "di kem", "kèm", "+ len", "+ lens", "with lens", "combo");

  /** Dấu cộng tách hai thiết bị trong tên combo thực tế (vd: "Canon AE-1 Program + FD 50mm f/1.4"). */
  private static final Pattern PLUS_COMBO_PATTERN = Pattern.compile("\\s\\+\\s");

  private static final List<String> KNOWN_BRANDS =
      List.of(
          "canon",
          "nikon",
          "minolta",
          "olympus",
          "pentax",
          "konica",
          "yashica",
          "leica",
          "contax",
          "rollei",
          "hasselblad",
          "mamiya",
          "fujifilm",
          "fuji",
          "ricoh",
          "praktica",
          "zenit",
          "sigma",
          "tamron",
          "tokina",
          "zeiss",
          "voigtlander");

  private static final List<String> NOISE_PHRASES =
      List.of(
          "máy ảnh film",
          "may anh film",
          "máy ảnh phim",
          "may anh phim",
          "máy film",
          "may film",
          "máy phim",
          "may phim",
          "fullbox",
          "full box",
          "likenew",
          "like new",
          "ngoại hình đẹp",
          "ngoai hinh dep",
          "đẹp",
          "hoạt động tốt",
          "hoat dong tot",
          "ship cod",
          "giá rẻ",
          "gia re",
          "chính hãng",
          "chinh hang",
          "body");

  private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^A-Z0-9]+");

  @Override
  public NormalizedAssetResult normalize(
      String brand, String rawModel, String lensMount, boolean explicitComboFlag) {
    String combined = combine(brand, rawModel);
    boolean noise = isNoise(combined);
    boolean whitelisted = isFixedLensWhitelisted(brand, rawModel);
    boolean combo = !whitelisted && (explicitComboFlag || isComboBundle(combined, false));
    String normalizedBrand = normalizeBrand(brand);
    String normalizedModel = normalizeModelName(brand, rawModel);
    String sanitizedMount = sanitizeLensMount(lensMount, whitelisted);
    return new NormalizedAssetResult(
        normalizedBrand, normalizedModel, sanitizedMount, noise, whitelisted, combo);
  }

  @Override
  public String normalizeModelName(String brand, String rawModel) {
    if (rawModel == null || rawModel.isBlank()) {
      return null;
    }
    String cleaned = rawModel.strip().toLowerCase(Locale.ROOT);
    for (String phrase : NOISE_PHRASES) {
      cleaned = cleaned.replace(phrase, " ");
    }
    cleaned = cleaned.strip();
    if (brand != null && !brand.isBlank()) {
      String brandLower = brand.strip().toLowerCase(Locale.ROOT);
      if (cleaned.startsWith(brandLower)
          && cleaned.length() > brandLower.length()
          && !Character.isLetterOrDigit(cleaned.charAt(brandLower.length()))) {
        cleaned = cleaned.substring(brandLower.length()).strip();
      }
    }
    String upper = cleaned.toUpperCase(Locale.ROOT);
    String compact = NON_ALPHANUMERIC.matcher(upper).replaceAll("");
    return compact.isEmpty() ? null : compact;
  }

  @Override
  public boolean isNoise(String rawText) {
    if (rawText == null || rawText.isBlank()) {
      return false;
    }
    String lower = rawText.toLowerCase(Locale.ROOT);
    for (String keyword : NEGATIVE_KEYWORDS) {
      if (lower.contains(keyword)) {
        return true;
      }
    }
    return STANDALONE_MIC_PATTERN.matcher(lower).find();
  }

  @Override
  public boolean isFixedLensWhitelisted(String brand, String rawModel) {
    String combined = combine(brand, rawModel);
    if (combined.isBlank()) {
      return false;
    }
    String compact = NON_ALPHANUMERIC.matcher(combined.toUpperCase(Locale.ROOT)).replaceAll("");
    for (String key : FIXED_LENS_WHITELIST_KEYS) {
      if (compact.contains(key)) {
        return true;
      }
    }
    return false;
  }

  @Override
  public boolean isComboBundle(String rawText, boolean whitelisted) {
    if (whitelisted || rawText == null || rawText.isBlank()) {
      return false;
    }
    String lower = rawText.toLowerCase(Locale.ROOT);
    if (lower.contains("&") || PLUS_COMBO_PATTERN.matcher(lower).find()) {
      return true;
    }
    for (String keyword : COMBO_KEYWORDS) {
      if (lower.contains(keyword)) {
        return true;
      }
    }
    int brandCount = 0;
    for (String brand : KNOWN_BRANDS) {
      Pattern brandPattern = Pattern.compile("(?i)(^|\\W)" + Pattern.quote(brand) + "(\\W|$)");
      if (brandPattern.matcher(lower).find()) {
        brandCount++;
        if (brandCount >= 2) {
          return true;
        }
      }
    }
    return false;
  }

  private String normalizeBrand(String brand) {
    if (brand == null || brand.isBlank()) {
      return null;
    }
    return brand.strip().toUpperCase(Locale.ROOT);
  }

  private String sanitizeLensMount(String lensMount, boolean whitelisted) {
    if (whitelisted || lensMount == null || lensMount.isBlank()) {
      return null;
    }
    return lensMount.strip().toUpperCase(Locale.ROOT);
  }

  private String combine(String brand, String rawModel) {
    String b = brand == null ? "" : brand.strip();
    String m = rawModel == null ? "" : rawModel.strip();
    if (b.isEmpty()) {
      return m;
    }
    if (m.isEmpty()) {
      return b;
    }
    return b + " " + m;
  }
}
