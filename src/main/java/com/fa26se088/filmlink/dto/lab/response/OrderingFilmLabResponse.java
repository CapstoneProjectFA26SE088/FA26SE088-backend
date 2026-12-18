package com.fa26se088.filmlink.dto.lab.response;

/**
 * Thông tin lab mà domain order cần khi báo giá / tạo Service Order (UC20). Chỉ dùng giữa các
 * service, không trả ra controller.
 *
 * @param ownerAccountId chủ lab, người nhận thông báo đơn mới
 * @param acceptingOrders cờ {@code is_accepting_orders} (UC12)
 * @param expressSurchargePercent BR-63: phụ phí Express (% giá trị dịch vụ); 0 = không nhận Express
 */
public record OrderingFilmLabResponse(
    Long id, Long ownerAccountId, String labName, boolean acceptingOrders, int expressSurchargePercent) {

  /** Lab không nhận Express. */
  public OrderingFilmLabResponse(
      Long id, Long ownerAccountId, String labName, boolean acceptingOrders) {
    this(id, ownerAccountId, labName, acceptingOrders, 0);
  }
}
