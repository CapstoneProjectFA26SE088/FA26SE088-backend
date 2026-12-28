package com.fa26se088.filmlink.repository.delivery;

import com.fa26se088.filmlink.entity.delivery.ShipmentStatusEvent;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/** Repository cho {@link ShipmentStatusEvent} (append-only, UC21). */
@Repository
public interface ShipmentStatusEventRepository extends JpaRepository<ShipmentStatusEvent, Long> {

  List<ShipmentStatusEvent> findByShipmentIdOrderByOccurredAtAscIdAsc(Long shipmentId);

  List<ShipmentStatusEvent> findByShipmentIdInOrderByOccurredAtAscIdAsc(
      Collection<Long> shipmentIds);

  boolean existsByShipmentIdAndProviderStatusCodeAndOccurredAt(
      Long shipmentId, String providerStatusCode, Instant occurredAt);
}
