package com.fa26se088.filmlink.repository.marketplace;

import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Repository cho {@link ConsignmentItem}. */
@Repository
public interface ConsignmentItemRepository extends JpaRepository<ConsignmentItem, Long> {

  Optional<ConsignmentItem> findByBookingId(Long bookingId);

  @Query("SELECT i FROM ConsignmentItem i JOIN FETCH i.booking WHERE i.id = :id")
  Optional<ConsignmentItem> findByIdWithBooking(@Param("id") Long id);

  @Query("SELECT i FROM ConsignmentItem i JOIN FETCH i.booking WHERE i.id IN :ids")
  List<ConsignmentItem> findByIdInWithBooking(@Param("ids") Collection<Long> ids);

  @Query(
      value = "SELECT i FROM ConsignmentItem i JOIN FETCH i.booking b WHERE b.sellerAccountId = :sellerId",
      countQuery = "SELECT COUNT(i) FROM ConsignmentItem i WHERE i.booking.sellerAccountId = :sellerId")
  Page<ConsignmentItem> findBySeller(@Param("sellerId") Long sellerId, Pageable pageable);

  @Query(
      value =
          "SELECT i FROM ConsignmentItem i JOIN FETCH i.booking b"
              + " WHERE b.sellerAccountId = :sellerId AND i.status = :status",
      countQuery =
          "SELECT COUNT(i) FROM ConsignmentItem i"
              + " WHERE i.booking.sellerAccountId = :sellerId AND i.status = :status")
  Page<ConsignmentItem> findBySellerAndStatus(
      @Param("sellerId") Long sellerId,
      @Param("status") ConsignmentItemStatus status,
      Pageable pageable);

  @Query(
      value = "SELECT i FROM ConsignmentItem i JOIN FETCH i.booking b WHERE b.filmLabId = :labId",
      countQuery = "SELECT COUNT(i) FROM ConsignmentItem i WHERE i.booking.filmLabId = :labId")
  Page<ConsignmentItem> findByLab(@Param("labId") Long labId, Pageable pageable);

  @Query(
      value =
          "SELECT i FROM ConsignmentItem i JOIN FETCH i.booking b"
              + " WHERE b.filmLabId = :labId AND i.status = :status",
      countQuery =
          "SELECT COUNT(i) FROM ConsignmentItem i"
              + " WHERE i.booking.filmLabId = :labId AND i.status = :status")
  Page<ConsignmentItem> findByLabAndStatus(
      @Param("labId") Long labId,
      @Param("status") ConsignmentItemStatus status,
      Pageable pageable);

  @Query("SELECT i FROM ConsignmentItem i JOIN FETCH i.booking WHERE i.booking.id IN :bookingIds")
  List<ConsignmentItem> findByBookingIdIn(@Param("bookingIds") Collection<Long> bookingIds);
}