package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.archive.response.RollScanStatusResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollContextResponse;
import com.fa26se088.filmlink.dto.payment.response.OrderPaymentSummaryResponse;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.ProcessingStageRecord;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.order.enums.ProcessingStage;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * UC22 (N-10): mọi dữ liệu đã nạp để dựng cây tiến trình của một đơn. Không truy vấn.
 *
 * @param rolls mọi cuộn của đơn, theo {@code roll_sequence}
 * @param films {@code filmRollId →} thông tin cuộn phim (N-05)
 * @param timeline {@code processing_stage_records} xếp tăng dần
 * @param scanStatuses {@code filmRollId →} tình trạng scan
 * @param archiveDeliveredAt {@code filmRollId → archive_rolls.delivered_at}; chỉ cần nạp khi {@link
 *     #mayHaveDeliveredScans}. Cột này được gán cả khi lab gửi link, nên chỉ đọc qua {@link
 *     #deliveredAt}
 * @param payment khoản thu mới nhất của đơn; {@code null} khi đơn chưa có giao dịch
 * @param receiptHandoverAt thời điểm bàn giao {@code RECEIVED_AT_LAB}; {@code null} khi chưa có. Chỉ
 *     đọc qua {@link #filmReceivedAt}
 * @param filmReturnPending {@link CancelledOrderFilmReturn#isPending}
 */
record OrderProgressData(
    ServiceOrder order,
    List<FilmRoll> rolls,
    Map<Long, FilmRollContextResponse> films,
    List<ProcessingStageRecord> timeline,
    Map<Long, RollScanStatusResponse> scanStatuses,
    Map<Long, Instant> archiveDeliveredAt,
    OrderPaymentSummaryResponse payment,
    Instant receiptHandoverAt,
    boolean filmReturnPending,
    Instant now) {

  private static final Set<ServiceOrderStatus> AFTER_SCAN_DELIVERY =
      Set.of(
          ServiceOrderStatus.AWAITING_TOP_UP,
          ServiceOrderStatus.READY_FOR_HANDOVER,
          ServiceOrderStatus.DELIVERED,
          ServiceOrderStatus.CLOSED);

  /** BR-36: đơn {@code SUSPENDED} tính tiến trình theo trạng thái trước khi tạm dừng. */
  static ServiceOrderStatus effectiveStatus(ServiceOrder order) {
    return order.getStatus() == ServiceOrderStatus.SUSPENDED
        ? order.getStatusBeforeSuspension()
        : order.getStatus();
  }

  /**
   * Đơn đã giao scan, hoặc đã huỷ ở {@code QC} nên có thể đã giao (UC60 cho huỷ khi {@code
   * AWAITING_TOP_UP}).
   */
  static boolean mayHaveDeliveredScans(ServiceOrder order, List<ProcessingStageRecord> timeline) {
    ServiceOrderStatus status = effectiveStatus(order);
    return AFTER_SCAN_DELIVERY.contains(status)
        || (status == ServiceOrderStatus.CANCELLED
            && ScanDeliveryPolicy.isStageReady(
                OrderStageTimeline.currentStage(OrderStageTimeline.latest(timeline))));
  }

  boolean cancelled() {
    return order.getStatus() == ServiceOrderStatus.CANCELLED;
  }

  boolean suspended() {
    return order.getStatus() == ServiceOrderStatus.SUSPENDED;
  }

  ProcessingStage currentStage() {
    return OrderStageTimeline.currentStage(OrderStageTimeline.latest(timeline));
  }

  /**
   * UC26: đơn đã giao scan. Đơn đã huỷ không còn giữ trạng thái cũ nên suy từ archive: lúc gửi link
   * {@code delivered_at ≤ link_verified_at}, chỉ lúc giao scan {@code delivered_at} mới được gán lại
   * thành lớn hơn.
   */
  boolean scansDelivered() {
    if (!cancelled()) {
      return AFTER_SCAN_DELIVERY.contains(effectiveStatus(order));
    }
    List<FilmRoll> received = ScanDeliveryPolicy.receivedRolls(rolls);
    return mayHaveDeliveredScans(order, timeline)
        && !received.isEmpty()
        && received.stream().allMatch(this::isDeliveredAfterLink);
  }

  private boolean isDeliveredAfterLink(FilmRoll roll) {
    Instant delivered = archiveDeliveredAt.get(roll.getId());
    RollScanStatusResponse scan = scanStatuses.get(roll.getId());
    return delivered != null
        && scan != null
        && scan.linkVerifiedAt() != null
        && delivered.isAfter(scan.linkVerifiedAt());
  }

  /** Mốc giao scan của một cuộn; {@code null} khi đơn chưa giao scan. */
  Instant deliveredAt(Long filmRollId) {
    return scansDelivered() ? archiveDeliveredAt.get(filmRollId) : null;
  }

  /**
   * UC23: lúc lab nhận phim. Không dùng {@code price_locked_at} vì cột này bị ghi lại mỗi lần tính
   * lại giá (BR-26); chỉ fallback về nó với dữ liệu cũ không có bản ghi bàn giao.
   */
  Instant filmReceivedAt() {
    return receiptHandoverAt != null ? receiptHandoverAt : order.getPriceLockedAt();
  }

  /** Khoản thu mới nhất của đơn đúng {@code purpose} và đã thành công. */
  boolean isPaid(PaymentPurpose purpose) {
    return payment != null
        && payment.purpose() == purpose
        && payment.status() == PaymentStatus.SUCCEEDED;
  }

  /** Thời điểm thành công của khoản thu mới nhất nếu {@link #isPaid}; khác → {@code null}. */
  Instant paidAt(PaymentPurpose purpose) {
    return isPaid(purpose) ? payment.succeededAt() : null;
  }

  /** BR-18: không còn phần khách phải trả thêm (đơn không ONLINE, hoặc đã chốt giá và đủ tiền). */
  boolean settled() {
    if (order.getPaymentMethod() != PaymentMethod.ONLINE) {
      return true;
    }
    long netPaid = payment == null ? 0L : payment.netPaidVnd();
    return order.getFinalTotalVnd() != null && order.getFinalTotalVnd() <= netPaid;
  }
}
