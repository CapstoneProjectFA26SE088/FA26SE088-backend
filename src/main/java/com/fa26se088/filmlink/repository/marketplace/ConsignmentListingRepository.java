package com.fa26se088.filmlink.repository.marketplace;

import com.fa26se088.filmlink.entity.marketplace.ConsignmentListing;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentListingStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Repository cho {@link ConsignmentListing}. */
@Repository
public interface ConsignmentListingRepository extends JpaRepository<ConsignmentListing, Long> {

  Optional<ConsignmentListing> findByConsignmentItemId(Long consignmentItemId);

  Page<ConsignmentListing> findByStatus(ConsignmentListingStatus status, Pageable pageable);

  /** Tin đăng công khai có lọc; tham số {@code null} nghĩa là không lọc (UC61). */
  @Query(
      """
      SELECT l FROM ConsignmentListing l
      WHERE l.status = :status
        AND (:filmLabId IS NULL OR l.filmLabId = :filmLabId)
        AND (:minPrice IS NULL OR l.priceVnd >= :minPrice)
        AND (:maxPrice IS NULL OR l.priceVnd <= :maxPrice)
        AND (:itemType IS NULL OR EXISTS (
              SELECT 1 FROM ConsignmentItem i
              WHERE i.id = l.consignmentItemId AND i.itemType = :itemType))
        AND (:grade IS NULL OR EXISTS (
              SELECT 1 FROM ConditionReport r
              WHERE r.consignmentItemId = l.consignmentItemId AND r.overallGrade = :grade))
      """)
  Page<ConsignmentListing> findPublic(
      @Param("status") ConsignmentListingStatus status,
      @Param("filmLabId") Long filmLabId,
      @Param("minPrice") Long minPrice,
      @Param("maxPrice") Long maxPrice,
      @Param("itemType") ConsignmentItemType itemType,
      @Param("grade") ConditionGrade grade,
      Pageable pageable);

  /** Khoá dòng tin đăng khi người mua tạo đơn mua (UH-46: chỉ người đầu tiên khoá được ON_SALE). */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT l FROM ConsignmentListing l WHERE l.id = :id")
  Optional<ConsignmentListing> findByIdForUpdate(@Param("id") Long id);

  List<ConsignmentListing> findByConsignmentItemIdIn(Collection<Long> consignmentItemIds);

  Page<ConsignmentListing> findByFilmLabIdOrderByCreatedAtDescIdDesc(
      Long filmLabId, Pageable pageable);

  Page<ConsignmentListing> findByFilmLabIdAndStatusOrderByCreatedAtDescIdDesc(
      Long filmLabId, ConsignmentListingStatus status, Pageable pageable);

  /** UC65: tin đăng ON_SALE sắp hết hạn chưa gửi nhắc ngày 45. */
  @Query(
      """
      SELECT l.id FROM ConsignmentListing l
      WHERE l.status = :status
        AND l.reminderSentAt IS NULL
        AND l.expiresAt > :now
        AND l.expiresAt <= :reminderThreshold
      ORDER BY l.id
      """)
  List<Long> findIdsNeedingExpiryReminder(
      @Param("status") ConsignmentListingStatus status,
      @Param("now") Instant now,
      @Param("reminderThreshold") Instant reminderThreshold);

  /** UC65: tin đăng ON_SALE đã chạm ngày hết hạn và chưa mở cửa sổ 7 ngày lựa chọn. */
  @Query(
      """
      SELECT l.id FROM ConsignmentListing l
      WHERE l.status = :status
        AND l.expiryResponseDueAt IS NULL
        AND l.expiresAt <= :now
      ORDER BY l.id
      """)
  List<Long> findIdsNeedingExpiryWindow(
      @Param("status") ConsignmentListingStatus status, @Param("now") Instant now);

  /** UC65: tin đăng ON_SALE đã quá hạn 7 ngày phản hồi mà người bán chưa chọn phương án. */
  @Query(
      """
      SELECT l.id FROM ConsignmentListing l
      WHERE l.status = :status
        AND l.expiryResponseDueAt IS NOT NULL
        AND l.expiryChoice IS NULL
        AND l.expiryResponseDueAt < :now
      ORDER BY l.id
      """)
  List<Long> findIdsPastExpiryResponseWindow(
      @Param("status") ConsignmentListingStatus status, @Param("now") Instant now);
}
