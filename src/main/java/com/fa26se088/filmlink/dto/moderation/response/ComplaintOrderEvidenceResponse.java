package com.fa26se088.filmlink.dto.moderation.response;

import java.net.URI;
import java.time.Instant;
import java.util.List;

/** Bằng chứng hệ thống tự động thu thập từ Service Order (chỉ đọc, UC51/UC52). */
public record ComplaintOrderEvidenceResponse(
    Long serviceOrderId,
    String orderCode,
    String orderStatus,
    String paymentMethod,
    int declaredRollCount,
    int receivedRollCount,
    List<HandoverEvidence> handovers,
    List<StageEvidence> processingStages,
    List<PaymentEvidence> payments,
    List<DamagedRollEvidence> damagedRolls,
    List<ShipmentEvidence> shipments) {

  public record HandoverEvidence(
      Long id,
      String handoverPoint,
      int rollCount,
      String note,
      Instant occurredAt,
      List<URI> photoUrls) {}

  public record StageEvidence(
      Long id, String stage, String note, boolean adminReversion, Instant recordedAt) {}

  public record PaymentEvidence(
      Long id,
      String transactionCode,
      String purpose,
      String direction,
      String method,
      String status,
      String confirmationStatus,
      long amountVnd,
      Instant succeededAt,
      Instant createdAt) {}

  public record DamagedRollEvidence(
      Long filmRollId, int rollSequence, String status, List<URI> damagePhotoUrls) {}

  public record ShipmentEvidence(
      Long id, String provider, String providerOrderCode, String status, Instant updatedAt) {}
}
