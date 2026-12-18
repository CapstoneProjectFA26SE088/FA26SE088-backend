package com.fa26se088.filmlink.dto.order.response;

/** UC22 (N-10): chín bước chính của một Service Order. Thứ tự khai báo là thứ tự trả ra. */
public enum OrderProgressStepCode {
  PAYMENT("Khách thanh toán"),
  LAB_CONFIRMATION("Lab nhận đơn"),
  FILM_RECEIPT("Nhận phim, đếm cuộn"),
  MACHINE_ASSIGNMENT("Xếp máy, chốt ngày trả"),
  PROCESSING("Xử lý phim"),
  SCAN_DELIVERY("Giao scan"),
  TOP_UP("Khách trả thêm"),
  FILM_RETURN("Trả phim"),
  CLOSED("Hoàn tất");

  private final String label;

  OrderProgressStepCode(String label) {
    this.label = label;
  }

  public String getLabel() {
    return label;
  }
}
