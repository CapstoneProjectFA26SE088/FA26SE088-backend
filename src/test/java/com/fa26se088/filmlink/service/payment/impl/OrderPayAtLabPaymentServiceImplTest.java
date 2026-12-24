package com.fa26se088.filmlink.service.payment.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.payment.response.PayAtLabCollectionResponse;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.enums.PaymentConfirmationStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.repository.payment.PaymentRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.payment.event.PayAtLabCollectionDisputedEvent;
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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;

@ExtendWith(MockitoExtension.class)
class OrderPayAtLabPaymentServiceImplTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-24T09:00:00Z");

  @Mock private PaymentRepository paymentRepository;
  @Mock private SystemParameterService systemParameterService;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private PayAtLabAlertAuditReader alertAuditReader;
  @Mock private PlatformTransactionManager transactionManager;

  private OrderPayAtLabPaymentServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new OrderPayAtLabPaymentServiceImpl(
            paymentRepository,
            systemParameterService,
            auditLogService,
            eventPublisher,
            alertAuditReader,
            transactionManager,
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
  }

  @Test
  @DisplayName("P01-01 recordOrderCollection tạo bản ghi AWAITING_CONFIRMATION và hạn 7 ngày")
  void recordOrderCollection_createsAwaitingConfirmationPayment() {
    when(paymentRepository.findByServiceOrderIdAndMethodAndPurposeOrderByCreatedAtDescIdDesc(
            100L, PaymentMethod.PAY_AT_LAB, PaymentPurpose.ORDER_PAYMENT))
        .thenReturn(List.of());
    when(systemParameterService.getInteger(SystemParameterKey.PAY_AT_LAB_CONFIRM_DAYS))
        .thenReturn(7);
    when(paymentRepository.saveAndFlush(any(Payment.class)))
        .thenAnswer(
            inv -> {
              Payment p = inv.getArgument(0);
              ReflectionTestUtils.setField(p, "id", 501L);
              return p;
            });

    PayAtLabCollectionResponse res =
        service.recordOrderCollection(100L, 10L, 20L, 220_000L, FIXED_NOW, "Thu tiền mặt");

    assertThat(res.paymentId()).isEqualTo(501L);
    assertThat(res.amountVnd()).isEqualTo(220_000L);
    assertThat(res.confirmationStatus()).isEqualTo(PaymentConfirmationStatus.AWAITING_CONFIRMATION);
    assertThat(res.confirmationDueAt()).isEqualTo(FIXED_NOW.plus(Duration.ofDays(7)));
  }

  @Test
  @DisplayName("P01-02 recordOrderCollection chặn ghi lần 3 (409 PAY_AT_LAB_ALREADY_RECORDED)")
  void recordOrderCollection_thirdAttempt_throwsConflict() {
    Payment first = payAtLabRow(1L, PaymentConfirmationStatus.DISPUTED);
    Payment second = payAtLabRow(2L, PaymentConfirmationStatus.DISPUTED);
    when(paymentRepository.findByServiceOrderIdAndMethodAndPurposeOrderByCreatedAtDescIdDesc(
            100L, PaymentMethod.PAY_AT_LAB, PaymentPurpose.ORDER_PAYMENT))
        .thenReturn(List.of(second, first));

    assertThatThrownBy(
            () -> service.recordOrderCollection(100L, 10L, 20L, 220_000L, FIXED_NOW, null))
        .isInstanceOf(BusinessException.class)
        .extracting("errorCode")
        .isEqualTo(ErrorCode.PAY_AT_LAB_ALREADY_RECORDED);
  }

  @Test
  @DisplayName("P01-03 disputeOrderCollection chuyển DISPUTED và phát PayAtLabCollectionDisputedEvent")
  void disputeOrderCollection_setsDisputedAndPublishesEvent() {
    Payment row = payAtLabRow(55L, PaymentConfirmationStatus.AWAITING_CONFIRMATION);
    when(paymentRepository.findByServiceOrderIdAndMethodAndPurposeOrderByCreatedAtDescIdDesc(
            100L, PaymentMethod.PAY_AT_LAB, PaymentPurpose.ORDER_PAYMENT))
        .thenReturn(List.of(row));
    when(paymentRepository.findByIdForUpdate(55L)).thenReturn(Optional.of(row));
    when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));

    PayAtLabCollectionResponse res =
        service.disputeOrderCollection(100L, 10L, "Tôi chưa hề thanh toán tiền mặt tại lab này");

    assertThat(res.confirmationStatus()).isEqualTo(PaymentConfirmationStatus.DISPUTED);
    ArgumentCaptor<PayAtLabCollectionDisputedEvent> captor =
        ArgumentCaptor.forClass(PayAtLabCollectionDisputedEvent.class);
    verify(eventPublisher).publishEvent(captor.capture());
    assertThat(captor.getValue().paymentId()).isEqualTo(55L);
    assertThat(captor.getValue().serviceOrderId()).isEqualTo(100L);
    assertThat(captor.getValue().photographerAccountId()).isEqualTo(10L);
  }

  @Test
  @DisplayName("P01-04 processConfirmationReminders nhắc ngày 1/3/6 và cảnh báo Admin 1 lần khi quá hạn")
  void processConfirmationReminders_remindsAndAlertsAdminOnce() {
    Payment day3Payment = payAtLabRow(71L, PaymentConfirmationStatus.AWAITING_CONFIRMATION);
    day3Payment.setSucceededAt(FIXED_NOW.minus(Duration.ofDays(3)));
    day3Payment.setConfirmationDueAt(FIXED_NOW.plus(Duration.ofDays(4)));
    day3Payment.setConfirmationReminderCount((short) 0);

    Payment overduePayment = payAtLabRow(72L, PaymentConfirmationStatus.AWAITING_CONFIRMATION);
    overduePayment.setSucceededAt(FIXED_NOW.minus(Duration.ofDays(8)));
    overduePayment.setConfirmationDueAt(FIXED_NOW.minus(Duration.ofDays(1)));
    overduePayment.setConfirmationReminderCount((short) 3);

    when(paymentRepository.findIdsByPayAtLabAwaitingConfirmation(
            PaymentMethod.PAY_AT_LAB,
            PaymentPurpose.ORDER_PAYMENT,
            PaymentStatus.SUCCEEDED,
            PaymentConfirmationStatus.AWAITING_CONFIRMATION))
        .thenReturn(List.of(71L, 72L));
    when(transactionManager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
    when(paymentRepository.findByIdForUpdate(71L)).thenReturn(Optional.of(day3Payment));
    when(paymentRepository.findByIdForUpdate(72L)).thenReturn(Optional.of(overduePayment));
    when(paymentRepository.saveAndFlush(any(Payment.class))).thenAnswer(inv -> inv.getArgument(0));
    when(alertAuditReader.hasAdminAlerted(72L)).thenReturn(false).thenReturn(true);
    when(alertAuditReader.findActiveAdminAccountIds()).thenReturn(List.of(1L));

    int firstRun = service.processConfirmationReminders();
    assertThat(firstRun).isEqualTo(2);
    assertThat(day3Payment.getConfirmationReminderCount()).isEqualTo((short) 2);

    // Chạy lại: day3 đã ở mức 2 và overdue đã cảnh báo Admin -> 0 bản ghi xử lý thêm
    int secondRun = service.processConfirmationReminders();
    assertThat(secondRun).isZero();
  }

  private static Payment payAtLabRow(Long id, PaymentConfirmationStatus status) {
    Payment p = new Payment();
    ReflectionTestUtils.setField(p, "id", id);
    p.setTransactionCode("PLTEST" + id);
    p.setServiceOrderId(100L);
    p.setCounterpartyAccountId(10L);
    p.setRecordedByAccountId(20L);
    p.setAmountVnd(220_000L);
    p.setMethod(PaymentMethod.PAY_AT_LAB);
    p.setPurpose(PaymentPurpose.ORDER_PAYMENT);
    p.setStatus(PaymentStatus.SUCCEEDED);
    p.setConfirmationStatus(status);
    p.setConfirmationDueAt(FIXED_NOW.plus(Duration.ofDays(7)));
    p.setSucceededAt(FIXED_NOW);
    return p;
  }
}
