package com.fa26se088.filmlink.repository.lab;

import com.fa26se088.filmlink.entity.lab.PrintPriceTier;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PrintPriceTierRepository extends JpaRepository<PrintPriceTier, Long> {

  /** UC13, BR-63: bảng giá in của một lab, theo khổ rồi số lượng tối thiểu tăng dần. */
  List<PrintPriceTier> findByFilmLabIdOrderByPrintSizeIdAscMinQuantityAsc(Long filmLabId);

  /**
   * UC13: xoá cả bảng giá in của lab bằng một câu {@code DELETE} chạy ngay, để các bậc mới cùng
   * {@code (khổ, min_quantity)} chèn sau đó không vướng {@code uq_print_price_tiers_tier}
   * (Hibernate flush INSERT trước DELETE nếu xoá qua entity).
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("delete from PrintPriceTier t where t.filmLabId = :filmLabId")
  int deleteByFilmLabIdInBulk(@Param("filmLabId") Long filmLabId);
}
