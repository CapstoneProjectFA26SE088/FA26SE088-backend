package com.fa26se088.filmlink.service.marketplace.pricing;

/**
 * Layer 1 (V4 Algo 1): Chuẩn hóa danh tính thiết bị ảnh phim, lọc nhiễu (negative keywords), bảo vệ
 * danh sách máy ống kính cố định (fixed-lens whitelist) và phát hiện tin combo.
 */
public interface AssetIdentityNormalizer {

  /** Kết quả chuẩn hóa đầy đủ cho một thiết bị hoặc quan sát giá. */
  record NormalizedAssetResult(
      String normalizedBrand,
      String normalizedModel,
      String sanitizedLensMount,
      boolean noise,
      boolean fixedLensWhitelisted,
      boolean comboBundle) {}

  /** Chuẩn hóa đầy đủ danh tính thiết bị từ dữ liệu đầu vào. */
  NormalizedAssetResult normalize(
      String brand, String rawModel, String lensMount, boolean explicitComboFlag);

  /** Chuẩn hóa tên model thành khóa so khớp ổn định (VD: {@code F-601} -> {@code F601}). */
  String normalizeModelName(String brand, String rawModel);

  /** Kiểm tra chuỗi đầu vào có chứa từ khóa nhiễu (camcorder, mic, tripod, thẻ nhớ, sạc...). */
  boolean isNoise(String rawText);

  /** Kiểm tra thiết bị có nằm trong danh sách ống kính cố định (tránh gán nhầm ngàm EF/combo). */
  boolean isFixedLensWhitelisted(String brand, String rawModel);

  /** Kiểm tra chuỗi đầu vào có mô tả combo/bộ nhiều món không (bỏ qua nếu thuộc whitelist). */
  boolean isComboBundle(String rawText, boolean whitelisted);
}
