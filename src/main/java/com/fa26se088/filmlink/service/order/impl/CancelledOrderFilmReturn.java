package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.delivery.response.FilmHandoverResponse;
import com.fa26se088.filmlink.entity.delivery.enums.HandoverPoint;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import java.time.Instant;
import java.util.List;

/**
 * BR-25, UC60 (B1-04): đơn đã huỷ sau khi lab nhận phim thì lab phải trả phim lại cho khách, kèm
 * ảnh bằng chứng.
 *
 * <p>Không có cột lưu "cần trả phim" (không thêm migration); trạng thái được <b>tính</b> từ {@code
 * film_handovers} đọc qua {@code FilmHandoverService}. Dùng chung cho {@link
 * ServiceOrderServiceImpl} và {@link LabServiceOrderServiceImpl} để hai phía không lệch nhau.
 */
final class CancelledOrderFilmReturn {

  private CancelledOrderFilmReturn() {}

  /**
   * {@code true} khi đơn {@code CANCELLED}, lab đã nhận phim ({@code RECEIVED_AT_LAB} có {@code
   * roll_count > 0}; B1-06: nhận 0 cuộn vẫn ghi bàn giao nhưng không có phim để trả) và chưa có
   * bàn giao trả phim ({@code COLLECTED_AT_LAB} / {@code RETURNED_TO_PHOTOGRAPHER}) từ thời điểm
   * huỷ trở đi.
   *
   * @param handovers các lần bàn giao của đơn ({@code FilmHandoverService#getByServiceOrderId})
   */
  static boolean isPending(ServiceOrder order, List<FilmHandoverResponse> handovers) {
    if (order.getStatus() != ServiceOrderStatus.CANCELLED || handovers == null) {
      return false;
    }
    boolean receivedAtLab =
        handovers.stream()
            .anyMatch(
                h ->
                    h.handoverPoint() == HandoverPoint.RECEIVED_AT_LAB
                        && h.rollCount() != null
                        && h.rollCount() > 0);
    if (!receivedAtLab) {
      return false;
    }
    Instant cancelledAt = order.getCancelledAt();
    return handovers.stream()
        .noneMatch(
            h ->
                (h.handoverPoint() == HandoverPoint.COLLECTED_AT_LAB
                        || h.handoverPoint() == HandoverPoint.RETURNED_TO_PHOTOGRAPHER)
                    && (cancelledAt == null
                        || h.occurredAt() == null
                        || !h.occurredAt().isBefore(cancelledAt)));
  }
}
