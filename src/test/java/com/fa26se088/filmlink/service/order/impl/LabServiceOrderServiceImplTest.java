package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.account.response.UserAccountResponse;
import com.fa26se088.filmlink.dto.archive.response.RollScanStatusResponse;
import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.delivery.request.RecordFilmHandoverRequest;
import com.fa26se088.filmlink.dto.machine.CapacityProposal;
import com.fa26se088.filmlink.dto.machine.CapacityRequest;
import com.fa26se088.filmlink.dto.machine.RollGroup;
import com.fa26se088.filmlink.dto.order.request.AddedFilmRollRequest;
import com.fa26se088.filmlink.dto.order.request.ConfirmFilmReceiptRequest;
import com.fa26se088.filmlink.dto.order.request.ConfirmScheduleRequest;
import com.fa26se088.filmlink.dto.order.request.FilmRollReceiptRequest;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.delivery.enums.HandoverPoint;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.machine.enums.MachineType;
import com.fa26se088.filmlink.entity.machine.enums.ServiceTier;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.ProcessingStageRecord;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.FilmHandoverMethod;
import com.fa26se088.filmlink.entity.order.enums.FilmRollStatus;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.order.enums.ProcessingStage;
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
import com.fa26se088.filmlink.service.account.UserAccountService;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.delivery.FilmHandoverService;
import com.fa26se088.filmlink.service.delivery.ShipmentService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.machine.CapacitySchedulingService;
import com.fa26se088.filmlink.service.machine.ScheduleChangeService;
import com.fa26se088.filmlink.service.masterdata.PrintSizeService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import com.fa26se088.filmlink.service.order.ServiceOrderService;
import com.fa26se088.filmlink.service.order.event.OrderAcceptedEvent;
import com.fa26se088.filmlink.service.payment.OrderPayAtLabPaymentService;
import com.fa26se088.filmlink.service.payment.PaymentService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * Report 5: Func117 (accept, UC22), Func119 (confirmSchedule, UC69), Func120 (confirmFilmReceipt,
 * UC23), Func121 (deliverScans, UC26). Mọi dependency là mock; đơn có 2 cuộn, mỗi cuộn 110.000 ₫.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LabServiceOrderServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-12-23T03:00:00Z");
  private static final Instant PROPOSED = Instant.parse("2026-12-30T10:00:00Z");
  private static final long OWNER_ID = 30L;
  private static final long OTHER_OWNER_ID = 31L;
  private static final long LAB_ID = 7L;
  private static final long OTHER_LAB_ID = 8L;
  private static final long PHOTOGRAPHER_ID = 10L;
  private static final long ORDER_ID = 112L;
  private static final long ROLL_1 = 1L;
  private static final long ROLL_2 = 2L;
  private static final String CODE = "SO261223ABC123";

  @Mock private ServiceOrderRepository serviceOrderRepository;
  @Mock private FilmRollRepository filmRollRepository;
  @Mock private FilmRollDamagePhotoRepository filmRollDamagePhotoRepository;
  @Mock private LabAccessService labAccessService;
  @Mock private UserAccountService userAccountService;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private ServiceOrderMapper serviceOrderMapper;
  @Mock private FilmRollContextLoader filmRollContextLoader;
  @Mock private FilmHandoverService filmHandoverService;
  @Mock private ProcessingStageRecordRepository processingStageRecordRepository;
  @Mock private CapacitySchedulingService capacitySchedulingService;
  @Mock private ScheduleChangeService scheduleChangeService;
  @Mock private ArchiveService archiveService;
  @Mock private StorageClient storageClient;
  @Mock private PaymentService paymentService;
  @Mock private OrderPayAtLabPaymentService orderPayAtLabPaymentService;
  @Mock private ShipmentService shipmentService;
  @Mock private OrderPrintLineRepository orderPrintLineRepository;
  @Mock private PrintSizeService printSizeService;
  @Mock private ServiceOrderService serviceOrderService;

  private LabServiceOrderServiceImpl service;
  private ServiceOrder order;
  private List<FilmRoll> rolls;

  @BeforeEach
  void setUp() {
    service =
        new LabServiceOrderServiceImpl(
            serviceOrderRepository,
            filmRollRepository,
            filmRollDamagePhotoRepository,
            labAccessService,
            userAccountService,
            auditLogService,
            eventPublisher,
            serviceOrderMapper,
            filmRollContextLoader,
            filmHandoverService,
            processingStageRecordRepository,
            capacitySchedulingService,
            scheduleChangeService,
            archiveService,
            storageClient,
            paymentService,
            orderPayAtLabPaymentService,
            shipmentService,
            orderPrintLineRepository,
            printSizeService,
            serviceOrderService,
            Clock.fixed(NOW, ZoneOffset.UTC));
    order = order();
    rolls = new ArrayList<>(List.of(roll(ROLL_1, 1), roll(ROLL_2, 2)));
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab(LAB_ID));
    when(labAccessService.requireOwnedLab(OTHER_OWNER_ID)).thenReturn(lab(OTHER_LAB_ID));
    when(serviceOrderRepository.findByIdAndFilmLabIdForUpdate(ORDER_ID, LAB_ID))
        .thenReturn(Optional.of(order));
    when(serviceOrderRepository.saveAndFlush(any(ServiceOrder.class)))
        .thenAnswer(inv -> inv.getArgument(0));
    when(filmRollRepository.findByServiceOrderIdOrderByRollSequenceAsc(ORDER_ID))
        .thenReturn(rolls);
    when(userAccountService.getCurrentAccount(PHOTOGRAPHER_ID))
        .thenReturn(
            new UserAccountResponse(
                PHOTOGRAPHER_ID,
                "photographer@example.com",
                "Test Photographer",
                "+84900000000",
                UserAccountRole.PHOTOGRAPHER,
                UserAccountStatus.ACTIVE,
                NOW,
                NOW));
  }

  // ---------------------------------------------------------------- Func117 accept

  @Test
  @DisplayName("Func117-UTCID01 accept a self drop-off order moves it to AWAITING_FILM")
  void accept_selfDropOff_awaitsFilmAndNotifies() {
    service.accept(OWNER_ID, ORDER_ID);

    assertAccepted();
    assertThat(singleAudit().action()).isEqualTo(AuditAction.ORDER_ACCEPTED);
    assertThat(singleAudit().targetType()).isEqualTo(AuditTargetType.SERVICE_ORDER);
    assertThat(singleAudit().before()).containsEntry("status", "AWAITING_LAB_CONFIRMATION");
    assertThat(singleAudit().after()).containsEntry("status", "AWAITING_FILM");
    assertThat(publishedEvents()).hasSize(1);
    assertThat(singleNotification().accountId()).isEqualTo(PHOTOGRAPHER_ID);
    assertThat(singleNotification().body()).contains("12 Lê Lợi, Quận 1, TP. Hồ Chí Minh", CODE);
  }

  @Test
  @DisplayName("Func117-UTCID02 accept a pickup order publishes OrderAcceptedEvent and the window")
  void accept_pickup_publishesOrderAcceptedEvent() {
    order.setFilmHandoverMethod(FilmHandoverMethod.PICKUP);
    order.setPickupWindowStartAt(Instant.parse("2026-12-24T02:00:00Z"));
    order.setPickupWindowEndAt(Instant.parse("2026-12-24T04:00:00Z"));

    service.accept(OWNER_ID, ORDER_ID);

    assertAccepted();
    assertThat(publishedEvents())
        .contains(
            new OrderAcceptedEvent(ORDER_ID, CODE, LAB_ID, FilmHandoverMethod.PICKUP, NOW));
    assertThat(singleNotification().body()).contains("09:00 24/12/2026", "11:00 24/12/2026");
  }

  @Test
  @DisplayName("Func117-UTCID03 accept a parcel shipping order publishes OrderAcceptedEvent")
  void accept_parcelShipping_publishesOrderAcceptedEvent() {
    order.setFilmHandoverMethod(FilmHandoverMethod.PARCEL_SHIPPING);

    service.accept(OWNER_ID, ORDER_ID);

    assertAccepted();
    assertThat(publishedEvents())
        .contains(
            new OrderAcceptedEvent(
                ORDER_ID, CODE, LAB_ID, FilmHandoverMethod.PARCEL_SHIPPING, NOW));
  }

  @Test
  @DisplayName("Func117-UTCID04 accept 1 second after the lab response deadline is still allowed")
  void accept_oneSecondAfterResponseDeadline_isAllowed() {
    Instant dueAt = NOW.minusSeconds(1);
    order.setLabResponseDueAt(dueAt);

    service.accept(OWNER_ID, ORDER_ID);

    assertAccepted();
    assertThat(order.getLabResponseDueAt()).isEqualTo(dueAt);
  }

  @Test
  @DisplayName("Func117-UTCID05 accept an order of another lab is ORDER_NOT_FOUND")
  void accept_orderOfOtherLab_isNotFound() {
    assertRefused(
        () -> service.accept(OTHER_OWNER_ID, ORDER_ID),
        ErrorCode.ORDER_NOT_FOUND,
        ServiceOrderStatus.AWAITING_LAB_CONFIRMATION);
  }

  @Test
  @DisplayName("Func117-UTCID06 accept an already accepted order is ORDER_STATUS_CONFLICT")
  void accept_alreadyAccepted_isConflict() {
    order.setStatus(ServiceOrderStatus.AWAITING_FILM);

    assertRefused(
        () -> service.accept(OWNER_ID, ORDER_ID),
        ErrorCode.ORDER_STATUS_CONFLICT,
        ServiceOrderStatus.AWAITING_FILM);
  }

  @Test
  @DisplayName("Func117-UTCID07 accept a cancelled order is ORDER_STATUS_CONFLICT")
  void accept_cancelledOrder_isConflict() {
    order.setStatus(ServiceOrderStatus.CANCELLED);

    assertRefused(
        () -> service.accept(OWNER_ID, ORDER_ID),
        ErrorCode.ORDER_STATUS_CONFLICT,
        ServiceOrderStatus.CANCELLED);
  }

  @Test
  @DisplayName("Func117-UTCID08 accept by an account that owns no lab is LAB_NOT_FOUND")
  void accept_callerWithoutLab_isLabNotFound() {
    when(labAccessService.requireOwnedLab(99L))
        .thenThrow(new BusinessException(ErrorCode.LAB_NOT_FOUND, "Không tìm thấy Film Lab."));

    assertRefused(
        () -> service.accept(99L, ORDER_ID),
        ErrorCode.LAB_NOT_FOUND,
        ServiceOrderStatus.AWAITING_LAB_CONFIRMATION);
  }

  @Test
  @DisplayName("Func117-UTCID09 accept during a concurrent update is ORDER_STATUS_CONFLICT")
  void accept_concurrentUpdate_isConflict() {
    givenConcurrentUpdate();

    assertError(() -> service.accept(OWNER_ID, ORDER_ID), ErrorCode.ORDER_STATUS_CONFLICT);
    assertNoAuditAndNoEvent();
  }

  // ---------------------------------------------------------------- Func119 confirmSchedule

  @Test
  @DisplayName("Func119-UTCID01 confirmSchedule without a date uses the proposed return date")
  void confirmSchedule_noDate_usesProposedDate() {
    givenReadyToSchedule();

    service.confirmSchedule(OWNER_ID, ORDER_ID, null);

    assertScheduled(PROPOSED);
    ArgumentCaptor<ProcessingStageRecord> stage =
        ArgumentCaptor.forClass(ProcessingStageRecord.class);
    verify(processingStageRecordRepository).save(stage.capture());
    assertThat(stage.getValue().getStage()).isEqualTo(ProcessingStage.RECEIVED);
    assertThat(stage.getValue().getRecordedByAccountId()).isEqualTo(OWNER_ID);
    assertThat(stage.getValue().getRecordedAt()).isEqualTo(NOW);
    assertThat(singleAudit().action()).isEqualTo(AuditAction.ORDER_SCHEDULE_CONFIRMED);
    assertThat(singleAudit().after())
        .containsEntry("status", "IN_PROCESSING")
        .containsEntry("promisedReturnAt", PROPOSED.toString());
    assertThat(singleNotification().accountId()).isEqualTo(PHOTOGRAPHER_ID);
    assertThat(singleNotification().body()).contains("17:00 30/12/2026");
  }

  @Test
  @DisplayName("Func119-UTCID02 confirmSchedule with a later date promises that date")
  void confirmSchedule_laterDate_isUsed() {
    givenReadyToSchedule();
    Instant later = PROPOSED.plusSeconds(86_400);

    service.confirmSchedule(OWNER_ID, ORDER_ID, new ConfirmScheduleRequest(later));

    assertScheduled(later);
  }

  @Test
  @DisplayName("Func119-UTCID03 confirmSchedule with exactly the proposed date is allowed")
  void confirmSchedule_exactlyProposedDate_isAllowed() {
    givenReadyToSchedule();

    service.confirmSchedule(OWNER_ID, ORDER_ID, new ConfirmScheduleRequest(PROPOSED));

    assertScheduled(PROPOSED);
  }

  @Test
  @DisplayName("Func119-UTCID04 confirmSchedule 1 second before the proposed date is too early")
  void confirmSchedule_oneSecondTooEarly_isRefused() {
    givenReadyToSchedule();

    assertNotScheduled(
        new ConfirmScheduleRequest(PROPOSED.minusSeconds(1)),
        ErrorCode.ORDER_PROMISED_DATE_TOO_EARLY);
  }

  @Test
  @DisplayName("Func119-UTCID05 confirmSchedule without capacity is ORDER_SCHEDULE_INFEASIBLE")
  void confirmSchedule_noCapacity_isInfeasible() {
    givenReadyToSchedule();
    givenInfeasible("Hết công suất trong 30 ngày");

    assertNotScheduled(null, ErrorCode.ORDER_SCHEDULE_INFEASIBLE);
    verify(serviceOrderService, never()).cancelBySystem(anyLong(), any(), any());
  }

  @Test
  @DisplayName("Func119-UTCID06 confirmSchedule without an active processor cancels the order")
  void confirmSchedule_noProcessor_cancelsBySystem() {
    assertCancelledForMissingMachine(MachineType.PROCESSOR);
  }

  @Test
  @DisplayName("Func119-UTCID07 confirmSchedule without an active scanner cancels the order")
  void confirmSchedule_noScanner_cancelsBySystem() {
    assertCancelledForMissingMachine(MachineType.SCANNER);
  }

  @Test
  @DisplayName("Func119-UTCID08 confirmSchedule a second time is ORDER_STATUS_CONFLICT")
  void confirmSchedule_alreadyInProcessing_isConflict() {
    givenReadyToSchedule();
    order.setStatus(ServiceOrderStatus.IN_PROCESSING);

    assertRefused(
        () -> service.confirmSchedule(OWNER_ID, ORDER_ID, null),
        ErrorCode.ORDER_STATUS_CONFLICT,
        ServiceOrderStatus.IN_PROCESSING);
    verifyNoInteractions(capacitySchedulingService);
  }

  @Test
  @DisplayName("Func119-UTCID09 confirmSchedule an order of another lab is ORDER_NOT_FOUND")
  void confirmSchedule_orderOfOtherLab_isNotFound() {
    givenReadyToSchedule();

    assertRefused(
        () -> service.confirmSchedule(OTHER_OWNER_ID, ORDER_ID, null),
        ErrorCode.ORDER_NOT_FOUND,
        ServiceOrderStatus.AWAITING_MACHINE_ASSIGNMENT);
    verifyNoInteractions(capacitySchedulingService);
  }

  @Test
  @DisplayName("Func119-UTCID10 confirmSchedule during a concurrent update is a conflict")
  void confirmSchedule_concurrentUpdate_isConflict() {
    givenReadyToSchedule();
    givenConcurrentUpdate();

    assertError(
        () -> service.confirmSchedule(OWNER_ID, ORDER_ID, null), ErrorCode.ORDER_STATUS_CONFLICT);
    verify(processingStageRecordRepository, never()).save(any());
    assertNoAuditAndNoEvent();
  }

  @Test
  @DisplayName("Func119-UTCID11 confirmSchedule groups received rolls and rounds frames up")
  void confirmSchedule_groupsReceivedRollsAndRoundsFramesUp() {
    givenReadyToSchedule();
    rolls.get(0).setExposureCount((short) 36);
    rolls.get(1).setExposureCount((short) 37);
    FilmRoll notReceived = roll(3L, 3);
    notReceived.setStatus(FilmRollStatus.NOT_RECEIVED);
    rolls.add(notReceived);

    service.confirmSchedule(OWNER_ID, ORDER_ID, null);

    ArgumentCaptor<CapacityRequest> request = ArgumentCaptor.forClass(CapacityRequest.class);
    verify(capacitySchedulingService).confirm(request.capture(), eq(PROPOSED));
    assertThat(request.getValue().groups()).containsExactly(new RollGroup(4L, 5L, 2, 37));
  }

  // ---------------------------------------------------------------- Func120 confirmFilmReceipt

  @Test
  @DisplayName("Func120-UTCID01 confirmFilmReceipt of all rolls locks the price at 220000")
  void confirmFilmReceipt_allRolls_locksPrice() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    service.confirmFilmReceipt(OWNER_ID, ORDER_ID, received(true, true), photos(1));

    assertPriceLocked(220_000L);
    assertThat(rolls).extracting(FilmRoll::getStatus).containsOnly(FilmRollStatus.RECEIVED);
    assertHandoverRecorded(2);
    verifyNoTopUpAndNoRefund();
    assertThat(singleAudit().action()).isEqualTo(AuditAction.ORDER_FILM_RECEIVED);
    assertThat(singleAudit().after())
        .containsEntry("finalTotalVnd", 220_000L)
        .containsEntry("receivedRollCount", 2L)
        .containsEntry("netPaidVnd", 220_000L)
        .containsEntry("refundVnd", 0L)
        .containsEntry("topUpVnd", 0L);
    assertThat(singleNotification().body()).contains("2/2 cuộn", "220.000 ₫");
  }

  @Test
  @DisplayName("Func120-UTCID02 confirmFilmReceipt of 1 of 2 rolls refunds 110000")
  void confirmFilmReceipt_oneRollMissing_refundsDifference() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    service.confirmFilmReceipt(OWNER_ID, ORDER_ID, received(true, false), photos(1));

    assertPriceLocked(110_000L);
    assertThat(rolls.get(1).getStatus()).isEqualTo(FilmRollStatus.NOT_RECEIVED);
    verify(paymentService).createOrderRefund(eq(ORDER_ID), eq(110_000L), anyString());
    verify(paymentService, never()).createOrderTopUp(anyLong(), anyLong(), anyLong(), any());
    assertThat(singleAudit().after()).containsEntry("refundVnd", 110_000L);
    assertThat(singleNotification().body()).contains("được hoàn 110.000 ₫");
  }

  @Test
  @DisplayName("Func120-UTCID03 confirmFilmReceipt with 1 extra roll creates a 110000 top-up")
  void confirmFilmReceipt_extraRoll_createsTopUp() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    service.confirmFilmReceipt(
        OWNER_ID, ORDER_ID, receivedWithAdded(List.of(ROLL_1)), photos(1));

    assertPriceLocked(330_000L);
    assertHandoverRecorded(3);
    FilmRoll added = addedRolls().getFirst();
    assertThat(added.isAddedAtReceipt()).isTrue();
    assertThat(added.getRollSequence()).isEqualTo((short) 3);
    assertThat(added.getUnitPriceVnd()).isEqualTo(100_000L);
    assertThat(added.getScanOptionPriceVnd()).isEqualTo(10_000L);
    verify(paymentService)
        .createOrderTopUp(eq(ORDER_ID), eq(PHOTOGRAPHER_ID), eq(110_000L), anyString());
    verify(paymentService, never()).createOrderRefund(anyLong(), anyLong(), any());
    assertThat(singleNotification().body()).contains("thanh toán thêm 110.000 ₫");
  }

  @Test
  @DisplayName("Func120-UTCID04 confirmFilmReceipt of a PAY_AT_LAB order moves no money online")
  void confirmFilmReceipt_payAtLab_doesNotTouchPayments() {
    givenAwaitingFilm(PaymentMethod.PAY_AT_LAB, 0L);

    service.confirmFilmReceipt(OWNER_ID, ORDER_ID, received(true, true), photos(1));

    assertPriceLocked(220_000L);
    verifyNoTopUpAndNoRefund();
    assertThat(singleNotification().body()).contains("thanh toán số tiền này tại lab");
  }

  @Test
  @DisplayName("Func120-UTCID05 confirmFilmReceipt of 0 rolls cancels the order and flags Admin")
  void confirmFilmReceipt_zeroRolls_cancelsAndFlagsAdmin() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    service.confirmFilmReceipt(OWNER_ID, ORDER_ID, received(false, false), photos(1));

    verify(serviceOrderService)
        .cancelBySystem(ORDER_ID, SystemCancellationReason.ZERO_ROLLS_RECEIVED, "Ghi chú lab");
    assertThat(rolls).extracting(FilmRoll::getStatus).containsOnly(FilmRollStatus.NOT_RECEIVED);
    assertHandoverRecorded(0);
    assertThat(order.getFinalTotalVnd()).isNull();
    assertThat(order.getPriceLockedAt()).isNull();
    assertThat(singleAudit().action()).isEqualTo(AuditAction.ORDER_FLAGGED_FOR_ADMIN);
    assertThat(singleAudit().after())
        .containsEntry("declaredRollCount", 2)
        .containsEntry("refundVnd", 220_000L);
  }

  @Test
  @DisplayName("Func120-UTCID06 confirmFilmReceipt with 10 photos, the maximum, is allowed")
  void confirmFilmReceipt_tenPhotos_isAllowed() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    service.confirmFilmReceipt(OWNER_ID, ORDER_ID, received(true, true), photos(10));

    assertPriceLocked(220_000L);
    assertHandoverRecorded(2);
  }

  @Test
  @DisplayName("Func120-UTCID07 confirmFilmReceipt with 5 extra rolls, the maximum, is allowed")
  void confirmFilmReceipt_fiveExtraRolls_isAllowed() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    service.confirmFilmReceipt(
        OWNER_ID, ORDER_ID, receivedWithAdded(Collections.nCopies(5, ROLL_1)), photos(1));

    assertPriceLocked(770_000L);
    assertThat(addedRolls())
        .extracting(FilmRoll::getRollSequence)
        .containsExactly((short) 3, (short) 4, (short) 5, (short) 6, (short) 7);
    verify(paymentService)
        .createOrderTopUp(eq(ORDER_ID), eq(PHOTOGRAPHER_ID), eq(550_000L), anyString());
  }

  @Test
  @DisplayName("Func120-UTCID08 confirmFilmReceipt without photos is VALIDATION_ERROR")
  void confirmFilmReceipt_noPhotos_isInvalid() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    assertReceiptRefused(received(true, true), null, ErrorCode.VALIDATION_ERROR, "photos");
  }

  @Test
  @DisplayName("Func120-UTCID09 confirmFilmReceipt with 11 photos is VALIDATION_ERROR")
  void confirmFilmReceipt_elevenPhotos_isInvalid() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    assertReceiptRefused(received(true, true), photos(11), ErrorCode.VALIDATION_ERROR, "photos");
  }

  @Test
  @DisplayName("Func120-UTCID10 confirmFilmReceipt that omits a declared roll is refused")
  void confirmFilmReceipt_missingRoll_isInvalid() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    BusinessException error =
        assertReceiptRefused(
            counted(new FilmRollReceiptRequest(ROLL_1, true)),
            photos(1),
            ErrorCode.VALIDATION_ERROR,
            "rolls");

    assertThat(error.getProperties()).containsEntry("missingFilmRollIds", List.of(ROLL_2));
  }

  @Test
  @DisplayName("Func120-UTCID11 confirmFilmReceipt with duplicate and unknown rolls is refused")
  void confirmFilmReceipt_duplicateAndUnknownRolls_isInvalid() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    BusinessException error =
        assertReceiptRefused(
            counted(
                new FilmRollReceiptRequest(ROLL_1, true),
                new FilmRollReceiptRequest(ROLL_1, true),
                new FilmRollReceiptRequest(ROLL_2, true),
                new FilmRollReceiptRequest(99L, true)),
            photos(1),
            ErrorCode.VALIDATION_ERROR,
            "rolls");

    assertThat(error.getProperties())
        .containsEntry("duplicateFilmRollIds", List.of(ROLL_1))
        .containsEntry("unknownFilmRollIds", List.of(99L));
  }

  @Test
  @DisplayName("Func120-UTCID12 confirmFilmReceipt with 6 extra rolls is VALIDATION_ERROR")
  void confirmFilmReceipt_sixExtraRolls_isInvalid() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    assertReceiptRefused(
        receivedWithAdded(Collections.nCopies(6, ROLL_1)),
        photos(1),
        ErrorCode.VALIDATION_ERROR,
        "addedRolls");
  }

  @Test
  @DisplayName("Func120-UTCID13 confirmFilmReceipt with an extra roll like an unknown roll fails")
  void confirmFilmReceipt_unknownTemplateRoll_isInvalid() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    BusinessException error =
        assertReceiptRefused(
            receivedWithAdded(List.of(99L)), photos(1), ErrorCode.VALIDATION_ERROR, "addedRolls");

    assertThat(error.getProperties()).containsEntry("unknownSameAsRollIds", List.of(99L));
  }

  @Test
  @DisplayName("Func120-UTCID14 confirmFilmReceipt before the lab accepts is a conflict")
  void confirmFilmReceipt_wrongStatus_isConflict() {
    assertRefused(
        () -> service.confirmFilmReceipt(OWNER_ID, ORDER_ID, received(true, true), photos(1)),
        ErrorCode.ORDER_STATUS_CONFLICT,
        ServiceOrderStatus.AWAITING_LAB_CONFIRMATION);
    verifyNoInteractions(filmHandoverService, paymentService);
  }

  @Test
  @DisplayName("Func120-UTCID15 confirmFilmReceipt of another lab's order is ORDER_NOT_FOUND")
  void confirmFilmReceipt_orderOfOtherLab_isNotFound() {
    givenAwaitingFilm(PaymentMethod.ONLINE, 220_000L);

    assertRefused(
        () ->
            service.confirmFilmReceipt(OTHER_OWNER_ID, ORDER_ID, received(true, true), photos(1)),
        ErrorCode.ORDER_NOT_FOUND,
        ServiceOrderStatus.AWAITING_FILM);
    verifyNoInteractions(filmHandoverService, paymentService);
  }

  // ---------------------------------------------------------------- Func121 deliverScans

  @Test
  @DisplayName("Func121-UTCID01 deliverScans of a fully paid order is READY_FOR_HANDOVER")
  void deliverScans_fullyPaid_isReadyForHandover() {
    givenReadyToDeliver(PaymentMethod.ONLINE, 220_000L);

    service.deliverScans(OWNER_ID, ORDER_ID);

    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.READY_FOR_HANDOVER);
    verify(serviceOrderRepository).saveAndFlush(order);
    verify(archiveService).markDelivered(List.of(ROLL_1, ROLL_2));
    verifyNoTopUpAndNoRefund();
    assertThat(singleAudit().action()).isEqualTo(AuditAction.ORDER_SCANS_DELIVERED);
    assertThat(singleAudit().after())
        .containsEntry("deliveredRollCount", 2)
        .containsEntry("previewScanCount", 72L)
        .containsEntry("outstandingVnd", 0L);
    assertThat(singleNotification().title()).contains("đã có ảnh scan");
  }

  @Test
  @DisplayName("Func121-UTCID02 deliverScans with 110000 unpaid is AWAITING_TOP_UP")
  void deliverScans_outstanding_awaitsTopUp() {
    givenReadyToDeliver(PaymentMethod.ONLINE, 110_000L);

    service.deliverScans(OWNER_ID, ORDER_ID);

    assertAwaitingTopUp(110_000L);
    verify(archiveService).markDelivered(List.of(ROLL_1, ROLL_2));
    assertThat(singleNotification().body()).contains("thanh toán thêm 110.000 ₫");
  }

  @Test
  @DisplayName("Func121-UTCID03 deliverScans of a PAY_AT_LAB order is READY_FOR_HANDOVER")
  void deliverScans_payAtLab_isReadyForHandover() {
    givenReadyToDeliver(PaymentMethod.PAY_AT_LAB, 0L);

    service.deliverScans(OWNER_ID, ORDER_ID);

    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.READY_FOR_HANDOVER);
    verifyNoTopUpAndNoRefund();
  }

  @Test
  @DisplayName("Func121-UTCID04 deliverScans with only 1 VND unpaid is still AWAITING_TOP_UP")
  void deliverScans_oneVndOutstanding_awaitsTopUp() {
    givenReadyToDeliver(PaymentMethod.ONLINE, 219_999L);

    service.deliverScans(OWNER_ID, ORDER_ID);

    assertAwaitingTopUp(1L);
  }

  @Test
  @DisplayName("Func121-UTCID05 deliverScans ignores rolls that the lab did not receive")
  void deliverScans_notReceivedRoll_isIgnored() {
    givenReadyToDeliver(PaymentMethod.ONLINE, 220_000L);
    rolls.get(1).setStatus(FilmRollStatus.NOT_RECEIVED);
    givenScans(scan(ROLL_1, 36, NOW));

    service.deliverScans(OWNER_ID, ORDER_ID);

    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.READY_FOR_HANDOVER);
    verify(archiveService).markDelivered(List.of(ROLL_1));
    assertThat(singleAudit().after()).containsEntry("deliveredRollCount", 1);
  }

  @Test
  @DisplayName("Func121-UTCID06 deliverScans before QC is ORDER_STAGE_OUT_OF_ORDER")
  void deliverScans_beforeQc_isRefused() {
    givenReadyToDeliver(PaymentMethod.ONLINE, 220_000L);
    givenStage(ProcessingStage.SCANNING);

    assertDeliveryRefused(
        OWNER_ID, ErrorCode.ORDER_STAGE_OUT_OF_ORDER, ServiceOrderStatus.IN_PROCESSING);
  }

  @Test
  @DisplayName("Func121-UTCID07 deliverScans with a roll without previews is incomplete")
  void deliverScans_missingPreview_isIncomplete() {
    givenReadyToDeliver(PaymentMethod.ONLINE, 220_000L);
    givenScans(scan(ROLL_1, 36, NOW), scan(ROLL_2, 0, NOW));

    BusinessException error =
        assertDeliveryRefused(
            OWNER_ID, ErrorCode.ARCHIVE_DELIVERY_INCOMPLETE, ServiceOrderStatus.IN_PROCESSING);

    assertThat(error.getProperties())
        .containsEntry("incompleteRolls", List.of(incompleteRoll(true, false)));
  }

  @Test
  @DisplayName("Func121-UTCID08 deliverScans with a roll without a verified link is incomplete")
  void deliverScans_unverifiedLink_isIncomplete() {
    givenReadyToDeliver(PaymentMethod.ONLINE, 220_000L);
    givenScans(scan(ROLL_1, 36, NOW), scan(ROLL_2, 36, null));

    BusinessException error =
        assertDeliveryRefused(
            OWNER_ID, ErrorCode.ARCHIVE_DELIVERY_INCOMPLETE, ServiceOrderStatus.IN_PROCESSING);

    assertThat(error.getProperties())
        .containsEntry("incompleteRolls", List.of(incompleteRoll(false, true)));
  }

  @Test
  @DisplayName("Func121-UTCID09 deliverScans a second time is ORDER_STATUS_CONFLICT")
  void deliverScans_alreadyDelivered_isConflict() {
    givenReadyToDeliver(PaymentMethod.ONLINE, 220_000L);
    order.setStatus(ServiceOrderStatus.READY_FOR_HANDOVER);

    assertDeliveryRefused(
        OWNER_ID, ErrorCode.ORDER_STATUS_CONFLICT, ServiceOrderStatus.READY_FOR_HANDOVER);
  }

  @Test
  @DisplayName("Func121-UTCID10 deliverScans of another lab's order is ORDER_NOT_FOUND")
  void deliverScans_orderOfOtherLab_isNotFound() {
    givenReadyToDeliver(PaymentMethod.ONLINE, 220_000L);

    assertDeliveryRefused(
        OTHER_OWNER_ID, ErrorCode.ORDER_NOT_FOUND, ServiceOrderStatus.IN_PROCESSING);
  }

  @Test
  @DisplayName("Func121-UTCID11 deliverScans during a concurrent update is a conflict")
  void deliverScans_concurrentUpdate_isConflict() {
    givenReadyToDeliver(PaymentMethod.ONLINE, 220_000L);
    givenConcurrentUpdate();

    assertError(() -> service.deliverScans(OWNER_ID, ORDER_ID), ErrorCode.ORDER_STATUS_CONFLICT);
    assertNoAuditAndNoEvent();
  }

  // ---------------------------------------------------------------- given

  private void givenConcurrentUpdate() {
    when(serviceOrderRepository.saveAndFlush(any(ServiceOrder.class)))
        .thenThrow(new OptimisticLockingFailureException("stale version"));
  }

  /** Đơn chờ xếp máy, 2 cuộn đã nhận; propose trả ngày PROPOSED, confirm trả ngày lab chọn. */
  private void givenReadyToSchedule() {
    order.setStatus(ServiceOrderStatus.AWAITING_MACHINE_ASSIGNMENT);
    order.setPriceLockedAt(NOW.minusSeconds(3600));
    rolls.forEach(roll -> roll.setStatus(FilmRollStatus.RECEIVED));
    when(capacitySchedulingService.propose(any()))
        .thenReturn(new CapacityProposal(true, null, List.of(), PROPOSED, PROPOSED));
    when(capacitySchedulingService.confirm(any(), any()))
        .thenAnswer(
            inv -> new CapacityProposal(true, null, List.of(), inv.getArgument(1), PROPOSED));
  }

  private void givenInfeasible(String reason) {
    when(capacitySchedulingService.propose(any()))
        .thenReturn(new CapacityProposal(false, reason, List.of(), null, null));
  }

  private void givenAwaitingFilm(PaymentMethod method, long netPaidVnd) {
    order.setStatus(ServiceOrderStatus.AWAITING_FILM);
    order.setPaymentMethod(method);
    when(paymentService.netPaidForOrder(ORDER_ID)).thenReturn(netPaidVnd);
  }

  /** Đơn đã QC, giá chốt 220.000 ₫, cả 2 cuộn có 36 ảnh xem trước và link đã kiểm. */
  private void givenReadyToDeliver(PaymentMethod method, long netPaidVnd) {
    order.setStatus(ServiceOrderStatus.IN_PROCESSING);
    order.setPaymentMethod(method);
    order.setFinalTotalVnd(220_000L);
    rolls.forEach(roll -> roll.setStatus(FilmRollStatus.RECEIVED));
    when(paymentService.netPaidForOrder(ORDER_ID)).thenReturn(netPaidVnd);
    givenStage(ProcessingStage.QC);
    givenScans(scan(ROLL_1, 36, NOW), scan(ROLL_2, 36, NOW));
  }

  private void givenStage(ProcessingStage stage) {
    ProcessingStageRecord latest = new ProcessingStageRecord();
    latest.setStage(stage);
    when(processingStageRecordRepository.findFirstByServiceOrderIdOrderByRecordedAtDescIdDesc(
            ORDER_ID))
        .thenReturn(Optional.of(latest));
  }

  private void givenScans(RollScanStatusResponse... scans) {
    Map<Long, RollScanStatusResponse> byRoll = new HashMap<>();
    for (RollScanStatusResponse scan : scans) {
      byRoll.put(scan.filmRollId(), scan);
    }
    when(archiveService.getScanStatuses(any())).thenReturn(byRoll);
  }

  // ---------------------------------------------------------------- assert

  private void assertAccepted() {
    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.AWAITING_FILM);
    assertThat(order.getAcceptedAt()).isEqualTo(NOW);
    verify(serviceOrderRepository).saveAndFlush(order);
  }

  private void assertScheduled(Instant promisedReturnAt) {
    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.IN_PROCESSING);
    assertThat(order.getPromisedReturnAt()).isEqualTo(promisedReturnAt);
    assertThat(order.getMachineAssignmentConfirmedAt()).isEqualTo(NOW);
    verify(capacitySchedulingService).confirm(any(), eq(promisedReturnAt));
    verify(serviceOrderRepository).saveAndFlush(order);
  }

  private void assertNotScheduled(ConfirmScheduleRequest request, ErrorCode expected) {
    assertRefused(
        () -> service.confirmSchedule(OWNER_ID, ORDER_ID, request),
        expected,
        ServiceOrderStatus.AWAITING_MACHINE_ASSIGNMENT);
    verify(capacitySchedulingService, never()).confirm(any(), any());
    verify(processingStageRecordRepository, never()).save(any());
  }

  /** UH-51: huỷ do hệ thống thay cho lỗi 422, không ghi phân bổ công suất. */
  private void assertCancelledForMissingMachine(MachineType missing) {
    givenReadyToSchedule();
    givenInfeasible("Không có máy tương thích");
    when(capacitySchedulingService.findStageMachineUnavailabilityReason(
            eq(LAB_ID), eq(missing), any()))
        .thenReturn(Optional.of("Không có máy tương thích"));

    service.confirmSchedule(OWNER_ID, ORDER_ID, null);

    verify(serviceOrderService)
        .cancelBySystem(
            ORDER_ID, SystemCancellationReason.NO_COMPATIBLE_MACHINE, "Không có máy tương thích");
    verify(capacitySchedulingService, never()).confirm(any(), any());
    verify(serviceOrderRepository, never()).saveAndFlush(any());
    assertThat(order.getPromisedReturnAt()).isNull();
  }

  private void assertPriceLocked(long finalTotalVnd) {
    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.AWAITING_MACHINE_ASSIGNMENT);
    assertThat(order.getFinalTotalVnd()).isEqualTo(finalTotalVnd);
    assertThat(order.getPriceLockedAt()).isEqualTo(NOW);
    verify(serviceOrderRepository).saveAndFlush(order);
  }

  private void assertHandoverRecorded(int rollCount) {
    ArgumentCaptor<RecordFilmHandoverRequest> handover =
        ArgumentCaptor.forClass(RecordFilmHandoverRequest.class);
    verify(filmHandoverService).record(handover.capture());
    assertThat(handover.getValue().handoverPoint()).isEqualTo(HandoverPoint.RECEIVED_AT_LAB);
    assertThat(handover.getValue().rollCount()).isEqualTo(rollCount);
    assertThat(handover.getValue().performedByAccountId()).isEqualTo(OWNER_ID);
  }

  private BusinessException assertReceiptRefused(
      ConfirmFilmReceiptRequest request,
      List<MultipartFile> photos,
      ErrorCode expected,
      String field) {
    BusinessException error =
        assertRefused(
            () -> service.confirmFilmReceipt(OWNER_ID, ORDER_ID, request, photos),
            expected,
            ServiceOrderStatus.AWAITING_FILM);
    assertThat(error.getProperties()).containsEntry("field", field);
    assertThat(rolls).extracting(FilmRoll::getStatus).containsOnly(FilmRollStatus.DECLARED);
    verify(filmRollRepository, never()).saveAll(any());
    verifyNoInteractions(filmHandoverService, paymentService);
    return error;
  }

  private void assertAwaitingTopUp(long outstandingVnd) {
    assertThat(order.getStatus()).isEqualTo(ServiceOrderStatus.AWAITING_TOP_UP);
    verify(paymentService)
        .createOrderTopUp(eq(ORDER_ID), eq(PHOTOGRAPHER_ID), eq(outstandingVnd), anyString());
    assertThat(singleAudit().after()).containsEntry("outstandingVnd", outstandingVnd);
  }

  private BusinessException assertDeliveryRefused(
      long callerId, ErrorCode expected, ServiceOrderStatus unchanged) {
    BusinessException error =
        assertRefused(() -> service.deliverScans(callerId, ORDER_ID), expected, unchanged);
    verify(archiveService, never()).markDelivered(any());
    verifyNoTopUpAndNoRefund();
    return error;
  }

  /** Lỗi đúng mã, trạng thái đơn giữ nguyên, không lưu, không audit, không event. */
  private BusinessException assertRefused(
      Runnable call, ErrorCode expected, ServiceOrderStatus unchanged) {
    BusinessException error = assertError(call, expected);
    assertThat(order.getStatus()).isEqualTo(unchanged);
    verify(serviceOrderRepository, never()).saveAndFlush(any());
    assertNoAuditAndNoEvent();
    return error;
  }

  private static BusinessException assertError(Runnable call, ErrorCode expected) {
    BusinessException[] caught = new BusinessException[1];
    assertThatThrownBy(call::run)
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(expected);
              caught[0] = ex;
            });
    return caught[0];
  }

  private void assertNoAuditAndNoEvent() {
    verifyNoInteractions(auditLogService, eventPublisher);
  }

  private void verifyNoTopUpAndNoRefund() {
    verify(paymentService, never()).createOrderTopUp(anyLong(), anyLong(), anyLong(), any());
    verify(paymentService, never()).createOrderRefund(anyLong(), anyLong(), any());
  }

  private AuditEntry singleAudit() {
    ArgumentCaptor<AuditEntry> audit = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService).recordSuccess(audit.capture());
    return audit.getValue();
  }

  private List<Object> publishedEvents() {
    ArgumentCaptor<Object> events = ArgumentCaptor.forClass(Object.class);
    verify(eventPublisher, atLeast(0)).publishEvent(events.capture());
    return events.getAllValues();
  }

  private NotificationEvent singleNotification() {
    List<NotificationEvent> found =
        publishedEvents().stream()
            .filter(NotificationEvent.class::isInstance)
            .map(NotificationEvent.class::cast)
            .toList();
    assertThat(found).hasSize(1);
    return found.getFirst();
  }

  /** Các cuộn thêm khi nhận phim: danh sách ở lần {@code saveAll} sau cùng. */
  private List<FilmRoll> addedRolls() {
    @SuppressWarnings("unchecked")
    ArgumentCaptor<Iterable<FilmRoll>> saved = ArgumentCaptor.forClass(Iterable.class);
    verify(filmRollRepository, atLeast(1)).saveAll(saved.capture());
    List<FilmRoll> result = new ArrayList<>();
    saved
        .getAllValues()
        .forEach(
            batch ->
                batch.forEach(
                    roll -> {
                      if (roll.isAddedAtReceipt()) {
                        result.add(roll);
                      }
                    }));
    return result;
  }

  // ---------------------------------------------------------------- dữ liệu mẫu

  private static FilmLab lab(long id) {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", id);
    lab.setLabName("Lab Phim Sài Gòn");
    lab.setAddressLine("12 Lê Lợi");
    lab.setDistrict("Quận 1");
    lab.setProvince("TP. Hồ Chí Minh");
    return lab;
  }

  private static ServiceOrder order() {
    ServiceOrder order = new ServiceOrder();
    ReflectionTestUtils.setField(order, "id", ORDER_ID);
    order.setOrderCode(CODE);
    order.setPhotographerAccountId(PHOTOGRAPHER_ID);
    order.setFilmLabId(LAB_ID);
    order.setStatus(ServiceOrderStatus.AWAITING_LAB_CONFIRMATION);
    order.setServiceTier(ServiceTier.STANDARD);
    order.setFilmHandoverMethod(FilmHandoverMethod.SELF_DROP_OFF);
    order.setPaymentMethod(PaymentMethod.ONLINE);
    order.setEstimatedTotalVnd(220_000L);
    order.setLabResponseDueAt(NOW.plusSeconds(3600));
    return order;
  }

  /** Cuộn 110.000 ₫ = 100.000 ₫ gói + 10.000 ₫ scan; quy trình 4, khổ 5. */
  private static FilmRoll roll(long id, int sequence) {
    FilmRoll roll = new FilmRoll();
    ReflectionTestUtils.setField(roll, "id", id);
    roll.setServiceOrderId(ORDER_ID);
    roll.setRollSequence((short) sequence);
    roll.setFilmStockNameText("Kodak Gold 200");
    roll.setFilmProcessId(4L);
    roll.setFilmFormatId(5L);
    roll.setServicePackageId(6L);
    roll.setExposureCount((short) 36);
    roll.setUnitPriceVnd(100_000L);
    roll.setScanOptionPriceVnd(10_000L);
    return roll;
  }

  private static RollScanStatusResponse scan(long rollId, long previews, Instant linkVerifiedAt) {
    return new RollScanStatusResponse(
        rollId, rollId + 1000, previews, "https://drive.example.com/" + rollId, linkVerifiedAt);
  }

  private static Map<String, Object> incompleteRoll(boolean noPreview, boolean noLink) {
    return Map.of(
        "filmRollId", ROLL_2,
        "rollSequence", (short) 2,
        "missingPreviewScan", noPreview,
        "missingFullResolutionLink", noLink);
  }

  private static ConfirmFilmReceiptRequest received(boolean first, boolean second) {
    return counted(
        new FilmRollReceiptRequest(ROLL_1, first), new FilmRollReceiptRequest(ROLL_2, second));
  }

  private static ConfirmFilmReceiptRequest counted(FilmRollReceiptRequest... counts) {
    return new ConfirmFilmReceiptRequest(List.of(counts), "Ghi chú lab", null);
  }

  /** Nhận đủ 2 cuộn khai báo và các cuộn thêm giống cuộn {@code sameAsRollIds}. */
  private static ConfirmFilmReceiptRequest receivedWithAdded(List<Long> sameAsRollIds) {
    return new ConfirmFilmReceiptRequest(
        List.of(
            new FilmRollReceiptRequest(ROLL_1, true), new FilmRollReceiptRequest(ROLL_2, true)),
        "Ghi chú lab",
        sameAsRollIds.stream().map(id -> new AddedFilmRollRequest(id, null)).toList());
  }

  private static List<MultipartFile> photos(int count) {
    return IntStream.range(0, count)
        .<MultipartFile>mapToObj(
            i -> new MockMultipartFile("photos", i + ".jpg", "image/jpeg", new byte[] {1}))
        .toList();
  }
}
