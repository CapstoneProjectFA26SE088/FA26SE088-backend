package com.fa26se088.filmlink.service.order;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentResponse;
import com.fa26se088.filmlink.dto.order.request.AnswerScheduleChangeRequest;
import com.fa26se088.filmlink.dto.order.request.CancelServiceOrderRequest;
import com.fa26se088.filmlink.dto.order.request.CreateServiceOrderRequest;
import com.fa26se088.filmlink.dto.order.request.SearchServiceOrderRequest;
import com.fa26se088.filmlink.dto.order.response.CancellationQuoteResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderDetailResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderSummaryResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderCreationResult;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderQuoteResponse;
import com.fa26se088.filmlink.entity.order.enums.SystemCancellationReason;

/**
 * UC20: Photographer báo giá và tạo Service Order. Mọi method nhận {@code photographerAccountId}
 * của tài khoản đang đăng nhập (role PHOTOGRAPHER hoặc PHOTOGRAPHY_EXPERT, kiểm ở controller).
 */
public interface ServiceOrderService {

  /** UC20: báo giá từng cuộn, tổng tạm tính và ngày dự kiến trả. Không ghi DB. */
  ServiceOrderQuoteResponse quote(Long photographerAccountId, CreateServiceOrderRequest request);

  /**
   * UC20: tạo đơn kèm các cuộn, chụp giá vào cuộn. Gửi lại cùng {@code idempotencyKey} thì trả đơn
   * đã có ({@code created = false}), không tạo thêm (NFR-REL-02).
   */
  ServiceOrderCreationResult create(Long photographerAccountId, CreateServiceOrderRequest request);

  /** UC20, UC30: tạo đơn kèm IP người gọi để tạo link thanh toán VNPay cho đơn {@code ONLINE}. */
  default ServiceOrderCreationResult create(
      Long photographerAccountId, CreateServiceOrderRequest request, String clientIp) {
    return create(photographerAccountId, request);
  }

  /**
   * UC72: Photographer trả lời thay đổi lịch do sự cố máy của đơn mình. {@code WAIT}: giữ đơn với
   * ngày hẹn mới; {@code CANCEL}: huỷ đơn và hoàn 100% (qua {@link #cancelBySystem} với {@link
   * SystemCancellationReason#SCHEDULE_CHANGE_DECLINED}, cùng transaction).
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ORDER_NOT_FOUND} (404) khi
   *     đơn không thuộc Photographer, {@code ORDER_OPTION_NOT_SUPPORTED} (422) với {@code TRANSFER}
   */
  void answerScheduleChange(
      Long photographerAccountId,
      Long orderId,
      Long scheduleChangeId,
      AnswerScheduleChangeRequest request);

  /** UC25: đơn của Photographer, mới nhất trước, lọc tuỳ chọn theo trạng thái (CR-01, CR-02). */
  PageResponse<ServiceOrderSummaryResponse> getMyOrders(
      Long photographerAccountId, SearchServiceOrderRequest request);

  /**
   * UC25: chi tiết một đơn của Photographer kèm dòng thời gian công đoạn và bàn giao.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ORDER_NOT_FOUND} (404) khi
   *     đơn không tồn tại hoặc không thuộc Photographer
   */
  ServiceOrderDetailResponse getMyOrder(Long photographerAccountId, Long orderId);

  /** Admin xem chi tiết bất kỳ đơn dịch vụ nào (không giới hạn chủ đơn). */
  ServiceOrderDetailResponse getOrderDetailForAdmin(Long orderId);

  /**
   * UC28: Photographer xác nhận đã nhận phim (hoặc đồng ý lab giữ âm bản) của đơn {@code
   * DELIVERED} → {@code CLOSED}.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ORDER_NOT_FOUND} (404) khi
   *     đơn không tồn tại hoặc không thuộc Photographer, {@code ORDER_STATUS_CONFLICT} (409) khi đơn
   *     không ở {@code DELIVERED}
   */
  ServiceOrderDetailResponse confirmReceipt(Long photographerAccountId, Long orderId);

  /**
   * UC60, BR-38, MSG07: báo giá huỷ đơn (số đã trả, phí, số hoàn, có phải trả phim không); không
   * ghi DB. Dùng chung cách tính với {@link #cancel}.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ORDER_NOT_FOUND} (404) khi
   *     đơn không tồn tại hoặc không thuộc Photographer
   */
  CancellationQuoteResponse cancellationQuote(Long photographerAccountId, Long orderId);

  /**
   * UC60, BR-38: Photographer huỷ đơn → {@code CANCELLED}. Trước khi lab nhận phim ({@code
   * AWAITING_PAYMENT}, {@code AWAITING_LAB_CONFIRMATION}, {@code AWAITING_FILM}): không mất phí.
   * Sau khi lab nhận phim ({@code AWAITING_MACHINE_ASSIGNMENT}, {@code IN_PROCESSING}, {@code
   * AWAITING_TOP_UP}): phí {@code ORDER_CANCELLATION_FEE_RATE}% số đã trả, hoàn phần còn lại, lab
   * phải trả phim (BR-25).
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ORDER_NOT_FOUND} (404) khi
   *     đơn không tồn tại hoặc không thuộc Photographer, {@code ORDER_STATUS_CONFLICT} (409) khi
   *     đơn đã có kết quả ({@code READY_FOR_HANDOVER}, {@code DELIVERED}, {@code CLOSED}), bị tạm
   *     ngưng hoặc đã huỷ
   */
  ServiceOrderDetailResponse cancel(
      Long photographerAccountId, Long orderId, CancelServiceOrderRequest request);

  /**
   * Huỷ đơn do hệ thống hoặc do sự kiện của domain khác (job, sự cố máy, lab không phản hồi…).
   * Hoàn 100% số đã trả, nhả công suất đã phân bổ, ghi audit, báo Photographer và chủ lab.
   * Huỷ mọi payment PENDING của đơn (kể cả link ORDER_TOP_UP). Idempotent: đơn đã CANCELLED thì
   * không làm gì. Đơn READY_FOR_HANDOVER / DELIVERED / CLOSED (BR-38: đã có kết quả) hoặc
   * SUSPENDED (BR-36) → 409 ORDER_STATUS_CONFLICT.
   * Tham gia transaction đang mở hoặc tự mở (REQUIRED) — gọi được từ job lẫn từ listener.
   */
  void cancelBySystem(Long serviceOrderId, SystemCancellationReason reason, String note);

  // --- Job tự động (actor System). Mỗi đơn một transaction riêng (REQUIRES_NEW): một đơn lỗi chỉ
  // log warn rồi chạy tiếp. Trong transaction của đơn: khoá dòng, kiểm lại trạng thái + mốc thời
  // gian; đơn đã đổi thì bỏ qua (idempotent). Trả số đơn đã xử lý trong lần chạy. ---

  /**
   * UH-18: huỷ ({@link SystemCancellationReason#PAYMENT_EXPIRED}) đơn {@code ONLINE} còn {@code
   * AWAITING_PAYMENT} sau {@code UNPAID_ORDER_AUTO_CANCEL_HOURS} giờ kể từ khi tạo.
   */
  int cancelUnpaidOverdueOrders();

  /**
   * BR-39, UC22: huỷ ({@link SystemCancellationReason#LAB_NO_RESPONSE}) đơn còn {@code
   * AWAITING_LAB_CONFIRMATION} đã quá {@code lab_response_due_at}; hoàn 100% số đã trả.
   */
  int cancelLabNoResponseOrders();

  /**
   * Huỷ ({@link SystemCancellationReason#FILM_NOT_DELIVERED}) đơn {@code SELF_DROP_OFF} còn {@code
   * AWAITING_FILM} sau {@code SELF_DROPOFF_AUTO_CANCEL_DAYS} ngày kể từ khi lab nhận đơn. Đơn
   * {@code PICKUP} / {@code PARCEL_SHIPPING} không xử lý ở đây (do shipment lo).
   */
  int cancelFilmNotDeliveredOrders();

  /**
   * UC29, BR-24: tự đóng đơn {@code ONLINE} còn {@code DELIVERED} sau {@code ORDER_AUTO_CLOSE_DAYS}
   * ngày kể từ {@code delivered_at}; ghi hoa hồng như khi Photographer xác nhận (UC28). UH-22: đơn
   * {@code PAY_AT_LAB} / {@code COD} chưa tự đóng (chờ contract ghi nhận thu tiền).
   */
  int autoCloseDeliveredOrders();

  /** UC21: danh sách vận đơn của đơn dịch vụ thuộc Photographer (đơn người khác -> 404). */
  java.util.List<ShipmentResponse> getMyOrderShipments(Long photographerAccountId, Long orderId);
}
