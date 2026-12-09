package com.fa26se088.filmlink.entity.ai;

import com.fa26se088.filmlink.entity.BaseEntity;
import com.fa26se088.filmlink.entity.ai.enums.FilmStockProfileStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import java.util.Map;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Hồ sơ giả lập của một dòng phim (BR-70, F-25), bảng {@code film_stock_profiles}. Mỗi dòng phim
 * tối đa một hồ sơ.
 *
 * <p>{@link #profile} giữ nguyên dạng {@code Map} (không map thẳng sang record) để một jsonb sai cấu
 * trúc không làm lỗi lúc nạp entity (500) mà được {@code FilmStockProfileParser} kiểm và đổi thành
 * MSG41.
 */
@Getter
@Setter
@Entity
@Table(name = "film_stock_profiles")
public class FilmStockSimulationProfile extends BaseEntity {

  @Column(name = "film_stock_id", nullable = false)
  private Long filmStockId;

  @Column(name = "profile_version", nullable = false)
  private Short profileVersion;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "profile", nullable = false)
  private Map<String, Object> profile;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private FilmStockProfileStatus status;
}
