package com.fa26se088.filmlink.service.payment;

import com.fa26se088.filmlink.dto.payment.response.PayAtLabCollectionResponse;
import java.time.Instant;

/**
 * UC31, BR-24, UH-22: nghiệp vụ bảng {@code payments} cho luồng thu tiền tại lab ({@code
 * PAY_AT_LAB}) của Service Order (tầng 2).
 */
public interface OrderPayAtLabPaymentService {

  /** UC31: ghi nhận lab đã thu tiền tại quầy (cho phép ghi lại tối đa 1 lần sau khi DISPUTED). */
  PayAtLabCollectionResponse recordOrderCollection(
      Long serviceOrderId,
      Long photographerAccountId,
      Long labOwnerAccountId,
      long amountVnd,
      Instant collectedAt,
      String note);

  /** UC31: Photographer xác nhận đã thanh toán tại lab ({@code AWAITING_CONFIRMATION → CONFIRMED}). */
  PayAtLabCollectionResponse confirmOrderCollection(
      Long serviceOrderId, Long photographerAccountId);

  /**
   * UC31: Photographer phản đối bản ghi thu tiền ({@code AWAITING_CONFIRMATION → DISPUTED}) và
   * phát {@code PayAtLabCollectionDisputedEvent}.
   */
  PayAtLabCollectionResponse disputeOrderCollection(
      Long serviceOrderId, Long photographerAccountId, String reason);

  /** Bản ghi thu tiền {@code PAY_AT_LAB} mới nhất của đơn ({@code null} nếu chưa có). */
  PayAtLabCollectionResponse getLatestCollection(Long serviceOrderId);

  /** BR-24 / UH-22: kiểm tra đơn đã có bản ghi {@code PAY_AT_LAB} trạng thái {@code CONFIRMED}. */
  boolean hasConfirmedCollection(Long serviceOrderId);

  /**
   * UC31 / UH-22: job ngày nhắc Photographer vào ngày 1, 3, 6 và cảnh báo Admin 1 lần duy nhất
   * khi quá hạn {@code confirmation_due_at}.
   */
  int processConfirmationReminders();
}
