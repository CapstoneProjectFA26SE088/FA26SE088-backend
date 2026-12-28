package com.fa26se088.filmlink.entity.delivery;

import com.fa26se088.filmlink.entity.delivery.enums.ShipmentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Lịch sử trạng thái vận đơn (append-only, bảng {@code shipment_status_events}, UC21). */
@Getter
@Setter
@Entity
@Table(name = "shipment_status_events")
public class ShipmentStatusEvent {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "id")
  private Long id;

  @Column(name = "shipment_id", nullable = false)
  private Long shipmentId;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 20)
  private ShipmentStatus status;

  @Column(name = "provider_status_code", nullable = false, length = 50)
  private String providerStatusCode;

  @Column(name = "occurred_at", nullable = false)
  private Instant occurredAt;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "raw_payload", columnDefinition = "jsonb")
  private String rawPayload;

  @Column(name = "received_at", nullable = false)
  private Instant receivedAt;
}
