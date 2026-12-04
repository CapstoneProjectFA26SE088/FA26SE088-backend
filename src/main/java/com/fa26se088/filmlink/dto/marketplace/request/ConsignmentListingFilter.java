package com.fa26se088.filmlink.dto.marketplace.request;

import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;

/**
 * Bộ lọc tin đăng ký gửi công khai (UC61). Trường {@code null} nghĩa là không lọc theo trường đó.
 *
 * @param sort {@code price} (giá tăng dần) hoặc {@code newest} (mới đăng trước); {@code null} thì
 *     dùng thứ tự mặc định của trang
 */
public record ConsignmentListingFilter(
    ConsignmentItemType itemType,
    Long minPriceVnd,
    Long maxPriceVnd,
    ConditionGrade grade,
    Long filmLabId,
    String sort) {

  public static ConsignmentListingFilter none() {
    return new ConsignmentListingFilter(null, null, null, null, null, null);
  }
}