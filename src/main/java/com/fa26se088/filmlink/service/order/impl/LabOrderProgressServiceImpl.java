package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.archive.response.ArchiveRollSummaryResponse;
import com.fa26se088.filmlink.dto.delivery.response.FilmHandoverResponse;
import com.fa26se088.filmlink.dto.order.response.LabOrderProgressResponse;
import com.fa26se088.filmlink.entity.delivery.enums.HandoverPoint;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.ProcessingStageRecord;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.repository.order.FilmRollRepository;
import com.fa26se088.filmlink.repository.order.ProcessingStageRecordRepository;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import com.fa26se088.filmlink.service.delivery.FilmHandoverService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.order.LabOrderProgressService;
import com.fa26se088.filmlink.service.payment.PaymentService;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * UC22 (N-10): nạp dữ liệu theo lô (số câu truy vấn không tăng theo số cuộn) rồi giao cho {@link
 * LabOrderProgressAssembler}. Không ghi DB, không audit.
 */
@Service
@RequiredArgsConstructor
public class LabOrderProgressServiceImpl implements LabOrderProgressService {

  private final ServiceOrderRepository serviceOrderRepository;
  private final FilmRollRepository filmRollRepository;
  private final ProcessingStageRecordRepository processingStageRecordRepository;
  private final LabAccessService labAccessService;
  private final FilmRollContextLoader filmRollContextLoader;
  private final ArchiveService archiveService;
  private final PaymentService paymentService;
  private final FilmHandoverService filmHandoverService;
  private final Clock clock;

  /** UC22, CR-14: đơn thuộc lab khác trả 404 như đơn không tồn tại. */
  @Override
  @Transactional(readOnly = true)
  public LabOrderProgressResponse getProgress(Long ownerAccountId, Long orderId) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    ServiceOrder order =
        serviceOrderRepository
            .findByIdAndFilmLabId(orderId, lab.getId())
            .orElseThrow(LabServiceOrderServiceImpl::orderNotFound);
    List<FilmRoll> rolls =
        filmRollRepository.findByServiceOrderIdOrderByRollSequenceAsc(order.getId());
    List<ProcessingStageRecord> timeline =
        processingStageRecordRepository.findByServiceOrderIdOrderByRecordedAtAscIdAsc(
            order.getId());
    Map<Long, Instant> archiveDeliveredAt =
        OrderProgressData.mayHaveDeliveredScans(order, timeline)
            ? archiveDeliveredAt(ScanDeliveryPolicy.receivedRolls(rolls))
            : Map.of();
    List<FilmHandoverResponse> handovers = filmHandoverService.getByServiceOrderId(order.getId());
    boolean filmReturnPending =
        order.getStatus() == ServiceOrderStatus.CANCELLED
            && CancelledOrderFilmReturn.isPending(order, handovers);
    return LabOrderProgressAssembler.assemble(
        new OrderProgressData(
            order,
            rolls,
            filmRollContextLoader.loadByRollId(rolls),
            timeline,
            archiveService.getScanStatuses(rolls.stream().map(FilmRoll::getId).toList()),
            archiveDeliveredAt,
            paymentService.getOrderPaymentSummary(
                order.getId(), LabServiceOrderServiceImpl.SYSTEM_CLIENT_IP),
            receiptHandoverAt(handovers),
            filmReturnPending,
            clock.instant()));
  }

  /** UC23: lần bàn giao {@code RECEIVED_AT_LAB} sớm nhất; chưa có → {@code null}. */
  private static Instant receiptHandoverAt(List<FilmHandoverResponse> handovers) {
    return handovers.stream()
        .filter(handover -> handover.handoverPoint() == HandoverPoint.RECEIVED_AT_LAB)
        .map(FilmHandoverResponse::occurredAt)
        .min(Comparator.naturalOrder())
        .orElse(null);
  }

  /** {@code filmRollId → archive_rolls.delivered_at}, đọc gộp một trang cho mọi cuộn. */
  private Map<Long, Instant> archiveDeliveredAt(List<FilmRoll> rolls) {
    List<Long> rollIds = rolls.stream().map(FilmRoll::getId).toList();
    // Trang lớn hơn số cuộn để Spring Data không phải chạy thêm câu đếm.
    return archiveService.getArchiveRolls(rollIds, 0, rollIds.size() + 1).stream()
        .collect(
            Collectors.toMap(
                ArchiveRollSummaryResponse::filmRollId, ArchiveRollSummaryResponse::deliveredAt));
  }
}
