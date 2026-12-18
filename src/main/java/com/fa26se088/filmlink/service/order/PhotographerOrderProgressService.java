package com.fa26se088.filmlink.service.order;

import com.fa26se088.filmlink.dto.order.response.PhotographerOrderProgressResponse;

/** UC25 (N-10): cây tiến trình đơn cho Photographer. Chỉ đọc. */
public interface PhotographerOrderProgressService {

  /**
   * Chín bước, công đoạn và cuộn phim của một đơn của chính mình.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ORDER_NOT_FOUND} (404) khi
   *     đơn không tồn tại hoặc của người khác
   */
  PhotographerOrderProgressResponse getProgress(Long photographerAccountId, Long orderId);
}
