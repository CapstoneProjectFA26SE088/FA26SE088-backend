package com.fa26se088.filmlink.service.order.impl;

import static com.fa26se088.filmlink.service.order.impl.ServiceOrderServiceImpl.NOTIFICATION_TIME;
import static com.fa26se088.filmlink.service.order.impl.ServiceOrderServiceImpl.VIETNAM_ZONE;

import com.fa26se088.filmlink.dto.archive.response.RollScanStatusResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollContextResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollWarningResponse;
import com.fa26se088.filmlink.dto.order.response.OrderProgressBlockedResponse;
import com.fa26se088.filmlink.dto.order.response.OrderProgressRollResponse;
import com.fa26se088.filmlink.dto.order.response.OrderProgressRollSummaryResponse;
import com.fa26se088.filmlink.dto.order.response.OrderProgressStageResponse;
import com.fa26se088.filmlink.dto.order.response.OrderProgressState;
import com.fa26se088.filmlink.dto.order.response.OrderProgressStepCode;
import com.fa26se088.filmlink.dto.order.response.OrderProgressStepResponse;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.FilmRollStatus;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.order.enums.ProcessingStage;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * UC22 (N-10): quy tắc dựng chín bước, sáu công đoạn và danh sách cuộn của cây tiến trình đơn. Hàm
 * thuần, tất định, không truy vấn. Dùng chung cho mọi {@link ProgressAudience}: mã và trạng thái
 * bước giống nhau, chỉ nhãn và ghi chú khác; hành động ở {@link LabOrderActionFactory} và {@link
 * AdminOrderActionFactory}.
 */
final class OrderProgressFactory {

  private static final String SUSPENDED_REASON =
      "Tài khoản liên quan tới đơn đang bị khoá (BR-36). Admin sẽ xử lý.";

  private static final String SUSPENDED_REASON_FOR_PHOTOGRAPHER =
      "Đơn đang tạm dừng vì tài khoản liên quan bị khoá. Quản trị viên sẽ xử lý.";

  private OrderProgressFactory() {}

  /**
   * Bước {@code CURRENT} của đơn. {@code null} khi đơn {@code CLOSED}, hoặc {@code CANCELLED} và
   * không còn phải trả phim (BR-25).
   */
  static OrderProgressStepCode currentStep(OrderProgressData data) {
    return switch (OrderProgressData.effectiveStatus(data.order())) {
      case AWAITING_PAYMENT -> OrderProgressStepCode.PAYMENT;
      case AWAITING_LAB_CONFIRMATION -> OrderProgressStepCode.LAB_CONFIRMATION;
      case AWAITING_FILM -> OrderProgressStepCode.FILM_RECEIPT;
      case AWAITING_MACHINE_ASSIGNMENT -> OrderProgressStepCode.MACHINE_ASSIGNMENT;
      case IN_PROCESSING -> OrderProgressStepCode.PROCESSING;
      case AWAITING_TOP_UP -> OrderProgressStepCode.TOP_UP;
      case READY_FOR_HANDOVER -> OrderProgressStepCode.FILM_RETURN;
      case DELIVERED -> OrderProgressStepCode.CLOSED;
      case CANCELLED -> data.filmReturnPending() ? OrderProgressStepCode.FILM_RETURN : null;
      case CLOSED, SUSPENDED -> null;
    };
  }

  /** BR-36: chỉ có khi đơn {@code SUSPENDED}. Đơn không lưu lý do nên trả câu cố định. */
  static OrderProgressBlockedResponse blocked(
      OrderProgressData data, ProgressAudience audience) {
    return data.suspended()
        ? new OrderProgressBlockedResponse(
            audience == ProgressAudience.PHOTOGRAPHER
                ? SUSPENDED_REASON_FOR_PHOTOGRAPHER
                : SUSPENDED_REASON,
            data.order().getStatusBeforeSuspension())
        : null;
  }

  /** Luôn đủ chín bước, theo thứ tự khai báo của {@link OrderProgressStepCode}. */
  static List<OrderProgressStepResponse> steps(
      OrderProgressData data, ProgressAudience audience) {
    OrderProgressStepCode current = currentStep(data);
    OrderProgressStepCode cancelledAt = data.cancelled() ? cancelledStep(data) : null;
    List<OrderProgressStepResponse> steps = new ArrayList<>();
    for (OrderProgressStepCode step : OrderProgressStepCode.values()) {
      OrderProgressState state =
          data.cancelled()
              ? cancelledOrderState(step, current, cancelledAt, data)
              : activeOrderState(step, current, data);
      Instant dueAt = state == OrderProgressState.CURRENT ? dueAt(step, data.order()) : null;
      steps.add(
          new OrderProgressStepResponse(
              step,
              audience == ProgressAudience.PHOTOGRAPHER
                  ? photographerLabel(step)
                  : step.getLabel(),
              state,
              state == OrderProgressState.DONE ? doneAt(step, data) : null,
              dueAt,
              dueAt != null && data.now().isAfter(dueAt),
              step == cancelledAt
                  ? cancellationNote(data.order())
                  : note(step, state, data, audience),
              step == OrderProgressStepCode.PROCESSING ? stages(data) : List.of()));
    }
    return steps;
  }

  /** UC25: nhãn bước theo góc nhìn khách; nhãn của lab và Admin ở {@link OrderProgressStepCode}. */
  private static String photographerLabel(OrderProgressStepCode step) {
    return switch (step) {
      case PAYMENT -> "Thanh toán";
      case LAB_CONFIRMATION -> "Lab xác nhận";
      case FILM_RECEIPT -> "Gửi phim tới lab";
      case MACHINE_ASSIGNMENT -> "Lab xếp lịch";
      case PROCESSING -> "Đang xử lý";
      case SCAN_DELIVERY -> "Nhận scan";
      case TOP_UP -> "Thanh toán thêm";
      case FILM_RETURN -> "Nhận lại phim";
      case CLOSED -> "Hoàn tất";
    };
  }

  private static OrderProgressState activeOrderState(
      OrderProgressStepCode step, OrderProgressStepCode current, OrderProgressData data) {
    if (step == current) {
      return OrderProgressState.CURRENT;
    }
    if (isPaidAtLab(step, data)) {
      return OrderProgressState.SKIPPED;
    }
    boolean passed = current == null || step.compareTo(current) < 0;
    if (step == OrderProgressStepCode.TOP_UP && (passed || data.settled())) {
      // BR-18: khách có thể trả thêm sớm, trước khi lab giao scan.
      return data.isPaid(PaymentPurpose.ORDER_TOP_UP)
          ? OrderProgressState.DONE
          : OrderProgressState.SKIPPED;
    }
    return passed ? OrderProgressState.DONE : OrderProgressState.UPCOMING;
  }

  private static OrderProgressState cancelledOrderState(
      OrderProgressStepCode step,
      OrderProgressStepCode current,
      OrderProgressStepCode cancelledAt,
      OrderProgressData data) {
    if (step == current) {
      return OrderProgressState.CURRENT;
    }
    if (isPaidAtLab(step, data)) {
      return OrderProgressState.SKIPPED;
    }
    return step.compareTo(cancelledAt) < 0 ? OrderProgressState.DONE : OrderProgressState.CANCELLED;
  }

  private static boolean isPaidAtLab(OrderProgressStepCode step, OrderProgressData data) {
    return step == OrderProgressStepCode.PAYMENT
        && data.order().getPaymentMethod() == PaymentMethod.PAY_AT_LAB;
  }

  /**
   * Bước đang dở lúc đơn bị huỷ. Đơn {@code CANCELLED} không giữ trạng thái cũ nên suy từ mốc cuối
   * cùng đã ghi; {@code lab_response_due_at} chỉ có khi đơn đã tới lab.
   */
  private static OrderProgressStepCode cancelledStep(OrderProgressData data) {
    if (data.scansDelivered()) {
      return OrderProgressStepCode.TOP_UP;
    }
    if (data.order().getMachineAssignmentConfirmedAt() != null) {
      return OrderProgressStepCode.PROCESSING;
    }
    if (data.order().getPriceLockedAt() != null) {
      return OrderProgressStepCode.MACHINE_ASSIGNMENT;
    }
    if (data.order().getAcceptedAt() != null) {
      return OrderProgressStepCode.FILM_RECEIPT;
    }
    return data.order().getLabResponseDueAt() != null
        ? OrderProgressStepCode.LAB_CONFIRMATION
        : OrderProgressStepCode.PAYMENT;
  }

  private static Instant doneAt(OrderProgressStepCode step, OrderProgressData data) {
    ServiceOrder order = data.order();
    return switch (step) {
      case PAYMENT -> data.paidAt(PaymentPurpose.ORDER_PAYMENT);
      case LAB_CONFIRMATION -> order.getAcceptedAt();
      case FILM_RECEIPT -> data.filmReceivedAt();
      case MACHINE_ASSIGNMENT -> order.getMachineAssignmentConfirmedAt();
      case PROCESSING -> OrderStageTimeline.recordedAt(data.timeline(), data.currentStage());
      case SCAN_DELIVERY ->
          ScanDeliveryPolicy.receivedRolls(data.rolls()).stream()
              .map(roll -> data.deliveredAt(roll.getId()))
              .filter(Objects::nonNull)
              .min(Instant::compareTo)
              .orElse(null);
      case TOP_UP -> data.paidAt(PaymentPurpose.ORDER_TOP_UP);
      case FILM_RETURN -> order.getDeliveredAt();
      case CLOSED -> order.getClosedAt();
    };
  }

  private static Instant dueAt(OrderProgressStepCode step, ServiceOrder order) {
    return switch (step) {
      case LAB_CONFIRMATION -> order.getLabResponseDueAt();
      case PROCESSING, SCAN_DELIVERY -> order.getPromisedReturnAt();
      default -> null;
    };
  }

  private static String note(
      OrderProgressStepCode step,
      OrderProgressState state,
      OrderProgressData data,
      ProgressAudience audience) {
    if (state == OrderProgressState.SKIPPED) {
      return step == OrderProgressStepCode.PAYMENT ? "Thanh toán tại lab" : "Không phát sinh";
    }
    if (state != OrderProgressState.CURRENT) {
      return null;
    }
    if (data.suspended()) {
      return "Đơn đang bị tạm dừng";
    }
    boolean forPhotographer = audience == ProgressAudience.PHOTOGRAPHER;
    if (data.cancelled()) {
      return forPhotographer
          ? "Đơn đã huỷ sau khi lab nhận phim: lab sẽ trả lại phim cho bạn"
          : "Đơn đã huỷ sau khi nhận phim: cần trả phim cho khách (BR-25)";
    }
    return switch (step) {
      case PAYMENT ->
          forPhotographer ? "Đang chờ bạn thanh toán" : "Đang chờ khách thanh toán";
      case TOP_UP -> forPhotographer ? "Đang chờ bạn trả thêm" : "Đang chờ khách trả thêm";
      case CLOSED ->
          forPhotographer ? "Đang chờ bạn xác nhận đã nhận" : "Đang chờ khách xác nhận đã nhận";
      default -> null;
    };
  }

  private static String cancellationNote(ServiceOrder order) {
    String reason =
        order.getRejectionReason() != null
            ? "Lab từ chối: " + order.getRejectionReason()
            : "Đơn đã huỷ: " + order.getCancellationReason();
    return reason
        + " (lúc "
        + NOTIFICATION_TIME.format(order.getCancelledAt().atZone(VIETNAM_ZONE))
        + ")";
  }

  /** BR-07: luôn đủ sáu công đoạn. Đơn bị huỷ: công đoạn đã ghi là {@code DONE}. */
  private static List<OrderProgressStageResponse> stages(OrderProgressData data) {
    return Arrays.stream(ProcessingStage.values())
        .map(
            stage -> {
              OrderProgressState state = stageState(stage, data);
              boolean reached =
                  state == OrderProgressState.DONE || state == OrderProgressState.CURRENT;
              return new OrderProgressStageResponse(
                  stage,
                  stage.getVietnameseName(),
                  state,
                  reached ? OrderStageTimeline.recordedAt(data.timeline(), stage) : null);
            })
        .toList();
  }

  private static OrderProgressState stageState(ProcessingStage stage, OrderProgressData data) {
    ProcessingStage current = data.currentStage();
    boolean started = data.order().getMachineAssignmentConfirmedAt() != null;
    if (!started || stage.compareTo(current) > 0) {
      return data.cancelled() ? OrderProgressState.CANCELLED : OrderProgressState.UPCOMING;
    }
    return stage == current && !data.cancelled() && !data.scansDelivered()
        ? OrderProgressState.CURRENT
        : OrderProgressState.DONE;
  }

  static List<OrderProgressRollResponse> rolls(OrderProgressData data) {
    return data.rolls().stream()
        .map(
            roll -> {
              FilmRollContextResponse film = data.films().get(roll.getId());
              RollScanStatusResponse scan = data.scanStatuses().get(roll.getId());
              boolean received = roll.getStatus() == FilmRollStatus.RECEIVED;
              return new OrderProgressRollResponse(
                  roll.getId(),
                  roll.getRollSequence(),
                  displayName(film),
                  roll.getStatus(),
                  scan.previewCount(),
                  scan.hasVerifiedLink(),
                  isReadyForDelivery(roll, data),
                  received ? data.deliveredAt(roll.getId()) : null,
                  film.warnings().stream().map(FilmRollWarningResponse::code).toList());
            })
        .toList();
  }

  static OrderProgressRollSummaryResponse rollSummary(OrderProgressData data) {
    return new OrderProgressRollSummaryResponse(
        data.rolls().size(),
        count(data, FilmRollStatus.RECEIVED),
        count(data, FilmRollStatus.NOT_RECEIVED),
        count(data, FilmRollStatus.DAMAGED),
        (int) data.rolls().stream().filter(roll -> isReadyForDelivery(roll, data)).count());
  }

  private static int count(OrderProgressData data, FilmRollStatus status) {
    return (int) data.rolls().stream().filter(roll -> roll.getStatus() == status).count();
  }

  /** BR-08: cùng điều kiện với {@code deliverScans}; cuộn không {@code RECEIVED} → false. */
  private static boolean isReadyForDelivery(FilmRoll roll, OrderProgressData data) {
    List<FilmRoll> received = ScanDeliveryPolicy.receivedRolls(List.of(roll));
    return !received.isEmpty()
        && ScanDeliveryPolicy.incompleteRolls(received, data.scanStatuses()).isEmpty();
  }

  /** {@code "Kodak Portra 400 · 120 · C-41 · Push +1"}; tráng chuẩn thì bỏ phần cuối. */
  private static String displayName(FilmRollContextResponse film) {
    String name =
        String.join(
            " · ", film.displayName(), film.format().displayName(), film.process().displayName());
    return film.pushPullStops() == 0 ? name : name + " · " + film.pushPullLabel();
  }
}
