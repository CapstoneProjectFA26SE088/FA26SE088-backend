package com.fa26se088.filmlink.entity.marketplace.pricing.enums;

import java.util.Arrays;
import java.util.Optional;
import lombok.Getter;

/**
 * Hệ thống mã quy tắc thống nhất không chặn (Non-Blocking Rule Engine, Algo 6) của Reference Price
 * Engine V4.0.
 */
@Getter
public enum PricingRuleCode {
  /** Giá đề xuất nằm ngoài hàng rào Tukey mềm [L_soft, U_soft]. */
  PR_01("PR-01"),
  /** Giá đề xuất nằm ngoài hàng rào Tukey cực đoan [L_extreme, U_extreme]; cần giải trình. */
  PR_02("PR-02"),
  /** Độ tin cậy thấp (unique_sample_count < 3 hoặc confidence_score < mediumMin). */
  PR_03("PR-03"),
  /** Thiết bị hoặc quan sát PARTS_OR_REPAIR: không ngoại suy ngược lên thiết bị WORKING. */
  PR_04("PR-04"),
  /** Chỉ khớp ở mức biến thể tương đương hoặc danh mục dự phòng (S_match < 1.0). */
  PR_05("PR-05"),
  /** Độ phân tán thị trường cao (D = IQR / Q2 > dispersionHighThreshold). */
  PR_06("PR-06"),
  /** Chỉ sử dụng dữ liệu giá rao bán (ASKING_LISTING), chưa có đủ giao dịch thực. */
  PR_07("PR-07"),
  /** Cảnh báo cụm tin trùng lặp/spam gửi Admin (duplicate_ratio > tau_dup hoặc cùng seller >= 3). */
  PR_08("PR-08"),
  /** Dữ liệu tham khảo đã cũ (tuổi trung vị quan sát > staleObservationDays). */
  PR_09("PR-09"),
  /** Kích hoạt chế độ khởi động lạnh dùng dữ liệu NEEDS_REVIEW do thiếu mẫu ELIGIBLE. */
  PR_10("PR-10");

  private final String code;

  PricingRuleCode(String code) {
    this.code = code;
  }

  /** Chuyển đổi từ chuỗi mã quy tắc ("PR-01".."PR-10") sang enum. */
  public static Optional<PricingRuleCode> fromCode(String rawCode) {
    if (rawCode == null) {
      return Optional.empty();
    }
    return Arrays.stream(values()).filter(v -> v.code.equals(rawCode)).findFirst();
  }
}
