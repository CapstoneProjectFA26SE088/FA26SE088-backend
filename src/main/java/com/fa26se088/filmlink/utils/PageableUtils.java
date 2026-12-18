package com.fa26se088.filmlink.utils;

import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

/** Chuẩn hoá tham số phân trang client gửi (CR-01, CR-02). */
public final class PageableUtils {

  /**
   * Số trang lớn nhất client được gửi. Với tối đa 100 bản ghi mỗi trang, offset vẫn nằm trong
   * {@code int}; vượt {@code int} thì Spring Data ném lỗi và request thành 500.
   */
  public static final int MAX_PAGE = 1_000_000;

  private PageableUtils() {}

  /**
   * CR-02: bỏ {@code sort} của client, thứ tự do câu truy vấn quyết định. HD-02: {@code page} vượt
   * {@link #MAX_PAGE} → 400.
   */
  public static Pageable unsorted(Pageable pageable) {
    if (pageable.getPageNumber() > MAX_PAGE) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR, "page", "Số trang phải từ 0 đến " + MAX_PAGE + ".");
    }
    return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
  }
}
