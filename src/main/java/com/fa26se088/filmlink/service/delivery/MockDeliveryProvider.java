package com.fa26se088.filmlink.service.delivery;

import com.fa26se088.filmlink.dto.delivery.Quote;
import com.fa26se088.filmlink.dto.delivery.TrackingEvent;
import com.fa26se088.filmlink.dto.delivery.request.ShipmentRequest;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentResult;
import com.fa26se088.filmlink.entity.delivery.enums.DeliveryStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Đối tác giao nhận giả lập nội bộ ({@code mock}) cho môi trường local/staging/test (UC21, UC27).
 * Không gọi mạng ra ngoài, bảng phí cố định xác định và xác thực webhook fail-closed theo {@code
 * delivery.mock.webhook-secret}.
 */
@Component
public class MockDeliveryProvider implements DeliveryProvider {

  private static final long INTRA_PROVINCE_FEE_VND = 25_000L;
  private static final long INTER_PROVINCE_FEE_VND = 35_000L;
  private static final int INTRA_HOURS = 4;
  private static final int INTER_HOURS = 48;

  private final ObjectMapper objectMapper;
  private final Clock clock;
  private final String webhookSecret;

  public MockDeliveryProvider(
      ObjectMapper objectMapper,
      Clock clock,
      @Value("${delivery.mock.webhook-secret:}") String webhookSecret) {
    this.objectMapper = objectMapper;
    this.clock = clock;
    this.webhookSecret = webhookSecret;
  }

  @Override
  public String code() {
    return "mock";
  }

  @Override
  public Set<Capability> capabilities() {
    return Set.of(Capability.INTRA_CITY, Capability.INTERCITY);
  }

  @Override
  public List<Quote> quote(ShipmentRequest request) {
    boolean sameProvince = isSameProvince(request);
    long fee = sameProvince ? INTRA_PROVINCE_FEE_VND : INTER_PROVINCE_FEE_VND;
    int hours = sameProvince ? INTRA_HOURS : INTER_HOURS;
    return List.of(new Quote("mock", "STANDARD", fee, hours));
  }

  @Override
  public ShipmentResult create(ShipmentRequest request, String idempotencyKey) {
    String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(Locale.ROOT);
    String trackingCode = "MOCK-" + suffix;
    long fee = isSameProvince(request) ? INTRA_PROVINCE_FEE_VND : INTER_PROVINCE_FEE_VND;
    return new ShipmentResult(trackingCode, trackingCode, fee, DeliveryStatus.CREATED);
  }

  @Override
  public void cancel(String providerOrderId) {
    // Mock provider: không gọi HTTP ra ngoài
  }

  @Override
  public TrackingEvent parseWebhook(String rawBody, Map<String, String> headers) {
    if (webhookSecret == null || webhookSecret.isBlank()) {
      throw new BusinessException(
          ErrorCode.DELIVERY_WEBHOOK_UNAUTHORIZED,
          "Chưa cấu hình khóa bí mật webhook cho đối tác mock.");
    }
    String supplied = findHeaderIgnoreCase(headers, "X-Webhook-Secret");
    if (supplied == null) {
      supplied = findHeaderIgnoreCase(headers, "Token");
    }
    if (supplied == null
        || !MessageDigest.isEqual(
            webhookSecret.getBytes(StandardCharsets.UTF_8),
            supplied.getBytes(StandardCharsets.UTF_8))) {
      throw new BusinessException(
          ErrorCode.DELIVERY_WEBHOOK_UNAUTHORIZED, "Xác thực webhook đối tác vận chuyển thất bại.");
    }

    JsonNode node;
    try {
      node = objectMapper.readTree(rawBody);
    } catch (Exception ex) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Payload webhook mock không phải JSON hợp lệ.");
    }

    String orderCode = textOf(node, "providerOrderCode");
    if (orderCode == null) {
      orderCode = textOf(node, "orderCode");
    }
    String statusRaw = textOf(node, "status");
    if (orderCode == null || statusRaw == null) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Thiếu providerOrderCode hoặc status trong webhook mock.");
    }

    DeliveryStatus deliveryStatus = mapStatus(statusRaw);
    String occurredRaw = textOf(node, "occurredAt");
    Instant occurredAt = occurredRaw != null ? Instant.parse(occurredRaw) : clock.instant();
    String eventId = textOf(node, "eventId");
    return new TrackingEvent(
        "mock",
        eventId != null ? eventId : orderCode + ":" + statusRaw + ":" + occurredAt,
        orderCode,
        textOf(node, "clientOrderCode"),
        deliveryStatus,
        occurredAt,
        rawBody);
  }

  private static boolean isSameProvince(ShipmentRequest request) {
    if (request == null || request.sender() == null || request.receiver() == null) {
      return true;
    }
    String p1 = request.sender().provinceCode();
    String p2 = request.receiver().provinceCode();
    return p1 != null && p2 != null && p1.trim().equalsIgnoreCase(p2.trim());
  }

  private static String findHeaderIgnoreCase(Map<String, String> headers, String name) {
    if (headers == null) {
      return null;
    }
    for (Map.Entry<String, String> entry : headers.entrySet()) {
      if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)) {
        return entry.getValue();
      }
    }
    return null;
  }

  private static String textOf(JsonNode node, String field) {
    JsonNode child = node.get(field);
    if (child == null || child.isNull()) {
      return null;
    }
    String value = child.asText();
    return value == null || value.isBlank() ? null : value.trim();
  }

  private static DeliveryStatus mapStatus(String raw) {
    return switch (raw.trim().toUpperCase(Locale.ROOT)) {
      case "CREATED" -> DeliveryStatus.CREATED;
      case "PICKING", "PICKING_UP" -> DeliveryStatus.PICKING;
      case "PICKED_UP" -> DeliveryStatus.PICKED_UP;
      case "IN_TRANSIT", "DELIVERING" -> DeliveryStatus.IN_TRANSIT;
      case "DELIVERED" -> DeliveryStatus.DELIVERED;
      case "FAILED", "DELIVERY_FAILED" -> DeliveryStatus.DELIVERY_FAILED;
      case "RETURNING" -> DeliveryStatus.RETURNING;
      case "RETURNED" -> DeliveryStatus.RETURNED;
      case "CANCELLED" -> DeliveryStatus.CANCELLED;
      case "LOST" -> DeliveryStatus.LOST;
      default ->
          throw new BusinessException(
              ErrorCode.VALIDATION_ERROR, "Trạng thái webhook không hợp lệ: " + raw);
    };
  }
}
