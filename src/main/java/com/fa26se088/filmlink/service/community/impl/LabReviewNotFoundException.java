package com.fa26se088.filmlink.service.community.impl;

import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * UC37: đơn chưa có đánh giá. Body 404 cho FE biết có hiện nút "Đánh giá lab" hay không ({@code
 * canReview}, {@code reasonIfNot}).
 *
 * <p>Là lớp riêng vì {@link BusinessException} không nhận property {@code null}, còn hợp đồng API
 * cần {@code reasonIfNot: null} khi được đánh giá.
 */
class LabReviewNotFoundException extends BusinessException {

  private final String reasonIfNot;

  /** {@code reasonIfNot} null nghĩa là đơn đánh giá được. */
  LabReviewNotFoundException(String reasonIfNot) {
    super(ErrorCode.REVIEW_NOT_FOUND, "Đơn này chưa có đánh giá.");
    this.reasonIfNot = reasonIfNot;
  }

  @Override
  public Map<String, Object> getProperties() {
    Map<String, Object> properties = new HashMap<>();
    properties.put("canReview", reasonIfNot == null);
    properties.put("reasonIfNot", reasonIfNot);
    return Collections.unmodifiableMap(properties);
  }
}
