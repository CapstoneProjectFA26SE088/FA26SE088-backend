package com.fa26se088.filmlink.repository.ai;

import com.fa26se088.filmlink.entity.ai.NegativeConversion;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** Chuyển âm bản → dương bản (UC78, BR-72). */
public interface NegativeConversionRepository extends JpaRepository<NegativeConversion, Long> {

  /**
   * BR-70: tối đa 500 bản <b>chưa lưu</b> đã hết hạn, cũ nhất trước (index {@code
   * ix_negative_conversions_expires}).
   */
  List<NegativeConversion> findTop500BySavedAtIsNullAndExpiresAtBeforeOrderByExpiresAtAsc(
      Instant now);

  /** BR-70: tối đa 500 bản <b>đã lưu</b>, hết hạn, còn ảnh tạm cần xoá. */
  List<NegativeConversion>
      findTop500BySavedAtIsNotNullAndNeutralBlobKeyIsNotNullAndExpiresAtBeforeOrderByExpiresAtAsc(
          Instant now);

  /** UC78: bản đã lưu của một Photographer, mới nhất trước (sắp xếp trong tên method). */
  Page<NegativeConversion> findByAccountIdAndSavedAtIsNotNullOrderByCreatedAtDescIdDesc(
      Long accountId, Pageable pageable);
}
