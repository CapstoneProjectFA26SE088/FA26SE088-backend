package com.fa26se088.filmlink.controller.order;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.order.request.RevertProcessingStageRequest;
import com.fa26se088.filmlink.dto.order.request.SearchAdminOrderRequest;
import com.fa26se088.filmlink.dto.order.response.AdminOrderStageRevertResponse;
import com.fa26se088.filmlink.dto.order.response.AdminOrderSummaryResponse;
import com.fa26se088.filmlink.dto.order.response.LabOrderProgressResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderDetailResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.order.AdminOrderQueryService;
import com.fa26se088.filmlink.service.order.AdminServiceOrderService;
import com.fa26se088.filmlink.service.order.ServiceOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Service Order phía Admin: theo dõi đơn của mọi lab và cây tiến trình (UC56, N-11), tra cứu chi
 * tiết đơn để đối soát, lùi công đoạn xử lý (UC24, BR-07).
 */
@RestController
@RequestMapping("/api/v1/admin/orders")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(
    name = "Service Orders (Admin)",
    description = "Admin theo dõi và quản trị Service Order (UC56, UC24, BR-07)")
public class AdminServiceOrderController {

  private static final String LIST_EXAMPLE =
      """
      {
        "content": [
          {
            "id": 112,
            "orderCode": "SO261210ABCDEF",
            "status": "IN_PROCESSING",
            "lab": { "id": 3, "name": "Lab Sài Gòn" },
            "photographer": {
              "accountId": 41,
              "displayName": "Nguyễn Văn A",
              "email": "photographer@example.com"
            },
            "paymentMethod": "ONLINE",
            "serviceTier": "STANDARD",
            "rollCount": 2,
            "estimatedTotalVnd": 220000,
            "finalTotalVnd": 220000,
            "createdAt": "2026-12-10T03:00:00Z",
            "promisedReturnAt": "2026-12-15T10:00:00Z",
            "overdue": true
          }
        ],
        "page": 0,
        "size": 20,
        "totalElements": 1,
        "totalPages": 1,
        "hasNext": false
      }
      """;

  /** Rút gọn: {@code steps} thật luôn đủ chín bước, {@code children} đủ sáu công đoạn. */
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
            "label": "Xử lý phim",
            "state": "CURRENT",
            "at": null,
            "dueAt": "2026-12-15T10:00:00Z",
            "overdue": false,
            "note": null,
            "children": [
              {
                "code": "DEVELOPING",
                "label": "Tráng phim",
                "state": "CURRENT",
                "at": "2026-12-11T02:00:00Z"
              }
            ]
          }
        ],
        "rolls": [
          {
            "rollId": 501,
            "rollSequence": 1,
            "displayName": "Kodak Portra 400 · 120 · C-41",
            "status": "RECEIVED",
            "previewCount": 0,
            "fullResolutionLinkSet": false,
            "readyForDelivery": false,
            "deliveredAt": null,
            "warnings": []
          }
        ],
        "rollSummary": {
          "total": 1,
          "received": 1,
          "notReceived": 0,
          "damaged": 0,
          "readyForDelivery": 0
        },
        "actions": [
          {
            "code": "REVERT_STAGE",
            "label": "Lùi công đoạn",
            "method": "POST",
            "path": "/api/v1/admin/orders/112/stages/revert",
            "payloadHint": null,
            "enabled": true,
            "disabledReason": null
          }
        ],
        "generatedAt": "2026-12-11T03:00:00Z"
      }
      """;

  private final AdminServiceOrderService adminServiceOrderService;
  private final ServiceOrderService serviceOrderService;
  private final AdminOrderQueryService adminOrderQueryService;

  @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
  @Operation(
      summary = "[Admin] Danh sách đơn của mọi lab, có lọc và phân trang",
      description =
          "UC56, N-11. Chỉ đọc. status: một hoặc nhiều giá trị (status=A&status=B hoặc status=A,B)."
              + " q (2–100 ký tự): tìm gần đúng theo mã đơn, email hoặc tên Photographer, không"
              + " phân biệt hoa thường. from / to theo createdAt, dạng ISO-8601 có múi giờ, lấy from ≤"
              + " createdAt < to. overdueOnly = true: chỉ đơn IN_PROCESSING hoặc"
              + " AWAITING_MACHINE_ASSIGNMENT đã quá promisedReturnAt. sort = createdAt (mặc định,"
              + " mới nhất trước) hoặc promisedReturnAt (hẹn trả sớm nhất trước, đơn chưa có ngày"
              + " hẹn ở cuối). size 1–100, mặc định 20. Tham số sai → 400 VALIDATION_ERROR.")
  @ApiResponse(
      responseCode = "200",
      useReturnTypeSchema = true,
      content =
          @Content(
              mediaType = MediaType.APPLICATION_JSON_VALUE,
              examples = @ExampleObject(LIST_EXAMPLE)))
  public PageResponse<AdminOrderSummaryResponse> search(
      @Valid @ParameterObject @ModelAttribute SearchAdminOrderRequest request) {
    return adminOrderQueryService.search(request);
  }

  @GetMapping("/{id}")
  @Operation(
      summary = "[Admin] Xem chi tiết một đơn dịch vụ bất kỳ (phục vụ đối soát dòng tiền / khiếu nại)")
  public ServiceOrderDetailResponse getOrderDetail(@PathVariable Long id) {
    return serviceOrderService.getOrderDetailForAdmin(id);
  }

  @GetMapping("/{id}/progress")
  @Operation(
      summary = "[Admin] Cây tiến trình đơn: 9 bước, 6 công đoạn, cuộn phim, nút lùi công đoạn",
      description =
          "UC56, N-11. Chỉ đọc. Endpoint này chỉ trả cây tiến trình; nội dung đơn lấy ở GET"
              + " /api/v1/admin/orders/{id}. Cùng cấu trúc và nhãn với GET"
              + " /api/v1/lab/orders/{id}/progress. actions chỉ có REVERT_STAGE, khi đơn"
              + " IN_PROCESSING và công đoạn hiện tại khác RECEIVED; body của hành động này cần"
              + " stage (công đoạn đứng trước công đoạn hiện tại) và note. Không tìm thấy → 404"
              + " ORDER_NOT_FOUND.",
      responses =
          @ApiResponse(
              responseCode = "200",
              content =
                  @Content(
                      mediaType = MediaType.APPLICATION_JSON_VALUE,
                      schema = @Schema(implementation = LabOrderProgressResponse.class),
                      examples = @ExampleObject(PROGRESS_EXAMPLE))))
  public LabOrderProgressResponse getProgress(@PathVariable Long id) {
    return adminOrderQueryService.getProgress(id);
  }

  @PostMapping("/{id}/stages/revert")
  @Operation(
      summary = "[Admin] Lùi công đoạn xử lý của đơn IN_PROCESSING (append-only)",
      description =
          "UC24, BR-07. Chỉ Admin được lùi về công đoạn đứng trước công đoạn hiện tại; ghi dòng"
              + " mới với is_admin_reversion = true, ghi audit ORDER_STAGE_REVERTED và báo cho"
              + " Photographer + Film Lab Owner. Đơn không IN_PROCESSING → 409"
              + " ORDER_STATUS_CONFLICT; công đoạn đích không lùi → 422 ORDER_STAGE_OUT_OF_ORDER.")
  public AdminOrderStageRevertResponse revertStage(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody RevertProcessingStageRequest request) {
    Long adminAccountId = account != null ? account.id() : null;
    return adminServiceOrderService.revertStage(adminAccountId, id, request);
  }
}
