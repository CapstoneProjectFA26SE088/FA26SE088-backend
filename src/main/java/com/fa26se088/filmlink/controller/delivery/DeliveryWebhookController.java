package com.fa26se088.filmlink.controller.delivery;

import com.fa26se088.filmlink.service.delivery.ShipmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Webhook công khai nhận cập nhật trạng thái vận đơn từ đối tác giao nhận (UC21). */
@RestController
@RequestMapping("/api/v1/delivery/webhooks")
@RequiredArgsConstructor
@Tag(name = "Delivery Webhooks", description = "Webhook cập nhật trạng thái từ đối tác giao nhận")
public class DeliveryWebhookController {

  private final ShipmentService shipmentService;

  @Operation(
      summary = "Nhận webhook trạng thái vận đơn từ đối tác (UC21)",
      description =
          "Xác thực bí mật bằng so sánh hằng thời gian (fail-closed 401"
              + " DELIVERY_WEBHOOK_UNAUTHORIZED). Đối tác không tồn tại -> 404. Sự kiện trùng hoặc"
              + " mã vận đơn lạ -> 200 OK (idempotent).")
  @PostMapping("/{provider}")
  public ResponseEntity<Map<String, String>> receiveWebhook(
      @PathVariable String provider,
      @RequestBody(required = false) String rawBody,
      @RequestHeader Map<String, String> headers) {
    shipmentService.handleWebhook(provider, rawBody == null ? "" : rawBody, headers);
    return ResponseEntity.ok(Map.of("status", "ok"));
  }
}
