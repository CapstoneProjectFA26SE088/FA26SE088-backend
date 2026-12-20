package com.fa26se088.filmlink.service.payment.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.payment.request.ReportDebtPaymentRequest;
import com.fa26se088.filmlink.dto.payment.response.CommissionDebtResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.payment.Commission;
import com.fa26se088.filmlink.entity.payment.CommissionDebt;
import com.fa26se088.filmlink.entity.payment.Payment;
import com.fa26se088.filmlink.entity.payment.enums.CommissionCollectionMode;
import com.fa26se088.filmlink.entity.payment.enums.CommissionDebtStatus;
import com.fa26se088.filmlink.entity.payment.enums.CommissionStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentConfirmationStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.payment.CommissionDebtMapper;
import com.fa26se088.filmlink.repository.payment.CommissionDebtRepository;
import com.fa26se088.filmlink.repository.payment.CommissionRepository;
import com.fa26se088.filmlink.repository.payment.PaymentRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.payment.LabSanctionService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class CommissionDebtServiceImplTest {

  @Mock private CommissionDebtRepository debtRepository;
  @Mock private CommissionRepository commissionRepository;
  @Mock private PaymentRepository paymentRepository;
  @Mock private LabAccessService labAccessService;
  @Mock private AuditLogService auditLogService;
  @Mock private SystemParameterService systemParameterService;

  private final CommissionDebtMapper debtMapper = new CommissionDebtMapper();
  private final Clock clock = Clock.fixed(Instant.parse("2026-11-01T01:00:00Z"), ZoneOffset.UTC);

  private CommissionDebtServiceImpl debtService;

  private AuthenticatedAccount labOwnerAccount;
  private AuthenticatedAccount adminAccount;

  @BeforeEach
  void setUp() {
    debtService =
        new CommissionDebtServiceImpl(
            debtRepository,
            commissionRepository,
            paymentRepository,
            debtMapper,
            labAccessService,
            auditLogService,
            systemParameterService,
            clock);

    labOwnerAccount =
        new AuthenticatedAccount(20L, "labowner@test.com", UserAccountRole.FILM_LAB_OWNER);
    adminAccount = new AuthenticatedAccount(1L, "admin@test.com", UserAccountRole.ADMIN);
  }

  @Test
  @DisplayName(
      "TC-F18-01 lab with 2 closed PAY_AT_LAB orders in October (300,000 and 200,000) -> commissions BILLED, one debt UNPAID 50,000 due 10/11")
  void tcF1801_generateMonthlyDebt_octoberTwoOrders_creates50kDebtDueNov10() {
    LocalDate period = LocalDate.of(2026, 10, 1);

    when(debtRepository.findByFilmLabIdAndBillingPeriod(1L, period)).thenReturn(Optional.empty());

    Commission c1 = new Commission();
    ReflectionTestUtils.setField(c1, "id", 10L);
    c1.setCollectionMode(CommissionCollectionMode.DEBT);
    c1.setBaseAmountVnd(300_000L);
    c1.setAmountVnd(30_000L);
    c1.setStatus(CommissionStatus.OPEN);

    Commission c2 = new Commission();
    ReflectionTestUtils.setField(c2, "id", 11L);
    c2.setCollectionMode(CommissionCollectionMode.DEBT);
    c2.setBaseAmountVnd(200_000L);
    c2.setAmountVnd(20_000L);
    c2.setStatus(CommissionStatus.OPEN);

    when(commissionRepository.findByFilmLabIdAndCollectionModeAndStatusInAndEligibleAtBefore(
            eq(1L), eq(CommissionCollectionMode.DEBT), any(), any()))
        .thenReturn(List.of(c1, c2));
    when(systemParameterService.getInteger(SystemParameterKey.BILLING_DUE_DAY_OF_MONTH))
        .thenReturn(10);

    when(debtRepository.save(any(CommissionDebt.class)))
        .thenAnswer(
            i -> {
              CommissionDebt d = i.getArgument(0);
              ReflectionTestUtils.setField(d, "id", 100L);
              return d;
            });

    CommissionDebtResponse response = debtService.generateMonthlyDebt(1L, period);

    assertNotNull(response);
    assertEquals(100L, response.id());
    assertEquals(50_000L, response.totalAmountVnd());
    assertEquals(LocalDate.of(2026, 11, 10), response.dueDate());
    assertEquals(CommissionDebtStatus.UNPAID, response.status());
    assertEquals(CommissionStatus.BILLED, c1.getStatus());
    assertEquals(100L, c1.getCommissionDebtId());
    assertEquals(CommissionStatus.BILLED, c2.getStatus());
    assertEquals(100L, c2.getCommissionDebtId());
    verify(debtRepository).save(any(CommissionDebt.class));
    verify(commissionRepository).save(c1);
    verify(commissionRepository).save(c2);
  }

  @Test
  @DisplayName("TC-SM10-01 UC32 period closed, net commission > 0 -> UNPAID")
  void tcSm1001_periodClosed_netCommissionPositive_createsUnpaidDebt() {
    LocalDate period = LocalDate.of(2026, 10, 1);
    when(debtRepository.findByFilmLabIdAndBillingPeriod(2L, period)).thenReturn(Optional.empty());

    Commission c = new Commission();
    ReflectionTestUtils.setField(c, "id", 12L);
    c.setCollectionMode(CommissionCollectionMode.DEBT);
    c.setAmountVnd(22_000L);
    c.setStatus(CommissionStatus.OPEN);

    when(commissionRepository.findByFilmLabIdAndCollectionModeAndStatusInAndEligibleAtBefore(
            eq(2L), eq(CommissionCollectionMode.DEBT), any(), any()))
        .thenReturn(List.of(c));
    when(systemParameterService.getInteger(SystemParameterKey.BILLING_DUE_DAY_OF_MONTH))
        .thenReturn(10);
    when(debtRepository.save(any(CommissionDebt.class)))
        .thenAnswer(
            i -> {
              CommissionDebt d = i.getArgument(0);
              ReflectionTestUtils.setField(d, "id", 101L);
              return d;
            });

    CommissionDebtResponse response = debtService.generateMonthlyDebt(2L, period);

    assertNotNull(response);
    assertEquals(CommissionDebtStatus.UNPAID, response.status());
    assertEquals(22_000L, response.totalAmountVnd());
  }

  @Test
  @DisplayName("Không có hoa hồng nợ trong tháng -> Không tạo kỳ nợ (trả về null)")
  void generateMonthlyDebt_noCommissions_returnsNull() {
    LocalDate period = LocalDate.of(2026, 10, 1);

    when(debtRepository.findByFilmLabIdAndBillingPeriod(1L, period)).thenReturn(Optional.empty());

    when(commissionRepository.findByFilmLabIdAndCollectionModeAndStatusInAndEligibleAtBefore(
            eq(1L), eq(CommissionCollectionMode.DEBT), any(), any()))
        .thenReturn(List.of());

    CommissionDebtResponse response = debtService.generateMonthlyDebt(1L, period);

    assertNull(response);
  }

  @Test
  @DisplayName("Lab báo nộp nợ hoa hồng -> tạo Payment BANK_TRANSFER PENDING thành công")
  void reportDebtPayment_success() {
    CommissionDebt debt = new CommissionDebt();
    ReflectionTestUtils.setField(debt, "id", 100L);
    debt.setFilmLabId(1L);
    debt.setTotalAmountVnd(50_000L);
    debt.setPaidAmountVnd(0L);
    debt.setStatus(CommissionDebtStatus.UNPAID);

    when(debtRepository.findById(100L)).thenReturn(Optional.of(debt));
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", 1L);
    when(labAccessService.requireOwnedLab(20L)).thenReturn(lab);

    ReportDebtPaymentRequest request =
        new ReportDebtPaymentRequest("receipts/october.jpg", "Đã nộp xong");
    CommissionDebtResponse response = debtService.reportDebtPayment(100L, request, labOwnerAccount);

    assertNotNull(response);
    ArgumentCaptor<Payment> paymentCaptor = ArgumentCaptor.forClass(Payment.class);
    verify(paymentRepository).save(paymentCaptor.capture());
    Payment saved = paymentCaptor.getValue();
    assertEquals(PaymentMethod.BANK_TRANSFER, saved.getMethod());
    assertEquals(PaymentStatus.PENDING, saved.getStatus());
    assertEquals(PaymentConfirmationStatus.NOT_REQUIRED, saved.getConfirmationStatus());
    assertNull(saved.getConfirmationDueAt());
    assertNull(saved.getConfirmedAt());
  }

  @Test
  @DisplayName("TC-SM10-03 UC33 Admin xác nhận trả đủ: UNPAID -> PAID, audit"
      + " COMMISSION_DEBT_SETTLED")
  void confirmDebtPayment_admin_success() {
    CommissionDebt debt = new CommissionDebt();
    ReflectionTestUtils.setField(debt, "id", 100L);
    debt.setFilmLabId(1L);
    debt.setTotalAmountVnd(50_000L);
    debt.setPaidAmountVnd(0L);
    debt.setStatus(CommissionDebtStatus.UNPAID);

    Payment pendingTransfer = new Payment();
    pendingTransfer.setCommissionDebtId(100L);
    pendingTransfer.setMethod(PaymentMethod.BANK_TRANSFER);
    pendingTransfer.setStatus(PaymentStatus.PENDING);
    pendingTransfer.setConfirmationStatus(PaymentConfirmationStatus.NOT_REQUIRED);

    when(debtRepository.findById(100L)).thenReturn(Optional.of(debt));
    when(paymentRepository.findByCommissionDebtIdAndStatus(100L, PaymentStatus.PENDING))
        .thenReturn(List.of(pendingTransfer));
    when(debtRepository.save(any(CommissionDebt.class))).thenAnswer(i -> i.getArgument(0));

    CommissionDebtResponse response = debtService.confirmDebtPayment(100L, adminAccount);

    assertEquals(CommissionDebtStatus.PAID, response.status());
    assertEquals(50_000L, response.paidAmountVnd());
    assertNotNull(response.settledAt());
    assertEquals(1L, debt.getSettledByAccountId());
    assertEquals(PaymentStatus.SUCCEEDED, pendingTransfer.getStatus());
    assertNotNull(pendingTransfer.getSucceededAt());
    assertEquals(PaymentConfirmationStatus.NOT_REQUIRED, pendingTransfer.getConfirmationStatus());
    assertNull(pendingTransfer.getConfirmedAt());
    verify(paymentRepository).save(pendingTransfer);

    ArgumentCaptor<AuditEntry> audit = ArgumentCaptor.forClass(AuditEntry.class);
    verify(auditLogService).recordSuccess(audit.capture());
    assertEquals(AuditAction.COMMISSION_DEBT_SETTLED, audit.getValue().action());
    assertEquals(100L, audit.getValue().targetId());
  }

  // -------------------------------------------------------------------------
  // Additional Unit Test Matrix Cases (Func05, Func06)
  // -------------------------------------------------------------------------

  @Test
  @DisplayName("Func05-UTCID04 generateMonthlyDebt idempotent hit returns existing debt without saving")
  void generateMonthlyDebt_existingPeriod_returnsExistingIdempotent() {
    LocalDate period = LocalDate.of(2026, 10, 1);
    CommissionDebt existing = new CommissionDebt();
    ReflectionTestUtils.setField(existing, "id", 55L);
    existing.setFilmLabId(1L);
    existing.setBillingPeriod(period);
    existing.setTotalAmountVnd(80_000L);
    existing.setPaidAmountVnd(0L);
    existing.setStatus(CommissionDebtStatus.UNPAID);

    when(debtRepository.findByFilmLabIdAndBillingPeriod(1L, period))
        .thenReturn(Optional.of(existing));

    CommissionDebtResponse res = debtService.generateMonthlyDebt(1L, LocalDate.of(2026, 10, 15));

    assertNotNull(res);
    assertEquals(55L, res.id());
    verify(debtRepository, never()).save(any());
  }

  @Test
  @DisplayName("Func05-UTCID05 generateMonthlyDebt boundary BILLING_DUE_DAY_OF_MONTH=1 sets dueDate day 1")
  void generateMonthlyDebt_dueDayMinBoundary1_setsFirstOfNextMonth() {
    LocalDate period = LocalDate.of(2026, 10, 1);
    Commission c = new Commission();
    c.setAmountVnd(20_000L);
    c.setStatus(CommissionStatus.DEFERRED);

    when(debtRepository.findByFilmLabIdAndBillingPeriod(1L, period)).thenReturn(Optional.empty());
    when(commissionRepository.findByFilmLabIdAndCollectionModeAndStatusInAndEligibleAtBefore(
            eq(1L), eq(CommissionCollectionMode.DEBT), any(), any()))
        .thenReturn(List.of(c));
    when(systemParameterService.getInteger(SystemParameterKey.BILLING_DUE_DAY_OF_MONTH))
        .thenReturn(1);
    when(debtRepository.save(any(CommissionDebt.class)))
        .thenAnswer(
            i -> {
              CommissionDebt d = i.getArgument(0);
              ReflectionTestUtils.setField(d, "id", 101L);
              return d;
            });

    CommissionDebtResponse res = debtService.generateMonthlyDebt(1L, period);

    assertEquals(LocalDate.of(2026, 11, 1), res.dueDate());
  }

  @Test
  @DisplayName("Func05-UTCID06 generateMonthlyDebt boundary BILLING_DUE_DAY_OF_MONTH=28 sets dueDate day 28")
  void generateMonthlyDebt_dueDayMaxBoundary28_sets28thOfNextMonth() {
    LocalDate period = LocalDate.of(2026, 10, 1);
    Commission c = new Commission();
    c.setAmountVnd(30_000L);
    c.setStatus(CommissionStatus.OPEN);

    when(debtRepository.findByFilmLabIdAndBillingPeriod(1L, period)).thenReturn(Optional.empty());
    when(commissionRepository.findByFilmLabIdAndCollectionModeAndStatusInAndEligibleAtBefore(
            eq(1L), eq(CommissionCollectionMode.DEBT), any(), any()))
        .thenReturn(List.of(c));
    when(systemParameterService.getInteger(SystemParameterKey.BILLING_DUE_DAY_OF_MONTH))
        .thenReturn(28);
    when(debtRepository.save(any(CommissionDebt.class)))
        .thenAnswer(
            i -> {
              CommissionDebt d = i.getArgument(0);
              ReflectionTestUtils.setField(d, "id", 102L);
              return d;
            });

    CommissionDebtResponse res = debtService.generateMonthlyDebt(1L, period);

    assertEquals(LocalDate.of(2026, 11, 28), res.dueDate());
  }

  @Test
  @DisplayName("Func05-UTCID07 generateMonthlyDebt invalid BILLING_DUE_DAY_OF_MONTH=31 falls back to day 10")
  void generateMonthlyDebt_dueDayOutOfRange31_fallsBackTo10() {
    LocalDate period = LocalDate.of(2026, 10, 1);
    Commission c = new Commission();
    c.setAmountVnd(40_000L);
    c.setStatus(CommissionStatus.OPEN);

    when(debtRepository.findByFilmLabIdAndBillingPeriod(1L, period)).thenReturn(Optional.empty());
    when(commissionRepository.findByFilmLabIdAndCollectionModeAndStatusInAndEligibleAtBefore(
            eq(1L), eq(CommissionCollectionMode.DEBT), any(), any()))
        .thenReturn(List.of(c));
    when(systemParameterService.getInteger(SystemParameterKey.BILLING_DUE_DAY_OF_MONTH))
        .thenReturn(31);
    when(debtRepository.save(any(CommissionDebt.class)))
        .thenAnswer(
            i -> {
              CommissionDebt d = i.getArgument(0);
              ReflectionTestUtils.setField(d, "id", 103L);
              return d;
            });

    CommissionDebtResponse res = debtService.generateMonthlyDebt(1L, period);

    assertEquals(LocalDate.of(2026, 11, 10), res.dueDate());
  }

  @Test
  @DisplayName("Func05-UTCID08 generateMonthlyDebt all zero-amount commissions returns null")
  void generateMonthlyDebt_zeroTotalAmount_returnsNull() {
    LocalDate period = LocalDate.of(2026, 10, 1);
    Commission zero = new Commission();
    zero.setAmountVnd(0L);
    zero.setStatus(CommissionStatus.OPEN);

    when(debtRepository.findByFilmLabIdAndBillingPeriod(1L, period)).thenReturn(Optional.empty());
    when(commissionRepository.findByFilmLabIdAndCollectionModeAndStatusInAndEligibleAtBefore(
            eq(1L), eq(CommissionCollectionMode.DEBT), any(), any()))
        .thenReturn(List.of(zero));

    assertNull(debtService.generateMonthlyDebt(1L, period));
    verify(debtRepository, never()).save(any());
  }

  @Test
  @DisplayName("Func06-UTCID02 confirmDebtPayment lifts active lab sanction when LabSanctionService present")
  void confirmDebtPayment_withSanctionService_liftsOverdueSanction() {
    LabSanctionService sanctionService = mock(LabSanctionService.class);
    CommissionDebtServiceImpl fullService =
        new CommissionDebtServiceImpl(
            debtRepository,
            commissionRepository,
            paymentRepository,
            debtMapper,
            labAccessService,
            auditLogService,
            systemParameterService,
            clock,
            null,
            null,
            sanctionService,
            null,
            null,
            null);

    CommissionDebt debt = new CommissionDebt();
    ReflectionTestUtils.setField(debt, "id", 200L);
    debt.setFilmLabId(9L);
    debt.setTotalAmountVnd(120_000L);
    debt.setPaidAmountVnd(0L);
    debt.setStatus(CommissionDebtStatus.UNPAID);

    when(debtRepository.findById(200L)).thenReturn(Optional.of(debt));
    when(paymentRepository.findByCommissionDebtIdAndStatus(200L, PaymentStatus.PENDING))
        .thenReturn(List.of());
    when(debtRepository.save(any(CommissionDebt.class))).thenAnswer(i -> i.getArgument(0));

    CommissionDebtResponse res = fullService.confirmDebtPayment(200L, adminAccount);

    assertEquals(CommissionDebtStatus.PAID, res.status());
    verify(sanctionService).liftIfNoOverdueDebts(9L);
  }

  @Test
  @DisplayName("Func06-UTCID03 confirmDebtPayment already PAID is idempotent no-op")
  void confirmDebtPayment_alreadyPaid_idempotentNoOp() {
    CommissionDebt debt = new CommissionDebt();
    ReflectionTestUtils.setField(debt, "id", 100L);
    debt.setFilmLabId(1L);
    debt.setTotalAmountVnd(50_000L);
    debt.setPaidAmountVnd(50_000L);
    debt.setStatus(CommissionDebtStatus.PAID);

    when(debtRepository.findById(100L)).thenReturn(Optional.of(debt));

    CommissionDebtResponse res = debtService.confirmDebtPayment(100L, adminAccount);

    assertEquals(CommissionDebtStatus.PAID, res.status());
    verify(debtRepository, never()).save(any());
    verify(auditLogService, never()).recordSuccess(any());
  }

  @Test
  @DisplayName("Func06-UTCID04 confirmDebtPayment null account throws ACCESS_DENIED")
  void confirmDebtPayment_nullAccount_throwsAccessDenied() {
    BusinessException ex =
        assertThrows(BusinessException.class, () -> debtService.confirmDebtPayment(100L, null));
    assertEquals(ErrorCode.ACCESS_DENIED, ex.getErrorCode());
  }

  @Test
  @DisplayName("Func06-UTCID05 confirmDebtPayment by Film Lab Owner throws ACCESS_DENIED")
  void confirmDebtPayment_byLabOwner_throwsAccessDenied() {
    BusinessException ex =
        assertThrows(
            BusinessException.class, () -> debtService.confirmDebtPayment(100L, labOwnerAccount));
    assertEquals(ErrorCode.ACCESS_DENIED, ex.getErrorCode());
  }

  @Test
  @DisplayName("Func06-UTCID06 confirmDebtPayment by Photographer throws ACCESS_DENIED")
  void confirmDebtPayment_byPhotographer_throwsAccessDenied() {
    AuthenticatedAccount photographer =
        new AuthenticatedAccount(30L, "photo@test.com", UserAccountRole.PHOTOGRAPHER);
    BusinessException ex =
        assertThrows(
            BusinessException.class, () -> debtService.confirmDebtPayment(100L, photographer));
    assertEquals(ErrorCode.ACCESS_DENIED, ex.getErrorCode());
  }

  @Test
  @DisplayName("Func06-UTCID07 confirmDebtPayment debtId not found throws RESOURCE_NOT_FOUND")
  void confirmDebtPayment_debtNotFound_throwsResourceNotFound() {
    when(debtRepository.findById(999L)).thenReturn(Optional.empty());
    BusinessException ex =
        assertThrows(
            BusinessException.class, () -> debtService.confirmDebtPayment(999L, adminAccount));
    assertEquals(ErrorCode.RESOURCE_NOT_FOUND, ex.getErrorCode());
  }
}
