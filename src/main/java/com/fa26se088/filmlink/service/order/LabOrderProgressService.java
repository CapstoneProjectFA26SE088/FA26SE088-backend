package com.fa26se088.filmlink.service.order;

import com.fa26se088.filmlink.dto.order.response.LabOrderProgressResponse;

/** UC22 (N-10): cây tiến trình đơn cho Film Lab Owner. Chỉ đọc. */
public interface LabOrderProgressService {

  /**
   * Chín bước, công đoạn, cuộn phim và hành động hợp lệ của một đơn thuộc lab mình.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ORDER_NOT_FOUND} (404) khi
   *     đơn không tồn tại hoặc thuộc lab khác
   */
  LabOrderProgressResponse getProgress(Long ownerAccountId, Long orderId);
}
