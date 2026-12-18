package com.fa26se088.filmlink.repository.community;

import com.fa26se088.filmlink.entity.community.LabReview;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LabReviewRepository extends JpaRepository<LabReview, Long> {

  /** BR-33: mỗi đơn tối đa một đánh giá. */
  boolean existsByServiceOrderId(Long serviceOrderId);

  Optional<LabReview> findByServiceOrderId(Long serviceOrderId);

  /**
   * {@code SELECT ... FOR UPDATE}: tuần tự hoá sửa đánh giá (UC37) và lab trả lời (UC38) để thao
   * tác
   * sau không ghi đè nội dung của thao tác trước.
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select r from LabReview r where r.id = :id")
  Optional<LabReview> findByIdForUpdate(@Param("id") Long id);

  @Query(
      "select r from LabReview r where r.authorAccountId = :accountId"
          + " order by r.createdAt desc, r.id desc")
  Page<LabReview> findByAuthor(@Param("accountId") Long accountId, Pageable pageable);

  /** Đánh giá công khai của lab, mới nhất trước; {@code rating} null = mọi số sao. */
  @Query(
      """
      select r from LabReview r
      where r.filmLabId = :filmLabId and r.status = :status
        and (:rating is null or r.rating = :rating)
      order by r.createdAt desc, r.id desc
      """)
  Page<LabReview> findByLabAndStatus(
      @Param("filmLabId") Long filmLabId,
      @Param("status") ContentStatus status,
      @Param("rating") Short rating,
      Pageable pageable);

  /** UC38: mọi đánh giá của lab (mọi trạng thái); {@code replied} null = không lọc. */
  @Query(
      """
      select r from LabReview r
      where r.filmLabId = :filmLabId
        and (:replied is null
             or (:replied = true and r.labReply is not null)
             or (:replied = false and r.labReply is null))
      order by r.createdAt desc, r.id desc
      """)
  Page<LabReview> findForLabOwner(
      @Param("filmLabId") Long filmLabId, @Param("replied") Boolean replied, Pageable pageable);

  /** Số đánh giá theo từng mức sao. */
  @Query(
      """
      select r.rating as rating, count(r) as total from LabReview r
      where r.filmLabId = :filmLabId and r.status = :status
      group by r.rating
      """)
  List<RatingCount> countByRating(
      @Param("filmLabId") Long filmLabId, @Param("status") ContentStatus status);

  /**
   * Đặt {@code updated_at} kể cả khi lần sửa chỉ đổi ảnh (entity không dirty nên auditing không
   * chạy). Xoá persistence context: bên gọi phải nạp lại entity.
   */
  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query("update LabReview r set r.updatedAt = :now where r.id = :id")
  void touch(@Param("id") Long id, @Param("now") Instant now);

  /** Một dòng của {@link #countByRating}. */
  interface RatingCount {
    Short getRating();

    Long getTotal();
  }
}
