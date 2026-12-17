package com.fa26se088.filmlink.dto.ai.response;

/**
 * UC18: năm tiêu chí chấm điểm gợi ý Film Lab. Thứ tự khai báo là thứ tự trả ra trong {@code
 * criteria[]}.
 */
public enum RecommendationCriterionCode {
  PROFILE_MATCH("Khớp nhu cầu"),
  DISTANCE("Khoảng cách"),
  RATING("Đánh giá của khách"),
  ON_TIME("Trả đúng hạn"),
  ORDER_HISTORY("Bạn từng đặt");

  private final String label;

  RecommendationCriterionCode(String label) {
    this.label = label;
  }

  /** Tên tiếng Việt hiển thị cho người dùng. */
  public String label() {
    return label;
  }
}
