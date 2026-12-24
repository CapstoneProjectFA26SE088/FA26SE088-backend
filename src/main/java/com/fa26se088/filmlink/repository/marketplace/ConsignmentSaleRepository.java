package com.fa26se088.filmlink.repository.marketplace;

import com.fa26se088.filmlink.entity.marketplace.ConsignmentSale;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleCancellationReason;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Repository cho {@link ConsignmentSale}. */
@Repository
public interface ConsignmentSaleRepository extends JpaRepository<ConsignmentSale, Long> {

  /** Kiểm tra mã giao dịch mua đã tồn tại hay chưa. */
  boolean existsBySaleCode(String saleCode);

  /** Tra cứu giao dịch theo người mua và khoá idempotency. */
  Optional<ConsignmentSale> findByBuyerAccountIdAndIdempotencyKey(
      Long buyerAccountId, UUID idempotencyKey);

  /** Khoá bi quan giao dịch mua ký gửi để cập nhật trạng thái an toàn. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT s FROM ConsignmentSale s WHERE s.id = :id")
  Optional<ConsignmentSale> findByIdForUpdate(@Param("id") Long id);

  /** Giao dịch chưa thanh toán đã quá hạn thanh toán, khoá để cập nhật. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "SELECT s FROM ConsignmentSale s WHERE s.status = :status AND s.paymentDueAt < :now"
          + " ORDER BY s.id")
  List<ConsignmentSale> findOverdueForUpdate(
      @Param("status") ConsignmentSaleStatus status, @Param("now") Instant now);

  /** Danh sách ID giao dịch chưa thanh toán đã quá hạn để job xử lý từng bản ghi trong REQUIRES_NEW. */
  @Query(
      "SELECT s.id FROM ConsignmentSale s WHERE s.status = :status AND s.paymentDueAt < :now"
          + " ORDER BY s.id")
  List<Long> findOverdueIds(
      @Param("status") ConsignmentSaleStatus status, @Param("now") Instant now);

  /** Đếm số lần người mua để hết hạn thanh toán trên cùng tin đăng trong cửa sổ thời gian (chống giữ hàng). */
  long countByBuyerAccountIdAndConsignmentListingIdAndStatusAndCancellationReasonAndCancelledAtAfter(
      Long buyerAccountId,
      Long consignmentListingId,
      ConsignmentSaleStatus status,
      ConsignmentSaleCancellationReason cancellationReason,
      Instant since);

  /** Giao dịch đã bàn giao và hết thời gian yêu cầu trả hàng, chờ chi trả cho người bán. */
  List<ConsignmentSale> findByStatusAndReturnWindowEndsAtLessThanEqualOrderByIdAsc(
      ConsignmentSaleStatus status, Instant now);

  List<ConsignmentSale> findByConsignmentListingIdIn(Collection<Long> listingIds);

  /** Tìm giao dịch đang hiệu lực của một tin đăng (dùng khi Lab báo mất/hư hỏng thiết bị). */
  List<ConsignmentSale> findByConsignmentListingIdAndStatusIn(
      Long consignmentListingId, Collection<ConsignmentSaleStatus> statuses);

  Page<ConsignmentSale> findByBuyerAccountId(Long buyerAccountId, Pageable pageable);

  Page<ConsignmentSale> findByFilmLabId(Long filmLabId, Pageable pageable);

  Page<ConsignmentSale> findByFilmLabIdAndStatus(
      Long filmLabId, ConsignmentSaleStatus status, Pageable pageable);

  @Query(
      value =
          "SELECT s FROM ConsignmentSale s WHERE s.consignmentListingId IN ("
              + " SELECT l.id FROM ConsignmentListing l WHERE l.consignmentItemId IN ("
              + " SELECT i.id FROM ConsignmentItem i WHERE i.booking.sellerAccountId = :sellerId))",
      countQuery =
          "SELECT COUNT(s) FROM ConsignmentSale s WHERE s.consignmentListingId IN ("
              + " SELECT l.id FROM ConsignmentListing l WHERE l.consignmentItemId IN ("
              + " SELECT i.id FROM ConsignmentItem i WHERE i.booking.sellerAccountId = :sellerId))")
  Page<ConsignmentSale> findBySeller(@Param("sellerId") Long sellerId, Pageable pageable);
}