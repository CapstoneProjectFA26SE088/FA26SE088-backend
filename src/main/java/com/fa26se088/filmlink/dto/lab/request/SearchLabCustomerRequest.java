package com.fa26se088.filmlink.dto.lab.request;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * UC14: tham số tìm khách của lab, nhận qua query string.
 *
 * @param q tìm gần đúng theo tên khách hoặc mã đơn tại lab; chuỗi trắng = không tìm
 */
public record SearchLabCustomerRequest(
    @Size(min = 2, max = 100) @Pattern(regexp = "[^\\x00]*", message = "Chứa ký tự không hợp lệ.")
        String q) {

  /** FE gửi tham số rỗng ({@code ?q=}) thì coi như không gửi. */
  public SearchLabCustomerRequest {
    q = q == null || q.isBlank() ? null : q.strip();
  }
}
