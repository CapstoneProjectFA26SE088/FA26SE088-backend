package com.fa26se088.filmlink.service.delivery;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.delivery.request.CreateOrderShipmentCommand;
import com.fa26se088.filmlink.dto.delivery.request.EnableManualModeRequest;
import com.fa26se088.filmlink.dto.delivery.request.ManualShipmentStatusRequest;
import com.fa26se088.filmlink.dto.delivery.request.SimulateShipmentStatusRequest;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentResponse;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentIntegrationMode;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentStatus;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Pageable;

/** Quản lý vận đơn giao nhận phim, webhook đối tác và điều phối thủ công (UC21, UC27, BR-41). */
public interface ShipmentService {

  /**
   * Tạo vận đơn cho đơn dịch vụ (TO_LAB hoặc RETURN_TO_PHOTOGRAPHER). Thử lại tối đa 3 lần với đối
   * tác; nếu lỗi cả 3 lần thì chuyển chế độ {@code MANUAL} và thông báo hai bên (R-04).
   */
  ShipmentResponse createOrderShipment(CreateOrderShipmentCommand command);

  /** Huỷ các vận đơn chưa lấy hàng ({@code CREATED}, {@code PICKING_UP}) khi đơn dịch vụ bị huỷ. */
  void cancelForOrder(Long serviceOrderId, String reason);

  /** Tiếp nhận webhook trạng thái vận đơn từ đối tác vận chuyển (idempotent, không lùi trạng thái). */
  void handleWebhook(String providerCode, String rawBody, Map<String, String> headers);

  /** Danh sách vận đơn của một đơn dịch vụ kèm lịch sử trạng thái. */
  List<ShipmentResponse> getShipmentsForOrder(Long serviceOrderId);

  /** Danh sách vận đơn toàn hệ thống cho Admin (lọc theo status, integrationMode, labId). */
  PageResponse<ShipmentResponse> listAdminShipments(
      ShipmentStatus status, ShipmentIntegrationMode integrationMode, Long labId, Pageable pageable);

  /** BR-41: Admin chuyển vận đơn từ API sang chế độ thủ công (MANUAL). */
  ShipmentResponse enableManualMode(Long shipmentId, EnableManualModeRequest request);

  /** BR-41: Admin cập nhật trạng thái cho vận đơn đang ở chế độ MANUAL. */
  ShipmentResponse updateManualStatus(Long shipmentId, ManualShipmentStatusRequest request);

  /** UC21: Admin giả lập webhook chuyển trạng thái cho vận đơn dùng đối tác MOCK. */
  ShipmentResponse simulateMockStatus(Long shipmentId, SimulateShipmentStatusRequest request);
}
