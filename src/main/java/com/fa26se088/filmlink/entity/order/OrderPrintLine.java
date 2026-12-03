package com.fa26se088.filmlink.entity.order;

import com.fa26se088.filmlink.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Dòng in của Service Order, bảng {@code order_print_lines} (M-02b, UC20, BR-63).
 *
 * <p>Giá được <b>chụp</b> lúc tạo đơn ({@code unit_price_vnd}, {@code amount_vnd}), như {@link
 * FilmRoll}: lab đổi bảng giá in sau đó không ảnh hưởng đơn. {@code film_roll_id = null} nghĩa là
 * in cho cả đơn. Ràng buộc: {@code quantity} 1..500, {@code unit_price_vnd >= 0}, {@code
 * ck_order_print_lines_amount} ({@code amount_vnd = quantity * unit_price_vnd}). Dòng của cuộn
 * không nhận / hỏng không bị xoá (giữ lịch sử), chỉ không tính tiền.
 */
@Getter
@Setter
@Entity
@Table(name = "order_print_lines")
public class OrderPrintLine extends BaseEntity {

  @Column(name = "service_order_id", nullable = false)
  private Long serviceOrderId;

  @Column(name = "film_roll_id")
  private Long filmRollId;

  @Column(name = "print_size_id", nullable = false)
  private Long printSizeId;

  @Column(name = "quantity", nullable = false)
  private Short quantity;

  @Column(name = "unit_price_vnd", nullable = false)
  private Long unitPriceVnd;

  @Column(name = "amount_vnd", nullable = false)
  private Long amountVnd;
}
