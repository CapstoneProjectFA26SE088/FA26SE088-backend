package com.fa26se088.filmlink.service.marketplace.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.dto.marketplace.request.CancelConsignmentRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CreateConsignmentPurchaseRequest;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentSaleResponse;
import com.fa26se088.filmlink.dto.masterdata.request.UpdateSystemParameterRequest;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentBooking;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentLabSettings;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentListing;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentPriceAgreement;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentSale;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentHandoverMethod;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentListingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentPaymentMethod;
import com.fa26se088.filmlink.entity.masterdata.SystemParameter;
import com.fa26se088.filmlink.entity.masterdata.enums.ParameterValueType;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.payment.Commission;
import com.fa26se088.filmlink.entity.payment.enums.CommissionCollectionMode;
import com.fa26se088.filmlink.entity.payment.enums.CommissionKind;
import com.fa26se088.filmlink.entity.payment.enums.CommissionStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.marketplace.ConsignmentMapper;
import com.fa26se088.filmlink.mapper.masterdata.MasterdataMapper;
import com.fa26se088.filmlink.mapper.payment.CommissionMapper;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentHandoverPhotoRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentHandoverRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentLabSettingsRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentListingRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentPriceAgreementRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentReturnRequestRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentSaleRepository;
import com.fa26se088.filmlink.repository.masterdata.SystemParameterRepository;
import com.fa26se088.filmlink.repository.payment.CommissionRateRuleRepository;
import com.fa26se088.filmlink.repository.payment.CommissionRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.masterdata.impl.SystemParameterAdminServiceImpl;
import com.fa26se088.filmlink.service.payment.CommissionService;
import com.fa26se088.filmlink.service.payment.PaymentService;
import com.fa26se088.filmlink.service.payment.PayoutService;
import com.fa26se088.filmlink.service.payment.impl.CommissionServiceImpl;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Kiểm thử đơn vị Wave 1 &amp; RPE Parameter Governance: bảo toàn 1 VND, giới hạn tỷ lệ phí/hoa
 * hồng, neo bồi thường BR-50, hoàn đảo hoa hồng BR-56 và ràng buộc tham số RPE_*.
 */
@ExtendWith(MockitoExtension.class)
class Wave1FinancialSafetyUnitTest {

  private static final Instant NOW = Instant.parse("2026-12-29T00:00:00Z");

  @Mock private ConsignmentListingRepository listingRepository;
  @Mock private ConsignmentItemRepository itemRepository;
  @Mock private ConsignmentPriceAgreementRepository priceAgreementRepository;
  @Mock private ConsignmentLabSettingsRepository settingsRepository;
  @Mock private ConsignmentSaleRepository saleRepository;
  @Mock private ConsignmentReturnRequestRepository returnRequestRepository;
  @Mock private ConsignmentHandoverRepository handoverRepository;
  @Mock private ConsignmentHandoverPhotoRepository handoverPhotoRepository;
  @Mock private PaymentService paymentService;
  @Mock private CommissionService commissionService;
  @Mock private PayoutService payoutService;
  @Mock private FilmLabService filmLabService;
  @Mock private LabAccessService labAccessService;
  @Mock private SystemParameterService systemParameterService;
  @Mock private StorageClient storageClient;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;

  @Mock private CommissionRepository commissionRepository;
  @Mock private CommissionRateRuleRepository commissionRateRuleRepository;
  @Mock private SystemParameterRepository systemParameterRepository;
  @Mock private UserAccountRepository userAccountRepository;

  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

  private ConsignmentSaleServiceImpl saleService;
  private CommissionServiceImpl commissionServiceImpl;
  private SystemParameterAdminServiceImpl paramAdminService;

  @BeforeEach
  void setUp() {
    saleService =
        new ConsignmentSaleServiceImpl(
            listingRepository,
            itemRepository,
            priceAgreementRepository,
            settingsRepository,
            saleRepository,
            returnRequestRepository,
            handoverRepository,
            handoverPhotoRepository,
            new ConsignmentMapper(storageClient),
            paymentService,
            commissionService,
            payoutService,
            filmLabService,
            labAccessService,
            systemParameterService,
            storageClient,
            auditLogService,
            eventPublisher,
            clock,
            null,
            null);
    commissionServiceImpl =
        new CommissionServiceImpl(
            commissionRepository,
            commissionRateRuleRepository,
            new CommissionMapper(),
            labAccessService,
            auditLogService,
            systemParameterService,
            clock);
    paramAdminService =
        new SystemParameterAdminServiceImpl(
            systemParameterRepository, userAccountRepository, auditLogService, new MasterdataMapper());
  }

  @ParameterizedTest
  @CsvSource({
    "1, 10.00, 5.00, 0, 0, 1",
    "1, 50.00, 49.99, 1, 0, 0",
    "3, 50.00, 49.99, 2, 1, 0",
    "333333, 10.00, 5.00, 33333, 16667, 283333",
    "1999999, 12.50, 7.50, 250000, 150000, 1599999",
    "101, 50.00, 49.50, 51, 50, 0"
  })
  @DisplayName("TC-W1-01 Exact 1-VND conservation (fee + comm + sellerPayout == itemPrice, sellerPayout >= 0)")
  void tcW101_oneVndConservation_exactAcrossEdgeCases(
      long priceVnd,
      String feeRateStr,
      String commRateStr,
      long expectedFee,
      long expectedComm,
      long expectedPayout) {
    ConsignmentListing listing = activeListing(10L, 100L, 1L, priceVnd);
    ConsignmentItem item = itemWithSeller(100L, 1L, 30L);
    ConsignmentLabSettings settings = new ConsignmentLabSettings();
    settings.setFilmLabId(1L);
    settings.setConsignmentFeeRate(new BigDecimal(feeRateStr));

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(any(), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(listing));
    when(saleRepository
            .countByBuyerAccountIdAndConsignmentListingIdAndStatusAndCancellationReasonAndCancelledAtAfter(
                any(), any(), any(), any(), any()))
        .thenReturn(0L);
    when(itemRepository.findByIdWithBooking(100L)).thenReturn(Optional.of(item));
    when(settingsRepository.findById(1L)).thenReturn(Optional.of(settings));
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_COMMISSION_RATE))
        .thenReturn(new BigDecimal(commRateStr));
    when(filmLabService.getLabForOrdering(1L))
        .thenReturn(new OrderingFilmLabResponse(1L, 20L, "Lab A", true));
    when(saleRepository.save(any(ConsignmentSale.class)))
        .thenAnswer(
            inv -> {
              ConsignmentSale s = inv.getArgument(0);
              ReflectionTestUtils.setField(s, "id", 500L);
              return s;
            });

    ConsignmentSaleResponse res =
        saleService.createPurchase(
            10L,
            new CreateConsignmentPurchaseRequest(
                UUID.randomUUID(),
                ConsignmentPaymentMethod.PAY_AT_LAB,
                ConsignmentHandoverMethod.PICKUP_AT_LAB),
            "127.0.0.1",
            new AuthenticatedAccount(40L, "buyer@test.vn", UserAccountRole.PHOTOGRAPHER));

    assertThat(res.consignmentFeeVnd()).isEqualTo(expectedFee);
    assertThat(res.commissionVnd()).isEqualTo(expectedComm);
    assertThat(res.sellerPayoutVnd()).isEqualTo(expectedPayout);
    assertThat(res.consignmentFeeVnd() + res.commissionVnd() + res.sellerPayoutVnd())
        .isEqualTo(priceVnd);
    assertThat(res.sellerPayoutVnd()).isGreaterThanOrEqualTo(0L);
  }

  @Test
  @DisplayName("TC-W1-02 Purchase rejects rate sum >= 100% (r_lab 50% + r_platform 50%)")
  void tcW102_rateSumReaches100_rejected() {
    ConsignmentListing listing = activeListing(10L, 100L, 1L, 3_000_000L);
    ConsignmentItem item = itemWithSeller(100L, 1L, 30L);
    ConsignmentLabSettings settings = new ConsignmentLabSettings();
    settings.setFilmLabId(1L);
    settings.setConsignmentFeeRate(new BigDecimal("50.00"));

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(any(), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(listing));
    when(saleRepository
            .countByBuyerAccountIdAndConsignmentListingIdAndStatusAndCancellationReasonAndCancelledAtAfter(
                any(), any(), any(), any(), any()))
        .thenReturn(0L);
    when(itemRepository.findByIdWithBooking(100L)).thenReturn(Optional.of(item));
    when(settingsRepository.findById(1L)).thenReturn(Optional.of(settings));
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("50.00"));

    assertThatThrownBy(
            () ->
                saleService.createPurchase(
                    10L,
                    new CreateConsignmentPurchaseRequest(
                        UUID.randomUUID(),
                        ConsignmentPaymentMethod.PAY_AT_LAB,
                        ConsignmentHandoverMethod.PICKUP_AT_LAB),
                    "127.0.0.1",
                    new AuthenticatedAccount(40L, "buyer@test.vn", UserAccountRole.PHOTOGRAPHER)))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", ErrorCode.BUSINESS_RULE_VIOLATION);
  }

  @Test
  @DisplayName("TC-W1-03 BR-50 compensation anchor locks to latest ConsignmentPriceAgreement version")
  void tcW103_markLostOrDamaged_usesLatestPriceAgreementVersion() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", 1L);
    when(labAccessService.requireOwnedLab(20L)).thenReturn(lab);

    ConsignmentItem item = itemWithSeller(100L, 1L, 30L);
    item.setStatus(ConsignmentItemStatus.LISTED);
    item.setAgreedPriceVnd(4_000_000L); // stale value; v2 agreement reduced price to 3,600,000

    ConsignmentPriceAgreement v2 = new ConsignmentPriceAgreement();
    v2.setVersionNumber((short) 2);
    v2.setAgreedPriceVnd(3_600_000L);

    when(itemRepository.findByIdWithBooking(100L)).thenReturn(Optional.of(item));
    when(priceAgreementRepository.findTopByConsignmentItemIdOrderByVersionNumberDesc(100L))
        .thenReturn(Optional.of(v2));
    when(itemRepository.save(any(ConsignmentItem.class))).thenAnswer(inv -> inv.getArgument(0));
    when(listingRepository.findByConsignmentItemId(100L)).thenReturn(Optional.empty());

    ConsignmentItemResponse res =
        saleService.markItemLostOrDamaged(
            100L,
            new CancelConsignmentRequest("Rơi vỡ tại quầy kiểm định"),
            new AuthenticatedAccount(20L, "owner@test.vn", UserAccountRole.FILM_LAB_OWNER));

    assertThat(res.status()).isEqualTo(ConsignmentItemStatus.LOST_OR_DAMAGED);
    assertThat(res.compensationAmountVnd()).isEqualTo(3_600_000L);
  }

  @Test
  @DisplayName("TC-W1-04 BR-56 direct return reversal creates negative ADJUSTMENT for SETTLED sale idempotently")
  void tcW104_directReturnCommissionReversal_createsNegativeAdjustmentIdempotently() {
    Commission settledSaleCommission = new Commission();
    ReflectionTestUtils.setField(settledSaleCommission, "id", 77L);
    settledSaleCommission.setKind(CommissionKind.SALE);
    settledSaleCommission.setFilmLabId(1L);
    settledSaleCommission.setConsignmentSaleId(500L);
    settledSaleCommission.setBaseAmountVnd(4_000_000L);
    settledSaleCommission.setRatePercent(new BigDecimal("5.00"));
    settledSaleCommission.setAmountVnd(200_000L);
    settledSaleCommission.setCollectionMode(CommissionCollectionMode.DEDUCTED);
    settledSaleCommission.setStatus(CommissionStatus.SETTLED);

    when(commissionRepository.findByConsignmentSaleIdAndKind(500L, CommissionKind.SALE))
        .thenReturn(Optional.of(settledSaleCommission));
    when(commissionRepository.existsByConsignmentReturnRequestIdAndKind(88L, CommissionKind.ADJUSTMENT))
        .thenReturn(false)
        .thenReturn(true);
    when(commissionRepository.saveAndFlush(any(Commission.class)))
        .thenAnswer(
            inv -> {
              Commission c = inv.getArgument(0);
              ReflectionTestUtils.setField(c, "id", 78L);
              return c;
            });

    commissionServiceImpl.waiveSaleCommissionForReturn(500L, 88L, null, "BR-56 return");
    // Second call must be idempotent
    commissionServiceImpl.waiveSaleCommissionForReturn(500L, 88L, null, "BR-56 return");

    ArgumentCaptor<Commission> captor = ArgumentCaptor.forClass(Commission.class);
    verify(commissionRepository).saveAndFlush(captor.capture());
    Commission adj = captor.getValue();
    assertThat(adj.getKind()).isEqualTo(CommissionKind.ADJUSTMENT);
    assertThat(adj.getConsignmentReturnRequestId()).isEqualTo(88L);
    assertThat(adj.getComplaintId()).isNull();
    assertThat(adj.getAmountVnd()).isEqualTo(-200_000L);
    assertThat(adj.getCollectionMode()).isEqualTo(CommissionCollectionMode.DEBT);
    assertThat(adj.getStatus()).isEqualTo(CommissionStatus.OPEN);
    // ck_commissions_waiver: waiver_reason IS NULL OR amount_vnd = 0
    assertThat(adj.getWaiverReason()).isNull();
  }

  @Test
  @DisplayName("TC-W1-05 RPE_* parameter invariants enforce gamma_ASK < 0.833, k_soft < k_extreme, medium < high, valid quantile")
  void tcW105_rpeSystemParameterValidation_rejectsInvalidBounds() {
    // 1. RPE_CONF_GAMMA_ASK = 0.833 rejected (must be strictly < 0.833)
    stubParam(SystemParameterKey.RPE_CONF_GAMMA_ASK, "0.50", ParameterValueType.DECIMAL);
    assertThatThrownBy(
            () ->
                paramAdminService.updateParameter(
                    SystemParameterKey.RPE_CONF_GAMMA_ASK,
                    new UpdateSystemParameterRequest("0.833", 0),
                    1L))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE);

    // 2. RPE_TUKEY_K_SOFT >= RPE_TUKEY_K_EXTREME rejected
    stubParam(SystemParameterKey.RPE_TUKEY_K_SOFT, "1.50", ParameterValueType.DECIMAL);
    stubParam(SystemParameterKey.RPE_TUKEY_K_EXTREME, "3.00", ParameterValueType.DECIMAL);
    assertThatThrownBy(
            () ->
                paramAdminService.updateParameter(
                    SystemParameterKey.RPE_TUKEY_K_SOFT,
                    new UpdateSystemParameterRequest("3.00", 0),
                    1L))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE);

    // 3. RPE_CONF_TIER_MEDIUM_MIN >= RPE_CONF_TIER_HIGH_MIN rejected
    stubParam(SystemParameterKey.RPE_CONF_TIER_MEDIUM_MIN, "0.55", ParameterValueType.DECIMAL);
    stubParam(SystemParameterKey.RPE_CONF_TIER_HIGH_MIN, "0.75", ParameterValueType.DECIMAL);
    assertThatThrownBy(
            () ->
                paramAdminService.updateParameter(
                    SystemParameterKey.RPE_CONF_TIER_MEDIUM_MIN,
                    new UpdateSystemParameterRequest("0.75", 0),
                    1L))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE);

    // 4. RPE_QUANTILE_METHOD unknown string rejected
    stubParam(SystemParameterKey.RPE_QUANTILE_METHOD, "LINEAR_INTERPOLATION", ParameterValueType.STRING);
    assertThatThrownBy(
            () ->
                paramAdminService.updateParameter(
                    SystemParameterKey.RPE_QUANTILE_METHOD,
                    new UpdateSystemParameterRequest("MEDIAN_OF_MEDIANS", 0),
                    1L))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE);

    // 5. All 4 confidence weights = 0 rejected
    stubParam(SystemParameterKey.RPE_CONF_WEIGHT_SAMPLE, "0", ParameterValueType.DECIMAL);
    stubParam(SystemParameterKey.RPE_CONF_WEIGHT_MATCH, "0", ParameterValueType.DECIMAL);
    stubParam(SystemParameterKey.RPE_CONF_WEIGHT_CONDITION, "0", ParameterValueType.DECIMAL);
    stubParam(SystemParameterKey.RPE_CONF_WEIGHT_RECENCY, "0.15", ParameterValueType.DECIMAL);
    assertThatThrownBy(
            () ->
                paramAdminService.updateParameter(
                    SystemParameterKey.RPE_CONF_WEIGHT_RECENCY,
                    new UpdateSystemParameterRequest("0", 0),
                    1L))
        .isInstanceOf(BusinessException.class)
        .hasFieldOrPropertyWithValue("errorCode", ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE);
  }

  private void stubParam(SystemParameterKey key, String val, ParameterValueType type) {
    SystemParameter p = new SystemParameter();
    ReflectionTestUtils.setField(p, "id", (long) key.ordinal() + 1);
    p.setKey(key);
    p.setValue(val);
    p.setValueType(type);
    p.setVersion(0);
    lenient().when(systemParameterRepository.findByKey(key)).thenReturn(Optional.of(p));
  }

  private static ConsignmentListing activeListing(Long id, Long itemId, Long labId, long priceVnd) {
    ConsignmentListing l = new ConsignmentListing();
    ReflectionTestUtils.setField(l, "id", id);
    l.setConsignmentItemId(itemId);
    l.setFilmLabId(labId);
    l.setPriceVnd(priceVnd);
    l.setPickupAtLab(true);
    l.setStatus(ConsignmentListingStatus.ON_SALE);
    l.setExpiresAt(NOW.plus(Duration.ofDays(30)));
    return l;
  }

  private static ConsignmentItem itemWithSeller(Long itemId, Long labId, Long sellerId) {
    ConsignmentBooking b = new ConsignmentBooking();
    b.setFilmLabId(labId);
    b.setSellerAccountId(sellerId);
    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", itemId);
    item.setBooking(b);
    item.setItemType(ConsignmentItemType.CAMERA_BODY);
    item.setItemName("Canon AE-1 Program");
    return item;
  }
}
