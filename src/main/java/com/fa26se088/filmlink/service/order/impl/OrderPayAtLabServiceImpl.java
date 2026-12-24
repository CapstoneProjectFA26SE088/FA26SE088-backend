package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.dto.payment.request.DisputePayAtLabRequest;
import com.fa26se088.filmlink.dto.payment.request.RecordOrderPayAtLabRequest;
import com.fa26se088.filmlink.dto.payment.response.PayAtLabCollectionResponse;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.order.OrderPayAtLabService;
import com.fa26se088.filmlink.service.payment.OrderPayAtLabPaymentService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Triển khai UC31 ở tầng {@code order} (tầng 3): kiểm quyền sở hữu, khoá dòng đơn, kiểm trạng thái
 * / số tiền / thời gian thu, rồi uỷ quyền ghi {@code payments} xuống tầng {@code payment} (tầng 2).
 */
@Service
@RequiredArgsConstructor
public class OrderPayAtLabServiceImpl implements OrderPayAtLabService {

  private static final Duration FUTURE_CLOCK_SKEW = Duration.ofMinutes(5);

  private static final Set<ServiceOrderStatus> COLLECTIBLE_STATUSES =
      Set.of(
          ServiceOrderStatus.AWAITING_MACHINE_ASSIGNMENT,
          ServiceOrderStatus.IN_PROCESSING,
          ServiceOrderStatus.AWAITING_TOP_UP,
          ServiceOrderStatus.READY_FOR_HANDOVER,
          ServiceOrderStatus.DELIVERED);

  private final ServiceOrderRepository serviceOrderRepository;
  private final LabAccessService labAccessService;
  private final FilmLabService filmLabService;
  private final OrderPayAtLabPaymentService orderPayAtLabPaymentService;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;

  @Override
  @Transactional
  public PayAtLabCollectionResponse recordCollection(
      Long ownerAccountId, Long orderId, RecordOrderPayAtLabRequest request) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    ServiceOrder order =
        serviceOrderRepository
            .findByIdAndFilmLabIdForUpdate(orderId, lab.getId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ."));

    if (order.getPaymentMethod() != PaymentMethod.PAY_AT_LAB) {
      throw new BusinessException(
          ErrorCode.PAY_AT_LAB_NOT_ALLOWED,
          "Chỉ áp dụng ghi nhận thu tiền tại lab cho đơn thanh toán PAY_AT_LAB.");
    }
    if (!COLLECTIBLE_STATUSES.contains(order.getStatus())) {
      throw new BusinessException(
          ErrorCode.PAY_AT_LAB_NOT_ALLOWED,
          "Không thể ghi nhận thu tiền tại lab khi đơn đang ở trạng thái "
              + order.getStatus().name()
              + ".");
    }

    long expectedAmount =
        order.getFinalTotalVnd() != null ? order.getFinalTotalVnd() : order.getEstimatedTotalVnd();
    if (request.amountVnd() != expectedAmount) {
      throw new BusinessException(
          ErrorCode.PAY_AT_LAB_AMOUNT_MISMATCH,
          "Số tiền thu tại lab phải khớp chính xác với giá trị đơn hàng ("
              + expectedAmount
              + " VND).");
    }

    Instant now = clock.instant();
    Instant collectedAt = request.collectedAt() != null ? request.collectedAt() : now;
    if (collectedAt.isAfter(now.plus(FUTURE_CLOCK_SKEW))) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR,
          "collectedAt",
          "Thời điểm thu tiền không được lớn hơn thời điểm hiện tại.");
    }
    if (order.getCreatedAt() != null && collectedAt.isBefore(order.getCreatedAt())) {
      throw BusinessException.ofField(
          ErrorCode.VALIDATION_ERROR,
          "collectedAt",
          "Thời điểm thu tiền không được sớm hơn thời điểm tạo đơn.");
    }

    PayAtLabCollectionResponse response =
        orderPayAtLabPaymentService.recordOrderCollection(
            order.getId(),
            order.getPhotographerAccountId(),
            ownerAccountId,
            request.amountVnd(),
            collectedAt,
            request.note());

    eventPublisher.publishEvent(
        new NotificationEvent(
            order.getPhotographerAccountId(),
            NotificationType.PAYMENT,
            "Lab đã ghi nhận thu tiền tại quầy",
            lab.getLabName()
                + " đã ghi nhận thu "
                + request.amountVnd()
                + " VND cho đơn "
                + order.getOrderCode()
                + ". Vui lòng xác nhận hoặc phản đối.",
            "/orders/" + order.getId()));

    return response;
  }

  @Override
  @Transactional
  public PayAtLabCollectionResponse confirmCollection(Long photographerAccountId, Long orderId) {
    ServiceOrder order =
        serviceOrderRepository
            .findByIdAndPhotographerAccountIdForUpdate(orderId, photographerAccountId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ."));

    if (order.getPaymentMethod() != PaymentMethod.PAY_AT_LAB) {
      throw new BusinessException(
          ErrorCode.PAY_AT_LAB_NOT_ALLOWED,
          "Chỉ áp dụng xác nhận thu tiền tại lab cho đơn thanh toán PAY_AT_LAB.");
    }

    PayAtLabCollectionResponse response =
        orderPayAtLabPaymentService.confirmOrderCollection(order.getId(), photographerAccountId);

    notifyLabOwner(
        order,
        "Khách đã xác nhận thanh toán tại lab",
        "Photographer đã xác nhận bản ghi thu tiền tại lab cho đơn " + order.getOrderCode() + ".");

    return response;
  }

  @Override
  @Transactional
  public PayAtLabCollectionResponse disputeCollection(
      Long photographerAccountId, Long orderId, DisputePayAtLabRequest request) {
    ServiceOrder order =
        serviceOrderRepository
            .findByIdAndPhotographerAccountIdForUpdate(orderId, photographerAccountId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.ORDER_NOT_FOUND, "Không tìm thấy đơn dịch vụ."));

    if (order.getPaymentMethod() != PaymentMethod.PAY_AT_LAB) {
      throw new BusinessException(
          ErrorCode.PAY_AT_LAB_NOT_ALLOWED,
          "Chỉ áp dụng phản đối thu tiền tại lab cho đơn thanh toán PAY_AT_LAB.");
    }

    PayAtLabCollectionResponse response =
        orderPayAtLabPaymentService.disputeOrderCollection(
            order.getId(), photographerAccountId, request.reason());

    notifyLabOwner(
        order,
        "Khách phản đối bản ghi thu tiền tại lab",
        "Photographer đã phản đối bản ghi thu tiền tại lab của đơn "
            + order.getOrderCode()
            + ". Hệ thống đã tạo khiếu nại tranh chấp thanh toán.");

    return response;
  }

  private void notifyLabOwner(ServiceOrder order, String title, String body) {
    OrderingFilmLabResponse lab = filmLabService.getLabForOrdering(order.getFilmLabId());
    if (lab != null && lab.ownerAccountId() != null) {
      eventPublisher.publishEvent(
          new NotificationEvent(
              lab.ownerAccountId(),
              NotificationType.PAYMENT,
              title,
              body,
              "/lab/orders/" + order.getId()));
    }
  }
}
