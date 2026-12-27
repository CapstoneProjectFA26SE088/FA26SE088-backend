package com.fa26se088.filmlink.controller.order;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentResponse;
import com.fa26se088.filmlink.dto.order.request.AnswerScheduleChangeRequest;
import com.fa26se088.filmlink.dto.order.request.CancelServiceOrderRequest;
import com.fa26se088.filmlink.dto.order.request.CreateServiceOrderRequest;
import com.fa26se088.filmlink.dto.order.request.SearchServiceOrderRequest;
import com.fa26se088.filmlink.dto.order.response.CancellationQuoteResponse;
import com.fa26se088.filmlink.dto.order.response.PhotographerOrderProgressResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderCreationResult;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderDetailResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderQuoteResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderSummaryResponse;
import com.fa26se088.filmlink.dto.payment.request.DisputePayAtLabRequest;
import com.fa26se088.filmlink.dto.payment.response.PayAtLabCollectionResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.order.OrderPayAtLabService;
import com.fa26se088.filmlink.service.order.PhotographerOrderProgressService;
import com.fa26se088.filmlink.service.order.ServiceOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * UC20, UC72, UC25, UC28, UC60: Photographer báo giá, tạo Service Order, trả lời thay đổi lịch,
 * theo dõi đơn của mình, xác nhận đã nhận, báo giá huỷ và huỷ đơn (BR-38). {@code
 * hasRole('PHOTOGRAPHER')} gồm cả PHOTOGRAPHY_EXPERT (BR-05, {@code RoleHierarchy}).
 */
@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PHOTOGRAPHER')")
@Tag(
    name = "Service Orders",
    description = "Photographer báo giá, tạo đơn tráng / scan, trả lời thay đổi lịch (UC20, UC72)")
public class ServiceOrderController {

  /** Rút gọn: {@code steps} thật luôn đủ chín bước. */
  private static final String PROGRESS_EXAMPLE =
      """
      {
        "orderId": 112,
        "orderCode": "SO261210ABCDEF",
        "status": "IN_PROCESSING",
        "currentStep": "PROCESSING",
        "blocked": null,
        "steps": [
          {
            "code": "PROCESSING",
            "label": "Đang xử lý",
            "state": "CURRENT",
            "at": null,
            "dueAt": "2026-12-15T10:00:00Z",
            "overdue": false,
            "note": null,
            "children": [
              {
                "code": "RECEIVED",
                "label": "Đã nhận phim",
                "state": "CURRENT",
                "at": "2026-12-11T02:00:00Z"
              }
            ]
          }
        ],
        "rolls": [
          {
            "displayName": "Kodak Portra 400 · 120 · C-41",
            "status": "RECEIVED",
            "previewCount": 0
          }
        ],
        "actions": [],
        "generatedAt": "2026-12-11T03:00:00Z"
      }
      """;

  private final ServiceOrderService serviceOrderService;
  private final PhotographerOrderProgressService photographerOrderProgressService;
  private final OrderPayAtLabService orderPayAtLabService;

  @GetMapping
  @Operation(
      summary = "Đơn của tôi, mới nhất trước; lọc tuỳ chọn theo status (UC25)",
      description =
          "Phân trang 20 dòng mặc định, tối đa 100. Mỗi dòng có tên lab, số cuộn, tổng tạm tính,"
              + " giá chốt, ngày dự kiến / ngày hẹn trả.")
  public PageResponse<ServiceOrderSummaryResponse> getMyOrders(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @ParameterObject @ModelAttribute SearchServiceOrderRequest request) {
    return serviceOrderService.getMyOrders(account.id(), request);
  }

  @GetMapping("/{id}")
  @Operation(
      summary = "Chi tiết đơn của tôi: lab, cuộn, dòng thời gian công đoạn, bàn giao (UC25)",
      description =
          "Đơn không tồn tại hoặc của người khác → 404 ORDER_NOT_FOUND. Trường payment chứa tóm"
              + " tắt thanh toán nếu đơn có giao dịch trực tuyến. printLines: dòng in (giá đã chụp,"
              + " billable = false khi cuộn không nhận / hỏng); printSubtotalVnd = tổng dòng"
              + " billable. outstandingVnd (BR-18): số còn phải trả thêm = max(0, finalTotalVnd − số"
              + " đã trả) khi đơn ONLINE đã chốt giá và chưa huỷ, khác → null; trả qua POST"
              + " /api/v1/payments/by-order/{id}/payment-url. Danh sách đơn không có trường này."
              + " rolls[].film (N-05): tên phim, khổ, quy trình, loại phim, ISO, push/pull,"
              + " crossProcess và warnings; FE không cần tra tên theo id.")
  public ServiceOrderDetailResponse getMyOrder(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return serviceOrderService.getMyOrder(account.id(), id);
  }

  @GetMapping("/{id}/progress")
  @Operation(
      summary = "Cây tiến trình đơn của tôi: 9 bước, 6 công đoạn, cuộn phim (UC25)",
      description =
          "N-10. Chỉ đọc. Mã bước và trạng thái giống GET /api/v1/lab/orders/{id}/progress; nhãn và"
              + " ghi chú viết theo góc nhìn khách. actions luôn rỗng. rolls[] theo thứ tự cuộn"
              + " trong đơn, chỉ có displayName, status, previewCount; link file gốc lấy ở Digital"
              + " Film Archive (BR-18). Đơn không tồn tại hoặc của người khác → 404"
              + " ORDER_NOT_FOUND.",
      responses =
          @ApiResponse(
              responseCode = "200",
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = PhotographerOrderProgressResponse.class),
                      examples = @ExampleObject(PROGRESS_EXAMPLE))))
  public PhotographerOrderProgressResponse getMyOrderProgress(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return photographerOrderProgressService.getProgress(account.id(), id);
  }

  @GetMapping("/{id}/shipments")
  @Operation(
      summary = "Danh sách vận đơn giao nhận của đơn dịch vụ (UC21, UC27)",
      description = "Đơn không tồn tại hoặc của người khác -> 404 ORDER_NOT_FOUND.")
  public java.util.List<ShipmentResponse> getMyOrderShipments(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return serviceOrderService.getMyOrderShipments(account.id(), id);
  }

  @PostMapping("/quote")
  @Operation(
      summary = "Báo giá từng cuộn, dòng in, tổng tạm tính và ngày dự kiến trả; không ghi DB",
      description =
          "serviceTier EXPRESS (BR-61, BR-63): phụ phí mỗi cuộn = % của lab × (giá gói + scan +"
              + " push/pull), làm tròn nửa lên; giả định: dòng in KHÔNG chịu phụ phí Express."
              + " expectedReturnAt = thời điểm gửi + số ngày làm việc cam kết của lab. Lab không nhận"
              + " Express → 422 ORDER_EXPRESS_NOT_OFFERED; hết suất trong khoảng cam kết → 409"
              + " ORDER_EXPRESS_FULL kèm expressAvailableFrom (yyyy-MM-dd, có thể không có):"
              + " ngày xử lý cuối dự kiến của giỏ nếu vẫn đặt bây giờ, dùng để báo lịch Express kín"
              + " tới khoảng ngày nào. Không giữ suất trước. "
              + "printLines (tuỳ chọn, tối đa 20): mỗi dòng printSizeId, quantity 1..500,"
              + " rollSequence (1-based theo thứ tự rolls; null = in cả đơn). Đơn giá in = bậc có"
              + " minQuantity lớn nhất ≤ quantity trong bảng giá in của lab (BR-63); amount ="
              + " quantity × đơn giá. rollSequence vượt số cuộn → 400; khổ không ACTIVE hoặc lab"
              + " không có giá → 422 ORDER_PRINT_SIZE_NOT_OFFERED. subtotalVnd = tiền cuộn;"
              + " printSubtotalVnd = tiền in;"
              + " estimatedTotalVnd = subtotalVnd + printSubtotalVnd + expressSurchargeVnd +"
              + " deliveryFeeVnd. profile (UC77) bị bỏ qua: profile không đổi giá (BR-63)."
              + " rolls[].film (N-05): thông tin cuộn phim kèm warnings (CROSS_PROCESS,"
              + " INCOMPATIBLE_PROCESS, UNDEREXPOSED_NOT_PUSHED, FREE_TEXT_STOCK). Báo giá không"
              + " chặn; khi tạo đơn, cuộn có CROSS_PROCESS phải gửi crossProcessConfirmed = true,"
              + " cuộn có INCOMPATIBLE_PROCESS phải đổi gói.")
  public ServiceOrderQuoteResponse quote(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestBody CreateServiceOrderRequest request) {
    return serviceOrderService.quote(account.id(), request);
  }

  @PostMapping
  @Operation(
      summary = "Tạo đơn (201); gửi lại cùng idempotencyKey thì trả đơn đã có (200)",
      description =
          "serviceTier EXPRESS (BR-61, BR-63): phụ phí mỗi cuộn = % của lab × (giá gói + scan +"
              + " push/pull), làm tròn nửa lên; giả định: dòng in KHÔNG chịu phụ phí Express."
              + " expectedReturnAt = thời điểm gửi + số ngày làm việc cam kết của lab. Lab không nhận"
              + " Express → 422 ORDER_EXPRESS_NOT_OFFERED; hết suất trong khoảng cam kết → 409"
              + " ORDER_EXPRESS_FULL kèm expressAvailableFrom (yyyy-MM-dd, có thể không có):"
              + " ngày xử lý cuối dự kiến của giỏ nếu vẫn đặt bây giờ, dùng để báo lịch Express kín"
              + " tới khoảng ngày nào. Không giữ suất trước. "
              + "ONLINE → AWAITING_PAYMENT kèm link thanh toán VNPay trong trường payment; PAY_AT_LAB →"
              + " AWAITING_LAB_CONFIRMATION (payment = null). "
              + "printLines (tuỳ chọn, tối đa 20): mỗi dòng printSizeId, quantity 1..500,"
              + " rollSequence (1-based theo thứ tự rolls; null = in cả đơn). Đơn giá in = bậc có"
              + " minQuantity lớn nhất ≤ quantity trong bảng giá in của lab (BR-63); amount ="
              + " quantity × đơn giá. rollSequence vượt số cuộn → 400; khổ không ACTIVE hoặc lab"
              + " không có giá → 422 ORDER_PRINT_SIZE_NOT_OFFERED. Giá in được chụp vào đơn lúc tạo;"
              + " lab đổi bảng giá sau đó không ảnh hưởng đơn. "
              + "profile (tuỳ chọn, UC77, BR-71): {profile: {scan, print}, source: AI | LAB_DEFAULT"
              + " | NEUTRAL | MANUAL} lấy từ POST /api/v1/ai/scan-print-profiles; server kẹp lại"
              + " vào khoảng, chép scan vào mọi cuộn (scanProfile) và print vào mọi dòng in"
              + " (printProfile); đơn không có dòng in thì phần print không được lưu. Không đổi"
              + " giá (BR-63). Profile mặc định của lab đổi sau đó không ảnh hưởng đơn. "
              + "Cuộn cross-process (dòng phim trong danh mục có quy trình mặc định khác quy trình"
              + " của gói, N-05) phải gửi rolls[i].crossProcessConfirmed = true, nếu không → 422"
              + " ORDER_CROSS_PROCESS_UNCONFIRMED, errors[].field ="
              + " rolls[i].crossProcessConfirmed. Phim đen trắng truyền thống ở gói C-41 / E-6 /"
              + " ECN-2 và phim ECN-2 ở gói C-41 / E-6 luôn bị chặn, kể cả khi đã xác nhận → 422"
              + " ORDER_FILM_PROCESS_INCOMPATIBLE, errors[].field = rolls[i].servicePackageId.")
  public ResponseEntity<ServiceOrderResponse> create(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestBody CreateServiceOrderRequest request,
      HttpServletRequest httpRequest) {
    ServiceOrderCreationResult result =
        serviceOrderService.create(account.id(), request, httpRequest.getRemoteAddr());
    return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
        .body(result.order());
  }

  @PostMapping("/{id}/schedule-changes/{changeId}/answer")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "Trả lời thay đổi lịch do sự cố máy (UC72): WAIT hoặc CANCEL",
      description =
          "Đơn không thuộc Photographer → 404 ORDER_NOT_FOUND; TRANSFER → 422"
              + " ORDER_OPTION_NOT_SUPPORTED; CANCEL huỷ đơn, hoàn 100%. Đã trả lời → 409"
              + " ORDER_STATUS_CONFLICT. UH-53: quá hạn trả lời thì hệ thống tự ghi WAIT; sau đó"
              + " CANCEL vẫn được cho tới khi lab bắt đầu tráng, đã tráng → 409"
              + " SCHEDULE_CHANGE_RESPONSE_CLOSED (gợi ý mở khiếu nại).")
  public void answerScheduleChange(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @PathVariable Long changeId,
      @Valid @RequestBody AnswerScheduleChangeRequest request) {
    serviceOrderService.answerScheduleChange(account.id(), id, changeId, request);
  }

  @PostMapping("/{id}/confirm-receipt")
  @Operation(
      summary = "Xác nhận đã nhận phim / đồng ý lab giữ âm bản: DELIVERED → CLOSED (UC28)",
      description =
          "Không có body. Đơn không tồn tại hoặc của người khác → 404 ORDER_NOT_FOUND; đơn không"
              + " DELIVERED (kể cả xác nhận lần hai) → 409 ORDER_STATUS_CONFLICT. Trả chi tiết đơn"
              + " (có deliveredAt, closedAt).")
  public ServiceOrderDetailResponse confirmReceipt(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return serviceOrderService.confirmReceipt(account.id(), id);
  }

  @GetMapping("/{id}/cancellation-quote")
  @Operation(
      summary = "Báo giá huỷ đơn: số đã trả, phí, số hoàn trước khi xác nhận (UC60, MSG07)",
      description =
          "Không ghi DB. cancellable = false kèm reasonIfNot khi đơn không huỷ được (đã có kết"
              + " quả, tạm ngưng, đã huỷ). Sau khi lab nhận phim: feeRatePercent ="
              + " ORDER_CANCELLATION_FEE_RATE, feeVnd = netPaidVnd × rate / 100 (làm tròn về"
              + " đồng), refundVnd = netPaidVnd − feeVnd, filmReturnRequired = true. Đơn không tồn"
              + " tại hoặc của người khác → 404 ORDER_NOT_FOUND.")
  public CancellationQuoteResponse cancellationQuote(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return serviceOrderService.cancellationQuote(account.id(), id);
  }

  @PostMapping("/{id}/cancel")
  @Operation(
      summary = "Huỷ đơn → CANCELLED; sau khi lab nhận phim mất phí 20% số đã trả (UC60, BR-38)",
      description =
          "Body {\"reason\": 10–500 ký tự}. Huỷ không mất phí, hoàn 100% từ AWAITING_PAYMENT,"
              + " AWAITING_LAB_CONFIRMATION, AWAITING_FILM. Huỷ sau khi lab nhận phim"
              + " (AWAITING_MACHINE_ASSIGNMENT, IN_PROCESSING, AWAITING_TOP_UP): phí ="
              + " ORDER_CANCELLATION_FEE_RATE (mặc định 20%) số đã trả, hoàn phần còn lại, nhả"
              + " công suất; lab phải trả phim cho khách (filmReturnPending = true tới khi lab ghi"
              + " nhận trả phim). Đơn đã có kết quả (READY_FOR_HANDOVER, DELIVERED, CLOSED) → 409"
              + " ORDER_STATUS_CONFLICT, gợi ý gửi khiếu nại; SUSPENDED hoặc huỷ lần hai → 409."
              + " Đơn không tồn tại hoặc của người khác → 404 ORDER_NOT_FOUND. Nên gọi"
              + " GET /cancellation-quote để khách xác nhận lần hai. Trả chi tiết đơn (có"
              + " cancelledAt, cancellationReason, cancellationFeeVnd, filmReturnPending).")
  public ServiceOrderDetailResponse cancel(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody CancelServiceOrderRequest request) {
    return serviceOrderService.cancel(account.id(), id, request);
  }

  @PostMapping("/{id}/pay-at-lab-collection/confirm")
  @Operation(
      summary = "Photographer xác nhận bản ghi thu tiền tại lab (UC31, BR-24)",
      description =
          "UC31, BR-24: chuyển bản ghi PAY_AT_LAB mới nhất từ AWAITING_CONFIRMATION sang"
              + " CONFIRMED, mở khoá hoàn tất đơn hàng. Mã lỗi: ORDER_NOT_FOUND (404),"
              + " PAY_AT_LAB_NOT_ALLOWED (409).")
  public PayAtLabCollectionResponse confirmPayAtLabCollection(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return orderPayAtLabService.confirmCollection(account.id(), id);
  }

  @PostMapping("/{id}/pay-at-lab-collection/dispute")
  @Operation(
      summary = "Photographer phản đối bản ghi thu tiền tại lab (UC31, UC51)",
      description =
          "UC31: chuyển bản ghi PAY_AT_LAB mới nhất từ AWAITING_CONFIRMATION sang DISPUTED và tự"
              + " động tạo khiếu nại PAYMENT_DISPUTE. Mã lỗi: ORDER_NOT_FOUND (404),"
              + " PAY_AT_LAB_NOT_ALLOWED (409), VALIDATION_ERROR (400).")
  public PayAtLabCollectionResponse disputePayAtLabCollection(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody DisputePayAtLabRequest request) {
    return orderPayAtLabService.disputeCollection(account.id(), id, request);
  }
}
