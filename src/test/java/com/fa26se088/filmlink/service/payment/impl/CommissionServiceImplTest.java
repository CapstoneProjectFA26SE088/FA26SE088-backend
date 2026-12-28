package com.fa26se088.filmlink.service.payment.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.payment.ClosedOrderCommission;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.payment.Commission;
import com.fa26se088.filmlink.entity.payment.CommissionRateRule;
import com.fa26se088.filmlink.entity.payment.enums.CommissionCollectionMode;
import com.fa26se088.filmlink.entity.payment.enums.CommissionKind;
import com.fa26se088.filmlink.entity.payment.enums.CommissionStatus;
import com.fa26se088.filmlink.mapper.payment.CommissionMapper;
import com.fa26se088.filmlink.repository.payment.CommissionRateRuleRepository;
import com.fa26se088.filmlink.repository.payment.CommissionRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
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
class CommissionServiceImplTest {

  private static final Instant CLOSED_AT = Instant.parse("2026-11-10T08:00:00Z");

  @Mock private CommissionRepository commissionRepository;
  @Mock private CommissionRateRuleRepository commissionRateRuleRepository;
  @Mock private LabAccessService labAccessService;
  @Mock private AuditLogService auditLogService;
  @Mock private SystemParameterService systemParameterService;

  private final CommissionMapper commissionMapper = new CommissionMapper();
  private final Clock clock = Clock.fixed(Instant.parse("2026-11-12T00:00:00Z"), ZoneOffset.UTC);

  private CommissionServiceImpl commissionService;

  @BeforeEach
  void setUp() {
    commissionService =
        new CommissionServiceImpl(
            commissionRepository,
            commissionRateRuleRepository,
            commissionMapper,
            labAccessService,
            auditLogService,
            systemParameterService,
            clock);
  }

  private static ClosedOrderCommission command(Long orderId, String method, long value) {
    return new ClosedOrderCommission(orderId, 1L, List.of(7L), method, value, CLOSED_AT);
  }

  private Commission captureSaved() {
    ArgumentCaptor<Commission> captor = ArgumentCaptor.forClass(Commission.class);
    verify(commissionRepository).save(captor.capture());
    return captor.getValue();
  }

  @Test
  @DisplayName("BR-10: đơn ONLINE -> DEDUCTED + SETTLED, đọc tỷ lệ từ SystemParameterService")
  void recordForClosedOrder_online_deductedAndSettled() {
    when(commissionRepository.existsByServiceOrderIdAndKind(100L, CommissionKind.ORDER))
        .thenReturn(false);
    when(systemParameterService.getDecimal(SystemParameterKey.DEFAULT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("10.00"));
    when(systemParameterService.getInteger(SystemParameterKey.RESCAN_WINDOW_DAYS)).thenReturn(7);
    when(commissionRepository.save(any(Commission.class)))
        .thenAnswer(
            i -> {
              Commission c = i.getArgument(0);
              ReflectionTestUtils.setField(c, "id", 1L);
              return c;
            });

    commissionService.recordForClosedOrder(command(100L, "ONLINE", 200_000L));

    Commission saved = captureSaved();
    assertEquals(CommissionKind.ORDER, saved.getKind());
    assertEquals(1L, saved.getFilmLabId());
    assertEquals(100L, saved.getServiceOrderId());
    assertEquals(200_000L, saved.getBaseAmountVnd());
    assertEquals(0, new BigDecimal("10.00").compareTo(saved.getRatePercent()));
    assertEquals(20_000L, saved.getAmountVnd());
    assertEquals(CommissionCollectionMode.DEDUCTED, saved.getCollectionMode());
    assertEquals(CommissionStatus.SETTLED, saved.getStatus());
    assertEquals(CLOSED_AT.plus(7, ChronoUnit.DAYS), saved.getEligibleAt());
  }

  @Test
  @DisplayName("BR-11: đơn PAY_AT_LAB -> DEBT + OPEN (chờ chốt kỳ nợ)")
  void recordForClosedOrder_payAtLab_debtAndOpen() {
    when(commissionRepository.existsByServiceOrderIdAndKind(101L, CommissionKind.ORDER))
        .thenReturn(false);
    when(systemParameterService.getDecimal(SystemParameterKey.DEFAULT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("10.00"));
    when(commissionRepository.save(any(Commission.class))).thenAnswer(i -> i.getArgument(0));

    commissionService.recordForClosedOrder(command(101L, "PAY_AT_LAB", 300_000L));

    Commission saved = captureSaved();
    assertEquals(30_000L, saved.getAmountVnd());
    assertEquals(CommissionCollectionMode.DEBT, saved.getCollectionMode());
    assertEquals(CommissionStatus.OPEN, saved.getStatus());
  }

  @Test
  @DisplayName("BR-11: đơn COD -> DEBT + OPEN")
  void recordForClosedOrder_cod_debtAndOpen() {
    when(commissionRepository.existsByServiceOrderIdAndKind(102L, CommissionKind.ORDER))
        .thenReturn(false);
    when(systemParameterService.getDecimal(SystemParameterKey.DEFAULT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("10.00"));
    when(commissionRepository.save(any(Commission.class))).thenAnswer(i -> i.getArgument(0));

    commissionService.recordForClosedOrder(command(102L, "COD", 150_000L));

    Commission saved = captureSaved();
    assertEquals(15_000L, saved.getAmountVnd());
    assertEquals(CommissionCollectionMode.DEBT, saved.getCollectionMode());
  }

  @Test
  @DisplayName("BR-38: đọc tỷ lệ hoa hồng động từ SystemParameterService (VD: 15%)")
  void recordForClosedOrder_customRateFromSystemParameter_usesConfiguredRate() {
    when(commissionRepository.existsByServiceOrderIdAndKind(105L, CommissionKind.ORDER))
        .thenReturn(false);
    when(systemParameterService.getDecimal(SystemParameterKey.DEFAULT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("15.00"));
    when(commissionRepository.save(any(Commission.class))).thenAnswer(i -> i.getArgument(0));

    commissionService.recordForClosedOrder(command(105L, "ONLINE", 200_000L));

    Commission saved = captureSaved();
    assertEquals(0, new BigDecimal("15.00").compareTo(saved.getRatePercent()));
    assertEquals(30_000L, saved.getAmountVnd());
  }

  @Test
  @DisplayName("Contract §4.6: gọi recordForClosedOrder 2 lần cho cùng đơn chỉ tạo 1 commission")
  void recordForClosedOrder_calledTwice_createsOnlyOne() {
    when(commissionRepository.existsByServiceOrderIdAndKind(103L, CommissionKind.ORDER))
        .thenReturn(false)
        .thenReturn(true);
    when(systemParameterService.getDecimal(SystemParameterKey.DEFAULT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("10.00"));
    when(commissionRepository.save(any(Commission.class))).thenAnswer(i -> i.getArgument(0));

    commissionService.recordForClosedOrder(command(103L, "ONLINE", 100_000L));
    commissionService.recordForClosedOrder(command(103L, "ONLINE", 100_000L));

    verify(commissionRepository, times(1)).save(any(Commission.class));
  }

  @Test
  @DisplayName("BR-10: ưu tiên tỷ lệ Service Package > Film Lab > mặc định 10%")
  void recordForClosedOrder_packageRuleOverridesLabAndDefault() {
    CommissionRateRule packageRule = new CommissionRateRule();
    packageRule.setServicePackageId(7L);
    packageRule.setRatePercent(new BigDecimal("6.50"));

    when(commissionRepository.existsByServiceOrderIdAndKind(106L, CommissionKind.ORDER))
        .thenReturn(false);
    when(commissionRateRuleRepository.findByServicePackageIdIn(List.of(7L)))
        .thenReturn(List.of(packageRule));
    when(commissionRepository.save(any(Commission.class))).thenAnswer(i -> i.getArgument(0));

    commissionService.recordForClosedOrder(command(106L, "ONLINE", 200_000L));

    Commission saved = captureSaved();
    assertEquals(0, new BigDecimal("6.50").compareTo(saved.getRatePercent()));
    assertEquals(13_000L, saved.getAmountVnd());
    verify(commissionRateRuleRepository, never()).findByFilmLabId(any());
  }

  /**
   * TC-F18-02 (BR-10): rule gói 8%, rule lab 12%, đơn 100.000 VND → hoa hồng 8.000 (rule gói
   * thắng), tỷ lệ 8% được chép vào dòng commission.
   */
  @Test
  @DisplayName("TC-F18-02 rule gói 8% thắng rule lab 12%: đơn 100,000 -> commission 8,000, chép"
      + " tỷ lệ vào dòng")
  void tcF1802_packageRule8WinsOverLabRule12() {
    CommissionRateRule packageRule = new CommissionRateRule();
    packageRule.setServicePackageId(7L);
    packageRule.setRatePercent(new BigDecimal("8.00"));
    CommissionRateRule labRule = new CommissionRateRule();
    labRule.setFilmLabId(1L);
    labRule.setRatePercent(new BigDecimal("12.00"));

    when(commissionRepository.existsByServiceOrderIdAndKind(108L, CommissionKind.ORDER))
        .thenReturn(false);
    when(commissionRateRuleRepository.findByServicePackageIdIn(List.of(7L)))
        .thenReturn(List.of(packageRule));
    lenient()
        .when(commissionRateRuleRepository.findByFilmLabId(1L))
        .thenReturn(Optional.of(labRule));
    when(commissionRepository.save(any(Commission.class))).thenAnswer(i -> i.getArgument(0));

    commissionService.recordForClosedOrder(command(108L, "PAY_AT_LAB", 100_000L));

    Commission saved = captureSaved();
    assertEquals(100_000L, saved.getBaseAmountVnd());
    assertEquals(0, new BigDecimal("8.00").compareTo(saved.getRatePercent()));
    assertEquals(8_000L, saved.getAmountVnd());
  }

  @Test
  @DisplayName("BR-10: khi không có rule theo gói thì dùng rule theo Film Lab")
  void recordForClosedOrder_labRuleOverridesDefault() {
    CommissionRateRule labRule = new CommissionRateRule();
    labRule.setFilmLabId(1L);
    labRule.setRatePercent(new BigDecimal("8.00"));

    when(commissionRepository.existsByServiceOrderIdAndKind(107L, CommissionKind.ORDER))
        .thenReturn(false);
    when(commissionRateRuleRepository.findByServicePackageIdIn(List.of(7L)))
        .thenReturn(List.of());
    when(commissionRateRuleRepository.findByFilmLabId(1L)).thenReturn(Optional.of(labRule));
    when(commissionRepository.save(any(Commission.class))).thenAnswer(i -> i.getArgument(0));

    commissionService.recordForClosedOrder(command(107L, "PAY_AT_LAB", 200_000L));

    Commission saved = captureSaved();
    assertEquals(0, new BigDecimal("8.00").compareTo(saved.getRatePercent()));
    assertEquals(16_000L, saved.getAmountVnd());
    verify(systemParameterService, never()).getDecimal(any());
  }

  @Test
  @DisplayName("P-04: các gói trong đơn có rule khác nhau -> dùng rule của Film Lab")
  void recordForClosedOrder_conflictingPackageRules_fallsBackToLabRule() {
    CommissionRateRule rule7 = new CommissionRateRule();
    rule7.setServicePackageId(7L);
    rule7.setRatePercent(new BigDecimal("6.00"));
    CommissionRateRule rule8 = new CommissionRateRule();
    rule8.setServicePackageId(8L);
    rule8.setRatePercent(new BigDecimal("9.00"));
    CommissionRateRule labRule = new CommissionRateRule();
    labRule.setFilmLabId(1L);
    labRule.setRatePercent(new BigDecimal("12.00"));

    when(commissionRepository.existsByServiceOrderIdAndKind(108L, CommissionKind.ORDER))
        .thenReturn(false);
    when(commissionRateRuleRepository.findByServicePackageIdIn(List.of(7L, 8L)))
        .thenReturn(List.of(rule7, rule8));
    when(commissionRateRuleRepository.findByFilmLabId(1L)).thenReturn(Optional.of(labRule));
    when(commissionRepository.save(any(Commission.class))).thenAnswer(i -> i.getArgument(0));

    commissionService.recordForClosedOrder(
        new ClosedOrderCommission(108L, 1L, List.of(7L, 8L), "PAY_AT_LAB", 100_000L, CLOSED_AT));

    Commission saved = captureSaved();
    assertEquals(0, new BigDecimal("12.00").compareTo(saved.getRatePercent()));
    assertEquals(12_000L, saved.getAmountVnd());
  }

  @Test
  @DisplayName("Idempotent: đơn đã có commission ORDER thì không ghi thêm")
  void recordForClosedOrder_existing_noSave() {
    when(commissionRepository.existsByServiceOrderIdAndKind(104L, CommissionKind.ORDER))
        .thenReturn(true);

    commissionService.recordForClosedOrder(command(104L, "ONLINE", 100_000L));

    verify(commissionRepository, never()).save(any());
  }

  // -------------------------------------------------------------------------
  // Additional Unit Test Matrix Cases (Func04)
  // -------------------------------------------------------------------------

  @Test
  @DisplayName("Func04-UTCID08 recordForClosedOrder boundary serviceValueVnd=0 records 0 VND commission")
  void recordForClosedOrder_zeroServiceValue_recordsZeroCommission() {
    when(commissionRepository.existsByServiceOrderIdAndKind(109L, CommissionKind.ORDER))
        .thenReturn(false);
    when(systemParameterService.getDecimal(SystemParameterKey.DEFAULT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("10.00"));
    when(commissionRepository.save(any(Commission.class))).thenAnswer(i -> i.getArgument(0));

    commissionService.recordForClosedOrder(command(109L, "ONLINE", 0L));

    Commission saved = captureSaved();
    assertEquals(0L, saved.getBaseAmountVnd());
    assertEquals(0L, saved.getAmountVnd());
  }

  @Test
  @DisplayName("Func04-UTCID09 recordForClosedOrder negative serviceValueVnd clamped to 0 VND")
  void recordForClosedOrder_negativeServiceValue_clampedToZero() {
    when(commissionRepository.existsByServiceOrderIdAndKind(110L, CommissionKind.ORDER))
        .thenReturn(false);
    when(systemParameterService.getDecimal(SystemParameterKey.DEFAULT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("10.00"));
    when(commissionRepository.save(any(Commission.class))).thenAnswer(i -> i.getArgument(0));

    commissionService.recordForClosedOrder(command(110L, "PAY_AT_LAB", -50_000L));

    Commission saved = captureSaved();
    assertEquals(0L, saved.getBaseAmountVnd());
    assertEquals(0L, saved.getAmountVnd());
  }

  @Test
  @DisplayName("Func04-UTCID10 recordForClosedOrder null DEFAULT_COMMISSION_RATE and null closedAt uses 10% fallback and clock")
  void recordForClosedOrder_nullDefaultRateAndNullClosedAt_usesFallback() {
    when(commissionRepository.existsByServiceOrderIdAndKind(111L, CommissionKind.ORDER))
        .thenReturn(false);
    when(systemParameterService.getDecimal(SystemParameterKey.DEFAULT_COMMISSION_RATE))
        .thenReturn(null);
    when(commissionRepository.save(any(Commission.class))).thenAnswer(i -> i.getArgument(0));

    commissionService.recordForClosedOrder(
        new ClosedOrderCommission(111L, 1L, List.of(), "ONLINE", 100_000L, null));

    Commission saved = captureSaved();
    assertEquals(0, new BigDecimal("10.00").compareTo(saved.getRatePercent()));
    assertEquals(10_000L, saved.getAmountVnd());
    assertNotNull(saved.getEligibleAt());
  }

  @Test
  @DisplayName("TC-FIN-02 direct Lab return on SETTLED sale creates negative ADJUSTMENT linked to returnRequestId")
  void tcFin02_waiveSaleCommissionForReturn_settledOnlineSale_createsNegativeAdjustment() {
    Commission original = new Commission();
    ReflectionTestUtils.setField(original, "id", 501L);
    original.setKind(CommissionKind.SALE);
    original.setFilmLabId(10L);
    original.setConsignmentSaleId(601L);
    original.setBaseAmountVnd(3_000_000L);
    original.setRatePercent(new BigDecimal("5.00"));
    original.setAmountVnd(150_000L);
    original.setCollectionMode(CommissionCollectionMode.DEDUCTED);
    original.setStatus(CommissionStatus.SETTLED);

    when(commissionRepository.findByConsignmentSaleIdAndKind(601L, CommissionKind.SALE))
        .thenReturn(Optional.of(original));
    when(commissionRepository.existsByConsignmentReturnRequestIdAndKind(
            701L, CommissionKind.ADJUSTMENT))
        .thenReturn(false);
    when(commissionRepository.saveAndFlush(any(Commission.class)))
        .thenAnswer(
            inv -> {
              Commission c = inv.getArgument(0);
              ReflectionTestUtils.setField(c, "id", 502L);
              return c;
            });

    commissionService.waiveSaleCommissionForReturn(
        601L, 701L, null, "Lab chấp nhận trả hàng trực tiếp (BR-56)");

    ArgumentCaptor<Commission> captor = ArgumentCaptor.forClass(Commission.class);
    verify(commissionRepository).saveAndFlush(captor.capture());
    Commission adjustment = captor.getValue();
    assertEquals(CommissionKind.ADJUSTMENT, adjustment.getKind());
    assertEquals(-150_000L, adjustment.getAmountVnd());
    assertEquals(701L, adjustment.getConsignmentReturnRequestId());
    assertEquals(null, adjustment.getComplaintId());
    assertEquals(CommissionCollectionMode.DEBT, adjustment.getCollectionMode());
    assertEquals(CommissionStatus.OPEN, adjustment.getStatus());
    // Original SALE row remains untouched
    assertEquals(150_000L, original.getAmountVnd());
    assertEquals(CommissionStatus.SETTLED, original.getStatus());
  }

  @Test
  @DisplayName("TC-FIN-02 direct Lab return on BILLED sale is created once and idempotent on retry")
  void tcFin02_waiveSaleCommissionForReturn_billedSaleAndIdempotentRetry() {
    Commission original = new Commission();
    ReflectionTestUtils.setField(original, "id", 503L);
    original.setKind(CommissionKind.SALE);
    original.setFilmLabId(10L);
    original.setConsignmentSaleId(602L);
    original.setBaseAmountVnd(2_000_000L);
    original.setRatePercent(new BigDecimal("5.00"));
    original.setAmountVnd(100_000L);
    original.setCollectionMode(CommissionCollectionMode.DEBT);
    original.setStatus(CommissionStatus.BILLED);

    when(commissionRepository.findByConsignmentSaleIdAndKind(602L, CommissionKind.SALE))
        .thenReturn(Optional.of(original));
    when(commissionRepository.existsByConsignmentReturnRequestIdAndKind(
            702L, CommissionKind.ADJUSTMENT))
        .thenReturn(false)
        .thenReturn(true);
    when(commissionRepository.saveAndFlush(any(Commission.class)))
        .thenAnswer(
            inv -> {
              Commission c = inv.getArgument(0);
              ReflectionTestUtils.setField(c, "id", 504L);
              return c;
            });

    commissionService.waiveSaleCommissionForReturn(602L, 702L, null, "Trả hàng đã chốt kỳ");
    commissionService.waiveSaleCommissionForReturn(602L, 702L, null, "Trả hàng gọi lại lần 2");

    verify(commissionRepository, times(1)).saveAndFlush(any(Commission.class));
    assertEquals(100_000L, original.getAmountVnd());
    assertEquals(CommissionStatus.BILLED, original.getStatus());
  }
}
