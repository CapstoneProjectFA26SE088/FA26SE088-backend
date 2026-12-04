package com.fa26se088.filmlink.entity.lab;

import com.fa26se088.filmlink.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Một bậc giá in của lab, bảng {@code print_price_tiers} (M-02b, UC13, BR-63): đơn giá theo khổ ảnh
 * × số lượng tối thiểu. Đơn giá áp dụng là bậc có {@code min_quantity} lớn nhất mà ≤ số lượng đặt.
 * Ràng buộc: {@code uq_print_price_tiers_tier} ({@code film_lab_id, print_size_id, min_quantity}),
 * {@code min_quantity >= 1}, {@code unit_price_vnd} 1..50.000.000. Khoá ngoại tới master data giữ
 * dạng {@code Long}, như {@link ServicePackage}.
 */
@Getter
@Setter
@Entity
@Table(name = "print_price_tiers")
public class PrintPriceTier extends BaseEntity {

  @Column(name = "film_lab_id", nullable = false)
  private Long filmLabId;

  @Column(name = "print_size_id", nullable = false)
  private Long printSizeId;

  @Column(name = "min_quantity", nullable = false)
  private Short minQuantity;

  @Column(name = "unit_price_vnd", nullable = false)
  private Long unitPriceVnd;
}
