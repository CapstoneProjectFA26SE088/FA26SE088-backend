package com.fa26se088.filmlink.repository.marketplace;

import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferParty;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferPurpose;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferStatus;
import com.fa26se088.filmlink.entity.marketplace.PriceOffer;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Repository cho {@link PriceOffer}. */
@Repository
public interface PriceOfferRepository extends JpaRepository<PriceOffer, Long> {

  List<PriceOffer> findByConsignmentItemIdOrderByCreatedAtAsc(Long consignmentItemId);

  boolean existsByConsignmentItemIdAndPurposeAndRoundNumberAndOfferedByParty(
      Long consignmentItemId,
      PriceOfferPurpose purpose,
      Short roundNumber,
      PriceOfferParty offeredByParty);

  List<PriceOffer> findByConsignmentItemIdInAndStatus(
      Collection<Long> consignmentItemIds, PriceOfferStatus status);

  List<PriceOffer> findByConsignmentItemIdAndPurposeAndStatus(
      Long consignmentItemId, PriceOfferPurpose purpose, PriceOfferStatus status);

  List<PriceOffer> findByConsignmentItemIdAndPurposeAndOfferedByPartyOrderByRoundNumberDesc(
      Long consignmentItemId, PriceOfferPurpose purpose, PriceOfferParty offeredByParty);

  java.util.Optional<PriceOffer>
      findFirstByConsignmentItemIdAndPurposeAndOfferedByPartyAndStatusOrderByCreatedAtDesc(
          Long consignmentItemId,
          PriceOfferPurpose purpose,
          PriceOfferParty offeredByParty,
          PriceOfferStatus status);

  /** Đề xuất giá đang PENDING đã quá hạn phản hồi, khoá để job hết hạn xử lý an toàn (UC47). */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "SELECT o FROM PriceOffer o WHERE o.status = :status AND o.responseDueAt <= :now"
          + " ORDER BY o.id")
  List<PriceOffer> findOverduePendingForUpdate(
      @Param("status") PriceOfferStatus status, @Param("now") Instant now);
}
