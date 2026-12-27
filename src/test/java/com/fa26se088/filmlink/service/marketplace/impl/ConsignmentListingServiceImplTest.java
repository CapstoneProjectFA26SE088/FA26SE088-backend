package com.fa26se088.filmlink.service.marketplace.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.lab.response.FilmLabBriefResponse;
import com.fa26se088.filmlink.dto.lab.response.OrderingFilmLabResponse;
import com.fa26se088.filmlink.dto.marketplace.request.CounterPriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CreatePriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.PublishConsignmentListingRequest;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentListingDetailResponse;
import com.fa26se088.filmlink.dto.marketplace.response.PriceOfferResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.marketplace.ConditionReport;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentBooking;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentListing;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentPriceAgreement;
import com.fa26se088.filmlink.entity.marketplace.PriceOffer;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionConclusion;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionGrade;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemType;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentListingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferParty;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferPurpose;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.marketplace.ConsignmentMapper;
import com.fa26se088.filmlink.repository.marketplace.ConditionReportCheckRepository;
import com.fa26se088.filmlink.repository.marketplace.ConditionReportRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemPhotoRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentListingRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentPriceAgreementRepository;
import com.fa26se088.filmlink.repository.marketplace.PriceOfferRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import java.time.Clock;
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

@ExtendWith(MockitoExtension.class)
class ConsignmentListingServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-11-28T04:00:00Z");
  private static final long LAB_ID = 10L;
  private static final long OWNER_ID = 20L;
  private static final long SELLER_ID = 30L;

  @Mock private ConsignmentItemRepository itemRepository;
  @Mock private ConditionReportRepository reportRepository;
  @Mock private ConditionReportCheckRepository reportCheckRepository;
  @Mock private ConsignmentItemPhotoRepository itemPhotoRepository;
  @Mock private PriceOfferRepository priceOfferRepository;
  @Mock private ConsignmentPriceAgreementRepository priceAgreementRepository;
  @Mock private ConsignmentListingRepository listingRepository;
  @Mock private FilmLabService filmLabService;
  @Mock private LabAccessService labAccessService;
  @Mock private SystemParameterService systemParameterService;
  @Mock private StorageClient storageClient;
  @Mock private AuditLogService auditLogService;
  @Mock private ApplicationEventPublisher eventPublisher;

  private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

  private ConsignmentListingServiceImpl service;
  private AuthenticatedAccount ownerAuth;
  private AuthenticatedAccount sellerAuth;

  @BeforeEach
  void setUp() {
    service =
        new ConsignmentListingServiceImpl(
            itemRepository,
            reportRepository,
            reportCheckRepository,
            itemPhotoRepository,
            priceOfferRepository,
            priceAgreementRepository,
            listingRepository,
            new ConsignmentMapper(storageClient),
            filmLabService,
            labAccessService,
            systemParameterService,
            auditLogService,
            eventPublisher,
            null,
            clock);
    ownerAuth = new AuthenticatedAccount(OWNER_ID, "owner@test.com", UserAccountRole.FILM_LAB_OWNER);
    sellerAuth = new AuthenticatedAccount(SELLER_ID, "seller@test.com", UserAccountRole.PHOTOGRAPHER);
  }

  @Test
  @DisplayName(
      "TC-SM13-04 UC46 report ACCEPTED, initial price offered -> item AWAITING_SELLER_CONFIRMATION")
  void tcSm1304_createInitialOffer_transitionsItemToAwaitingSellerConfirmation() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentItem item = sampleItem(ConsignmentItemStatus.AWAITING_INSPECTION);
    ConditionReport report = new ConditionReport();
    ReflectionTestUtils.setField(report, "id", 300L);
    report.setConsignmentItemId(200L);
    report.setOverallGrade(ConditionGrade.B);
    report.setConclusion(ConditionConclusion.ACCEPTED);

    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(reportRepository.findByConsignmentItemId(200L)).thenReturn(Optional.of(report));
    when(priceOfferRepository.save(any(PriceOffer.class)))
        .thenAnswer(
            i -> {
              PriceOffer o = i.getArgument(0);
              ReflectionTestUtils.setField(o, "id", 400L);
              return o;
            });
    when(itemRepository.save(any(ConsignmentItem.class))).thenAnswer(i -> i.getArgument(0));

    PriceOfferResponse res =
        service.createInitialOffer(
            200L,
            new CreatePriceOfferRequest(
                3_000_000L, "Máy hạng B ngoại hình tốt, tốc màn trập và đo sáng chuẩn xác."),
            ownerAuth);

    assertThat(res.status()).isEqualTo(PriceOfferStatus.PENDING);
    assertThat(res.priceVnd()).isEqualTo(3_000_000L);
    assertThat(res.itemStatus()).isEqualTo(ConsignmentItemStatus.AWAITING_SELLER_CONFIRMATION);
  }

  @Test
  @DisplayName("TC-SM13-07 UC47 seller accepts the price -> item READY_TO_LIST")
  void tcSm1307_acceptOffer_transitionsItemToReadyToList() {
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.AWAITING_SELLER_CONFIRMATION);
    PriceOffer offer = new PriceOffer();
    ReflectionTestUtils.setField(offer, "id", 400L);
    offer.setConsignmentItemId(200L);
    offer.setPurpose(PriceOfferPurpose.INITIAL);
    offer.setRoundNumber((short) 1);
    offer.setOfferedByParty(PriceOfferParty.LAB);
    offer.setPriceVnd(3_000_000L);
    offer.setStatus(PriceOfferStatus.PENDING);

    when(priceOfferRepository.findById(400L)).thenReturn(Optional.of(offer));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(priceOfferRepository.save(any(PriceOffer.class))).thenAnswer(i -> i.getArgument(0));
    when(itemRepository.save(any(ConsignmentItem.class))).thenAnswer(i -> i.getArgument(0));
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));

    PriceOfferResponse res = service.acceptOffer(400L, sellerAuth);

    assertThat(res.status()).isEqualTo(PriceOfferStatus.ACCEPTED);
    assertThat(res.respondedAt()).isEqualTo(NOW);
    assertThat(res.itemStatus()).isEqualTo(ConsignmentItemStatus.READY_TO_LIST);
    assertThat(res.agreedPriceVnd()).isEqualTo(3_000_000L);
  }

  @Test
  @DisplayName(
      "TC-F21-01 & TC-SM13-10 lab offers 3,000,000 -> seller accepts -> lab publishes listing -> item LISTED, listing ON_SALE")
  void tcF2101_publishListing_transitionsItemToListedAndOnSale() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentItem item = sampleItem(ConsignmentItemStatus.READY_TO_LIST);
    item.setAgreedPriceVnd(3_000_000L);
    item.setPriceAgreedAt(NOW);

    ConditionReport report = new ConditionReport();
    ReflectionTestUtils.setField(report, "id", 300L);
    report.setConsignmentItemId(200L);
    report.setOverallGrade(ConditionGrade.B);
    report.setConclusion(ConditionConclusion.ACCEPTED);

    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(listingRepository.findByConsignmentItemId(200L)).thenReturn(Optional.empty());
    when(reportRepository.findByConsignmentItemId(200L)).thenReturn(Optional.of(report));
    when(reportCheckRepository.findByIdConditionReportId(300L)).thenReturn(List.of());
    when(itemPhotoRepository.findByConsignmentItemIdAndSourceOrderByDisplayOrderAsc(any(), any()))
        .thenReturn(List.of());
    when(filmLabService.getLabBriefs(List.of(LAB_ID)))
        .thenReturn(
            List.of(new FilmLabBriefResponse(LAB_ID, "Lab B", "12 Nguyễn Huệ", "Q1", "TP.HCM")));
    when(listingRepository.save(any(ConsignmentListing.class)))
        .thenAnswer(
            i -> {
              ConsignmentListing l = i.getArgument(0);
              ReflectionTestUtils.setField(l, "id", 500L);
              return l;
            });
    when(itemRepository.save(any(ConsignmentItem.class))).thenAnswer(i -> i.getArgument(0));

    ConsignmentListingDetailResponse res =
        service.publishListing(
            200L,
            new PublishConsignmentListingRequest(
                "Nikon FM2 Chrome Body đã kiểm định hạng B",
                "Thân máy Nikon FM2 cơ hoàn toàn, đã kiểm định đầy đủ tốc màn trập, đo sáng và đệm sáng tại Film Lab B.",
                true,
                false),
            ownerAuth);

    assertThat(res.status()).isEqualTo(ConsignmentListingStatus.ON_SALE);
    assertThat(res.itemStatus()).isEqualTo(ConsignmentItemStatus.LISTED);
    assertThat(res.priceVnd()).isEqualTo(3_000_000L);
    assertThat(res.conditionReport().overallGrade()).isEqualTo(ConditionGrade.B);
  }

  @Test
  @DisplayName("TC-F21-03 đăng tin khi chưa chốt giá bị từ chối CONSIGNMENT_STATUS_CONFLICT")
  void tcF2103_publishWithoutAgreedPrice_rejected() {
    FilmLab lab = new FilmLab();
    ReflectionTestUtils.setField(lab, "id", LAB_ID);
    when(labAccessService.requireOwnedLab(OWNER_ID)).thenReturn(lab);

    ConsignmentItem item = sampleItem(ConsignmentItemStatus.AWAITING_SELLER_CONFIRMATION);
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));

    assertThatThrownBy(
            () ->
                service.publishListing(
                    200L,
                    new PublishConsignmentListingRequest(
                        "Nikon FM2 Chrome Body",
                        "Mô tả chi tiết trên 50 ký tự để kiểm tra điều kiện chặn khi chưa chốt giá.",
                        true,
                        false),
                    ownerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_STATUS_CONFLICT));
  }

  // -------------------------------------------------------------------------
  // Additional Unit Test Matrix Cases (Func12: counterOfferBySeller)
  // -------------------------------------------------------------------------

  private PriceOffer pendingLabOffer(long id, short round, Instant dueAt) {
    PriceOffer offer = new PriceOffer();
    ReflectionTestUtils.setField(offer, "id", id);
    offer.setConsignmentItemId(200L);
    offer.setPurpose(PriceOfferPurpose.INITIAL);
    offer.setRoundNumber(round);
    offer.setOfferedByParty(PriceOfferParty.LAB);
    offer.setPriceVnd(3_000_000L);
    offer.setStatus(PriceOfferStatus.PENDING);
    offer.setResponseDueAt(dueAt);
    return offer;
  }

  @Test
  @DisplayName("Func12-UTCID01 counterOfferBySeller round 1 counters lab offer and sets item NEGOTIATING")
  void counterOfferBySeller_round1_createsSellerCounterAndSetsNegotiating() {
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.AWAITING_SELLER_CONFIRMATION);
    PriceOffer labOffer = pendingLabOffer(401L, (short) 1, NOW.plusSeconds(3600));

    when(priceOfferRepository.findById(401L)).thenReturn(Optional.of(labOffer));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(priceOfferRepository.existsByConsignmentItemIdAndPurposeAndRoundNumberAndOfferedByParty(
            200L, PriceOfferPurpose.INITIAL, (short) 1, PriceOfferParty.SELLER))
        .thenReturn(false);
    when(systemParameterService.getInteger(SystemParameterKey.PRICE_OFFER_MAX_ROUNDS)).thenReturn(3);
    when(systemParameterService.getInteger(SystemParameterKey.PRICE_OFFER_RESPONSE_HOURS))
        .thenReturn(72);
    when(priceOfferRepository.save(any(PriceOffer.class)))
        .thenAnswer(
            i -> {
              PriceOffer p = i.getArgument(0);
              if (p.getId() == null) {
                ReflectionTestUtils.setField(p, "id", 402L);
              }
              return p;
            });
    when(itemRepository.save(any(ConsignmentItem.class))).thenAnswer(i -> i.getArgument(0));
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));

    PriceOfferResponse res =
        service.counterOfferBySeller(
            401L, new CounterPriceOfferRequest(3_400_000L, "Máy còn rất mới, kèm dây đeo zin."), sellerAuth);

    assertThat(labOffer.getStatus()).isEqualTo(PriceOfferStatus.COUNTERED);
    assertThat(res.offeredByParty()).isEqualTo(PriceOfferParty.SELLER);
    assertThat(res.priceVnd()).isEqualTo(3_400_000L);
    assertThat(res.itemStatus()).isEqualTo(ConsignmentItemStatus.NEGOTIATING);
  }

  @Test
  @DisplayName("Func12-UTCID02 counterOfferBySeller boundary round 3 (== maxRounds) succeeds")
  void counterOfferBySeller_round3AtMaxBoundary_succeeds() {
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.NEGOTIATING);
    PriceOffer labOffer = pendingLabOffer(403L, (short) 3, NOW.plusSeconds(3600));

    when(priceOfferRepository.findById(403L)).thenReturn(Optional.of(labOffer));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(priceOfferRepository.existsByConsignmentItemIdAndPurposeAndRoundNumberAndOfferedByParty(
            200L, PriceOfferPurpose.INITIAL, (short) 3, PriceOfferParty.SELLER))
        .thenReturn(false);
    when(systemParameterService.getInteger(SystemParameterKey.PRICE_OFFER_MAX_ROUNDS)).thenReturn(3);
    when(systemParameterService.getInteger(SystemParameterKey.PRICE_OFFER_RESPONSE_HOURS))
        .thenReturn(72);
    when(priceOfferRepository.save(any(PriceOffer.class)))
        .thenAnswer(
            i -> {
              PriceOffer p = i.getArgument(0);
              if (p.getId() == null) {
                ReflectionTestUtils.setField(p, "id", 404L);
              }
              return p;
            });
    when(itemRepository.save(any(ConsignmentItem.class))).thenAnswer(i -> i.getArgument(0));
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));

    PriceOfferResponse res =
        service.counterOfferBySeller(
            403L, new CounterPriceOfferRequest(3_200_000L, "Giá chốt cuối cùng vòng 3."), sellerAuth);

    assertThat(res.roundNumber()).isEqualTo((short) 3);
    assertThat(res.status()).isEqualTo(PriceOfferStatus.PENDING);
  }

  @Test
  @DisplayName("Func12-UTCID03 counterOfferBySeller boundary round 4 (> maxRounds) throws CONSIGNMENT_OFFER_MAX_ROUNDS_EXCEEDED")
  void counterOfferBySeller_exceedsMaxRounds_rejected() {
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.NEGOTIATING);
    PriceOffer labOffer = pendingLabOffer(405L, (short) 4, NOW.plusSeconds(3600));

    when(priceOfferRepository.findById(405L)).thenReturn(Optional.of(labOffer));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(priceOfferRepository.existsByConsignmentItemIdAndPurposeAndRoundNumberAndOfferedByParty(
            200L, PriceOfferPurpose.INITIAL, (short) 4, PriceOfferParty.SELLER))
        .thenReturn(false);
    when(systemParameterService.getInteger(SystemParameterKey.PRICE_OFFER_MAX_ROUNDS)).thenReturn(3);

    assertThatThrownBy(
            () ->
                service.counterOfferBySeller(
                    405L, new CounterPriceOfferRequest(3_200_000L, "Thử vòng 4."), sellerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex ->
                assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.CONSIGNMENT_OFFER_MAX_ROUNDS_EXCEEDED));
  }

  @Test
  @DisplayName("Func12-UTCID04 counterOfferBySeller boundary expired offer (responseDueAt == now) throws CONSIGNMENT_OFFER_EXPIRED")
  void counterOfferBySeller_expiredAtExactNow_rejected() {
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.AWAITING_SELLER_CONFIRMATION);
    PriceOffer labOffer = pendingLabOffer(406L, (short) 1, NOW);

    when(priceOfferRepository.findById(406L)).thenReturn(Optional.of(labOffer));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(priceOfferRepository.existsByConsignmentItemIdAndPurposeAndRoundNumberAndOfferedByParty(
            200L, PriceOfferPurpose.INITIAL, (short) 1, PriceOfferParty.SELLER))
        .thenReturn(false);

    assertThatThrownBy(
            () ->
                service.counterOfferBySeller(
                    406L, new CounterPriceOfferRequest(3_200_000L, "Đã hết hạn."), sellerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_OFFER_EXPIRED));
  }

  @Test
  @DisplayName("Func12-UTCID05 counterOfferBySeller offer not found throws CONSIGNMENT_OFFER_NOT_FOUND")
  void counterOfferBySeller_offerNotFound_rejected() {
    when(priceOfferRepository.findById(999L)).thenReturn(Optional.empty());

    assertThatThrownBy(
            () ->
                service.counterOfferBySeller(
                    999L, new CounterPriceOfferRequest(3_200_000L, "Lý do hợp lệ."), sellerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_OFFER_NOT_FOUND));
  }

  @Test
  @DisplayName("Func12-UTCID06 counterOfferBySeller by non-owner seller throws CONSIGNMENT_OFFER_NOT_FOUND")
  void counterOfferBySeller_wrongSeller_rejected() {
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.AWAITING_SELLER_CONFIRMATION);
    PriceOffer labOffer = pendingLabOffer(407L, (short) 1, NOW.plusSeconds(3600));
    AuthenticatedAccount otherSeller =
        new AuthenticatedAccount(999L, "other@test.com", UserAccountRole.PHOTOGRAPHER);

    when(priceOfferRepository.findById(407L)).thenReturn(Optional.of(labOffer));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));

    assertThatThrownBy(
            () ->
                service.counterOfferBySeller(
                    407L, new CounterPriceOfferRequest(3_200_000L, "Lý do hợp lệ."), otherSeller))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_OFFER_NOT_FOUND));
  }

  @Test
  @DisplayName("Func12-UTCID07 counterOfferBySeller on SELLER-owned offer throws CONSIGNMENT_STATUS_CONFLICT")
  void counterOfferBySeller_wrongPartyOffer_rejected() {
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.NEGOTIATING);
    PriceOffer sellerOffer = pendingLabOffer(408L, (short) 1, NOW.plusSeconds(3600));
    sellerOffer.setOfferedByParty(PriceOfferParty.SELLER);

    when(priceOfferRepository.findById(408L)).thenReturn(Optional.of(sellerOffer));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));

    assertThatThrownBy(
            () ->
                service.counterOfferBySeller(
                    408L, new CounterPriceOfferRequest(3_200_000L, "Lý do hợp lệ."), sellerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_STATUS_CONFLICT));
  }

  @Test
  @DisplayName("Func12-UTCID08 counterOfferBySeller duplicate counter in same round throws CONSIGNMENT_STATUS_CONFLICT")
  void counterOfferBySeller_duplicateRoundCounter_rejected() {
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.NEGOTIATING);
    PriceOffer labOffer = pendingLabOffer(409L, (short) 1, NOW.plusSeconds(3600));

    when(priceOfferRepository.findById(409L)).thenReturn(Optional.of(labOffer));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(priceOfferRepository.existsByConsignmentItemIdAndPurposeAndRoundNumberAndOfferedByParty(
            200L, PriceOfferPurpose.INITIAL, (short) 1, PriceOfferParty.SELLER))
        .thenReturn(true);

    assertThatThrownBy(
            () ->
                service.counterOfferBySeller(
                    409L, new CounterPriceOfferRequest(3_200_000L, "Lý do hợp lệ."), sellerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.CONSIGNMENT_STATUS_CONFLICT));
  }

  @Test
  @DisplayName("Func12-UTCID09 counterOfferBySeller blank justification throws VALIDATION_ERROR")
  void counterOfferBySeller_blankJustification_rejected() {
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.AWAITING_SELLER_CONFIRMATION);
    PriceOffer labOffer = pendingLabOffer(410L, (short) 1, NOW.plusSeconds(3600));

    when(priceOfferRepository.findById(410L)).thenReturn(Optional.of(labOffer));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));

    assertThatThrownBy(
            () ->
                service.counterOfferBySeller(
                    410L, new CounterPriceOfferRequest(3_200_000L, "   "), sellerAuth))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
  }

  @Test
  @DisplayName("TC-AGR-01 acceptOffer appends v1 and acceptPriceReduction appends v2 without mutating v1")
  void tcAgr01_acceptOfferAndPriceReduction_appendsVersionedAgreements() {
    ConsignmentItem item = sampleItem(ConsignmentItemStatus.AWAITING_SELLER_CONFIRMATION);
    PriceOffer initialOffer = pendingLabOffer(451L, (short) 1, NOW.plusSeconds(3600));
    initialOffer.setOfferedByAccountId(OWNER_ID);
    initialOffer.setPriceVnd(3_000_000L);

    when(priceOfferRepository.findById(451L)).thenReturn(Optional.of(initialOffer));
    when(itemRepository.findByIdWithBooking(200L)).thenReturn(Optional.of(item));
    when(priceOfferRepository.save(any(PriceOffer.class))).thenAnswer(inv -> inv.getArgument(0));
    when(itemRepository.save(any(ConsignmentItem.class))).thenAnswer(inv -> inv.getArgument(0));
    when(priceAgreementRepository.findTopByConsignmentItemIdOrderByVersionNumberDesc(200L))
        .thenReturn(Optional.empty());
    when(priceAgreementRepository.save(any(ConsignmentPriceAgreement.class)))
        .thenAnswer(inv -> inv.getArgument(0));
    when(filmLabService.getLabForOrdering(LAB_ID))
        .thenReturn(new OrderingFilmLabResponse(LAB_ID, OWNER_ID, "Lab B", true));

    service.acceptOffer(451L, sellerAuth);

    ArgumentCaptor<ConsignmentPriceAgreement> v1Captor =
        ArgumentCaptor.forClass(ConsignmentPriceAgreement.class);
    org.mockito.Mockito.verify(priceAgreementRepository).save(v1Captor.capture());
    ConsignmentPriceAgreement v1 = v1Captor.getValue();
    assertThat(v1.getVersionNumber()).isEqualTo((short) 1);
    assertThat(v1.getAgreedPriceVnd()).isEqualTo(3_000_000L);
    assertThat(v1.getPriceOfferId()).isEqualTo(451L);
    assertThat(v1.getAgreedByLabAccountId()).isEqualTo(OWNER_ID);
    assertThat(v1.getAgreedBySellerAccountId()).isEqualTo(SELLER_ID);
    assertThat(item.getAgreedPriceVnd()).isEqualTo(3_000_000L);

    // Step 2: acceptPriceReduction appends v2 while preserving v1
    ConsignmentListing listing = new ConsignmentListing();
    ReflectionTestUtils.setField(listing, "id", 550L);
    listing.setConsignmentItemId(200L);
    listing.setFilmLabId(LAB_ID);
    listing.setPriceVnd(3_000_000L);
    listing.setStatus(ConsignmentListingStatus.ON_SALE);

    PriceOffer reductionOffer = pendingLabOffer(452L, (short) 1, NOW.plusSeconds(3600));
    reductionOffer.setPurpose(PriceOfferPurpose.PRICE_REDUCTION);
    reductionOffer.setOfferedByAccountId(OWNER_ID);
    reductionOffer.setPriceVnd(2_700_000L);

    when(listingRepository.findByIdForUpdate(550L)).thenReturn(Optional.of(listing));
    when(priceOfferRepository
            .findFirstByConsignmentItemIdAndPurposeAndOfferedByPartyAndStatusOrderByCreatedAtDesc(
                200L,
                PriceOfferPurpose.PRICE_REDUCTION,
                PriceOfferParty.LAB,
                PriceOfferStatus.PENDING))
        .thenReturn(Optional.of(reductionOffer));
    when(priceAgreementRepository.findTopByConsignmentItemIdOrderByVersionNumberDesc(200L))
        .thenReturn(Optional.of(v1));

    service.acceptPriceReduction(550L, sellerAuth);

    ArgumentCaptor<ConsignmentPriceAgreement> allCaptor =
        ArgumentCaptor.forClass(ConsignmentPriceAgreement.class);
    org.mockito.Mockito.verify(priceAgreementRepository, org.mockito.Mockito.times(2))
        .save(allCaptor.capture());
    ConsignmentPriceAgreement v2 = allCaptor.getAllValues().get(1);
    assertThat(v2.getVersionNumber()).isEqualTo((short) 2);
    assertThat(v2.getAgreedPriceVnd()).isEqualTo(2_700_000L);
    assertThat(v2.getPriceOfferId()).isEqualTo(452L);
    assertThat(v1.getAgreedPriceVnd()).isEqualTo(3_000_000L);
    assertThat(item.getAgreedPriceVnd()).isEqualTo(2_700_000L);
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
    item.setStatus(status);
    return item;
  }
}
