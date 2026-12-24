package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.delivery.response.FilmHandoverResponse;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.dto.order.request.CancelServiceOrderRequest;
import com.fa26se088.filmlink.dto.order.response.CancellationQuoteResponse;
import com.fa26se088.filmlink.dto.payment.ClosedOrderCommission;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.delivery.enums.HandoverPoint;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.FilmRollStatus;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.entity.order.enums.SystemCancellationReason;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.order.ServiceOrderMapper;
import com.fa26se088.filmlink.repository.order.FilmRollDamagePhotoRepository;
import com.fa26se088.filmlink.repository.order.FilmRollRepository;
import com.fa26se088.filmlink.repository.order.OrderPrintLineRepository;
import com.fa26se088.filmlink.repository.order.ProcessingStageRecordRepository;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.delivery.FilmHandoverService;
import com.fa26se088.filmlink.service.delivery.ShipmentService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.machine.CapacitySchedulingService;
import com.fa26se088.filmlink.service.machine.ScheduleChangeService;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import com.fa26se088.filmlink.service.masterdata.PrintSizeService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.payment.CommissionService;
import com.fa26se088.filmlink.service.payment.OrderPayAtLabPaymentService;
import com.fa26se088.filmlink.service.payment.PaymentService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Report 5: Func122 (cancel, UC60), Func123 (cancellationQuote, UC60), Func124 (cancelBySystem,
 * BR-38), Func126 (autoCloseDeliveredOrders, UC29). Mọi dependency là mock; phí huỷ 20%, tự đóng
 * sau 7 ngày.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ServiceOrderServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-12-23T03:00:00Z");
  private static final Instant AUTO_CLOSE_CUTOFF = NOW.minus(Duration.ofDays(7));
  private static final long PHOTOGRAPHER_ID = 10L;
  private static final long OTHER_USER_ID = 20L;
  private static final long OWNER_ID = 30L;
  private static final long LAB_ID = 7L;
  private static final long ORDER_ID = 112L;
  private static final long ORDER_B = 118L;
  private static final String REASON = "Tôi đổi kế hoạch chụp ảnh";

  @Mock private ServiceOrderRepository serviceOrderRepository;
  @Mock private FilmRollRepository filmRollRepository;
  @Mock private FilmRollDamagePhotoRepository filmRollDamagePhotoRepository;
  @Mock private FilmLabService filmLabService;
  @Mock private MasterdataService masterdataService;
  @Mock private SystemParameterService systemParameterService;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private ServiceOrderMapper serviceOrderMapper;
  @Mock private FilmRollContextLoader filmRollContextLoader;
  @Mock private ScheduleChangeService scheduleChangeService;
  @Mock private ProcessingStageRecordRepository processingStageRecordRepository;
  @Mock private FilmHandoverService filmHandoverService;
  @Mock private ArchiveService archiveService;
  @Mock private StorageClient storageClient;
  @Mock private CommissionService commissionService;
  @Mock private PaymentService paymentService;
  @Mock private OrderPayAtLabPaymentService orderPayAtLabPaymentService;
  @Mock private OrderComplaintStatusReader orderComplaintStatusReader;
  @Mock private ShipmentService shipmentService;
  @Mock private CapacitySchedulingService capacitySchedulingService;
  @Mock private OrderPrintLineRepository orderPrintLineRepository;
  @Mock private PrintSizeService printSizeService;
  @Mock private PlatformTransactionManager transactionManager;

  private ServiceOrderServiceImpl service;
  private ServiceOrder order;

  @BeforeEach
  void setUp() {
    service =
        new ServiceOrderServiceImpl(
            serviceOrderRepository,
            filmRollRepository,
            filmRollDamagePhotoRepository,
            filmLabService,
            masterdataService,
            systemParameterService,
            auditLogService,
            eventPublisher,
            serviceOrderMapper,
            filmRollContextLoader,
            scheduleChangeService,
            processingStageRecordRepository,
            filmHandoverService,
            archiveService,
            storageClient,
            commissionService,
            paymentService,
            orderPayAtLabPaymentService,
            orderComplaintStatusReader,
            shipmentService,
            capacitySchedulingService,
            orderPrintLineRepository,
            printSizeService,
            transactionManager,
            Clock.fixed(NOW, ZoneOffset.UTC));
    order = givenOrder(ORDER_ID, ServiceOrderStatus.AWAITING_LAB_CONFIRMATION);
    when(serviceOrderRepository.saveAndFlush(any(ServiceOrder.class)))
        .thenAnswer(inv -> inv.getArgument(0));
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab Phim Sài Gòn", true));
    when(systemParameterService.getPercent(SystemParameterKey.ORDER_CANCELLATION_FEE_RATE))
        .thenReturn(20d);
    when(systemParameterService.getInteger(SystemParameterKey.ORDER_AUTO_CLOSE_DAYS))
        .thenReturn(7);
  }

  // ---------------------------------------------------------------- Func122 cancel

  @Test
  @DisplayName("Func122-UTCID01 cancel before film receipt refunds 100% without a fee")
  void cancel_beforeReceipt_refundsEverything() {
    givenPaid(220_000L);

    cancel(REASON);

    assertCancelled(PHOTOGRAPHER_ID, REASON, 0L);
    verify(paymentService).cancelPendingOrderPayments(ORDER_ID, REASON);
    verify(paymentService).createOrderRefund(ORDER_ID, 220_000L, REASON);
    verify(shipmentService).cancelForOrder(ORDER_ID, REASON);
    verify(capacitySchedulingService, never()).release(anyLong());
    assertThat(singleAudit().action()).isEqualTo(AuditAction.ORDER_CANCELLED);
    assertThat(singleAudit().after())
        .containsEntry("cancellationFeeVnd", 0L)
        .containsEntry("refundVnd", 220_000L);
    assertThat(notifications()).extracting(NotificationEvent::accountId).containsExactly(OWNER_ID);
  }

  @Test
  @DisplayName("Func122-UTCID02 cancel while processing keeps a 20% fee and asks to return film")
  void cancel_afterReceipt_keepsFeeAndRequiresFilmReturn() {
    order.setStatus(ServiceOrderStatus.IN_PROCESSING);
    givenPaid(220_000L);
    givenFilmReceivedAtLab(1);

    cancel(REASON);

    assertCancelled(PHOTOGRAPHER_ID, REASON, 44_000L);
    verify(paymentService).createOrderRefund(ORDER_ID, 176_000L, REASON);
    verify(capacitySchedulingService).release(ORDER_ID);
    assertThat(singleAudit().after())
        .containsEntry("cancellationFeeVnd", 44_000L)
        .containsEntry("refundVnd", 176_000L)
        .containsEntry("feeRatePercent", 20d);
    assertThat(notifications())
        .extracting(NotificationEvent::accountId)
        .containsExactlyInAnyOrder(OWNER_ID, OWNER_ID, PHOTOGRAPHER_ID);
    assertThat(notifications())
        .extracting(NotificationEvent::title)
        .filteredOn(title -> title.contains("cần trả lại phim"))
        .hasSize(2);
  }

  @Test
  @DisplayName("Func122-UTCID03 cancel an unpaid order creates no refund and no lab notice")
  void cancel_unpaidOrder_createsNoRefund() {
    order.setStatus(ServiceOrderStatus.AWAITING_PAYMENT);
    givenPaid(0L);

    cancel(REASON);

    assertCancelled(PHOTOGRAPHER_ID, REASON, 0L);
    verify(paymentService).cancelPendingOrderPayments(ORDER_ID, REASON);
    verify(paymentService, never()).createOrderRefund(anyLong(), anyLong(), any());
    assertThat(notifications()).isEmpty();
  }

  @Test
  @DisplayName("Func122-UTCID04 cancel with a 10 character reason after trimming is allowed")
  void cancel_tenCharacterReason_isAllowed() {
    givenPaid(220_000L);

    cancel("  1234567890  ");

    assertCancelled(PHOTOGRAPHER_ID, "1234567890", 0L);
  }

  @Test
  @DisplayName("Func122-UTCID05 cancel rounds the 20% fee of 99999 half up to 20000")
  void cancel_feeIsRoundedHalfUp() {
    order.setStatus(ServiceOrderStatus.AWAITING_MACHINE_ASSIGNMENT);
    givenPaid(99_999L);

    cancel(REASON);

    assertCancelled(PHOTOGRAPHER_ID, REASON, 20_000L);
    verify(paymentService).createOrderRefund(ORDER_ID, 79_999L, REASON);
  }

  @Test
  @DisplayName("Func122-UTCID06 cancel with a 9 character reason after trimming is refused")
  void cancel_nineCharacterReason_isInvalid() {
    givenPaid(220_000L);

    assertCancelRefused("  123456789  ", ErrorCode.VALIDATION_ERROR);
  }

  @Test
  @DisplayName("Func122-UTCID07 cancel an order whose result is ready is ORDER_STATUS_CONFLICT")
  void cancel_readyForHandover_isConflict() {
    order.setStatus(ServiceOrderStatus.READY_FOR_HANDOVER);

    assertCancelRefused(REASON, ErrorCode.ORDER_STATUS_CONFLICT);
  }

  @Test
  @DisplayName("Func122-UTCID08 cancel a second time is ORDER_STATUS_CONFLICT")
  void cancel_alreadyCancelled_isConflict() {
    order.setStatus(ServiceOrderStatus.CANCELLED);

    assertCancelRefused(REASON, ErrorCode.ORDER_STATUS_CONFLICT);
  }

  @Test
  @DisplayName("Func122-UTCID09 cancel a suspended order is ORDER_STATUS_CONFLICT")
  void cancel_suspended_isConflict() {
    order.setStatus(ServiceOrderStatus.SUSPENDED);

    assertCancelRefused(REASON, ErrorCode.ORDER_STATUS_CONFLICT);
  }

  @Test
  @DisplayName("Func122-UTCID10 cancel an order of another photographer is ORDER_NOT_FOUND")
  void cancel_notOwner_isNotFound() {
    assertError(
        () -> service.cancel(OTHER_USER_ID, ORDER_ID, new CancelServiceOrderRequest(REASON)),
        ErrorCode.ORDER_NOT_FOUND);
    assertNothingWritten(ServiceOrderStatus.AWAITING_LAB_CONFIRMATION);
  }

  @Test
  @DisplayName("Func122-UTCID11 cancel during a concurrent update is a conflict without refund")
  void cancel_concurrentUpdate_isConflict() {
    givenPaid(220_000L);
    givenConcurrentUpdateOf(order);

    assertError(() -> cancel(REASON), ErrorCode.ORDER_STATUS_CONFLICT);
    assertNoMoneyAuditOrEvent();
  }

  // ---------------------------------------------------------------- Func123 cancellationQuote

  @Test
  @DisplayName("Func123-UTCID01 cancellationQuote before film receipt has no fee")
  void cancellationQuote_beforeReceipt_hasNoFee() {
    givenPaid(220_000L);

    assertQuote(new CancellationQuoteResponse(true, null, 220_000L, 0d, 0L, 220_000L, false));
  }

  @Test
  @DisplayName("Func123-UTCID02 cancellationQuote while processing has a 20% fee")
  void cancellationQuote_afterReceipt_hasFee() {
    order.setStatus(ServiceOrderStatus.IN_PROCESSING);
    givenPaid(220_000L);

    assertQuote(
        new CancellationQuoteResponse(true, null, 220_000L, 20d, 44_000L, 176_000L, true));
  }

  @Test
  @DisplayName("Func123-UTCID03 cancellationQuote of a processing order with 0 paid is all zero")
  void cancellationQuote_nothingPaid_isZero() {
    order.setStatus(ServiceOrderStatus.IN_PROCESSING);
    givenPaid(0L);

    assertQuote(new CancellationQuoteResponse(true, null, 0L, 20d, 0L, 0L, true));
  }

  @Test
  @DisplayName("Func123-UTCID04 cancellationQuote clamps a negative net paid amount to 0")
  void cancellationQuote_negativeNetPaid_isClampedToZero() {
    givenPaid(-1L);

    assertQuote(new CancellationQuoteResponse(true, null, 0L, 0d, 0L, 0L, false));
  }

  @Test
  @DisplayName("Func123-UTCID05 cancellationQuote of a delivered order is not cancellable")
  void cancellationQuote_delivered_isNotCancellable() {
    order.setStatus(ServiceOrderStatus.DELIVERED);
    givenPaid(220_000L);

    assertNotCancellable("khiếu nại");
  }

  @Test
  @DisplayName("Func123-UTCID06 cancellationQuote of a suspended order is not cancellable")
  void cancellationQuote_suspended_isNotCancellable() {
    order.setStatus(ServiceOrderStatus.SUSPENDED);
    givenPaid(220_000L);

    assertNotCancellable("tạm ngưng");
  }

  @Test
  @DisplayName("Func123-UTCID07 cancellationQuote of another photographer is ORDER_NOT_FOUND")
  void cancellationQuote_notOwner_isNotFound() {
    assertError(
        () -> service.cancellationQuote(OTHER_USER_ID, ORDER_ID), ErrorCode.ORDER_NOT_FOUND);
    verifyNoInteractions(paymentService);
  }

  // ---------------------------------------------------------------- Func124 cancelBySystem

  @Test
  @DisplayName("Func124-UTCID01 cancelBySystem refunds 100% and notifies both sides")
  void cancelBySystem_labNoResponse_refundsAndNotifies() {
    givenPaid(220_000L);

    service.cancelBySystem(ORDER_ID, SystemCancellationReason.LAB_NO_RESPONSE, " Quá hạn ");

    String reason = SystemCancellationReason.LAB_NO_RESPONSE.label() + " — Quá hạn";
    assertCancelled(null, reason, 0L);
    verify(paymentService).cancelPendingOrderPayments(ORDER_ID, reason);
    verify(paymentService).createOrderRefund(ORDER_ID, 220_000L, reason);
    verify(capacitySchedulingService).release(ORDER_ID);
    verify(shipmentService).cancelForOrder(ORDER_ID, reason);
    assertThat(singleAudit().action()).isEqualTo(AuditAction.ORDER_CANCELLED);
    assertThat(singleAudit().reason()).isEqualTo("System: LAB_NO_RESPONSE");
    assertThat(singleAudit().after()).containsEntry("refundVnd", 220_000L);
    assertThat(notifications())
        .extracting(NotificationEvent::accountId)
        .containsExactlyInAnyOrder(PHOTOGRAPHER_ID, OWNER_ID);
  }

  @Test
  @DisplayName("Func124-UTCID02 cancelBySystem after film receipt also asks to return the film")
  void cancelBySystem_filmAtLab_requiresFilmReturn() {
    order.setStatus(ServiceOrderStatus.IN_PROCESSING);
    givenPaid(220_000L);
    givenFilmReceivedAtLab(1);

    service.cancelBySystem(ORDER_ID, SystemCancellationReason.NO_COMPATIBLE_MACHINE, null);

    assertCancelled(null, SystemCancellationReason.NO_COMPATIBLE_MACHINE.label(), 0L);
    verify(paymentService).createOrderRefund(eq(ORDER_ID), eq(220_000L), any());
    assertThat(notifications())
        .filteredOn(event -> event.title().contains("cần trả lại phim"))
        .extracting(NotificationEvent::accountId)
        .containsExactlyInAnyOrder(OWNER_ID, PHOTOGRAPHER_ID);
  }

  @Test
  @DisplayName("Func124-UTCID03 cancelBySystem of an unpaid order notifies only the customer")
  void cancelBySystem_unpaid_notifiesOnlyPhotographer() {
    order.setStatus(ServiceOrderStatus.AWAITING_PAYMENT);
    givenPaid(0L);

    service.cancelBySystem(ORDER_ID, SystemCancellationReason.PAYMENT_EXPIRED, "Quá 24 giờ");

    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.CANCELLED);
    verify(paymentService, never()).createOrderRefund(anyLong(), anyLong(), any());
    assertThat(notifications())
        .extracting(NotificationEvent::accountId)
        .containsExactly(PHOTOGRAPHER_ID);
  }

  @Test
  @DisplayName("Func124-UTCID04 cancelBySystem of an already cancelled order changes nothing")
  void cancelBySystem_alreadyCancelled_isNoOp() {
    order.setStatus(ServiceOrderStatus.CANCELLED);

    service.cancelBySystem(ORDER_ID, SystemCancellationReason.PAYMENT_EXPIRED, null);

    assertNothingWritten(ServiceOrderStatus.CANCELLED);
  }

  @Test
  @DisplayName("Func124-UTCID05 cancelBySystem cuts a too long reason to 500 characters")
  void cancelBySystem_longNote_isCutTo500() {
    givenPaid(0L);

    service.cancelBySystem(
        ORDER_ID, SystemCancellationReason.LAB_NO_RESPONSE, "x".repeat(500));

    assertThat(order.getCancellationReason())
        .hasSize(500)
        .startsWith(SystemCancellationReason.LAB_NO_RESPONSE.label());
  }

  @Test
  @DisplayName("Func124-UTCID06 cancelBySystem with 0 rolls received asks for no film return")
  void cancelBySystem_zeroRollsAtLab_requiresNoFilmReturn() {
    order.setStatus(ServiceOrderStatus.AWAITING_FILM);
    givenPaid(220_000L);
    givenFilmReceivedAtLab(0);

    service.cancelBySystem(ORDER_ID, SystemCancellationReason.ZERO_ROLLS_RECEIVED, null);

    verify(paymentService).createOrderRefund(eq(ORDER_ID), eq(220_000L), any());
    assertThat(notifications())
        .extracting(NotificationEvent::title)
        .hasSize(2)
        .noneMatch(title -> title.contains("cần trả lại phim"));
  }

  @Test
  @DisplayName("Func124-UTCID07 cancelBySystem of an unknown order is ORDER_NOT_FOUND")
  void cancelBySystem_unknownOrder_isNotFound() {
    assertError(
        () -> service.cancelBySystem(999L, SystemCancellationReason.PAYMENT_EXPIRED, null),
        ErrorCode.ORDER_NOT_FOUND);
    assertNothingWritten(ServiceOrderStatus.AWAITING_LAB_CONFIRMATION);
  }

  @Test
  @DisplayName("Func124-UTCID08 cancelBySystem of a delivered order is ORDER_STATUS_CONFLICT")
  void cancelBySystem_delivered_isConflict() {
    assertSystemCancelRefused(ServiceOrderStatus.DELIVERED);
  }

  @Test
  @DisplayName("Func124-UTCID09 cancelBySystem of a suspended order is ORDER_STATUS_CONFLICT")
  void cancelBySystem_suspended_isConflict() {
    assertSystemCancelRefused(ServiceOrderStatus.SUSPENDED);
  }

  @Test
  @DisplayName("Func124-UTCID10 cancelBySystem during a concurrent update is a conflict")
  void cancelBySystem_concurrentUpdate_isConflict() {
    givenPaid(220_000L);
    givenConcurrentUpdateOf(order);

    assertError(
        () -> service.cancelBySystem(ORDER_ID, SystemCancellationReason.LAB_NO_RESPONSE, null),
        ErrorCode.ORDER_STATUS_CONFLICT);
    assertNoMoneyAuditOrEvent();
  }

  // ---------------------------------------------------------------- Func126 autoClose...

  @Test
  @DisplayName("Func126-UTCID01 autoCloseDeliveredOrders closes 2 overdue ONLINE orders")
  void autoClose_twoOverdueOrders_closesBoth() {
    givenDelivered(order, AUTO_CLOSE_CUTOFF.minusSeconds(60));
    ServiceOrder second = givenOrder(ORDER_B, ServiceOrderStatus.DELIVERED);
    givenDelivered(second, AUTO_CLOSE_CUTOFF.minus(Duration.ofDays(1)));
    givenOverdueIds(ORDER_ID, ORDER_B);

    assertThat(service.autoCloseDeliveredOrders()).isEqualTo(2);

    assertThat(List.of(order, second))
        .allSatisfy(
            closed -> {
              assertThat(closed.getStatus()).isEqualTo(ServiceOrderStatus.CLOSED);
              assertThat(closed.getClosedAt()).isEqualTo(NOW);
            });
    ArgumentCaptor<AuditEntry> audits = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService, times(2)).recordSuccess(audits.capture());
    assertThat(audits.getAllValues())
        .allSatisfy(
            entry -> {
              assertThat(entry.action()).isEqualTo(AuditAction.ORDER_CLOSED);
              assertThat(entry.after()).containsEntry("autoClosed", true);
            });
    assertThat(notifications())
        .extracting(NotificationEvent::accountId)
        .containsExactlyInAnyOrder(PHOTOGRAPHER_ID, OWNER_ID, PHOTOGRAPHER_ID, OWNER_ID);
  }

  @Test
  @DisplayName("Func126-UTCID02 autoCloseDeliveredOrders records commission on the final price")
  void autoClose_recordsCommissionOfReceivedRolls() {
    givenDelivered(order, AUTO_CLOSE_CUTOFF.minusSeconds(60));
    order.setFinalTotalVnd(110_000L);
    when(filmRollRepository.findByServiceOrderIdOrderByRollSequenceAsc(ORDER_ID))
        .thenReturn(
            List.of(roll(1L, FilmRollStatus.RECEIVED, 6L), roll(2L, FilmRollStatus.DAMAGED, 8L)));
    givenOverdueIds(ORDER_ID);

    assertThat(service.autoCloseDeliveredOrders()).isEqualTo(1);

    verify(commissionService)
        .recordForClosedOrder(
            new ClosedOrderCommission(ORDER_ID, LAB_ID, List.of(6L), "ONLINE", 110_000L, NOW));
  }

  @Test
  @DisplayName("Func126-UTCID03 autoCloseDeliveredOrders closes a PAY_AT_LAB order once collected")
  void autoClose_payAtLabCollected_isClosed() {
    givenDelivered(order, AUTO_CLOSE_CUTOFF.minusSeconds(60));
    order.setPaymentMethod(PaymentMethod.PAY_AT_LAB);
    when(orderPayAtLabPaymentService.hasConfirmedCollection(ORDER_ID)).thenReturn(true);
    givenOverdueIds(ORDER_ID);

    assertThat(service.autoCloseDeliveredOrders()).isEqualTo(1);
    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.CLOSED);
  }

  @Test
  @DisplayName("Func126-UTCID04 autoCloseDeliveredOrders with no overdue order returns 0")
  void autoClose_noOrders_returnsZero() {
    givenOverdueIds();

    assertThat(service.autoCloseDeliveredOrders()).isZero();
    assertNothingWritten(ServiceOrderStatus.AWAITING_LAB_CONFIRMATION);
  }

  @Test
  @DisplayName("Func126-UTCID05 autoCloseDeliveredOrders skips an order exactly 7 days old")
  void autoClose_exactlySevenDays_isSkipped() {
    givenDelivered(order, AUTO_CLOSE_CUTOFF);
    givenOverdueIds(ORDER_ID);

    assertNotAutoClosed(ServiceOrderStatus.DELIVERED);
  }

  @Test
  @DisplayName("Func126-UTCID06 autoCloseDeliveredOrders closes an order 1 second past 7 days")
  void autoClose_oneSecondPastSevenDays_isClosed() {
    givenDelivered(order, AUTO_CLOSE_CUTOFF.minusSeconds(1));
    givenOverdueIds(ORDER_ID);

    assertThat(service.autoCloseDeliveredOrders()).isEqualTo(1);
    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.CLOSED);
  }

  @Test
  @DisplayName("Func126-UTCID07 autoCloseDeliveredOrders skips an uncollected PAY_AT_LAB order")
  void autoClose_payAtLabNotCollected_isSkipped() {
    givenDelivered(order, AUTO_CLOSE_CUTOFF.minusSeconds(60));
    order.setPaymentMethod(PaymentMethod.PAY_AT_LAB);
    givenOverdueIds(ORDER_ID);

    assertNotAutoClosed(ServiceOrderStatus.DELIVERED);
  }

  @Test
  @DisplayName("Func126-UTCID08 autoCloseDeliveredOrders skips an order with an open complaint")
  void autoClose_openComplaint_isSkipped() {
    givenDelivered(order, AUTO_CLOSE_CUTOFF.minusSeconds(60));
    when(orderComplaintStatusReader.hasOpenComplaint(ORDER_ID)).thenReturn(true);
    givenOverdueIds(ORDER_ID);

    assertNotAutoClosed(ServiceOrderStatus.DELIVERED);
  }

  @Test
  @DisplayName("Func126-UTCID09 autoCloseDeliveredOrders skips an order closed in the meantime")
  void autoClose_closedMeanwhile_isSkipped() {
    givenDelivered(order, AUTO_CLOSE_CUTOFF.minusSeconds(60));
    order.setStatus(ServiceOrderStatus.CLOSED);
    givenOverdueIds(ORDER_ID);

    assertNotAutoClosed(ServiceOrderStatus.CLOSED);
  }

  @Test
  @DisplayName("Func126-UTCID10 autoCloseDeliveredOrders continues after one order fails")
  void autoClose_oneOrderFails_closesTheOther() {
    givenDelivered(order, AUTO_CLOSE_CUTOFF.minusSeconds(60));
    givenConcurrentUpdateOf(order);
    ServiceOrder second = givenOrder(ORDER_B, ServiceOrderStatus.DELIVERED);
    givenDelivered(second, AUTO_CLOSE_CUTOFF.minusSeconds(60));
    givenOverdueIds(ORDER_ID, ORDER_B);

    assertThat(service.autoCloseDeliveredOrders()).isEqualTo(1);

    assertThat(second.getStatus()).isEqualTo(ServiceOrderStatus.CLOSED);
    assertThat(singleAudit().targetId()).isEqualTo(ORDER_B);
    verify(transactionManager).rollback(any());
  }

  // ---------------------------------------------------------------- given

  private ServiceOrder givenOrder(long id, ServiceOrderStatus status) {
    ServiceOrder found = new ServiceOrder();
    ReflectionTestUtils.setField(found, "id", id);
    found.setOrderCode("SO261223" + id);
    found.setPhotographerAccountId(PHOTOGRAPHER_ID);
    found.setFilmLabId(LAB_ID);
    found.setStatus(status);
    found.setPaymentMethod(PaymentMethod.ONLINE);
    found.setEstimatedTotalVnd(220_000L);
    when(serviceOrderRepository.findByIdForUpdate(id)).thenReturn(Optional.of(found));
    when(serviceOrderRepository.findByIdAndPhotographerAccountId(id, PHOTOGRAPHER_ID))
        .thenReturn(Optional.of(found));
    when(serviceOrderRepository.findByIdAndPhotographerAccountIdForUpdate(id, PHOTOGRAPHER_ID))
        .thenReturn(Optional.of(found));
    return found;
  }

  private void givenPaid(long netPaidVnd) {
    when(paymentService.netPaidForOrder(ORDER_ID)).thenReturn(netPaidVnd);
  }

  private void givenFilmReceivedAtLab(int rollCount) {
    when(filmHandoverService.getByServiceOrderId(ORDER_ID))
        .thenReturn(
            List.of(
                new FilmHandoverResponse(
                    1L,
                    HandoverPoint.RECEIVED_AT_LAB,
                    (short) rollCount,
                    null,
                    OWNER_ID,
                    null,
                    NOW.minusSeconds(3600),
                    List.of())));
  }

  private void givenConcurrentUpdateOf(ServiceOrder stale) {
    when(serviceOrderRepository.saveAndFlush(stale))
        .thenThrow(new OptimisticLockingFailureException("stale version"));
  }

  private static void givenDelivered(ServiceOrder delivered, Instant deliveredAt) {
    delivered.setStatus(ServiceOrderStatus.DELIVERED);
    delivered.setDeliveredAt(deliveredAt);
    delivered.setFinalTotalVnd(220_000L);
  }

  private void givenOverdueIds(Long... ids) {
    when(serviceOrderRepository.findIdsByStatusAndPaymentMethodsDeliveredBefore(
            eq(ServiceOrderStatus.DELIVERED), any(), eq(AUTO_CLOSE_CUTOFF), any()))
        .thenReturn(List.of(ids));
  }

  private static FilmRoll roll(long id, FilmRollStatus status, long servicePackageId) {
    FilmRoll roll = new FilmRoll();
    ReflectionTestUtils.setField(roll, "id", id);
    roll.setStatus(status);
    roll.setServicePackageId(servicePackageId);
    return roll;
  }

  // ---------------------------------------------------------------- when / assert

  private void cancel(String reason) {
    service.cancel(PHOTOGRAPHER_ID, ORDER_ID, new CancelServiceOrderRequest(reason));
  }

  private void assertCancelled(Long cancelledBy, String reason, long feeVnd) {
    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.CANCELLED);
    assertThat(order.getCancelledAt()).isEqualTo(NOW);
    assertThat(order.getCancelledByAccountId()).isEqualTo(cancelledBy);
    assertThat(order.getCancellationReason()).isEqualTo(reason);
    assertThat(order.getCancellationFeeVnd()).isEqualTo(feeVnd);
    verify(serviceOrderRepository).saveAndFlush(order);
  }

  private void assertCancelRefused(String reason, ErrorCode expected) {
    ServiceOrderStatus before = order.getStatus();
    assertError(() -> cancel(reason), expected);
    assertNothingWritten(before);
  }

  private void assertSystemCancelRefused(ServiceOrderStatus status) {
    order.setStatus(status);
    assertError(
        () -> service.cancelBySystem(ORDER_ID, SystemCancellationReason.LAB_NO_RESPONSE, null),
        ErrorCode.ORDER_STATUS_CONFLICT);
    assertNothingWritten(status);
  }

  private void assertQuote(CancellationQuoteResponse expected) {
    ServiceOrderStatus before = order.getStatus();
    assertThat(service.cancellationQuote(PHOTOGRAPHER_ID, ORDER_ID)).isEqualTo(expected);
    assertNothingWritten(before);
  }

  private void assertNotCancellable(String reasonPart) {
    ServiceOrderStatus before = order.getStatus();
    CancellationQuoteResponse quote = service.cancellationQuote(PHOTOGRAPHER_ID, ORDER_ID);
    assertThat(quote.cancellable()).isFalse();
    assertThat(quote.reasonIfNot()).contains(reasonPart);
    assertThat(quote.netPaidVnd()).isEqualTo(220_000L);
    assertThat(quote.feeVnd()).isZero();
    assertThat(quote.refundVnd()).isZero();
    assertNothingWritten(before);
  }

  private void assertNotAutoClosed(ServiceOrderStatus unchanged) {
    assertThat(service.autoCloseDeliveredOrders()).isZero();
    verifyNoInteractions(commissionService);
    assertNothingWritten(unchanged);
  }

  private static void assertError(Runnable call, ErrorCode expected) {
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            BusinessException.class, ex -> assertThat(ex.getErrorCode()).isEqualTo(expected));
  }

  /** Không đổi trạng thái, không lưu, không tiền, không audit, không event. */
  private void assertNothingWritten(ServiceOrderStatus unchanged) {
    assertThat(order.getStatus()).isEqualTo(unchanged);
    verify(serviceOrderRepository, never()).saveAndFlush(any());
    assertNoMoneyAuditOrEvent();
  }

  private void assertNoMoneyAuditOrEvent() {
    verify(paymentService, never()).cancelPendingOrderPayments(anyLong(), any());
    verify(paymentService, never()).createOrderRefund(anyLong(), anyLong(), any());
    verifyNoInteractions(
        capacitySchedulingService, shipmentService, auditLogService, eventPublisher);
  }

  private AuditEntry singleAudit() {
    ArgumentCaptor<AuditEntry> audit = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService).recordSuccess(audit.capture());
    return audit.getValue();
  }

  private List<NotificationEvent> notifications() {
    ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
    verify(eventPublisher, atLeast(0)).publishEvent(events.capture());
    return events.getAllValues().stream()
        .filter(NotificationEvent.class::isInstance)
        .map(NotificationEvent.class::cast)
        .toList();
  }
}
