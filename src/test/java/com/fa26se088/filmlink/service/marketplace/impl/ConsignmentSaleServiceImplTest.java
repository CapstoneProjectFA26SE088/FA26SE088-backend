package com.fa26se088.filmlink.service.marketplace.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.dto.marketplace.request.CancelConsignmentRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CreateConsignmentPurchaseRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RecordConsignmentHandoverRequest;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentSaleResponse;
import com.fa26se088.filmlink.dto.payment.CompletedSaleCommission;
import com.fa26se088.filmlink.dto.payment.response.PaymentLink;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentBooking;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentHandover;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentLabSettings;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentListing;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentPriceAgreement;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentSale;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentClosingReason;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentHandoverMethod;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentListingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentPaymentMethod;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleCancellationReason;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.marketplace.ConsignmentMapper;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentHandoverPhotoRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentHandoverRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentLabSettingsRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentListingRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentPriceAgreementRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentSaleRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.payment.CommissionService;
import com.fa26se088.filmlink.service.payment.PaymentService;
import com.fa26se088.filmlink.service.payment.PayoutService;
import com.fa26se088.filmlink.service.payment.event.PaymentSucceededEvent;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class ConsignmentSaleServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-11-28T06:00:00Z");
  private static final long LAB_ID = 10L;
  private static final long OWNER_ID = 20L;
  private static final long SELLER_ID = 30L;
  private static final long BUYER_ID = 40L;

  @Mock private ConsignmentListingRepository listingRepository;
  @Mock private ConsignmentItemRepository itemRepository;
  @Mock private ConsignmentPriceAgreementRepository priceAgreementRepository;
  @Mock private ConsignmentLabSettingsRepository settingsRepository;
  @Mock private ConsignmentSaleRepository saleRepository;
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
  @Mock private NamedParameterJdbcTemplate jdbcTemplate;

  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

  private ConsignmentSaleServiceImpl service;
  private AuthenticatedAccount ownerAuth;
  private AuthenticatedAccount buyerAuth;

  @BeforeEach
  void setUp() {
    service =
        new ConsignmentSaleServiceImpl(
            listingRepository,
            itemRepository,
            priceAgreementRepository,
            settingsRepository,
            saleRepository,
            null,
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
            jdbcTemplate,
            null);
    ownerAuth = new AuthenticatedAccount(OWNER_ID, "owner@test.com", UserAccountRole.FILM_LAB_OWNER);
    buyerAuth = new AuthenticatedAccount(BUYER_ID, "buyer@test.com", UserAccountRole.PHOTOGRAPHER);
  }

  @Test
  @DisplayName("TC-SM16-01 UC62 buyer orders ONLINE -> listing LOCKED, sale AWAITING_PAYMENT")
  void tcSm1601_createPurchase_locksListingAndReturnsAwaitingPayment() {
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.ON_SALE);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);
    ConsignmentLabSettings settings = new ConsignmentLabSettings();
    settings.setFilmLabId(LAB_ID);
    settings.setConsignmentFeeRate(new BigDecimal("10.00"));

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(eq(BUYER_ID), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(settingsRepository.findById(LAB_ID)).thenReturn(Optional.of(settings));
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("5.00"));
    when(saleRepository.save(any(ConsignmentSale.class)))
        .thenAnswer(
            i -> {
              ConsignmentSale s = i.getArgument(0);
              ReflectionTestUtils.setField(s, "id", 600L);
              return s;
            });
    when(paymentService.createSalePayment(600L, BUYER_ID, 3_000_000L, "127.0.0.1"))
        .thenReturn(
            new PaymentLink(
                900L, "TXN_SALE_600", "https://sandbox.vnpayment.vn/pay", NOW.plusSeconds(900)));

    ConsignmentSaleResponse res =
        service.createPurchase(
            500L,
            new CreateConsignmentPurchaseRequest(
                UUID.randomUUID(),
                ConsignmentPaymentMethod.ONLINE,
                ConsignmentHandoverMethod.PICKUP_AT_LAB),
            "127.0.0.1",
            buyerAuth);

    assertThat(res.status()).isEqualTo(ConsignmentSaleStatus.AWAITING_PAYMENT);
    assertThat(res.listingStatus()).isEqualTo(ConsignmentListingStatus.LOCKED);
    assertThat(res.consignmentFeeVnd()).isEqualTo(300_000L);
    assertThat(res.commissionVnd()).isEqualTo(150_000L);
    assertThat(res.sellerPayoutVnd()).isEqualTo(2_550_000L);
    assertThat(res.paymentLink()).isNotNull();
  }

  @Test
  @DisplayName("TC-SM16-03 UC30 IPN success -> sale AWAITING_HANDOVER")
  void tcSm1603_onPaymentSucceeded_transitionsSaleToAwaitingHandover() {
    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.AWAITING_PAYMENT);
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.LOCKED);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);

    when(saleRepository.findByIdForUpdate(600L)).thenReturn(Optional.of(sale));
    when(saleRepository.save(any(ConsignmentSale.class))).thenAnswer(i -> i.getArgument(0));
    when(listingRepository.findById(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));

    service.onPaymentSucceeded(
        new PaymentSucceededEvent(
            900L, PaymentPurpose.SALE_PAYMENT, null, 600L, 3_000_000L, NOW));

    assertThat(sale.getStatus()).isEqualTo(ConsignmentSaleStatus.AWAITING_HANDOVER);
  }

  @Test
  @DisplayName(
      "TC-F22-01, TC-SM16-05, TC-SM13-11 handover with 2 photos -> sale COMPLETED, item SOLD, split 300k/150k/2.55M & seller payout after return window")
  void tcF2201_recordHandoverAndSellerPayout() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.AWAITING_HANDOVER);
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.LOCKED);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);

    when(saleRepository.findByIdForUpdate(600L)).thenReturn(Optional.of(sale));
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(handoverRepository.save(any(ConsignmentHandover.class)))
        .thenAnswer(
            i -> {
              ConsignmentHandover h = i.getArgument(0);
              ReflectionTestUtils.setField(h, "id", 700L);
              return h;
            });
    when(handoverPhotoRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));
    when(saleRepository.save(any(ConsignmentSale.class))).thenAnswer(i -> i.getArgument(0));
    when(storageClient.upload(eq(StoragePurpose.CONSIGNMENT_PHOTO), anyString(), any(), anyLong()))
        .thenReturn("consignment-photo/2026/11/h.jpg");
    when(storageClient.signedUrl(anyString()))
        .thenReturn(URI.create("http://localhost:8080/files/h.jpg"));

    ConsignmentSaleResponse res =
        service.recordHandover(
            600L,
            null,
            List.of(
                new MockMultipartFile("photos", "h1.jpg", "image/jpeg", new byte[] {1, 2}),
                new MockMultipartFile("photos", "h2.jpg", "image/jpeg", new byte[] {3, 4})),
            ownerAuth);

    assertThat(res.status()).isEqualTo(ConsignmentSaleStatus.COMPLETED);
    assertThat(res.listingStatus()).isEqualTo(ConsignmentListingStatus.SOLD);
    assertThat(res.itemStatus()).isEqualTo(ConsignmentItemStatus.SOLD);
    assertThat(res.consignmentFeeVnd()).isEqualTo(300_000L);
    assertThat(res.commissionVnd()).isEqualTo(150_000L);
    assertThat(res.sellerPayoutVnd()).isEqualTo(2_550_000L);
    assertThat(res.handover().photos()).hasSize(2);

    ArgumentCaptor<CompletedSaleCommission> commCaptor =
        ArgumentCaptor.forClass(CompletedSaleCommission.class);
    verify(commissionService).recordForCompletedSale(commCaptor.capture());
    assertThat(commCaptor.getValue().commissionVnd()).isEqualTo(150_000L);

    // Sau hạn đổi trả: job sinh seller payout PENDING 2,550,000 VND và lab fee payout 300,000 VND
    when(saleRepository.findByStatusAndReturnWindowEndsAtLessThanEqualOrderByIdAsc(
            ConsignmentSaleStatus.COMPLETED, NOW))
        .thenReturn(List.of(sale));
    when(listingRepository.findById(500L)).thenReturn(Optional.of(listing));
    when(payoutService.createSellerPayoutIfAbsent(SELLER_ID, 600L, 2_550_000L)).thenReturn(true);
    when(payoutService.createLabConsignmentFeePayoutIfAbsent(LAB_ID, 600L, 300_000L))
        .thenReturn(true);

    assertThat(service.generateDueSellerPayouts()).isEqualTo(1);
    verify(payoutService).createLabConsignmentFeePayoutIfAbsent(LAB_ID, 600L, 300_000L);
  }

  @Test
  @DisplayName("TC-F22-03 người mua thứ hai mua tin đã LOCKED -> 409 CONSIGNMENT_LISTING_UNAVAILABLE")
  void tcF2203_secondBuyerOnLockedListing_conflict() {
    ConsignmentListing locked = sampleListing(ConsignmentListingStatus.LOCKED);
    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(eq(BUYER_ID), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(locked));

    assertThatThrownBy(
            () ->
                service.createPurchase(
                    500L,
                    new CreateConsignmentPurchaseRequest(
                        UUID.randomUUID(),
                        ConsignmentPaymentMethod.ONLINE,
                        ConsignmentHandoverMethod.PICKUP_AT_LAB),
                    "127.0.0.1",
                    buyerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex ->
                assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.CONSIGNMENT_LISTING_UNAVAILABLE));
  }

  // -------------------------------------------------------------------------
  // Additional Unit Test Matrix Cases (Func13, Func14, Func15)
  // -------------------------------------------------------------------------

  @Test
  @DisplayName("Func13-UTCID02 createPurchase PAY_AT_LAB skips payment link and sets AWAITING_HANDOVER")
  void createPurchase_payAtLab_setsAwaitingHandoverAndNotifies() {
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.ON_SALE);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);
    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(eq(BUYER_ID), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(settingsRepository.findById(LAB_ID)).thenReturn(Optional.empty());
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_FEE_RATE))
        .thenReturn(new BigDecimal("10.00"));
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("5.00"));
    when(saleRepository.save(any(ConsignmentSale.class)))
        .thenAnswer(
            i -> {
              ConsignmentSale s = i.getArgument(0);
              ReflectionTestUtils.setField(s, "id", 601L);
              return s;
            });
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));

    ConsignmentSaleResponse res =
        service.createPurchase(
            500L,
            new CreateConsignmentPurchaseRequest(
                UUID.randomUUID(),
                ConsignmentPaymentMethod.PAY_AT_LAB,
                ConsignmentHandoverMethod.PICKUP_AT_LAB),
            "127.0.0.1",
            buyerAuth);

    assertThat(res.status()).isEqualTo(ConsignmentSaleStatus.AWAITING_HANDOVER);
    assertThat(res.paymentLink()).isNull();
    assertThat(res.sellerPayoutVnd()).isEqualTo(2_550_000L);
    verify(paymentService, never()).createSalePayment(anyLong(), anyLong(), anyLong(), anyString());
  }

  @Test
  @DisplayName("Func13-UTCID03 createPurchase idempotent replay by idempotencyKey returns existing sale")
  void createPurchase_idempotentKey_returnsExistingSale() {
    UUID key = UUID.randomUUID();
    ConsignmentSale existing = sampleSale(ConsignmentSaleStatus.AWAITING_HANDOVER);
    existing.setIdempotencyKey(key);
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.LOCKED);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(BUYER_ID, key))
        .thenReturn(Optional.of(existing));
    when(listingRepository.findById(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));

    ConsignmentSaleResponse res =
        service.createPurchase(
            500L,
            new CreateConsignmentPurchaseRequest(
                key, ConsignmentPaymentMethod.PAY_AT_LAB, ConsignmentHandoverMethod.PICKUP_AT_LAB),
            "127.0.0.1",
            buyerAuth);

    assertThat(res.id()).isEqualTo(600L);
    verify(listingRepository, never()).findByIdForUpdate(anyLong());
  }

  @Test
  @DisplayName("Func13-UTCID04 createPurchase with custom lab consignmentFeeRate (12%) calculates 12/5/83 split")
  void createPurchase_customLabFeeRate_calculatesCustomSplit() {
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.ON_SALE);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);
    ConsignmentLabSettings customSettings = new ConsignmentLabSettings();
    customSettings.setFilmLabId(LAB_ID);
    customSettings.setConsignmentFeeRate(new BigDecimal("12.00"));

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(eq(BUYER_ID), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(settingsRepository.findById(LAB_ID)).thenReturn(Optional.of(customSettings));
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("5.00"));
    when(saleRepository.save(any(ConsignmentSale.class)))
        .thenAnswer(
            i -> {
              ConsignmentSale s = i.getArgument(0);
              ReflectionTestUtils.setField(s, "id", 602L);
              return s;
            });
    when(paymentService.createSalePayment(eq(602L), eq(BUYER_ID), eq(3_000_000L), anyString()))
        .thenReturn(new PaymentLink(901L, "TXN901", "https://vnpay/901", NOW.plusSeconds(900)));

    ConsignmentSaleResponse res =
        service.createPurchase(
            500L,
            new CreateConsignmentPurchaseRequest(
                UUID.randomUUID(),
                ConsignmentPaymentMethod.ONLINE,
                ConsignmentHandoverMethod.PICKUP_AT_LAB),
            "127.0.0.1",
            buyerAuth);

    assertThat(res.consignmentFeeVnd()).isEqualTo(360_000L);
    assertThat(res.commissionVnd()).isEqualTo(150_000L);
    assertThat(res.sellerPayoutVnd()).isEqualTo(2_490_000L);
  }

  @Test
  @DisplayName("Func13-UTCID05 createPurchase boundary odd price rounds HALF_UP cleanly")
  void createPurchase_oddPrice_roundsHalfUp() {
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.ON_SALE);
    listing.setPriceVnd(1_000_005L);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(eq(BUYER_ID), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(settingsRepository.findById(LAB_ID)).thenReturn(Optional.empty());
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_FEE_RATE))
        .thenReturn(new BigDecimal("10.00"));
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("5.00"));
    when(saleRepository.save(any(ConsignmentSale.class)))
        .thenAnswer(
            i -> {
              ConsignmentSale s = i.getArgument(0);
              ReflectionTestUtils.setField(s, "id", 603L);
              return s;
            });
    when(paymentService.createSalePayment(eq(603L), eq(BUYER_ID), eq(1_000_005L), anyString()))
        .thenReturn(new PaymentLink(902L, "TXN902", "https://vnpay/902", NOW.plusSeconds(900)));

    ConsignmentSaleResponse res =
        service.createPurchase(
            500L,
            new CreateConsignmentPurchaseRequest(
                UUID.randomUUID(),
                ConsignmentPaymentMethod.ONLINE,
                ConsignmentHandoverMethod.PICKUP_AT_LAB),
            "127.0.0.1",
            buyerAuth);

    assertThat(res.consignmentFeeVnd()).isEqualTo(100_001L);
    assertThat(res.commissionVnd()).isEqualTo(50_000L);
    assertThat(res.sellerPayoutVnd()).isEqualTo(850_004L);
  }

  @Test
  @DisplayName("Func13-UTCID06 createPurchase boundary null CONSIGNMENT_COMMISSION_RATE defaults to 5%")
  void createPurchase_nullCommissionRateParam_defaultsTo5Percent() {
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.ON_SALE);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(eq(BUYER_ID), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(settingsRepository.findById(LAB_ID)).thenReturn(Optional.empty());
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_FEE_RATE))
        .thenReturn(new BigDecimal("10.00"));
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_COMMISSION_RATE))
        .thenReturn(null);
    when(saleRepository.save(any(ConsignmentSale.class)))
        .thenAnswer(
            i -> {
              ConsignmentSale s = i.getArgument(0);
              ReflectionTestUtils.setField(s, "id", 604L);
              return s;
            });
    when(paymentService.createSalePayment(eq(604L), eq(BUYER_ID), eq(3_000_000L), anyString()))
        .thenReturn(new PaymentLink(903L, "TXN903", "https://vnpay/903", NOW.plusSeconds(900)));

    ConsignmentSaleResponse res =
        service.createPurchase(
            500L,
            new CreateConsignmentPurchaseRequest(
                UUID.randomUUID(),
                ConsignmentPaymentMethod.ONLINE,
                ConsignmentHandoverMethod.PICKUP_AT_LAB),
            "127.0.0.1",
            buyerAuth);

    assertThat(res.commissionVnd()).isEqualTo(150_000L);
  }

  @Test
  @DisplayName("Func13-UTCID08 createPurchase PAY_AT_LAB + DELIVERY throws VALIDATION_ERROR")
  void createPurchase_payAtLabWithDelivery_rejected() {
    assertThatThrownBy(
            () ->
                service.createPurchase(
                    500L,
                    new CreateConsignmentPurchaseRequest(
                        UUID.randomUUID(),
                        ConsignmentPaymentMethod.PAY_AT_LAB,
                        ConsignmentHandoverMethod.DELIVERY),
                    "127.0.0.1",
                    buyerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("Func13-UTCID09 createPurchase ONLINE + DELIVERY (unsupported) throws VALIDATION_ERROR")
  void createPurchase_onlineWithDelivery_rejected() {
    assertThatThrownBy(
            () ->
                service.createPurchase(
                    500L,
                    new CreateConsignmentPurchaseRequest(
                        UUID.randomUUID(),
                        ConsignmentPaymentMethod.ONLINE,
                        ConsignmentHandoverMethod.DELIVERY),
                    "127.0.0.1",
                    buyerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("Func13-UTCID10 createPurchase listing not found throws CONSIGNMENT_LISTING_NOT_FOUND")
  void createPurchase_listingNotFound_rejected() {
    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(eq(BUYER_ID), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(999L)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                service.createPurchase(
                    999L,
                    new CreateConsignmentPurchaseRequest(
                        UUID.randomUUID(),
                        ConsignmentPaymentMethod.ONLINE,
                        ConsignmentHandoverMethod.PICKUP_AT_LAB),
                    "127.0.0.1",
                    buyerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND));
  }

  @Test
  @DisplayName("Func13-UTCID11 createPurchase listing pickupAtLab=false throws VALIDATION_ERROR")
  void createPurchase_pickupAtLabDisabled_rejected() {
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.ON_SALE);
    listing.setPickupAtLab(false);
    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(eq(BUYER_ID), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));

    assertThatThrownBy(
            () ->
                service.createPurchase(
                    500L,
                    new CreateConsignmentPurchaseRequest(
                        UUID.randomUUID(),
                        ConsignmentPaymentMethod.ONLINE,
                        ConsignmentHandoverMethod.PICKUP_AT_LAB),
                    "127.0.0.1",
                    buyerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("Func13-UTCID12 createPurchase seller self-purchase throws CONSIGNMENT_SELF_PURCHASE_FORBIDDEN")
  void createPurchase_selfPurchase_rejected() {
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.ON_SALE);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);
    AuthenticatedAccount sellerAsBuyer =
        new AuthenticatedAccount(SELLER_ID, "seller@test.com", UserAccountRole.PHOTOGRAPHER);

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(eq(SELLER_ID), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));

    assertThatThrownBy(
            () ->
                service.createPurchase(
                    500L,
                    new CreateConsignmentPurchaseRequest(
                        UUID.randomUUID(),
                        ConsignmentPaymentMethod.ONLINE,
                        ConsignmentHandoverMethod.PICKUP_AT_LAB),
                    "127.0.0.1",
                    sellerAsBuyer))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex ->
                assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.CONSIGNMENT_SELF_PURCHASE_FORBIDDEN));
  }

  @Test
  @DisplayName("Func13-UTCID13 createPurchase SOLD listing throws CONSIGNMENT_LISTING_UNAVAILABLE")
  void createPurchase_soldListing_rejected() {
    ConsignmentListing sold = sampleListing(ConsignmentListingStatus.SOLD);
    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(eq(BUYER_ID), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(sold));

    assertThatThrownBy(
            () ->
                service.createPurchase(
                    500L,
                    new CreateConsignmentPurchaseRequest(
                        UUID.randomUUID(),
                        ConsignmentPaymentMethod.ONLINE,
                        ConsignmentHandoverMethod.PICKUP_AT_LAB),
                    "127.0.0.1",
                    buyerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex ->
                assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.CONSIGNMENT_LISTING_UNAVAILABLE));
  }

  @Test
  @DisplayName("Func14-UTCID02 recordHandover PAY_AT_LAB records pay-at-lab collection and completes sale")
  void recordHandover_payAtLab_recordsCollectionAndCompletes() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.AWAITING_HANDOVER);
    sale.setPaymentMethod(ConsignmentPaymentMethod.PAY_AT_LAB);
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.LOCKED);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);

    when(saleRepository.findByIdForUpdate(600L)).thenReturn(Optional.of(sale));
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(handoverRepository.save(any(ConsignmentHandover.class)))
        .thenAnswer(
            i -> {
              ConsignmentHandover h = i.getArgument(0);
              ReflectionTestUtils.setField(h, "id", 701L);
              return h;
            });
    when(handoverPhotoRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));
    when(saleRepository.save(any(ConsignmentSale.class))).thenAnswer(i -> i.getArgument(0));
    when(storageClient.upload(any(), anyString(), any(), anyLong())).thenReturn("p/h.jpg");
    when(storageClient.signedUrl(anyString())).thenReturn(URI.create("http://localhost:8080/h.jpg"));

    ConsignmentSaleResponse res =
        service.recordHandover(
            600L,
            new RecordConsignmentHandoverRequest("CSL1234567890", "Thu tiền mặt tại quầy"),
            List.of(new MockMultipartFile("photos", "h1.jpg", "image/jpeg", new byte[] {1})),
            ownerAuth);

    assertThat(res.status()).isEqualTo(ConsignmentSaleStatus.COMPLETED);
    verify(paymentService)
        .recordSalePayAtLabCollection(600L, 3_000_000L, BUYER_ID, OWNER_ID);
  }

  @Test
  @DisplayName("Func14-UTCID03 recordHandover matching case-insensitive saleCode succeeds")
  void recordHandover_matchingLowercaseSaleCode_succeeds() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.AWAITING_HANDOVER);
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.LOCKED);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);

    when(saleRepository.findByIdForUpdate(600L)).thenReturn(Optional.of(sale));
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(handoverRepository.save(any(ConsignmentHandover.class)))
        .thenAnswer(
            i -> {
              ConsignmentHandover h = i.getArgument(0);
              ReflectionTestUtils.setField(h, "id", 702L);
              return h;
            });
    when(handoverPhotoRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));
    when(saleRepository.save(any(ConsignmentSale.class))).thenAnswer(i -> i.getArgument(0));
    when(storageClient.upload(any(), anyString(), any(), anyLong())).thenReturn("p/h.jpg");
    when(storageClient.signedUrl(anyString())).thenReturn(URI.create("http://localhost:8080/h.jpg"));

    ConsignmentSaleResponse res =
        service.recordHandover(
            600L,
            new RecordConsignmentHandoverRequest("  csl1234567890 ", null),
            List.of(new MockMultipartFile("photos", "h1.jpg", "image/jpeg", new byte[] {1})),
            ownerAuth);

    assertThat(res.status()).isEqualTo(ConsignmentSaleStatus.COMPLETED);
  }

  @Test
  @DisplayName("Func14-UTCID04 recordHandover boundary 10 photos (max) succeeds")
  void recordHandover_tenPhotosMaxBoundary_succeeds() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.AWAITING_HANDOVER);
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.LOCKED);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);

    when(saleRepository.findByIdForUpdate(600L)).thenReturn(Optional.of(sale));
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(handoverRepository.save(any(ConsignmentHandover.class)))
        .thenAnswer(
            i -> {
              ConsignmentHandover h = i.getArgument(0);
              ReflectionTestUtils.setField(h, "id", 703L);
              return h;
            });
    when(handoverPhotoRepository.saveAll(any())).thenAnswer(i -> i.getArgument(0));
    when(saleRepository.save(any(ConsignmentSale.class))).thenAnswer(i -> i.getArgument(0));
    when(storageClient.upload(any(), anyString(), any(), anyLong())).thenReturn("p/h.jpg");
    when(storageClient.signedUrl(anyString())).thenReturn(URI.create("http://localhost:8080/h.jpg"));

    List<org.springframework.web.multipart.MultipartFile> ten = new java.util.ArrayList<>();
    for (int i = 0; i < 10; i++) {
      ten.add(new MockMultipartFile("photos", i + ".jpg", "image/jpeg", new byte[] {1}));
    }

    ConsignmentSaleResponse res = service.recordHandover(600L, null, ten, ownerAuth);
    assertThat(res.handover().photos()).hasSize(10);
  }

  @Test
  @DisplayName("Func14-UTCID05 recordHandover boundary 0 photos throws VALIDATION_ERROR")
  void recordHandover_zeroPhotos_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    when(saleRepository.findByIdForUpdate(600L))
        .thenReturn(Optional.of(sampleSale(ConsignmentSaleStatus.AWAITING_HANDOVER)));

    assertThatThrownBy(() -> service.recordHandover(600L, null, List.of(), ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("Func14-UTCID06 recordHandover boundary 11 photos throws VALIDATION_ERROR")
  void recordHandover_elevenPhotos_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    when(saleRepository.findByIdForUpdate(600L))
        .thenReturn(Optional.of(sampleSale(ConsignmentSaleStatus.AWAITING_HANDOVER)));

    List<org.springframework.web.multipart.MultipartFile> eleven = new java.util.ArrayList<>();
    for (int i = 0; i < 11; i++) {
      eleven.add(new MockMultipartFile("photos", i + ".jpg", "image/jpeg", new byte[] {1}));
    }

    assertThatThrownBy(() -> service.recordHandover(600L, null, eleven, ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("Func14-UTCID07 recordHandover sale not found throws CONSIGNMENT_SALE_NOT_FOUND")
  void recordHandover_saleNotFound_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    when(saleRepository.findByIdForUpdate(999L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.recordHandover(999L, null, List.of(), ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_SALE_NOT_FOUND));
  }

  @Test
  @DisplayName("Func14-UTCID08 recordHandover sale belonging to another lab throws CONSIGNMENT_SALE_NOT_FOUND")
  void recordHandover_wrongLab_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", 999L);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    when(saleRepository.findByIdForUpdate(600L))
        .thenReturn(Optional.of(sampleSale(ConsignmentSaleStatus.AWAITING_HANDOVER)));

    assertThatThrownBy(() -> service.recordHandover(600L, null, List.of(), ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_SALE_NOT_FOUND));
  }

  @Test
  @DisplayName("Func14-UTCID09 recordHandover status AWAITING_PAYMENT throws CONSIGNMENT_STATUS_CONFLICT")
  void recordHandover_wrongStatus_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    when(saleRepository.findByIdForUpdate(600L))
        .thenReturn(Optional.of(sampleSale(ConsignmentSaleStatus.AWAITING_PAYMENT)));

    assertThatThrownBy(() -> service.recordHandover(600L, null, List.of(), ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_STATUS_CONFLICT));
  }

  @Test
  @DisplayName("Func14-UTCID10 recordHandover mismatched saleCode throws VALIDATION_ERROR")
  void recordHandover_mismatchedSaleCode_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    when(saleRepository.findByIdForUpdate(600L))
        .thenReturn(Optional.of(sampleSale(ConsignmentSaleStatus.AWAITING_HANDOVER)));

    assertThatThrownBy(
            () ->
                service.recordHandover(
                    600L,
                    new RecordConsignmentHandoverRequest("WRONG_CODE", null),
                    List.of(new MockMultipartFile("photos", "h1.jpg", "image/jpeg", new byte[] {1})),
                    ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("Func14-UTCID11 recordHandover missing listing throws CONSIGNMENT_LISTING_NOT_FOUND")
  void recordHandover_listingNotFound_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    when(saleRepository.findByIdForUpdate(600L))
        .thenReturn(Optional.of(sampleSale(ConsignmentSaleStatus.AWAITING_HANDOVER)));
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                service.recordHandover(
                    600L,
                    null,
                    List.of(new MockMultipartFile("photos", "h1.jpg", "image/jpeg", new byte[] {1})),
                    ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND));
  }

  @Test
  @DisplayName("Func14-UTCID12 recordHandover only empty MultipartFile throws VALIDATION_ERROR")
  void recordHandover_onlyEmptyPhoto_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    when(saleRepository.findByIdForUpdate(600L))
        .thenReturn(Optional.of(sampleSale(ConsignmentSaleStatus.AWAITING_HANDOVER)));

    assertThatThrownBy(
            () ->
                service.recordHandover(
                    600L,
                    null,
                    List.of(new MockMultipartFile("photos", "empty.jpg", "image/jpeg", new byte[0])),
                    ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("Func15-UTCID02 generateDueSellerPayouts PAY_AT_LAB creates seller payout only (skips lab fee payout)")
  void generateDueSellerPayouts_payAtLab_skipsLabFeePayout() {
    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.COMPLETED);
    sale.setPaymentMethod(ConsignmentPaymentMethod.PAY_AT_LAB);
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.SOLD);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.SOLD);

    when(saleRepository.findByStatusAndReturnWindowEndsAtLessThanEqualOrderByIdAsc(
            ConsignmentSaleStatus.COMPLETED, NOW))
        .thenReturn(List.of(sale));
    when(listingRepository.findById(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(payoutService.createSellerPayoutIfAbsent(SELLER_ID, 600L, 2_550_000L)).thenReturn(true);

    assertThat(service.generateDueSellerPayouts()).isEqualTo(1);
    verify(payoutService, never())
        .createLabConsignmentFeePayoutIfAbsent(anyLong(), anyLong(), anyLong());
  }

  @Test
  @DisplayName("Func15-UTCID03 generateDueSellerPayouts boundary empty dueSales returns 0")
  void generateDueSellerPayouts_noDueSales_returnsZero() {
    when(saleRepository.findByStatusAndReturnWindowEndsAtLessThanEqualOrderByIdAsc(
            ConsignmentSaleStatus.COMPLETED, NOW))
        .thenReturn(List.of());

    assertThat(service.generateDueSellerPayouts()).isZero();
    verify(payoutService, never()).createSellerPayoutIfAbsent(anyLong(), anyLong(), anyLong());
  }

  @Test
  @DisplayName("Func15-UTCID04 generateDueSellerPayouts boundary consignmentFeeVnd=0 skips lab fee payout")
  void generateDueSellerPayouts_zeroConsignmentFee_skipsLabFeePayout() {
    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.COMPLETED);
    sale.setConsignmentFeeVnd(0L);
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.SOLD);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.SOLD);

    when(saleRepository.findByStatusAndReturnWindowEndsAtLessThanEqualOrderByIdAsc(
            ConsignmentSaleStatus.COMPLETED, NOW))
        .thenReturn(List.of(sale));
    when(listingRepository.findById(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(payoutService.createSellerPayoutIfAbsent(SELLER_ID, 600L, 2_550_000L)).thenReturn(true);

    assertThat(service.generateDueSellerPayouts()).isEqualTo(1);
    verify(payoutService, never())
        .createLabConsignmentFeePayoutIfAbsent(anyLong(), anyLong(), anyLong());
  }

  @Test
  @DisplayName("Func15-UTCID05 generateDueSellerPayouts idempotent duplicate returns 0")
  void generateDueSellerPayouts_alreadyPaid_returnsZero() {
    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.COMPLETED);
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.SOLD);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.SOLD);

    when(saleRepository.findByStatusAndReturnWindowEndsAtLessThanEqualOrderByIdAsc(
            ConsignmentSaleStatus.COMPLETED, NOW))
        .thenReturn(List.of(sale));
    when(listingRepository.findById(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(payoutService.createSellerPayoutIfAbsent(SELLER_ID, 600L, 2_550_000L)).thenReturn(false);

    assertThat(service.generateDueSellerPayouts()).isZero();
  }

  @Test
  @DisplayName("Func15-UTCID06 generateDueSellerPayouts missing listing skips sale gracefully")
  void generateDueSellerPayouts_missingListing_skipsGracefully() {
    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.COMPLETED);
    when(saleRepository.findByStatusAndReturnWindowEndsAtLessThanEqualOrderByIdAsc(
            ConsignmentSaleStatus.COMPLETED, NOW))
        .thenReturn(List.of(sale));
    when(listingRepository.findById(500L)).thenReturn(Optional.empty());

    assertThat(service.generateDueSellerPayouts()).isZero();
    verify(payoutService, never()).createSellerPayoutIfAbsent(anyLong(), anyLong(), anyLong());
  }

  @Test
  @DisplayName("Func15-UTCID07 generateDueSellerPayouts missing item skips sale gracefully")
  void generateDueSellerPayouts_missingItem_skipsGracefully() {
    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.COMPLETED);
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.SOLD);
    when(saleRepository.findByStatusAndReturnWindowEndsAtLessThanEqualOrderByIdAsc(
            ConsignmentSaleStatus.COMPLETED, NOW))
        .thenReturn(List.of(sale));
    when(listingRepository.findById(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.empty());

    assertThat(service.generateDueSellerPayouts()).isZero();
    verify(payoutService, never()).createSellerPayoutIfAbsent(anyLong(), anyLong(), anyLong());
  }

  @Test
  @DisplayName("TC-FIN-01 createPurchase conserves exact 1-VND split for 1,000,010 VND (10% / 5%)")
  void tcFin01_createPurchase_exactOneVndConservation_tenAndFivePercent() {
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.ON_SALE);
    listing.setPriceVnd(1_000_010L);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);
    item.setAgreedPriceVnd(1_000_010L);

    ConsignmentLabSettings settings = new ConsignmentLabSettings();
    settings.setFilmLabId(LAB_ID);
    settings.setConsignmentFeeRate(new BigDecimal("10.00"));

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(anyLong(), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(settingsRepository.findById(LAB_ID)).thenReturn(Optional.of(settings));
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("5.00"));
    when(saleRepository.save(any(ConsignmentSale.class)))
        .thenAnswer(
            inv -> {
              ConsignmentSale s = inv.getArgument(0);
              ReflectionTestUtils.setField(s, "id", 701L);
              return s;
            });
    when(paymentService.createSalePayment(anyLong(), anyLong(), anyLong(), anyString()))
        .thenReturn(
            new PaymentLink(
                901L,
                "PAY-901",
                "https://pay.test/901",
                NOW.plusSeconds(900)));

    CreateConsignmentPurchaseRequest req =
        new CreateConsignmentPurchaseRequest(
            UUID.randomUUID(),
            ConsignmentPaymentMethod.ONLINE,
            ConsignmentHandoverMethod.PICKUP_AT_LAB);

    ConsignmentSaleResponse res = service.createPurchase(500L, req, "127.0.0.1", buyerAuth);

    assertThat(res.consignmentFeeVnd()).isEqualTo(100_001L);
    assertThat(res.commissionVnd()).isEqualTo(50_001L);
    assertThat(res.sellerPayoutVnd()).isEqualTo(850_008L);
    assertThat(res.consignmentFeeVnd() + res.commissionVnd() + res.sellerPayoutVnd())
        .isEqualTo(1_000_010L);
  }

  @Test
  @DisplayName("TC-FIN-01 createPurchase conserves exact 1-VND split for 333,333 VND (12.5% / 5.5%)")
  void tcFin01_createPurchase_exactOneVndConservation_fractionalRates() {
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.ON_SALE);
    listing.setPriceVnd(333_333L);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);
    item.setAgreedPriceVnd(333_333L);

    ConsignmentLabSettings settings = new ConsignmentLabSettings();
    settings.setFilmLabId(LAB_ID);
    settings.setConsignmentFeeRate(new BigDecimal("12.50"));

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(anyLong(), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(settingsRepository.findById(LAB_ID)).thenReturn(Optional.of(settings));
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("5.50"));
    when(saleRepository.save(any(ConsignmentSale.class)))
        .thenAnswer(
            inv -> {
              ConsignmentSale s = inv.getArgument(0);
              ReflectionTestUtils.setField(s, "id", 702L);
              return s;
            });
    when(paymentService.createSalePayment(anyLong(), anyLong(), anyLong(), anyString()))
        .thenReturn(
            new PaymentLink(
                902L,
                "PAY-902",
                "https://pay.test/902",
                NOW.plusSeconds(900)));

    CreateConsignmentPurchaseRequest req =
        new CreateConsignmentPurchaseRequest(
            UUID.randomUUID(),
            ConsignmentPaymentMethod.ONLINE,
            ConsignmentHandoverMethod.PICKUP_AT_LAB);

    ConsignmentSaleResponse res = service.createPurchase(500L, req, "127.0.0.1", buyerAuth);

    assertThat(res.consignmentFeeVnd()).isEqualTo(41_667L);
    assertThat(res.commissionVnd()).isEqualTo(18_333L);
    assertThat(res.sellerPayoutVnd()).isEqualTo(273_333L);
    assertThat(res.consignmentFeeVnd() + res.commissionVnd() + res.sellerPayoutVnd())
        .isEqualTo(333_333L);
  }

  @Test
  @DisplayName("TC-FIN-01 createPurchase rejects feeRate + commRate >= 100% with BUSINESS_RULE_VIOLATION")
  void tcFin01_createPurchase_rateSumAtOrAbove100_throwsBusinessRuleViolation() {
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.ON_SALE);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);
    ConsignmentLabSettings settings = new ConsignmentLabSettings();
    settings.setFilmLabId(LAB_ID);
    settings.setConsignmentFeeRate(new BigDecimal("50.00"));

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(anyLong(), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(settingsRepository.findById(LAB_ID)).thenReturn(Optional.of(settings));
    when(systemParameterService.getDecimal(SystemParameterKey.CONSIGNMENT_COMMISSION_RATE))
        .thenReturn(new BigDecimal("50.00"));

    CreateConsignmentPurchaseRequest req =
        new CreateConsignmentPurchaseRequest(
            UUID.randomUUID(),
            ConsignmentPaymentMethod.ONLINE,
            ConsignmentHandoverMethod.PICKUP_AT_LAB);

    assertThatThrownBy(() -> service.createPurchase(500L, req, "127.0.0.1", buyerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION));
    verify(saleRepository, never()).save(any());
  }

  @Test
  @DisplayName("TC-BR50-01 markItemLostOrDamaged anchors compensation to latest price agreement")
  void tcBr5001_markItemLostOrDamaged_anchorsToLatestAgreement() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);
    item.setAgreedPriceVnd(2_800_000L);

    ConsignmentPriceAgreement latestAgreement = new ConsignmentPriceAgreement();
    latestAgreement.setConsignmentItemId(200L);
    latestAgreement.setVersionNumber((short) 2);
    latestAgreement.setAgreedPriceVnd(2_750_000L);

    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(priceAgreementRepository.findTopByConsignmentItemIdOrderByVersionNumberDesc(200L))
        .thenReturn(Optional.of(latestAgreement));
    when(itemRepository.save(any(ConsignmentItem.class))).thenAnswer(inv -> inv.getArgument(0));
    when(listingRepository.findByConsignmentItemId(200L)).thenReturn(Optional.empty());

    ConsignmentItemResponse response =
        service.markItemLostOrDamaged(
            200L, new CancelConsignmentRequest("Mất thiết bị tại kho Lab"), ownerAuth);

    assertThat(response.status()).isEqualTo(ConsignmentItemStatus.LOST_OR_DAMAGED);
    assertThat(response.compensationAmountVnd()).isEqualTo(2_750_000L);
  }

  @Test
  @DisplayName("TC-BR50-01 markItemLostOrDamaged falls back to agreedPriceVnd and handles pre-agreement null safely")
  void tcBr5001_markItemLostOrDamaged_fallbackAndPreAgreementNullSafe() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);
    when(itemRepository.save(any(ConsignmentItem.class))).thenAnswer(inv -> inv.getArgument(0));
    when(listingRepository.findByConsignmentItemId(200L)).thenReturn(Optional.empty());
    when(priceAgreementRepository.findTopByConsignmentItemIdOrderByVersionNumberDesc(200L))
        .thenReturn(Optional.empty());

    ConsignmentItem legacyItem = sampleItem(ConsignmentItemStatus.READY_TO_LIST);
    legacyItem.setAgreedPriceVnd(3_100_000L);
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(legacyItem));

    ConsignmentItemResponse legacyRes =
        service.markItemLostOrDamaged(200L, new CancelConsignmentRequest("Sự cố rơi vỡ"), ownerAuth);
    assertThat(legacyRes.compensationAmountVnd()).isEqualTo(3_100_000L);

    ConsignmentItem preAgreementItem = sampleItem(ConsignmentItemStatus.AWAITING_INSPECTION);
    preAgreementItem.setAgreedPriceVnd(null);
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(preAgreementItem));

    ConsignmentItemResponse preRes =
        service.markItemLostOrDamaged(
            200L, new CancelConsignmentRequest("Hư hỏng trước chốt giá"), ownerAuth);
    assertThat(preRes.status()).isEqualTo(ConsignmentItemStatus.LOST_OR_DAMAGED);
    assertThat(preRes.compensationAmountVnd()).isNull();
  }

  private static ConsignmentListing sampleListing(ConsignmentListingStatus status) {
    ConsignmentListing l = new ConsignmentListing();
    ReflectionTestUtils.setField(l, "id", 500L);
    l.setConsignmentItemId(200L);
    l.setFilmLabId(LAB_ID);
    l.setPriceVnd(3_000_000L);
    l.setPickupAtLab(true);
    l.setStatus(status);
    return l;
  }

  private static ConsignmentItem sampleItem(ConsignmentItemStatus status) {
    ConsignmentBooking booking = new ConsignmentBooking();
    ReflectionTestUtils.setField(booking, "id", 100L);
    booking.setFilmLabId(LAB_ID);
    booking.setSellerAccountId(SELLER_ID);

    ConsignmentItem item = new ConsignmentItem();
    ReflectionTestUtils.setField(item, "id", 200L);
    item.setBooking(booking);
    item.setItemType(ConsignmentItemType.CAMERA_BODY);
    item.setItemName("Nikon FM2 Chrome");
    item.setSellerDescription("Máy cơ hoạt động tốt, đo sáng chuẩn xác.");
    item.setAgreedPriceVnd(3_000_000L);
    item.setPriceAgreedAt(NOW);
    item.setStatus(status);
    return item;
  }

  private static ConsignmentSale sampleSale(ConsignmentSaleStatus status) {
    ConsignmentSale s = new ConsignmentSale();
    ReflectionTestUtils.setField(s, "id", 600L);
    s.setSaleCode("CSL1234567890");
    s.setConsignmentListingId(500L);
    s.setFilmLabId(LAB_ID);
    s.setBuyerAccountId(BUYER_ID);
    s.setPaymentMethod(ConsignmentPaymentMethod.ONLINE);
    s.setHandoverMethod(ConsignmentHandoverMethod.PICKUP_AT_LAB);
    s.setStatus(status);
    s.setItemPriceVnd(3_000_000L);
    s.setShippingFeeVnd(0L);
    s.setTotalVnd(3_000_000L);
    s.setConsignmentFeeRate(new BigDecimal("10.00"));
    s.setConsignmentFeeVnd(300_000L);
    s.setCommissionRate(new BigDecimal("5.00"));
    s.setCommissionVnd(150_000L);
    s.setSellerPayoutVnd(2_550_000L);
    return s;
  }

  @Test
  @DisplayName("Wave OTP-2 AUD-07: expireUnpaidSales cô lập lỗi từng bản ghi trong batch")
  void expireUnpaidSales_isolatesPerRecordFailures() {
    ConsignmentSale sale2 = sampleSale(ConsignmentSaleStatus.AWAITING_PAYMENT);
    ReflectionTestUtils.setField(sale2, "id", 602L);
    sale2.setPaymentDueAt(NOW.minusSeconds(60));
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.LOCKED);
    listing.setExpiresAt(NOW.plusSeconds(86400));

    when(saleRepository.findOverdueIds(ConsignmentSaleStatus.AWAITING_PAYMENT, NOW))
        .thenReturn(List.of(601L, 602L));
    when(saleRepository.findByIdForUpdate(601L)).thenThrow(new RuntimeException("Row locked"));
    when(saleRepository.findByIdForUpdate(602L)).thenReturn(Optional.of(sale2));
    when(saleRepository.save(sale2)).thenReturn(sale2);
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(jdbcTemplate.queryForList(anyString(), any(java.util.Map.class), eq(String.class)))
        .thenReturn(List.of("ACTIVE", "ACTIVE"));

    int expired = service.expireUnpaidSales();

    assertThat(expired).isEqualTo(1);
    assertThat(sale2.getStatus()).isEqualTo(ConsignmentSaleStatus.CANCELLED);
    assertThat(listing.getStatus()).isEqualTo(ConsignmentListingStatus.ON_SALE);
  }

  @Test
  @DisplayName("Wave OTP-2 AUD-07: nhả khoá khi tin quá hạn 60 ngày chuyển HIDDEN và item AWAITING_COLLECTION")
  void expireUnpaidSales_listingExpired60Days_setsHiddenAndAwaitingCollection() {
    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.AWAITING_PAYMENT);
    sale.setPaymentDueAt(NOW.minusSeconds(60));
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.LOCKED);
    listing.setExpiresAt(NOW.minusSeconds(10));
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.LISTED);

    when(saleRepository.findOverdueIds(ConsignmentSaleStatus.AWAITING_PAYMENT, NOW))
        .thenReturn(List.of(600L));
    when(saleRepository.findByIdForUpdate(600L)).thenReturn(Optional.of(sale));
    when(saleRepository.save(sale)).thenReturn(sale);
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));

    int expired = service.expireUnpaidSales();

    assertThat(expired).isEqualTo(1);
    assertThat(listing.getStatus()).isEqualTo(ConsignmentListingStatus.HIDDEN);
    assertThat(listing.getHiddenReason()).isEqualTo("Hết hạn ký gửi");
    assertThat(item.getStatus()).isEqualTo(ConsignmentItemStatus.AWAITING_COLLECTION);
    assertThat(item.getClosingReason()).isEqualTo(ConsignmentClosingReason.EXPIRED_NO_RESPONSE);
  }

  @Test
  @DisplayName("Wave OTP-2 AUD-07: nhả khoá khi người bán hoặc Lab bị LOCKED không mở lại ON_SALE")
  void expireUnpaidSales_sellerOrLabLocked_setsHiddenInsteadOfOnSale() {
    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.AWAITING_PAYMENT);
    sale.setPaymentDueAt(NOW.minusSeconds(60));
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.LOCKED);
    listing.setExpiresAt(NOW.plusSeconds(86400));

    when(saleRepository.findOverdueIds(ConsignmentSaleStatus.AWAITING_PAYMENT, NOW))
        .thenReturn(List.of(600L));
    when(saleRepository.findByIdForUpdate(600L)).thenReturn(Optional.of(sale));
    when(saleRepository.save(sale)).thenReturn(sale);
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(jdbcTemplate.queryForList(anyString(), any(java.util.Map.class), eq(String.class)))
        .thenReturn(List.of("ACTIVE", "LOCKED"));

    int expired = service.expireUnpaidSales();

    assertThat(expired).isEqualTo(1);
    assertThat(listing.getStatus()).isEqualTo(ConsignmentListingStatus.HIDDEN);
  }

  @Test
  @DisplayName("Wave OTP-2 AUD-07: nhả khoá không ghi đè tin đăng đã bị ẩn/gỡ (HIDDEN/REMOVED)")
  void expireUnpaidSales_listingAlreadyRemoved_doesNotRestoreOnSale() {
    ConsignmentSale sale = sampleSale(ConsignmentSaleStatus.AWAITING_PAYMENT);
    sale.setPaymentDueAt(NOW.minusSeconds(60));
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.REMOVED);

    when(saleRepository.findOverdueIds(ConsignmentSaleStatus.AWAITING_PAYMENT, NOW))
        .thenReturn(List.of(600L));
    when(saleRepository.findByIdForUpdate(600L)).thenReturn(Optional.of(sale));
    when(saleRepository.save(sale)).thenReturn(sale);
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));

    int expired = service.expireUnpaidSales();

    assertThat(expired).isEqualTo(1);
    assertThat(listing.getStatus()).isEqualTo(ConsignmentListingStatus.REMOVED);
    verify(listingRepository, never()).save(any());
  }

  @Test
  @DisplayName("Wave OTP-2 AUD-07: createPurchase từ chối tin đăng quá hạn ký gửi (409)")
  void createPurchase_expiredListing_throwsConflict() {
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.ON_SALE);
    listing.setExpiresAt(NOW.minusSeconds(1));
    CreateConsignmentPurchaseRequest req =
        new CreateConsignmentPurchaseRequest(
            UUID.randomUUID(),
            ConsignmentPaymentMethod.ONLINE,
            ConsignmentHandoverMethod.PICKUP_AT_LAB,
            null);

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(eq(BUYER_ID), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));

    assertThatThrownBy(() -> service.createPurchase(500L, req, "127.0.0.1", buyerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_LISTING_UNAVAILABLE));
  }

  @Test
  @DisplayName("Wave OTP-2 AUD-07: chống giữ hàng chặn lần đặt mua thứ 3 sau 2 lần hết hạn trong 24h (429)")
  void createPurchase_antiHoardingBlocksThirdAttemptAfterTwoExpiredLocksIn24h() {
    ConsignmentListing listing = sampleListing(ConsignmentListingStatus.ON_SALE);
    listing.setExpiresAt(NOW.plusSeconds(86400));
    CreateConsignmentPurchaseRequest req =
        new CreateConsignmentPurchaseRequest(
            UUID.randomUUID(),
            ConsignmentPaymentMethod.ONLINE,
            ConsignmentHandoverMethod.PICKUP_AT_LAB,
            null);

    when(saleRepository.findByBuyerAccountIdAndIdempotencyKey(eq(BUYER_ID), any()))
        .thenReturn(Optional.empty());
    when(listingRepository.findByIdForUpdate(500L)).thenReturn(Optional.of(listing));
    when(saleRepository
            .countByBuyerAccountIdAndConsignmentListingIdAndStatusAndCancellationReasonAndCancelledAtAfter(
                eq(BUYER_ID),
                eq(500L),
                eq(ConsignmentSaleStatus.CANCELLED),
                eq(ConsignmentSaleCancellationReason.PAYMENT_EXPIRED),
                any(Instant.class)))
        .thenReturn(2L);

    assertThatThrownBy(() -> service.createPurchase(500L, req, "127.0.0.1", buyerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.RATE_LIMIT_EXCEEDED));
    verify(saleRepository, never()).save(any());
  }
}
