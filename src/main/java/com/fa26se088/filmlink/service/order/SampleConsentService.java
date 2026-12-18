package com.fa26se088.filmlink.service.order;

import com.fa26se088.filmlink.dto.order.request.UpdateSampleConsentsRequest;
import com.fa26se088.filmlink.dto.order.response.RollSampleConsentsResponse;
import com.fa26se088.filmlink.dto.order.response.UpdateSampleConsentsResponse;

/**
 * UC74, BR-66: Photographer cho phép hoặc thu hồi việc lab dùng khung ảnh của mình làm ảnh mẫu.
 *
 * <p>Nằm ở domain order như {@link DigitalFilmArchiveService} vì quyền dựa trên chủ đơn và trạng
 * thái đơn; dữ liệu consent ở domain archive.
 */
public interface SampleConsentService {

  /**
   * Khung hiện hành của một cuộn kèm trạng thái consent.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ARCHIVE_ROLL_NOT_FOUND} (404)
   *     khi cuộn không tồn tại hoặc của người khác; {@code SCAN_CONSENT_NOT_ALLOWED} (409) khi đơn
   *     chưa {@code DELIVERED} / {@code CLOSED}
   */
  RollSampleConsentsResponse getRollConsents(Long photographerAccountId, Long archiveRollId);

  /**
   * Cấp và thu hồi consent trong một transaction: một khung sai thì không ghi gì. Cấp lại khi đang
   * có, thu hồi khi chưa có là idempotent.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code VALIDATION_ERROR} (400),
   *     {@code ARCHIVE_ROLL_NOT_FOUND} (404), {@code SCAN_CONSENT_NOT_ALLOWED} (409)
   */
  UpdateSampleConsentsResponse updateConsents(
      Long photographerAccountId, UpdateSampleConsentsRequest request);
}
