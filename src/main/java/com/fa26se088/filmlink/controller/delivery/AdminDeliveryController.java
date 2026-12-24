package com.fa26se088.filmlink.controller.delivery;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.delivery.request.EnableManualModeRequest;
import com.fa26se088.filmlink.dto.delivery.request.ManualShipmentStatusRequest;
import com.fa26se088.filmlink.dto.delivery.request.SimulateShipmentStatusRequest;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentResponse;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentIntegrationMode;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentStatus;
import com.fa26se088.filmlink.service.delivery.ShipmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Điều phối vận đơn giao nhận dành cho Admin (UC21, BR-41). */
@RestController
@RequestMapping("/api/v1/admin/delivery/shipments")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Delivery (Admin)", description = "Quản trị và điều phối vận đơn giao nhận")
public class AdminDeliveryController {

  private final ShipmentService shipmentService;

  @Operation(
      summary = "Danh sách vận đơn toàn hệ thống (Admin, UC21)",
      description = "Lọc tuỳ chọn theo status, integrationMode và labId, phân trang mới nhất.")
  @GetMapping
  public PageResponse<ShipmentResponse> listShipments(
      @RequestParam(required = false) ShipmentStatus status,
      @RequestParam(required = false) ShipmentIntegrationMode integrationMode,
      @RequestParam(required = false) Long labId,
      @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
    return shipmentService.listAdminShipments(status, integrationMode, labId, pageable);
  }

  @Operation(
      summary = "Chuyển vận đơn sang chế độ thủ công (BR-41)",
      description =
          "Chỉ áp dụng khi vận đơn đang ở chế độ API và chưa kết thúc (khác -> 409"
              + " SHIPMENT_STATUS_INVALID). Ghi audit SHIPMENT_MANUAL_MODE_ENABLED.")
  @PostMapping("/{id}/manual-mode")
  public ShipmentResponse enableManualMode(
      @PathVariable Long id, @Valid @RequestBody EnableManualModeRequest request) {
    return shipmentService.enableManualMode(id, request);
  }

  @Operation(
      summary = "Cập nhật trạng thái vận đơn thủ công (BR-41)",
      description =
          "Chỉ áp dụng khi vận đơn đang ở chế độ MANUAL (khác -> 409 SHIPMENT_STATUS_INVALID)."
              + " Ghi audit SHIPMENT_STATUS_UPDATED.")
  @PostMapping("/{id}/status")
  public ShipmentResponse updateManualStatus(
      @PathVariable Long id, @Valid @RequestBody ManualShipmentStatusRequest request) {
    return shipmentService.updateManualStatus(id, request);
  }

  @Operation(
      summary = "Giả lập webhook chuyển trạng thái cho vận đơn MOCK (UC21)",
      description =
          "Chỉ áp dụng cho vận đơn có đối tác MOCK (vận đơn GHN -> 409 SHIPMENT_STATUS_INVALID).")
  @PostMapping("/{id}/simulate")
  public ShipmentResponse simulateMockStatus(
      @PathVariable Long id, @Valid @RequestBody SimulateShipmentStatusRequest request) {
    return shipmentService.simulateMockStatus(id, request);
  }
}
