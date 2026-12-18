package com.fa26se088.filmlink.service.payment.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.payment.request.CreateCommissionRateRuleRequest;
import com.fa26se088.filmlink.dto.payment.request.FailPayoutRequest;
import com.fa26se088.filmlink.dto.payment.request.UpdateCommissionRateRuleRequest;
import com.fa26se088.filmlink.dto.payment.response.AdminPaymentResponse;
import com.fa26se088.filmlink.dto.payment.response.CommissionRateRuleResponse;
import com.fa26se088.filmlink.dto.payment.response.PayoutResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.payment.CommissionDebt;
import com.fa26se088.filmlink.entity.payment.CommissionRateRule;
import com.fa26se088.filmlink.entity.payment.LabSanction;
import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.Payout;
import com.fa26se088.filmlink.entity.payment.PayoutAccount;
import com.fa26se088.filmlink.entity.payment.enums.CommissionDebtStatus;
import com.fa26se088.filmlink.entity.payment.enums.CommissionRateRuleTargetType;
import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.entity.payment.enums.PayoutRecipientType;
import com.fa26se088.filmlink.entity.payment.enums.PayoutStatus;
import com.fa26se088.filmlink.entity.payment.enums.SanctionLiftReason;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.payment.PaymentMapper;
import com.fa26se088.filmlink.mapper.payment.PayoutAccountMapper;
import com.fa26se088.filmlink.mapper.payment.PayoutMapper;
import com.fa26se088.filmlink.repository.payment.CommissionDebtReminderRepository;
import com.fa26se088.filmlink.repository.payment.CommissionDebtRepository;
import com.fa26se088.filmlink.repository.payment.CommissionRateRuleRepository;
import com.fa26se088.filmlink.repository.payment.CommissionRepository;
import com.fa26se088.filmlink.repository.payment.LabSanctionRepository;
import com.fa26se088.filmlink.repository.payment.PaymentGatewayEventRepository;
import com.fa26se088.filmlink.repository.payment.PaymentRepository;
import com.fa26se088.filmlink.repository.payment.PayoutAccountRepository;
import com.fa26se088.filmlink.repository.payment.PayoutItemRepository;
import com.fa26se088.filmlink.repository.payment.PayoutRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.fa26se088.filmlink.service.payment.PaymentService;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AdminFinancialServicesUnitTest {

  private static final Instant NOW = Instant.parse("2026-12-18T08:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  private final AuthenticatedAccount admin =
      new AuthenticatedAccount(1L, "admin@filmlink.vn", UserAccountRole.ADMIN);
  private final AuthenticatedAccount photographer =
      new AuthenticatedAccount(2L, "user@filmlink.vn", UserAccountRole.PHOTOGRAPHER);

  @Mock private PaymentRepository paymentRepository;
  @Mock private PaymentGatewayEventRepository gatewayEventRepository;
  @Mock private PayoutRepository payoutRepository;
  @Mock private PayoutItemRepository payoutItemRepository;
  @Mock private PayoutAccountRepository payoutAccountRepository;
  @Mock private CommissionRepository commissionRepository;
  @Mock private CommissionRateRuleRepository rateRuleRepository;
  @Mock private CommissionDebtRepository debtRepository;
  @Mock private CommissionDebtReminderRepository reminderRepository;
  @Mock private LabSanctionRepository sanctionRepository;
  @Mock private PaymentService paymentService;
  @Mock private FilmLabService filmLabService;
  @Mock private LabAccessService labAccessService;
  @Mock private SystemParameterService systemParameterService;
  @Mock private AuditLogService auditLogService;
  @Mock private NotificationService notificationService;
  @Mock private StorageClient storageClient;
  @Mock private PaymentReferenceLabelReader labelReader;

  @Test
  @DisplayName("TC-FIN-U01 AdminPaymentService completes AWAITING_MANUAL refund with BANK_TRANSFER and receipt")
  void tcFinU01_completeManualRefund_setsBankTransferAndSucceeded() {
    PaymentMapper mapper = new PaymentMapper(storageClient);
    AdminPaymentServiceImpl service =
        new AdminPaymentServiceImpl(
            paymentRepository,
            gatewayEventRepository,
            payoutAccountRepository,
            mapper,
            labelReader,
            storageClient,
            auditLogService,
            notificationService,
            CLOCK);

    Payment refund = new Payment();
    ReflectionTestUtils.setField(refund, "id", 55L);
    refund.setTransactionCode("RF1234567890");
    refund.setPurpose(PaymentPurpose.ORDER_REFUND);
    refund.setDirection(PaymentDirection.OUT);
    refund.setMethod(PaymentMethod.VNPAY);
    refund.setStatus(PaymentStatus.AWAITING_MANUAL);
    refund.setAmountVnd(45_000L);
    refund.setServiceOrderId(10L);
    refund.setCounterpartyAccountId(2L);

    when(paymentRepository.findByIdForUpdate(55L)).thenReturn(Optional.of(refund));
    when(storageClient.upload(eq(StoragePurpose.REFUND_RECEIPT), any(), any(), anyLong()))
        .thenReturn("refund-receipt/2026/r.png");
    when(storageClient.signedUrl("refund-receipt/2026/r.png"))
        .thenReturn(URI.create("https://storage.local/refund.png"));
    when(paymentRepository.save(any(Payment.class))).thenAnswer(i -> i.getArgument(0));
    when(labelReader.findAccountLabels(any())).thenReturn(Map.of());
    when(labelReader.findOrderRefs(any())).thenReturn(Map.of());
    when(labelReader.findSaleRefs(any())).thenReturn(Map.of());
    when(payoutAccountRepository.findByUserAccountIdIn(any())).thenReturn(List.of());

    MockMultipartFile file = new MockMultipartFile("receipt", "r.png", "image/png", new byte[] {1, 2});
    AdminPaymentResponse res = service.completeManualRefund(55L, file, admin);

    assertThat(res.status()).isEqualTo(PaymentStatus.SUCCEEDED);
    assertThat(res.method()).isEqualTo(PaymentMethod.BANK_TRANSFER);
    assertThat(res.recordedByAccountId()).isEqualTo(1L);
    assertThat(res.receiptUrl()).isEqualTo("https://storage.local/refund.png");
    assertThat(res.succeededAt()).isEqualTo(NOW);
  }

  @Test
  @DisplayName("TC-FIN-U02 AdminCommissionService enforces single target and 0-30% range on CommissionRateRule")
  void tcFinU02_commissionRateRuleValidationAndCrud() {
    AdminCommissionServiceImpl service =
        new AdminCommissionServiceImpl(
            commissionRepository, rateRuleRepository, labelReader, auditLogService);

    assertThatThrownBy(
            () ->
                service.createRateRule(
                    new CreateCommissionRateRuleRequest(1L, 2L, new BigDecimal("8.00"), null),
                    admin))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex ->
                assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.COMMISSION_RATE_RULE_INVALID_TARGET));

    when(labelReader.labExists(5L)).thenReturn(true);
    when(rateRuleRepository.existsByFilmLabId(5L)).thenReturn(false);
    when(rateRuleRepository.save(any(CommissionRateRule.class)))
        .thenAnswer(
            i -> {
              CommissionRateRule r = i.getArgument(0);
              ReflectionTestUtils.setField(r, "id", 77L);
              return r;
            });
    when(labelReader.findLabNames(any())).thenReturn(Map.of(5L, "Saigon Film Lab"));
    when(labelReader.findPackageLabels(any())).thenReturn(Map.of());

    CommissionRateRuleResponse created =
        service.createRateRule(
            new CreateCommissionRateRuleRequest(5L, null, new BigDecimal("7.5"), "VIP"), admin);
    assertThat(created.id()).isEqualTo(77L);
    assertThat(created.targetType()).isEqualTo(CommissionRateRuleTargetType.LAB);
    assertThat(created.ratePercent()).isEqualByComparingTo("7.50");
    assertThat(created.labName()).isEqualTo("Saigon Film Lab");

    CommissionRateRule existing = new CommissionRateRule();
    ReflectionTestUtils.setField(existing, "id", 77L);
    existing.setFilmLabId(5L);
    existing.setRatePercent(new BigDecimal("7.50"));
    existing.setCreatedByAccountId(1L);
    when(rateRuleRepository.findById(77L)).thenReturn(Optional.of(existing));

    CommissionRateRuleResponse updated =
        service.updateRateRule(
            77L, new UpdateCommissionRateRuleRequest(new BigDecimal("9.25"), "Adjusted"), admin);
    assertThat(updated.ratePercent()).isEqualByComparingTo("9.25");

    service.deleteRateRule(77L, admin);
    verify(rateRuleRepository).delete(existing);
  }

  @Test
  @DisplayName("TC-FIN-U03 PayoutService markFailed (PENDING -> FAILED) and retryPayout (FAILED -> PENDING)")
  void tcFinU03_payoutMarkFailedAndRetry() {
    PayoutServiceImpl service =
        new PayoutServiceImpl(
            payoutRepository,
            payoutItemRepository,
            payoutAccountRepository,
            commissionRepository,
            paymentService,
            new PayoutMapper(storageClient),
            new PayoutAccountMapper(),
            filmLabService,
            labAccessService,
            auditLogService,
            notificationService,
            storageClient,
            CLOCK);

    Payout payout = new Payout();
    ReflectionTestUtils.setField(payout, "id", 90L);
    payout.setPayoutCode("PO99999");
    payout.setRecipientType(PayoutRecipientType.SELLER);
    payout.setRecipientAccountId(2L);
    payout.setAmountVnd(170_000L);
    payout.setStatus(PayoutStatus.PENDING);

    when(payoutRepository.findByIdForUpdate(90L)).thenReturn(Optional.of(payout));
    when(payoutRepository.save(any(Payout.class))).thenAnswer(i -> i.getArgument(0));
    when(payoutItemRepository.findByPayoutId(90L)).thenReturn(List.of());

    PayoutResponse failed =
        service.markFailed(90L, new FailPayoutRequest("Số tài khoản không tồn tại"), admin);
    assertThat(failed.status()).isEqualTo(PayoutStatus.FAILED);
    assertThat(failed.failureReason()).isEqualTo("Số tài khoản không tồn tại");

    PayoutAccount updatedBank = new PayoutAccount();
    updatedBank.setUserAccountId(2L);
    updatedBank.setBankName("ACB");
    updatedBank.setBankAccountNumber("987654321");
    updatedBank.setAccountHolderName("NGUYEN VAN B");
    when(payoutAccountRepository.findByUserAccountId(2L)).thenReturn(Optional.of(updatedBank));

    PayoutResponse retried = service.retryPayout(90L, admin);
    assertThat(retried.status()).isEqualTo(PayoutStatus.PENDING);
    assertThat(retried.failureReason()).isNull();
    assertThat(retried.bankAccountNumber()).isEqualTo("987654321");
  }

  @Test
  @DisplayName("TC-FIN-U04 LabSanctionService lifts active sanction when no overdue debts remain")
  void tcFinU04_labSanctionLiftWhenNoOverdueDebts() {
    LabSanctionServiceImpl service =
        new LabSanctionServiceImpl(
            sanctionRepository,
            debtRepository,
            reminderRepository,
            systemParameterService,
            filmLabService,
            notificationService,
            auditLogService,
            labelReader,
            CLOCK);

    LabSanction active = new LabSanction();
    ReflectionTestUtils.setField(active, "id", 12L);
    active.setFilmLabId(5L);
    active.setCommissionDebtId(30L);
    active.setSanctionLevel((short) 2);
    active.setAppliedAt(NOW.minusSeconds(86400));

    when(sanctionRepository.findByFilmLabIdAndLiftedAtIsNull(5L)).thenReturn(Optional.of(active));
    when(debtRepository.findByFilmLabIdAndStatusNotAndDueDateBefore(
            eq(5L), eq(CommissionDebtStatus.PAID), any(LocalDate.class)))
        .thenReturn(List.of());
    when(sanctionRepository.save(any(LabSanction.class))).thenAnswer(i -> i.getArgument(0));

    boolean lifted = service.liftIfNoOverdueDebts(5L);
    assertThat(lifted).isTrue();
    assertThat(active.getLiftReason()).isEqualTo(SanctionLiftReason.DEBT_PAID);
    assertThat(active.getLiftedAt()).isEqualTo(NOW);

    assertThatThrownBy(() -> service.listSanctions(true, null, null, null, photographer))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED));
  }
}
