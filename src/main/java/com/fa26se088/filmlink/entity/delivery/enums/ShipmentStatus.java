package com.fa26se088.filmlink.entity.delivery.enums;

/**
 * Trạng thái vận đơn lưu DB ({@code shipments.status}), khớp nguyên văn 8 giá trị trong {@code
 * ck_shipments_status} ({@code V20261014_2344__delivery_create_shipments.sql}).
 *
 * <p>Tách riêng với {@link DeliveryStatus} (trạng thái chi tiết từ đối tác vận chuyển như GHN) để
 * không phá vỡ hợp đồng DTO/mapper hiện có.
 */
public enum ShipmentStatus {
  CREATED(0, false),
  PICKING_UP(1, false),
  IN_TRANSIT(2, false),
  FAILED(3, false),
  DELIVERED(4, true),
  RETURNED(4, true),
  CANCELLED(5, true),
  LOST(5, true);

  private final int rank;
  private final boolean terminal;

  ShipmentStatus(int rank, boolean terminal) {
    this.rank = rank;
    this.terminal = terminal;
  }

  public int rank() {
    return rank;
  }

  public boolean isTerminal() {
    return terminal;
  }

  /**
   * Kiểm tra chuyển trạng thái hợp lệ (chống lùi trạng thái khi webhook đến trễ / sai thứ tự).
   *
   * <p>Trạng thái kết thúc ({@code DELIVERED}, {@code RETURNED}, {@code CANCELLED}, {@code LOST})
   * không bao giờ chuyển sang trạng thái khác. {@code FAILED} được phép chuyển lại {@code
   * IN_TRANSIT} khi đối tác phát lại hàng.
   */
  public static boolean canTransition(ShipmentStatus from, ShipmentStatus to) {
    if (from == null || to == null) {
      return false;
    }
    if (from.terminal) {
      return false;
    }
    if (from == to) {
      return true;
    }
    if (from == FAILED && to == IN_TRANSIT) {
      return true;
    }
    return to.rank >= from.rank;
  }

  /** Ánh xạ thuần, an toàn với {@code null}, từ {@link DeliveryStatus} sang {@link ShipmentStatus}. */
  public static ShipmentStatus fromDeliveryStatus(DeliveryStatus deliveryStatus) {
    if (deliveryStatus == null) {
      return null;
    }
    return switch (deliveryStatus) {
      case CREATED -> CREATED;
      case PICKING -> PICKING_UP;
      case PICKED_UP, IN_TRANSIT, DELIVERING, RETURNING -> IN_TRANSIT;
      case DELIVERY_FAILED -> FAILED;
      case DELIVERED -> DELIVERED;
      case RETURNED -> RETURNED;
      case CANCELLED -> CANCELLED;
      case LOST -> LOST;
    };
  }
}
