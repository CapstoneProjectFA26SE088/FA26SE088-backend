package com.fa26se088.filmlink.entity.masterdata;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Khổ ảnh in (3R, 4R, ..., A4), bảng {@code print_sizes} (M-02a, UC53, BR-16, BR-63). Danh mục do
 * hệ thống seed; lab chỉ chọn khổ và tự đặt giá ({@code print_price_tiers}). Kích thước {@code
 * smallint} map sang {@code Short}.
 */
@Getter
@Setter
@Entity
@Table(name = "print_sizes")
public class PrintSize extends BaseEntity {

  @Column(name = "code", nullable = false, unique = true, length = 20)
  private String code;

  @Column(name = "display_name", nullable = false, length = 100)
  private String displayName;

  @Column(name = "description", length = 500)
  private String description;

  @Column(name = "width_mm", nullable = false)
  private Short widthMm;

  @Column(name = "height_mm", nullable = false)
  private Short heightMm;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private CatalogStatus status = CatalogStatus.ACTIVE;
}
