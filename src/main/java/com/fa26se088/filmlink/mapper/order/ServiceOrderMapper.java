package com.fa26se088.filmlink.mapper.order;

import com.fa26se088.filmlink.dto.archive.response.ArchiveRollResponse;
import com.fa26se088.filmlink.dto.archive.response.ArchiveRollSummaryResponse;
import com.fa26se088.filmlink.dto.archive.response.RollScanStatusResponse;
import com.fa26se088.filmlink.dto.delivery.response.FilmHandoverResponse;
import com.fa26se088.filmlink.dto.lab.response.FilmLabBriefResponse;
import com.fa26se088.filmlink.dto.machine.response.OrderScheduleChangeResponse;
import com.fa26se088.filmlink.dto.masterdata.response.PrintSizeResponse;
import com.fa26se088.filmlink.dto.payment.response.PayAtLabCollectionResponse;
import com.fa26se088.filmlink.dto.order.response.FilmArchiveRollResponse;
import com.fa26se088.filmlink.dto.order.response.FilmArchiveRollSummaryResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollContextResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollDamagePhotoResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollResponse;
import com.fa26se088.filmlink.dto.order.response.LabServiceOrderResponse;
import com.fa26se088.filmlink.dto.order.response.LabServiceOrderSummaryResponse;
import com.fa26se088.filmlink.dto.order.response.OrderFilmHandoverResponse;
import com.fa26se088.filmlink.dto.order.response.OrderPhotographerResponse;
import com.fa26se088.filmlink.dto.order.response.OrderPrintLineResponse;
import com.fa26se088.filmlink.dto.order.response.ProcessingStageRecordResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderDetailResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderResponse;
import com.fa26se088.filmlink.dto.order.response.ServiceOrderSummaryResponse;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.FilmRollDamagePhoto;
import com.fa26se088.filmlink.entity.order.OrderPrintLine;
import com.fa26se088.filmlink.entity.order.ProcessingStageRecord;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import java.net.URI;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Chuyển Service Order và Film Roll sang DTO. Viết tay, không dùng MapStruct. */
@Component
public class ServiceOrderMapper {

  /**
   * @param payment link thanh toán do service dựng (hiện luôn {@code null}); mapper không gọi
   *     service
   * @param films {@code filmRollId →} thông tin cuộn phim (N-05), do service nạp theo lô
   */
  public ServiceOrderResponse toResponse(
      ServiceOrder order,
      List<FilmRoll> rolls,
      Map<Long, FilmRollContextResponse> films,
      Object payment) {
    return new ServiceOrderResponse(
        order.getId(),
        order.getOrderCode(),
        order.getStatus(),
        order.getFilmLabId(),
        order.getServiceTier(),
        order.getFilmHandoverMethod(),
        order.getPaymentMethod(),
        order.getSpecialRequest(),
        order.getCustomerAddressLine(),
        order.getCustomerDistrict(),
        order.getCustomerProvince(),
        order.getCustomerPhone(),
        order.getPickupWindowStartAt(),
        order.getPickupWindowEndAt(),
        order.getEstimatedTotalVnd(),
        order.getExpectedReturnAt(),
        order.getLabResponseDueAt(),
        rolls.stream()
            .map(
                roll ->
                    toRollResponse(roll, List.of(), null, null, null, films.get(roll.getId())))
            .toList(),
        payment,
        order.getCreatedAt());
  }

  /**
   * UC22, UC23, UC69, UC24, UC26: chi tiết đơn cho chủ lab (mặc định không kèm lịch sử đổi hẹn và
   * chưa tính các trường in / hoàn phim / còn nợ).
   */
  public LabServiceOrderResponse toLabResponse(
      ServiceOrder order,
      List<FilmRoll> rolls,
      Map<Long, FilmRollContextResponse> films,
      OrderPhotographerResponse photographer,
      List<FilmHandoverResponse> handovers,
      List<ProcessingStageRecord> stages,
      Map<Long, RollScanStatusResponse> scanStatuses,
      Map<Long, List<FilmRollDamagePhotoResponse>> damagePhotosByRollId) {
    return toLabResponse(
        order,
        rolls,
        films,
        photographer,
        handovers,
        stages,
        scanStatuses,
        damagePhotosByRollId,
        List.of(),
        false,
        List.of(),
        0L,
        null);
  }

  /**
   * UC22, UC23, UC69, UC24, UC26: chi tiết đơn cho chủ lab (mặc định không kèm lịch sử đổi hẹn).
   */
  public LabServiceOrderResponse toLabResponse(
      ServiceOrder order,
      List<FilmRoll> rolls,
      Map<Long, FilmRollContextResponse> films,
      OrderPhotographerResponse photographer,
      List<FilmHandoverResponse> handovers,
      List<ProcessingStageRecord> stages,
      Map<Long, RollScanStatusResponse> scanStatuses,
      Map<Long, List<FilmRollDamagePhotoResponse>> damagePhotosByRollId,
      boolean filmReturnPending,
      List<OrderPrintLineResponse> printLines,
      long printSubtotalVnd,
      Long outstandingVnd) {
    return toLabResponse(
        order,
        rolls,
        films,
        photographer,
        handovers,
        stages,
        scanStatuses,
        damagePhotosByRollId,
        List.of(),
        filmReturnPending,
        printLines,
        printSubtotalVnd,
        outstandingVnd,
        null);
  }

  /**
   * UC22, UC23, UC69, UC24, UC26, TC022: chi tiết đơn cho chủ lab; {@code photographer} do service
   * đọc qua domain account, {@code handovers} đọc qua domain delivery, {@code stages} theo thứ tự
   * thời gian, {@code films} ({@code filmRollId →} thông tin cuộn phim, N-05) do service nạp theo
   * lô, {@code scanStatuses} ({@code filmRollId →} tình trạng scan) đọc qua domain archive,
   * {@code damagePhotosByRollId} đọc gộp từ {@code film_roll_damage_photos}, {@code
   * scheduleChanges} đọc từ domain machine (mới nhất trước), {@code filmReturnPending} do service
   * tính (BR-25), {@code outstandingVnd} do service tính (BR-18).
   */
  public LabServiceOrderResponse toLabResponse(
      ServiceOrder order,
      List<FilmRoll> rolls,
      Map<Long, FilmRollContextResponse> films,
      OrderPhotographerResponse photographer,
      List<FilmHandoverResponse> handovers,
      List<ProcessingStageRecord> stages,
      Map<Long, RollScanStatusResponse> scanStatuses,
      Map<Long, List<FilmRollDamagePhotoResponse>> damagePhotosByRollId,
      List<OrderScheduleChangeResponse> scheduleChanges,
      boolean filmReturnPending,
      List<OrderPrintLineResponse> printLines,
      long printSubtotalVnd,
      Long outstandingVnd) {
    return toLabResponse(
        order,
        rolls,
        films,
        photographer,
        handovers,
        stages,
        scanStatuses,
        damagePhotosByRollId,
        scheduleChanges,
        filmReturnPending,
        printLines,
        printSubtotalVnd,
        outstandingVnd,
        null);
  }

  /** UC22, UC31: chi tiết đơn cho chủ lab kèm bản ghi thu tiền tại lab (nếu có). */
  public LabServiceOrderResponse toLabResponse(
      ServiceOrder order,
      List<FilmRoll> rolls,
      Map<Long, FilmRollContextResponse> films,
      OrderPhotographerResponse photographer,
      List<FilmHandoverResponse> handovers,
      List<ProcessingStageRecord> stages,
      Map<Long, RollScanStatusResponse> scanStatuses,
      Map<Long, List<FilmRollDamagePhotoResponse>> damagePhotosByRollId,
      List<OrderScheduleChangeResponse> scheduleChanges,
      boolean filmReturnPending,
      List<OrderPrintLineResponse> printLines,
      long printSubtotalVnd,
      Long outstandingVnd,
      PayAtLabCollectionResponse payAtLabCollection) {
    return new LabServiceOrderResponse(
        order.getId(),
        order.getOrderCode(),
        order.getStatus(),
        order.getServiceTier(),
        order.getFilmHandoverMethod(),
        order.getPaymentMethod(),
        order.getSpecialRequest(),
        order.getCustomerAddressLine(),
        order.getCustomerDistrict(),
        order.getCustomerProvince(),
        order.getCustomerPhone(),
        order.getPickupWindowStartAt(),
        order.getPickupWindowEndAt(),
        order.getEstimatedTotalVnd(),
        order.getFinalTotalVnd(),
        order.getPriceLockedAt(),
        order.getExpectedReturnAt(),
        order.getPromisedReturnAt(),
        order.getMachineAssignmentConfirmedAt(),
        order.getLabResponseDueAt(),
        order.getAcceptedAt(),
        order.getDeliveredAt(),
        order.getClosedAt(),
        order.getCancelledAt(),
        order.getRejectionReason(),
        order.getCancellationReason(),
        order.isKeepNegativesAtLab(),
        photographer,
        rolls.stream()
            .map(
                roll ->
                    toLabRollResponse(
                        roll,
                        scanStatuses.get(roll.getId()),
                        damagePhotosByRollId.getOrDefault(roll.getId(), List.of()),
                        films.get(roll.getId())))
            .toList(),
        handovers,
        stages.stream().map(this::toStageResponse).toList(),
        scheduleChanges == null ? List.of() : List.copyOf(scheduleChanges),
        order.getCreatedAt(),
        filmReturnPending,
        printLines,
        printSubtotalVnd,
        outstandingVnd,
        payAtLabCollection);
  }

  /** UC22: một dòng danh sách đơn của lab; {@code rollCount} do service đếm gộp cả trang. */
  public LabServiceOrderSummaryResponse toLabSummaryResponse(ServiceOrder order, long rollCount) {
    return new LabServiceOrderSummaryResponse(
        order.getId(),
        order.getOrderCode(),
        order.getStatus(),
        order.getServiceTier(),
        order.getFilmHandoverMethod(),
        order.getPaymentMethod(),
        rollCount,
        order.getEstimatedTotalVnd(),
        order.getLabResponseDueAt(),
        order.getExpectedReturnAt(),
        order.getCreatedAt());
  }

  /** UC25: một dòng danh sách đơn của Photographer; tên lab và số cuộn do service đọc gộp. */
  public ServiceOrderSummaryResponse toSummaryResponse(
      ServiceOrder order, String labName, long rollCount) {
    return toSummaryResponse(order, labName, rollCount, List.of());
  }

  /**
   * UC25, TC023: một dòng danh sách đơn của Photographer kèm danh sách phiếu đổi lịch hẹn trả
   * (mới nhất trước).
   */
  public ServiceOrderSummaryResponse toSummaryResponse(
      ServiceOrder order,
      String labName,
      long rollCount,
      List<OrderScheduleChangeResponse> scheduleChanges) {
    return new ServiceOrderSummaryResponse(
        order.getId(),
        order.getOrderCode(),
        order.getStatus(),
        order.getFilmLabId(),
        labName,
        rollCount,
        order.getEstimatedTotalVnd(),
        order.getFinalTotalVnd(),
        order.getExpectedReturnAt(),
        order.getPromisedReturnAt(),
        scheduleChanges == null ? List.of() : List.copyOf(scheduleChanges),
        order.getCreatedAt());
  }

  /**
   * UC25: chi tiết đơn cho Photographer (mặc định không kèm lịch sử đổi lịch hẹn trả).
   */
  public ServiceOrderDetailResponse toDetailResponse(
      ServiceOrder order,
      FilmLabBriefResponse lab,
      List<FilmRoll> rolls,
      Map<Long, FilmRollContextResponse> films,
      List<ProcessingStageRecord> stages,
      List<FilmHandoverResponse> handovers,
      Map<Long, List<FilmRollDamagePhotoResponse>> damagePhotosByRollId,
      Map<Long, Long> archiveRollIds,
      Object payment) {
    return toDetailResponse(
        order,
        lab,
        rolls,
        films,
        stages,
        handovers,
        damagePhotosByRollId,
        archiveRollIds,
        List.of(),
        payment,
        false,
        List.of(),
        0L,
        null);
  }

  /**
   * UC25: chi tiết đơn cho Photographer (mặc định không kèm lịch sử đổi lịch hẹn trả).
   */
  public ServiceOrderDetailResponse toDetailResponse(
      ServiceOrder order,
      FilmLabBriefResponse lab,
      List<FilmRoll> rolls,
      Map<Long, FilmRollContextResponse> films,
      List<ProcessingStageRecord> stages,
      List<FilmHandoverResponse> handovers,
      Map<Long, List<FilmRollDamagePhotoResponse>> damagePhotosByRollId,
      Map<Long, Long> archiveRollIds,
      Object payment,
      boolean filmReturnPending,
      List<OrderPrintLineResponse> printLines,
      long printSubtotalVnd,
      Long outstandingVnd) {
    return toDetailResponse(
        order,
        lab,
        rolls,
        films,
        stages,
        handovers,
        damagePhotosByRollId,
        archiveRollIds,
        List.of(),
        payment,
        filmReturnPending,
        printLines,
        printSubtotalVnd,
        outstandingVnd,
        null);
  }

  /**
   * UC25, TC023: chi tiết đơn cho Photographer. {@code lab} đọc qua domain lab, {@code handovers}
   * qua domain delivery (bỏ người thực hiện phía lab), {@code stages} theo thứ tự thời gian (bỏ
   * người ghi), {@code scheduleChanges} đọc từ domain machine (mới nhất trước).
   *
   * @param films {@code filmRollId →} thông tin cuộn phim (N-05), do service nạp theo lô
   * @param damagePhotosByRollId {@code filmRollId →} danh sách ảnh bằng chứng cuộn hỏng (BR-26)
   * @param archiveRollIds {@code filmRollId → archiveRollId} của các cuộn đã giao scan (UC28);
   *     rỗng khi đơn chưa giao scan
   * @param scheduleChanges danh sách phiếu đổi ngày hẹn trả kèm trạng thái phản hồi của khách
   * @param payment thông tin thanh toán do service dựng (hiện luôn {@code null})
   * @param filmReturnPending BR-25: do service tính từ các lần bàn giao
   * @param printLines BR-63: dòng in do service dựng ({@code billable} tính lúc đọc)
   * @param outstandingVnd BR-18: số còn phải trả thêm do service tính ({@code null} nếu không áp
   *     dụng)
   */
  public ServiceOrderDetailResponse toDetailResponse(
      ServiceOrder order,
      FilmLabBriefResponse lab,
      List<FilmRoll> rolls,
      Map<Long, FilmRollContextResponse> films,
      List<ProcessingStageRecord> stages,
      List<FilmHandoverResponse> handovers,
      Map<Long, List<FilmRollDamagePhotoResponse>> damagePhotosByRollId,
      Map<Long, Long> archiveRollIds,
      List<OrderScheduleChangeResponse> scheduleChanges,
      Object payment,
      boolean filmReturnPending,
      List<OrderPrintLineResponse> printLines,
      long printSubtotalVnd,
      Long outstandingVnd) {
    return toDetailResponse(
        order,
        lab,
        rolls,
        films,
        stages,
        handovers,
        damagePhotosByRollId,
        archiveRollIds,
        scheduleChanges,
        payment,
        filmReturnPending,
        printLines,
        printSubtotalVnd,
        outstandingVnd,
        null);
  }

  /** UC25, UC31: chi tiết đơn cho Photographer kèm bản ghi thu tiền tại lab (nếu có). */
  public ServiceOrderDetailResponse toDetailResponse(
      ServiceOrder order,
      FilmLabBriefResponse lab,
      List<FilmRoll> rolls,
      Map<Long, FilmRollContextResponse> films,
      List<ProcessingStageRecord> stages,
      List<FilmHandoverResponse> handovers,
      Map<Long, List<FilmRollDamagePhotoResponse>> damagePhotosByRollId,
      Map<Long, Long> archiveRollIds,
      List<OrderScheduleChangeResponse> scheduleChanges,
      Object payment,
      boolean filmReturnPending,
      List<OrderPrintLineResponse> printLines,
      long printSubtotalVnd,
      Long outstandingVnd,
      PayAtLabCollectionResponse payAtLabCollection) {
    return new ServiceOrderDetailResponse(
        order.getId(),
        order.getOrderCode(),
        order.getStatus(),
        lab,
        order.getServiceTier(),
        order.getFilmHandoverMethod(),
        order.getPaymentMethod(),
        order.getSpecialRequest(),
        order.getCustomerAddressLine(),
        order.getCustomerDistrict(),
        order.getCustomerProvince(),
        order.getCustomerPhone(),
        order.getPickupWindowStartAt(),
        order.getPickupWindowEndAt(),
        order.getEstimatedTotalVnd(),
        order.getFinalTotalVnd(),
        order.getPriceLockedAt(),
        order.getExpectedReturnAt(),
        order.getPromisedReturnAt(),
        order.getAcceptedAt(),
        order.getDeliveredAt(),
        order.getClosedAt(),
        order.getCancelledAt(),
        order.getCancellationReason(),
        order.getCancellationFeeVnd(),
        order.isKeepNegativesAtLab(),
        rolls.stream()
            .map(
                roll ->
                    toRollResponse(
                        roll,
                        damagePhotosByRollId.getOrDefault(roll.getId(), List.of()),
                        archiveRollIds.get(roll.getId()),
                        null,
                        null,
                        films.get(roll.getId())))
            .toList(),
        stages.stream().map(this::toStageResponse).toList(),
        handovers.stream().map(this::toOrderHandoverResponse).toList(),
        scheduleChanges == null ? List.of() : List.copyOf(scheduleChanges),
        payment,
        order.getCreatedAt(),
        filmReturnPending,
        printLines,
        printSubtotalVnd,
        outstandingVnd,
        payAtLabCollection);
  }

  /**
   * BR-63: một dòng in của đơn. {@code rollSequence}, {@code size} (đọc gộp qua domain masterdata)
   * và {@code billable} do service tính.
   */
  public OrderPrintLineResponse toPrintLineResponse(
      OrderPrintLine line, Short rollSequence, PrintSizeResponse size, boolean billable) {
    return new OrderPrintLineResponse(
        line.getId(),
        line.getFilmRollId(),
        rollSequence,
        line.getPrintSizeId(),
        size == null ? null : size.code(),
        size == null ? null : size.displayName(),
        size == null ? null : size.widthMm(),
        size == null ? null : size.heightMm(),
        line.getQuantity(),
        line.getUnitPriceVnd(),
        line.getAmountVnd(),
        billable,
        line.getPrintProfile(),
        line.getPrintProfileSource());
  }

  /** BR-25: bàn giao cho Photographer, không có {@code performedByAccountId} / {@code Name}. */
  public OrderFilmHandoverResponse toOrderHandoverResponse(FilmHandoverResponse handover) {
    return new OrderFilmHandoverResponse(
        handover.id(),
        handover.handoverPoint(),
        handover.rollCount(),
        handover.note(),
        handover.occurredAt(),
        handover.photos());
  }

  /** BR-07, UC24: một mốc công đoạn (kèm cờ {@code adminReversion}). */
  public ProcessingStageRecordResponse toStageResponse(ProcessingStageRecord record) {
    return new ProcessingStageRecordResponse(
        record.getStage(), record.getRecordedAt(), record.getNote(), record.isAdminReversion());
  }

  /** BR-26: một ảnh bằng chứng cuộn phim hỏng kèm URL ký có hạn. */
  public FilmRollDamagePhotoResponse toDamagePhotoResponse(
      FilmRollDamagePhoto photo, URI signedUrl) {
    return new FilmRollDamagePhotoResponse(photo.getId(), signedUrl, photo.getCreatedAt());
  }

  /** UC26: cuộn kèm số ảnh xem trước và link file gốc cho chủ lab ({@code scan} có thể null). */
  public FilmRollResponse toLabRollResponse(
      FilmRoll roll, RollScanStatusResponse scan, FilmRollContextResponse film) {
    return toLabRollResponse(roll, scan, List.of(), film);
  }

  /** UC24, UC26: cuộn cho chủ lab kèm trạng thái scan và ảnh bằng chứng cuộn hỏng (nếu có). */
  public FilmRollResponse toLabRollResponse(
      FilmRoll roll,
      RollScanStatusResponse scan,
      List<FilmRollDamagePhotoResponse> damagePhotos,
      FilmRollContextResponse film) {
    return scan == null
        ? toRollResponse(roll, damagePhotos, null, 0L, null, film)
        : toRollResponse(
            roll, damagePhotos, null, scan.previewCount(), scan.fullResolutionLink(), film);
  }

  /**
   * UC28: một dòng archive của Photographer; {@code labName}, {@code filmStockName}, {@code
   * filmFormatName} do service đọc gộp qua domain lab / masterdata.
   */
  public FilmArchiveRollSummaryResponse toArchiveSummaryResponse(
      ArchiveRollSummaryResponse archive,
      FilmRoll roll,
      ServiceOrder order,
      String labName,
      String filmStockName,
      String filmFormatName) {
    return new FilmArchiveRollSummaryResponse(
        archive.id(),
        roll.getId(),
        roll.getRollSequence(),
        order.getId(),
        order.getOrderCode(),
        order.getFilmLabId(),
        labName,
        roll.getFilmStockId(),
        filmStockName,
        roll.getFilmFormatId(),
        filmFormatName,
        archive.deliveredAt(),
        archive.previewCount(),
        archive.coverPreviewUrl());
  }

  /**
   * UC28: chi tiết một cuộn trong archive của Photographer. BR-18: đơn {@code AWAITING_TOP_UP}
   * (còn nợ khoản bổ sung) thì ẩn link file gốc ({@code null}) cho tới khi khách trả đủ; ảnh xem
   * trước (có watermark) vẫn xem được.
   */
  public FilmArchiveRollResponse toArchiveResponse(
      ArchiveRollResponse archive,
      FilmRoll roll,
      ServiceOrder order,
      String labName,
      String filmStockName,
      String filmFormatName) {
    return new FilmArchiveRollResponse(
        archive.id(),
        roll.getId(),
        roll.getRollSequence(),
        order.getId(),
        order.getOrderCode(),
        order.getFilmLabId(),
        labName,
        roll.getFilmStockId(),
        filmStockName,
        roll.getFilmFormatId(),
        filmFormatName,
        roll.getExposureCount(),
        order.getStatus() == ServiceOrderStatus.AWAITING_TOP_UP
            ? null
            : archive.fullResolutionLink(),
        archive.linkVerifiedAt(),
        archive.deliveredAt(),
        archive.camera(),
        archive.lens(),
        archive.shotOn(),
        archive.location(),
        archive.note(),
        archive.frameCountDiscrepancyNote(),
        archive.previews());
  }

  private FilmRollResponse toRollResponse(
      FilmRoll roll,
      List<FilmRollDamagePhotoResponse> damagePhotos,
      Long archiveRollId,
      Long previewScanCount,
      String fullResolutionLink,
      FilmRollContextResponse film) {
    return new FilmRollResponse(
        roll.getId(),
        roll.getRollSequence(),
        roll.getFilmStockId(),
        roll.getFilmStockNameText(),
        roll.getFilmFormatId(),
        roll.getFilmProcessId(),
        roll.getServicePackageId(),
        roll.getServicePackageScanOptionId(),
        roll.getExposureCount(),
        roll.getShootingIso(),
        roll.getPushPullStops(),
        roll.getUnitPriceVnd(),
        roll.getScanOptionPriceVnd(),
        roll.getPushPullSurchargeVnd(),
        roll.getExpressSurchargeVnd(),
        roll.getStatus(),
        roll.getDamageNote(),
        damagePhotos == null ? List.of() : damagePhotos,
        archiveRollId,
        previewScanCount,
        fullResolutionLink,
        roll.getScanProfile(),
        roll.getScanProfileSource(),
        film);
  }
}
