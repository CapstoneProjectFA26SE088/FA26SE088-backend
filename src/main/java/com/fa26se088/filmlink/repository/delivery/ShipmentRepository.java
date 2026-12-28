package com.fa26se088.filmlink.repository.delivery;

import com.fa26se088.filmlink.entity.delivery.Shipment;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentDirection;
import com.fa26se088.filmlink.entity.delivery.enums.ShipmentStatus;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

/** Repository cho {@link Shipment} (UC21, UC27). */
@Repository
public interface ShipmentRepository extends JpaRepository<Shipment, Long> {

  List<Shipment> findByServiceOrderIdOrderByCreatedAtAscIdAsc(Long serviceOrderId);

  Optional<Shipment> findByProviderIgnoreCaseAndProviderOrderCode(
      String provider, String providerOrderCode);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT s FROM Shipment s WHERE s.id = :id")
  Optional<Shipment> findByIdForUpdate(@Param("id") Long id);

  boolean existsByServiceOrderIdAndDirectionAndStatusNot(
      Long serviceOrderId, ShipmentDirection direction, ShipmentStatus status);
}
