package com.fa26se088.filmlink.service.marketplace.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.lab.response.FilmLabBriefResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.OfferEvaluationResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.ReferencePriceSnapshotResponse;
import com.fa26se088.filmlink.dto.marketplace.request.ConsignmentExpiryChoiceRequest;
import com.fa26se088.filmlink.dto.marketplace.request.ConsignmentListingFilter;
import com.fa26se088.filmlink.dto.marketplace.request.CounterPriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CreatePriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.ListingReasonRequest;
import com.fa26se088.filmlink.dto.marketplace.request.ProposeListingPriceReductionRequest;
import com.fa26se088.filmlink.dto.marketplace.request.PublishConsignmentListingRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RejectPriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.UpdateConsignmentListingRequest;
import com.fa26se088.filmlink.dto.marketplace.response.ConditionReportResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentListingDetailResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentListingSummaryResponse;
import com.fa26se088.filmlink.dto.marketplace.response.PriceOfferResponse;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.marketplace.ConditionReport;
import com.fa26se088.filmlink.entity.marketplace.ConditionReportCheck;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItemPhoto;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentListing;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentPriceAgreement;
import com.fa26se088.filmlink.entity.marketplace.PriceOffer;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionConclusion;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentClosingReason;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentExpiryChoice;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentListingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentPhotoSource;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferParty;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferPurpose;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.PriceExceptionReview;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceExceptionReviewStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PricingRuleCode;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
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
import com.fa26se088.filmlink.repository.marketplace.pricing.PriceExceptionReviewRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentListingService;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceEngineService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Đề xuất giá, chốt giá ký gửi và xuất bản tin đăng công khai (F-21, UC47, UC48, UC61). */
@Slf4j
@Service
public class ConsignmentListingServiceImpl implements ConsignmentListingService {

  private static final int DEFAULT_OFFER_RESPONSE_HOURS = 72;
  private static final int DEFAULT_CONSIGNMENT_PERIOD_DAYS = 60;
  private static final int DEFAULT_CONSIGNMENT_REMINDER_DAY = 45;
  private static final int DEFAULT_CONSIGNMENT_EXTENSION_DAYS = 30;
  private static final int DEFAULT_EXPIRY_RESPONSE_DAYS = 7;
  private static final int MAX_NEGOTIATION_ROUNDS = 3;
  private static final int COLLECTION_WINDOW_DAYS = 7;
  private static final String EXPIRED_HIDDEN_REASON = "Hết hạn ký gửi";
  private static final String DEFAULT_EXPIRY_REDUCTION_JUSTIFICATION =
      "Người bán đề xuất giảm giá khi hết hạn ký gửi";

  private final ConsignmentItemRepository itemRepository;
  private final ConditionReportRepository reportRepository;
  private final ConditionReportCheckRepository reportCheckRepository;
  private final ConsignmentItemPhotoRepository itemPhotoRepository;
  private final PriceOfferRepository priceOfferRepository;
  private final ConsignmentPriceAgreementRepository priceAgreementRepository;
  private final ConsignmentListingRepository listingRepository;
  private final PriceExceptionReviewRepository priceExceptionReviewRepository;
  private final ReferencePriceEngineService referencePriceEngineService;
  private final ConsignmentMapper consignmentMapper;
  private final FilmLabService filmLabService;
  private final LabAccessService labAccessService;
  private final SystemParameterService systemParameterService;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final PlatformTransactionManager transactionManager;
  private final Clock clock;

  @Autowired
  public ConsignmentListingServiceImpl(
      ConsignmentItemRepository itemRepository,
      ConditionReportRepository reportRepository,
      ConditionReportCheckRepository reportCheckRepository,
      ConsignmentItemPhotoRepository itemPhotoRepository,
      PriceOfferRepository priceOfferRepository,
      ConsignmentPriceAgreementRepository priceAgreementRepository,
      ConsignmentListingRepository listingRepository,
      PriceExceptionReviewRepository priceExceptionReviewRepository,
      ReferencePriceEngineService referencePriceEngineService,
      ConsignmentMapper consignmentMapper,
      FilmLabService filmLabService,
      LabAccessService labAccessService,
      SystemParameterService systemParameterService,
      AuditLogService auditLogService,
      ApplicationEventPublisher eventPublisher,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this.itemRepository = itemRepository;
    this.reportRepository = reportRepository;
    this.reportCheckRepository = reportCheckRepository;
    this.itemPhotoRepository = itemPhotoRepository;
    this.priceOfferRepository = priceOfferRepository;
    this.priceAgreementRepository = priceAgreementRepository;
    this.listingRepository = listingRepository;
    this.priceExceptionReviewRepository = priceExceptionReviewRepository;
    this.referencePriceEngineService = referencePriceEngineService;
    this.consignmentMapper = consignmentMapper;
    this.filmLabService = filmLabService;
    this.labAccessService = labAccessService;
    this.systemParameterService = systemParameterService;
    this.auditLogService = auditLogService;
    this.eventPublisher = eventPublisher;
    this.transactionManager = transactionManager;
    this.clock = clock;
  }

  public ConsignmentListingServiceImpl(
      ConsignmentItemRepository itemRepository,
      ConditionReportRepository reportRepository,
      ConditionReportCheckRepository reportCheckRepository,
      ConsignmentItemPhotoRepository itemPhotoRepository,
      PriceOfferRepository priceOfferRepository,
      ConsignmentPriceAgreementRepository priceAgreementRepository,
      ConsignmentListingRepository listingRepository,
      ConsignmentMapper consignmentMapper,
      FilmLabService filmLabService,
      LabAccessService labAccessService,
      SystemParameterService systemParameterService,
      AuditLogService auditLogService,
      ApplicationEventPublisher eventPublisher,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this(
        itemRepository,
        reportRepository,
        reportCheckRepository,
        itemPhotoRepository,
        priceOfferRepository,
        priceAgreementRepository,
        listingRepository,
        null,
        null,
        consignmentMapper,
        filmLabService,
        labAccessService,
        systemParameterService,
        auditLogService,
        eventPublisher,
        transactionManager,
        clock);
  }

  public ConsignmentListingServiceImpl(
      ConsignmentItemRepository itemRepository,
      ConditionReportRepository reportRepository,
      ConditionReportCheckRepository reportCheckRepository,
      ConsignmentItemPhotoRepository itemPhotoRepository,
      PriceOfferRepository priceOfferRepository,
      ConsignmentListingRepository listingRepository,
      ConsignmentMapper consignmentMapper,
      FilmLabService filmLabService,
      LabAccessService labAccessService,
      SystemParameterService systemParameterService,
      AuditLogService auditLogService,
      ApplicationEventPublisher eventPublisher,
      PlatformTransactionManager transactionManager,
      Clock clock) {
    this(
        itemRepository,
        reportRepository,
        reportCheckRepository,
        itemPhotoRepository,
        priceOfferRepository,
        null,
        listingRepository,
        consignmentMapper,
        filmLabService,
        labAccessService,
        systemParameterService,
        auditLogService,
        eventPublisher,
        transactionManager,
        clock);
  }

  public ConsignmentListingServiceImpl(
      ConsignmentItemRepository itemRepository,
      ConditionReportRepository reportRepository,
      ConditionReportCheckRepository reportCheckRepository,
      ConsignmentItemPhotoRepository itemPhotoRepository,
      PriceOfferRepository priceOfferRepository,
      ConsignmentListingRepository listingRepository,
      ConsignmentMapper consignmentMapper,
      FilmLabService filmLabService,
      LabAccessService labAccessService,
      SystemParameterService systemParameterService,
      AuditLogService auditLogService,
      ApplicationEventPublisher eventPublisher,
      Clock clock) {
    this(
        itemRepository,
        reportRepository,
        reportCheckRepository,
        itemPhotoRepository,
        priceOfferRepository,
        null,
        listingRepository,
        consignmentMapper,
        filmLabService,
        labAccessService,
        systemParameterService,
        auditLogService,
        eventPublisher,
        null,
        clock);
  }

  /**
   * UC47: sau khi kiểm định {@code ACCEPTED}, Lab gửi đề xuất giá bán lần đầu; món đồ chuyển sang
   * {@code AWAITING_SELLER_CONFIRMATION}.
   */
  @Override
  @Transactional
  public PriceOfferResponse createInitialOffer(
      Long itemId, CreatePriceOfferRequest request, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(itemId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));
    if (!Objects.equals(item.getBooking().getFilmLabId(), lab.getId())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi.");
    }
    if (item.getStatus() != ConsignmentItemStatus.AWAITING_INSPECTION) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Thiết bị không ở trạng thái chờ gửi đề xuất giá lần đầu.");
    }

    ConditionReport report =
        reportRepository
            .findByConsignmentItemId(item.getId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
                        "Cần lập biên bản kiểm định ACCEPTED trước khi đề xuất giá bán."));
    if (report.getConclusion() != ConditionConclusion.ACCEPTED) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Không thể đề xuất giá cho thiết bị đã bị từ chối kiểm định.");
    }

    final String trimmedJustification =
        stripRequired(request.justification(), 20, 1000, "Lý do đề xuất giá");
    if (priceOfferRepository.existsByConsignmentItemIdAndPurposeAndRoundNumberAndOfferedByParty(
        item.getId(), PriceOfferPurpose.INITIAL, (short) 1, PriceOfferParty.LAB)) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT, "Thiết bị đã có đề xuất giá lần đầu.");
    }

    Instant now = clock.instant();
    int responseHours =
        intParam(SystemParameterKey.PRICE_OFFER_RESPONSE_HOURS, DEFAULT_OFFER_RESPONSE_HOURS);

    PriceOffer offer = new PriceOffer();
    offer.setConsignmentItemId(item.getId());
    offer.setPurpose(PriceOfferPurpose.INITIAL);
    offer.setRoundNumber((short) 1);
    offer.setOfferedByParty(PriceOfferParty.LAB);
    offer.setOfferedByAccountId(ownerAccount.id());
    offer.setPriceVnd(request.priceVnd());
    offer.setJustification(trimmedJustification);
    offer.setStatus(PriceOfferStatus.PENDING);
    offer.setResponseDueAt(now.plus(Duration.ofHours(responseHours)));
    OfferEvaluationResponse evaluation =
        applyReferenceSnapshotToOffer(
            offer, item.getId(), request.referenceSnapshotId(), request.exceptionReason());
    PriceOffer savedOffer = priceOfferRepository.save(offer);
    queuePr02ReviewIfTriggered(savedOffer, evaluation);

    item.setStatus(ConsignmentItemStatus.AWAITING_SELLER_CONFIRMATION);
    ConsignmentItem savedItem = itemRepository.save(item);

    Map<String, Object> auditAfter = new LinkedHashMap<>();
    auditAfter.put("itemStatus", savedItem.getStatus().name());
    auditAfter.put("priceVnd", savedOffer.getPriceVnd());
    putReferenceAuditFields(auditAfter, savedOffer);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_OFFER_CREATED,
            AuditTargetType.PRICE_OFFER,
            savedOffer.getId(),
            "Lab đề xuất giá " + savedOffer.getPriceVnd() + " VND cho thiết bị #" + item.getId(),
            Map.of("itemStatus", ConsignmentItemStatus.AWAITING_INSPECTION.name()),
            auditAfter));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Đề xuất giá bán cho " + item.getItemName(),
            "Film Lab đề xuất mức giá "
                + savedOffer.getPriceVnd()
                + " VND cho thiết bị ký gửi của bạn.",
            null));

    return consignmentMapper.toPriceOfferResponse(savedOffer, savedItem);
  }

  /**
   * UC47, BR-52: người bán chấp nhận đề xuất giá -> đề xuất sang {@code ACCEPTED}, thiết bị sang
   * {@code READY_TO_LIST} và chốt {@code agreed_price_vnd}.
   */
  @Override
  @Transactional
  public PriceOfferResponse acceptOffer(Long offerId, AuthenticatedAccount sellerAccount) {
    PriceOffer offer =
        priceOfferRepository
            .findById(offerId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_OFFER_NOT_FOUND, "Không tìm thấy đề xuất giá."));

    ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(offer.getConsignmentItemId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));
    if (!Objects.equals(item.getBooking().getSellerAccountId(), sellerAccount.id())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_OFFER_NOT_FOUND, "Không tìm thấy đề xuất giá.");
    }
    if (offer.getStatus() != PriceOfferStatus.PENDING
        || offer.getOfferedByParty() != PriceOfferParty.LAB) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Đề xuất giá không ở trạng thái chờ người bán chấp nhận.");
    }

    Instant now = clock.instant();
    requireOfferNotExpired(offer, now);
    offer.setStatus(PriceOfferStatus.ACCEPTED);
    offer.setRespondedAt(now);
    PriceOffer savedOffer = priceOfferRepository.save(offer);

    item.setStatus(ConsignmentItemStatus.READY_TO_LIST);
    item.setAgreedPriceVnd(savedOffer.getPriceVnd());
    item.setPriceAgreedAt(now);
    ConsignmentItem savedItem = itemRepository.save(item);
    appendPriceAgreement(savedItem, savedOffer, savedOffer.getOfferedByAccountId(), now);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_OFFER_ACCEPTED,
            AuditTargetType.PRICE_OFFER,
            savedOffer.getId(),
            "Người bán đồng ý giá " + savedOffer.getPriceVnd() + " VND cho #" + item.getId(),
            Map.of("offerStatus", PriceOfferStatus.PENDING.name()),
            Map.of(
                "offerStatus", savedOffer.getStatus().name(),
                "itemStatus", savedItem.getStatus().name(),
                "agreedPriceVnd", savedOffer.getPriceVnd())));

    Long labOwnerId =
        filmLabService.getLabForOrdering(item.getBooking().getFilmLabId()).ownerAccountId();
    eventPublisher.publishEvent(
        new NotificationEvent(
            labOwnerId,
            NotificationType.MARKETPLACE,
            "Người bán đã chốt giá cho " + item.getItemName(),
            "Thiết bị #" + item.getId() + " đã sẵn sàng để xuất bản tin đăng (READY_TO_LIST).",
            null));

    return consignmentMapper.toPriceOfferResponse(savedOffer, savedItem);
  }

  /**
   * UC47: người bán phản đề xuất mức giá khác (counter-offer) đối với đề xuất đang PENDING của Lab.
   */
  @Override
  @Transactional
  public PriceOfferResponse counterOfferBySeller(
      Long offerId, CounterPriceOfferRequest request, AuthenticatedAccount sellerAccount) {
    PriceOffer offer = requireOffer(offerId);
    ConsignmentItem item = requireItemWithBooking(offer.getConsignmentItemId());
    if (!Objects.equals(item.getBooking().getSellerAccountId(), sellerAccount.id())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_OFFER_NOT_FOUND, "Không tìm thấy đề xuất giá.");
    }
    if (offer.getStatus() != PriceOfferStatus.PENDING
        || offer.getOfferedByParty() != PriceOfferParty.LAB
        || !isNegotiableItemStatus(item.getStatus())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Đề xuất giá không ở trạng thái cho phép người bán phản đề xuất.");
    }

    String trimmedJustification =
        stripRequired(request.justification(), 1, 500, "Lý do phản đề xuất giá");
    if (priceOfferRepository.existsByConsignmentItemIdAndPurposeAndRoundNumberAndOfferedByParty(
        item.getId(), offer.getPurpose(), offer.getRoundNumber(), PriceOfferParty.SELLER)) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Bạn đã gửi phản đề xuất cho vòng thương lượng này.");
    }

    Instant now = clock.instant();
    requireOfferNotExpired(offer, now);
    int maxRounds = intParam(SystemParameterKey.PRICE_OFFER_MAX_ROUNDS, MAX_NEGOTIATION_ROUNDS);
    if (offer.getRoundNumber() > maxRounds) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_OFFER_MAX_ROUNDS_EXCEEDED,
          "Đã vượt quá số vòng thương lượng giá tối đa (" + maxRounds + " vòng).");
    }
    int responseHours =
        intParam(SystemParameterKey.PRICE_OFFER_RESPONSE_HOURS, DEFAULT_OFFER_RESPONSE_HOURS);

    offer.setStatus(PriceOfferStatus.COUNTERED);
    offer.setRespondedAt(now);
    priceOfferRepository.save(offer);

    PriceOffer counter = new PriceOffer();
    counter.setConsignmentItemId(item.getId());
    counter.setPurpose(offer.getPurpose());
    counter.setRoundNumber(offer.getRoundNumber());
    counter.setOfferedByParty(PriceOfferParty.SELLER);
    counter.setOfferedByAccountId(sellerAccount.id());
    counter.setPriceVnd(request.priceVnd());
    counter.setJustification(trimmedJustification);
    counter.setStatus(PriceOfferStatus.PENDING);
    counter.setResponseDueAt(now.plus(Duration.ofHours(responseHours)));
    PriceOffer savedCounter = priceOfferRepository.save(counter);

    ConsignmentItemStatus beforeStatus = item.getStatus();
    item.setStatus(ConsignmentItemStatus.NEGOTIATING);
    ConsignmentItem savedItem = itemRepository.save(item);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_OFFER_COUNTERED,
            AuditTargetType.PRICE_OFFER,
            savedCounter.getId(),
            "Người bán phản đề xuất giá "
                + savedCounter.getPriceVnd()
                + " VND (vòng "
                + savedCounter.getRoundNumber()
                + ") cho thiết bị #"
                + item.getId(),
            Map.of(
                "previousOfferId", offer.getId(),
                "itemStatus", beforeStatus.name()),
            Map.of(
                "roundNumber", savedCounter.getRoundNumber(),
                "priceVnd", savedCounter.getPriceVnd(),
                "itemStatus", savedItem.getStatus().name())));

    Long labOwnerId =
        filmLabService.getLabForOrdering(item.getBooking().getFilmLabId()).ownerAccountId();
    eventPublisher.publishEvent(
        new NotificationEvent(
            labOwnerId,
            NotificationType.MARKETPLACE,
            "Người bán phản đề xuất giá cho " + item.getItemName(),
            "Người bán đề xuất mức giá "
                + savedCounter.getPriceVnd()
                + " VND (vòng "
                + savedCounter.getRoundNumber()
                + ") cho thiết bị #"
                + item.getId()
                + ".",
            null));

    return consignmentMapper.toPriceOfferResponse(savedCounter, savedItem);
  }

  /**
   * UC47, UH-45: người bán từ chối đề xuất giá của Lab -> chấm dứt thương lượng, chuyển thiết bị
   * sang {@code AWAITING_COLLECTION} với hạn lấy lại 7 ngày.
   */
  @Override
  @Transactional
  public PriceOfferResponse rejectOfferBySeller(
      Long offerId, RejectPriceOfferRequest request, AuthenticatedAccount sellerAccount) {
    PriceOffer offer = requireOffer(offerId);
    ConsignmentItem item = requireItemWithBooking(offer.getConsignmentItemId());
    if (!Objects.equals(item.getBooking().getSellerAccountId(), sellerAccount.id())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_OFFER_NOT_FOUND, "Không tìm thấy đề xuất giá.");
    }
    if (offer.getStatus() != PriceOfferStatus.PENDING
        || offer.getOfferedByParty() != PriceOfferParty.LAB
        || !isNegotiableItemStatus(item.getStatus())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Đề xuất giá không ở trạng thái cho phép người bán từ chối.");
    }

    Instant now = clock.instant();
    requireOfferNotExpired(offer, now);
    offer.setStatus(PriceOfferStatus.REJECTED);
    offer.setRespondedAt(now);
    PriceOffer savedOffer = priceOfferRepository.save(offer);

    ConsignmentItemStatus beforeStatus = item.getStatus();
    int collectionDays =
        intParam(SystemParameterKey.CONSIGNMENT_COLLECTION_DAYS, COLLECTION_WINDOW_DAYS);
    item.setStatus(ConsignmentItemStatus.AWAITING_COLLECTION);
    item.setClosingReason(ConsignmentClosingReason.NEGOTIATION_FAILED);
    item.setCollectionDueAt(now.plus(Duration.ofDays(collectionDays)));
    ConsignmentItem savedItem = itemRepository.save(item);

    String reasonText = request != null && request.reason() != null ? request.reason().strip() : "";
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_OFFER_REJECTED,
            AuditTargetType.PRICE_OFFER,
            savedOffer.getId(),
            reasonText.isEmpty()
                ? "Người bán từ chối đề xuất giá cho thiết bị #" + item.getId()
                : "Người bán từ chối đề xuất giá: " + reasonText,
            Map.of(
                "offerStatus", PriceOfferStatus.PENDING.name(),
                "itemStatus", beforeStatus.name()),
            Map.of(
                "offerStatus", savedOffer.getStatus().name(),
                "itemStatus", savedItem.getStatus().name(),
                "closingReason", savedItem.getClosingReason().name())));

    Long labOwnerId =
        filmLabService.getLabForOrdering(item.getBooking().getFilmLabId()).ownerAccountId();
    eventPublisher.publishEvent(
        new NotificationEvent(
            labOwnerId,
            NotificationType.MARKETPLACE,
            "Người bán từ chối giá ký gửi " + item.getItemName(),
            "Thương lượng giá không thành công cho thiết bị #"
                + item.getId()
                + ". Thiết bị chuyển sang chờ người bán nhận lại.",
            null));

    return consignmentMapper.toPriceOfferResponse(savedOffer, savedItem);
  }

  /**
   * UC47, BR-52: Film Lab chấp nhận mức giá phản đề xuất của người bán -> {@code READY_TO_LIST}.
   */
  @Override
  @Transactional
  public PriceOfferResponse acceptOfferByLab(Long offerId, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    PriceOffer offer = requireOffer(offerId);
    ConsignmentItem item = requireItemWithBooking(offer.getConsignmentItemId());
    if (!Objects.equals(item.getBooking().getFilmLabId(), lab.getId())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_OFFER_NOT_FOUND, "Không tìm thấy đề xuất giá.");
    }
    if (offer.getStatus() != PriceOfferStatus.PENDING
        || offer.getOfferedByParty() != PriceOfferParty.SELLER) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Đề xuất giá không ở trạng thái chờ Film Lab chấp nhận.");
    }

    Instant now = clock.instant();
    requireOfferNotExpired(offer, now);

    if (offer.getPurpose() == PriceOfferPurpose.EXPIRY_REDUCTION) {
      return acceptExpiryReductionOfferByLab(offer, item, ownerAccount.id(), now);
    }

    if (item.getStatus() != ConsignmentItemStatus.NEGOTIATING) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Đề xuất giá không ở trạng thái chờ Film Lab chấp nhận.");
    }
    offer.setStatus(PriceOfferStatus.ACCEPTED);
    offer.setRespondedAt(now);
    PriceOffer savedOffer = priceOfferRepository.save(offer);

    item.setStatus(ConsignmentItemStatus.READY_TO_LIST);
    item.setAgreedPriceVnd(savedOffer.getPriceVnd());
    item.setPriceAgreedAt(now);
    ConsignmentItem savedItem = itemRepository.save(item);
    appendPriceAgreement(savedItem, savedOffer, ownerAccount.id(), now);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_OFFER_ACCEPTED,
            AuditTargetType.PRICE_OFFER,
            savedOffer.getId(),
            "Lab đồng ý mức giá "
                + savedOffer.getPriceVnd()
                + " VND của người bán cho #"
                + item.getId(),
            Map.of("offerStatus", PriceOfferStatus.PENDING.name()),
            Map.of(
                "offerStatus", savedOffer.getStatus().name(),
                "itemStatus", savedItem.getStatus().name(),
                "agreedPriceVnd", savedOffer.getPriceVnd())));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Film Lab đã đồng ý giá cho " + item.getItemName(),
            "Film Lab đã chốt mức giá "
                + savedOffer.getPriceVnd()
                + " VND và sẽ sớm đăng bán thiết bị của bạn.",
            null));

    return consignmentMapper.toPriceOfferResponse(savedOffer, savedItem);
  }

  /**
   * UC47: Film Lab gửi đề xuất giá vòng tiếp theo (tối đa vòng 3) phản hồi người bán.
   */
  @Override
  @Transactional
  public PriceOfferResponse counterOfferByLab(
      Long offerId, CreatePriceOfferRequest request, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    PriceOffer offer = requireOffer(offerId);
    ConsignmentItem item = requireItemWithBooking(offer.getConsignmentItemId());
    if (!Objects.equals(item.getBooking().getFilmLabId(), lab.getId())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_OFFER_NOT_FOUND, "Không tìm thấy đề xuất giá.");
    }
    if (offer.getStatus() != PriceOfferStatus.PENDING
        || offer.getOfferedByParty() != PriceOfferParty.SELLER
        || item.getStatus() != ConsignmentItemStatus.NEGOTIATING) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Đề xuất giá không ở trạng thái cho phép Film Lab phản đề xuất.");
    }
    Instant now = clock.instant();
    requireOfferNotExpired(offer, now);

    int maxRounds = intParam(SystemParameterKey.PRICE_OFFER_MAX_ROUNDS, MAX_NEGOTIATION_ROUNDS);
    if (offer.getRoundNumber() >= maxRounds) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_OFFER_MAX_ROUNDS_EXCEEDED,
          "Đã đạt tối đa "
              + maxRounds
              + " vòng thương lượng giá. Vui lòng chấp nhận hoặc từ chối đề xuất này.");
    }

    short nextRound = (short) (offer.getRoundNumber() + 1);
    String trimmedJustification =
        stripRequired(request.justification(), 20, 1000, "Lý do đề xuất giá");
    if (priceOfferRepository.existsByConsignmentItemIdAndPurposeAndRoundNumberAndOfferedByParty(
        item.getId(), offer.getPurpose(), nextRound, PriceOfferParty.LAB)) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT, "Lab đã gửi đề xuất cho vòng thương lượng này.");
    }
    int responseHours =
        intParam(SystemParameterKey.PRICE_OFFER_RESPONSE_HOURS, DEFAULT_OFFER_RESPONSE_HOURS);

    offer.setStatus(PriceOfferStatus.COUNTERED);
    offer.setRespondedAt(now);
    priceOfferRepository.save(offer);

    PriceOffer counter = new PriceOffer();
    counter.setConsignmentItemId(item.getId());
    counter.setPurpose(offer.getPurpose());
    counter.setRoundNumber(nextRound);
    counter.setOfferedByParty(PriceOfferParty.LAB);
    counter.setOfferedByAccountId(ownerAccount.id());
    counter.setPriceVnd(request.priceVnd());
    counter.setJustification(trimmedJustification);
    counter.setStatus(PriceOfferStatus.PENDING);
    counter.setResponseDueAt(now.plus(Duration.ofHours(responseHours)));
    OfferEvaluationResponse evaluation =
        applyReferenceSnapshotToOffer(
            counter, item.getId(), request.referenceSnapshotId(), request.exceptionReason());
    PriceOffer savedCounter = priceOfferRepository.save(counter);
    queuePr02ReviewIfTriggered(savedCounter, evaluation);

    Map<String, Object> auditAfter = new LinkedHashMap<>();
    auditAfter.put("roundNumber", nextRound);
    auditAfter.put("priceVnd", savedCounter.getPriceVnd());
    auditAfter.put("itemStatus", item.getStatus().name());
    putReferenceAuditFields(auditAfter, savedCounter);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_OFFER_COUNTERED,
            AuditTargetType.PRICE_OFFER,
            savedCounter.getId(),
            "Lab gửi đề xuất giá vòng "
                + nextRound
                + " ("
                + savedCounter.getPriceVnd()
                + " VND) cho thiết bị #"
                + item.getId(),
            Map.of(
                "previousOfferId", offer.getId(),
                "roundNumber", offer.getRoundNumber()),
            auditAfter));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Đề xuất giá mới (vòng " + nextRound + ") cho " + item.getItemName(),
            "Film Lab gửi mức giá đề xuất mới "
                + savedCounter.getPriceVnd()
                + " VND cho thiết bị ký gửi của bạn.",
            null));

    return consignmentMapper.toPriceOfferResponse(savedCounter, item);
  }

  /**
   * UC47, UH-45: Film Lab từ chối mức giá phản đề xuất của người bán -> {@code AWAITING_COLLECTION}.
   */
  @Override
  @Transactional
  public PriceOfferResponse rejectOfferByLab(
      Long offerId, RejectPriceOfferRequest request, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    PriceOffer offer = requireOffer(offerId);
    ConsignmentItem item = requireItemWithBooking(offer.getConsignmentItemId());
    if (!Objects.equals(item.getBooking().getFilmLabId(), lab.getId())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_OFFER_NOT_FOUND, "Không tìm thấy đề xuất giá.");
    }
    if (offer.getStatus() != PriceOfferStatus.PENDING
        || offer.getOfferedByParty() != PriceOfferParty.SELLER) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Đề xuất giá không ở trạng thái cho phép Film Lab từ chối.");
    }

    Instant now = clock.instant();
    requireOfferNotExpired(offer, now);

    if (offer.getPurpose() == PriceOfferPurpose.EXPIRY_REDUCTION) {
      return rejectExpiryReductionOfferByLab(offer, item, request, now);
    }

    if (item.getStatus() != ConsignmentItemStatus.NEGOTIATING) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Đề xuất giá không ở trạng thái cho phép Film Lab từ chối.");
    }
    offer.setStatus(PriceOfferStatus.REJECTED);
    offer.setRespondedAt(now);
    PriceOffer savedOffer = priceOfferRepository.save(offer);

    int collectionDays =
        intParam(SystemParameterKey.CONSIGNMENT_COLLECTION_DAYS, COLLECTION_WINDOW_DAYS);
    item.setStatus(ConsignmentItemStatus.AWAITING_COLLECTION);
    item.setClosingReason(ConsignmentClosingReason.NEGOTIATION_FAILED);
    item.setCollectionDueAt(now.plus(Duration.ofDays(collectionDays)));
    ConsignmentItem savedItem = itemRepository.save(item);

    String reasonText = request != null && request.reason() != null ? request.reason().strip() : "";
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_OFFER_REJECTED,
            AuditTargetType.PRICE_OFFER,
            savedOffer.getId(),
            reasonText.isEmpty()
                ? "Lab từ chối mức giá phản đề xuất cho thiết bị #" + item.getId()
                : "Lab từ chối mức giá phản đề xuất: " + reasonText,
            Map.of(
                "offerStatus", PriceOfferStatus.PENDING.name(),
                "itemStatus", ConsignmentItemStatus.NEGOTIATING.name()),
            Map.of(
                "offerStatus", savedOffer.getStatus().name(),
                "itemStatus", savedItem.getStatus().name(),
                "closingReason", savedItem.getClosingReason().name())));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Thương lượng giá không thành công cho " + item.getItemName(),
            "Film Lab không thể đồng ý mức giá đề xuất. Vui lòng tới Lab nhận lại thiết bị trong vòng 7 ngày.",
            null));

    return consignmentMapper.toPriceOfferResponse(savedOffer, savedItem);
  }

  /**
   * UH-45: Film Lab xác nhận người bán đã tới nhận lại thiết bị ký gửi -> {@code COLLECTED}.
   */
  @Override
  @Transactional
  public ConsignmentItemResponse markItemCollected(
      Long itemId, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentItem item = requireItemWithBooking(itemId);
    if (!Objects.equals(item.getBooking().getFilmLabId(), lab.getId())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi.");
    }
    if (item.getStatus() != ConsignmentItemStatus.AWAITING_COLLECTION) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Thiết bị không ở trạng thái chờ người bán nhận lại (AWAITING_COLLECTION).");
    }

    Instant now = clock.instant();
    item.setStatus(ConsignmentItemStatus.COLLECTED);
    item.setCollectedAt(now);
    ConsignmentItem savedItem = itemRepository.save(item);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_ITEM_COLLECTED,
            AuditTargetType.CONSIGNMENT_ITEM,
            savedItem.getId(),
            "Người bán đã nhận lại thiết bị ký gửi #" + savedItem.getId(),
            Map.of("itemStatus", ConsignmentItemStatus.AWAITING_COLLECTION.name()),
            Map.of(
                "itemStatus", savedItem.getStatus().name(),
                "collectedAt", now.toString())));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Đã hoàn trả thiết bị " + item.getItemName(),
            "Film Lab đã xác nhận bàn giao lại thiết bị ký gửi cho bạn tại quầy.",
            null));

    return consignmentMapper.toItemResponse(savedItem);
  }

  private PriceOffer requireOffer(Long offerId) {
    return priceOfferRepository
        .findById(offerId)
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.CONSIGNMENT_OFFER_NOT_FOUND, "Không tìm thấy đề xuất giá."));
  }

  private ConsignmentItem requireItemWithBooking(Long itemId) {
    return itemRepository
        .findByIdWithBooking(itemId)
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));
  }

  private static boolean isNegotiableItemStatus(ConsignmentItemStatus status) {
    return status == ConsignmentItemStatus.AWAITING_SELLER_CONFIRMATION
        || status == ConsignmentItemStatus.NEGOTIATING;
  }

  private static void requireOfferNotExpired(PriceOffer offer, Instant now) {
    if (offer.getResponseDueAt() != null && !offer.getResponseDueAt().isAfter(now)) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_OFFER_EXPIRED,
          "Đề xuất giá đã quá hạn phản hồi và không thể thao tác thêm.");
    }
  }

  /**
   * UC47, UH-45: các đề xuất giá {@code PENDING} quá hạn {@code response_due_at} (72 giờ) chuyển
   * sang {@code EXPIRED}, thiết bị sang {@code AWAITING_COLLECTION} ({@code EXPIRED_NO_RESPONSE}).
   */
  @Override
  @Transactional
  public int expireOverdueOffers() {
    Instant now = clock.instant();
    int collectionDays =
        intParam(SystemParameterKey.CONSIGNMENT_COLLECTION_DAYS, COLLECTION_WINDOW_DAYS);
    List<PriceOffer> overdue =
        priceOfferRepository.findOverduePendingForUpdate(PriceOfferStatus.PENDING, now);
    int expiredCount = 0;
    for (PriceOffer offer : overdue) {
      offer.setStatus(PriceOfferStatus.EXPIRED);
      offer.setRespondedAt(now);
      priceOfferRepository.save(offer);
      expiredCount++;

      ConsignmentItem item =
          itemRepository.findByIdWithBooking(offer.getConsignmentItemId()).orElse(null);
      if (item == null || !isNegotiableItemStatus(item.getStatus())) {
        continue;
      }

      ConsignmentItemStatus beforeStatus = item.getStatus();
      item.setStatus(ConsignmentItemStatus.AWAITING_COLLECTION);
      item.setClosingReason(ConsignmentClosingReason.EXPIRED_NO_RESPONSE);
      item.setCollectionDueAt(now.plus(Duration.ofDays(collectionDays)));
      ConsignmentItem savedItem = itemRepository.save(item);

      auditLogService.recordSuccess(
          new AuditEntry(
              AuditAction.CONSIGNMENT_OFFER_EXPIRED,
              AuditTargetType.PRICE_OFFER,
              offer.getId(),
              "Đề xuất giá #" + offer.getId() + " quá hạn phản hồi cho thiết bị #" + item.getId(),
              Map.of(
                  "offerStatus", PriceOfferStatus.PENDING.name(),
                  "itemStatus", beforeStatus.name()),
              Map.of(
                  "offerStatus", PriceOfferStatus.EXPIRED.name(),
                  "itemStatus", savedItem.getStatus().name(),
                  "closingReason", savedItem.getClosingReason().name())));

      eventPublisher.publishEvent(
          new NotificationEvent(
              item.getBooking().getSellerAccountId(),
              NotificationType.MARKETPLACE,
              "Đề xuất giá cho " + item.getItemName() + " đã hết hạn",
              "Đề xuất giá đã quá hạn phản hồi. Thiết bị chuyển sang trạng thái chờ nhận lại tại Lab.",
              null));

      Long labOwnerId =
          filmLabService.getLabForOrdering(item.getBooking().getFilmLabId()).ownerAccountId();
      eventPublisher.publishEvent(
          new NotificationEvent(
              labOwnerId,
              NotificationType.MARKETPLACE,
              "Đề xuất giá cho " + item.getItemName() + " đã hết hạn",
              "Đề xuất giá #" + offer.getId() + " quá hạn 72 giờ; thiết bị chuyển sang chờ hoàn trả.",
              null));
    }
    log.info("[ConsignmentListingService] Hết hạn {} đề xuất giá ký gửi quá hạn.", expiredCount);
    return expiredCount;
  }

  /**
   * UC48, BR-51, BR-52, BR-53: xuất bản tin đăng bán công khai với giá đã thống nhất, hạn 60 ngày,
   * kèm biên bản kiểm định.
   */
  @Override
  @Transactional
  public ConsignmentListingDetailResponse publishListing(
      Long itemId, PublishConsignmentListingRequest request, AuthenticatedAccount ownerAccount) {
    if (!Boolean.TRUE.equals(request.isPickupAtLab())
        && !Boolean.TRUE.equals(request.isDeliveryAvailable())) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Tin đăng ký gửi phải hỗ trợ ít nhất một phương thức nhận thiết bị.");
    }

    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(itemId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));
    if (!Objects.equals(item.getBooking().getFilmLabId(), lab.getId())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi.");
    }
    if (item.getStatus() != ConsignmentItemStatus.READY_TO_LIST
        || item.getAgreedPriceVnd() == null
        || listingRepository.findByConsignmentItemId(item.getId()).isPresent()) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Thiết bị chưa chốt giá (READY_TO_LIST) hoặc đã được đăng bán.");
    }

    final ConditionReport report =
        reportRepository
            .findByConsignmentItemId(item.getId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
                        "Thiết bị chưa có biên bản kiểm định để công bố."));

    String trimmedTitle = stripRequired(request.title(), 10, 150, "Tiêu đề tin đăng");
    String trimmedDescription = stripRequired(request.description(), 50, 3000, "Mô tả tin đăng");

    Instant now = clock.instant();
    int periodDays =
        intParam(SystemParameterKey.CONSIGNMENT_PERIOD_DAYS, DEFAULT_CONSIGNMENT_PERIOD_DAYS);

    ConsignmentListing listing = new ConsignmentListing();
    listing.setConsignmentItemId(item.getId());
    listing.setFilmLabId(lab.getId());
    listing.setTitle(trimmedTitle);
    listing.setDescription(trimmedDescription);
    listing.setPriceVnd(item.getAgreedPriceVnd());
    listing.setPickupAtLab(Boolean.TRUE.equals(request.isPickupAtLab()));
    listing.setDeliveryAvailable(Boolean.TRUE.equals(request.isDeliveryAvailable()));
    listing.setStatus(ConsignmentListingStatus.ON_SALE);
    listing.setConsignmentStartedAt(now);
    listing.setPublishedAt(now);
    listing.setExpiresAt(now.plus(Duration.ofDays(periodDays)));
    ConsignmentListing savedListing = listingRepository.save(listing);

    item.setStatus(ConsignmentItemStatus.LISTED);
    ConsignmentItem savedItem = itemRepository.save(item);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_LISTING_PUBLISHED,
            AuditTargetType.CONSIGNMENT_LISTING,
            savedListing.getId(),
            "Xuất bản tin đăng ký gửi #" + savedListing.getId() + " cho thiết bị #" + item.getId(),
            Map.of("itemStatus", ConsignmentItemStatus.READY_TO_LIST.name()),
            Map.of(
                "listingStatus", savedListing.getStatus().name(),
                "itemStatus", savedItem.getStatus().name(),
                "priceVnd", savedListing.getPriceVnd())));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Tin đăng ký gửi cho " + item.getItemName() + " đã lên sàn",
            "Thiết bị đang mở bán công khai với giá " + savedListing.getPriceVnd() + " VND.",
            null));

    return buildDetailResponse(savedListing, savedItem, report);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<ConsignmentListingSummaryResponse> listPublicListings(Pageable pageable) {
    return listPublicListings(ConsignmentListingFilter.none(), pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public Page<ConsignmentListingSummaryResponse> listPublicListings(
      ConsignmentListingFilter filter, Pageable pageable) {
    Pageable effective = pageable;
    if (filter.sort() != null && !filter.sort().isBlank()) {
      Sort sort =
          switch (filter.sort().toLowerCase(java.util.Locale.ROOT)) {
            case "price" -> Sort.by(Sort.Order.asc("priceVnd"), Sort.Order.desc("id"));
            case "newest" -> Sort.by(Sort.Order.desc("publishedAt"), Sort.Order.desc("id"));
            default ->
                throw new BusinessException(
                    ErrorCode.VALIDATION_ERROR, "sort chỉ nhận giá trị price hoặc newest.");
          };
      effective = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), sort);
    }
    Page<ConsignmentListing> page =
        listingRepository.findPublic(
            ConsignmentListingStatus.ON_SALE,
            filter.filmLabId(),
            filter.minPriceVnd(),
            filter.maxPriceVnd(),
            filter.itemType(),
            filter.grade(),
            effective);
    if (page.isEmpty()) {
      return page.map(l -> null);
    }

    List<ConsignmentListing> listings = page.getContent();
    Set<Long> itemIds =
        listings.stream().map(ConsignmentListing::getConsignmentItemId).collect(Collectors.toSet());
    Set<Long> labIds =
        listings.stream().map(ConsignmentListing::getFilmLabId).collect(Collectors.toSet());

    Map<Long, ConsignmentItem> itemsById =
        itemRepository.findByIdInWithBooking(itemIds).stream()
            .collect(Collectors.toMap(ConsignmentItem::getId, Function.identity()));
    Map<Long, ConditionReport> reportsByItemId =
        reportRepository.findByConsignmentItemIdIn(itemIds).stream()
            .collect(Collectors.toMap(ConditionReport::getConsignmentItemId, Function.identity()));
    Map<Long, FilmLabBriefResponse> labsById =
        filmLabService.getLabBriefs(labIds).stream()
            .collect(Collectors.toMap(FilmLabBriefResponse::id, Function.identity()));
    Map<Long, String> firstPhotoByItem =
        itemPhotoRepository.findByConsignmentItemIdInOrderByDisplayOrderAsc(itemIds).stream()
            .filter(p -> p.getSource() == ConsignmentPhotoSource.INSPECTION)
            .collect(
                Collectors.toMap(
                    ConsignmentItemPhoto::getConsignmentItemId,
                    ConsignmentItemPhoto::getBlobKey,
                    (first, second) -> first));

    return page.map(
        listing ->
            consignmentMapper.toListingSummary(
                listing,
                itemsById.get(listing.getConsignmentItemId()),
                reportsByItemId.get(listing.getConsignmentItemId()),
                labsById.get(listing.getFilmLabId()),
                firstPhotoByItem.get(listing.getConsignmentItemId())));
  }

  @Override
  @Transactional(readOnly = true)
  public ConsignmentListingDetailResponse getPublicListingDetail(Long listingId) {
    ConsignmentListing listing =
        listingRepository
            .findById(listingId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND,
                        "Không tìm thấy tin đăng ký gửi."));
    if (listing.getStatus() != ConsignmentListingStatus.ON_SALE) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND, "Không tìm thấy tin đăng ký gửi.");
    }

    ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(listing.getConsignmentItemId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));
    ConditionReport report =
        reportRepository
            .findByConsignmentItemId(item.getId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND,
                        "Không tìm thấy biên bản kiểm định."));
    return buildDetailResponse(listing, item, report);
  }

  /** UC48: danh sách tin đăng ký gửi của Lab (mới nhất trước). */
  @Override
  @Transactional(readOnly = true)
  public Page<ConsignmentListingSummaryResponse> listLabListings(
      ConsignmentListingStatus status, Pageable pageable, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    Page<ConsignmentListing> page =
        status == null
            ? listingRepository.findByFilmLabIdOrderByCreatedAtDescIdDesc(lab.getId(), pageable)
            : listingRepository.findByFilmLabIdAndStatusOrderByCreatedAtDescIdDesc(
                lab.getId(), status, pageable);
    return mapListingSummaries(page);
  }

  /** UC48, BR-52: cập nhật tiêu đề, mô tả và hình thức nhận hàng của tin đăng. */
  @Override
  @Transactional
  public ConsignmentListingDetailResponse updateListing(
      Long listingId, UpdateConsignmentListingRequest request, AuthenticatedAccount ownerAccount) {
    if (!Boolean.TRUE.equals(request.isPickupAtLab())
        && !Boolean.TRUE.equals(request.isDeliveryAvailable())) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Tin đăng ký gửi phải hỗ trợ ít nhất một phương thức nhận thiết bị.");
    }
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentListing listing = requireOwnedListingForUpdate(listingId, lab.getId());
    requireListingNotLockedOrSold(listing);
    if (listing.getStatus() == ConsignmentListingStatus.REMOVED
        || listing.getStatus() == ConsignmentListingStatus.AWAITING_COLLECTION) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Tin đăng đã bị gỡ hoặc đang chờ người bán nhận lại nên không thể chỉnh sửa.");
    }
    if (!Objects.equals(listing.getVersion(), request.version())) {
      throw new BusinessException(
          ErrorCode.LISTING_VERSION_CONFLICT,
          "Tin đăng đã được thay đổi bởi thao tác khác. Vui lòng tải lại dữ liệu mới nhất.");
    }

    String trimmedTitle = stripRequired(request.title(), 10, 150, "Tiêu đề tin đăng");
    String trimmedDescription = stripRequired(request.description(), 50, 3000, "Mô tả tin đăng");

    Map<String, Object> before =
        Map.of(
            "title", listing.getTitle(),
            "pickupAtLab", listing.isPickupAtLab(),
            "deliveryAvailable", listing.isDeliveryAvailable());
    listing.setTitle(trimmedTitle);
    listing.setDescription(trimmedDescription);
    listing.setPickupAtLab(Boolean.TRUE.equals(request.isPickupAtLab()));
    listing.setDeliveryAvailable(Boolean.TRUE.equals(request.isDeliveryAvailable()));
    ConsignmentListing saved = listingRepository.saveAndFlush(listing);

    ConsignmentItem item = requireItemWithBooking(saved.getConsignmentItemId());
    ConditionReport report = requireConditionReport(item.getId());

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.LISTING_UPDATED,
            AuditTargetType.CONSIGNMENT_LISTING,
            saved.getId(),
            "Cập nhật thông tin tin đăng ký gửi #" + saved.getId(),
            before,
            Map.of(
                "title", saved.getTitle(),
                "pickupAtLab", saved.isPickupAtLab(),
                "deliveryAvailable", saved.isDeliveryAvailable(),
                "version", saved.getVersion())));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Tin đăng ký gửi đã được cập nhật",
            "Film Lab vừa cập nhật thông tin tin đăng cho thiết bị " + item.getItemName() + ".",
            null));

    return buildDetailResponse(saved, item, report);
  }

  /** UC48, BR-52: Film Lab đề xuất giảm giá cho tin đăng đang mở bán. */
  @Override
  @Transactional
  public PriceOfferResponse proposePriceReduction(
      Long listingId,
      ProposeListingPriceReductionRequest request,
      AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentListing listing = requireOwnedListingForUpdate(listingId, lab.getId());
    requireListingNotLockedOrSold(listing);
    if (listing.getStatus() != ConsignmentListingStatus.ON_SALE) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Chỉ có thể đề xuất giảm giá khi tin đăng đang ở trạng thái ON_SALE.");
    }
    if (request.newPriceVnd() == null
        || request.newPriceVnd() < 1
        || request.newPriceVnd() >= listing.getPriceVnd()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Giá đề xuất mới phải lớn hơn 0 và thấp hơn giá đang mở bán hiện tại.");
    }
    String trimmedJustification =
        stripRequired(request.justification(), 20, 1000, "Lý do đề xuất giảm giá");

    ConsignmentItem item = requireItemWithBooking(listing.getConsignmentItemId());
    List<PriceOffer> pendingReductions =
        priceOfferRepository.findByConsignmentItemIdAndPurposeAndStatus(
            item.getId(), PriceOfferPurpose.PRICE_REDUCTION, PriceOfferStatus.PENDING);
    if (!pendingReductions.isEmpty()) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Tin đăng đang có một đề xuất giảm giá chờ người bán phản hồi.");
    }

    int maxRounds = intParam(SystemParameterKey.PRICE_OFFER_MAX_ROUNDS, MAX_NEGOTIATION_ROUNDS);
    List<PriceOffer> existingRounds =
        priceOfferRepository
            .findByConsignmentItemIdAndPurposeAndOfferedByPartyOrderByRoundNumberDesc(
                item.getId(), PriceOfferPurpose.PRICE_REDUCTION, PriceOfferParty.LAB);
    short nextRound =
        existingRounds.isEmpty()
            ? (short) 1
            : (short) (existingRounds.getFirst().getRoundNumber() + 1);
    if (nextRound > maxRounds) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_OFFER_MAX_ROUNDS_EXCEEDED,
          "Đã vượt quá số lần đề xuất giảm giá tối đa (" + maxRounds + " vòng).");
    }

    Instant now = clock.instant();
    int responseHours =
        intParam(SystemParameterKey.PRICE_OFFER_RESPONSE_HOURS, DEFAULT_OFFER_RESPONSE_HOURS);

    PriceOffer offer = new PriceOffer();
    offer.setConsignmentItemId(item.getId());
    offer.setPurpose(PriceOfferPurpose.PRICE_REDUCTION);
    offer.setRoundNumber(nextRound);
    offer.setOfferedByParty(PriceOfferParty.LAB);
    offer.setOfferedByAccountId(ownerAccount.id());
    offer.setPriceVnd(request.newPriceVnd());
    offer.setJustification(trimmedJustification);
    offer.setStatus(PriceOfferStatus.PENDING);
    offer.setResponseDueAt(now.plus(Duration.ofHours(responseHours)));
    OfferEvaluationResponse evaluation =
        applyReferenceSnapshotToOffer(
            offer, item.getId(), request.referenceSnapshotId(), request.exceptionReason());
    PriceOffer savedOffer = priceOfferRepository.save(offer);
    queuePr02ReviewIfTriggered(savedOffer, evaluation);

    Map<String, Object> auditAfter = new LinkedHashMap<>();
    auditAfter.put("offerId", savedOffer.getId());
    auditAfter.put("newPriceVnd", savedOffer.getPriceVnd());
    auditAfter.put("roundNumber", savedOffer.getRoundNumber());
    putReferenceAuditFields(auditAfter, savedOffer);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.LISTING_PRICE_REDUCTION_PROPOSED,
            AuditTargetType.CONSIGNMENT_LISTING,
            listing.getId(),
            "Lab đề xuất giảm giá tin đăng #"
                + listing.getId()
                + " xuống "
                + savedOffer.getPriceVnd()
                + " VND",
            Map.of("priceVnd", listing.getPriceVnd()),
            auditAfter));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Film Lab đề xuất giảm giá cho " + item.getItemName(),
            "Film Lab đề xuất giảm giá bán xuống "
                + savedOffer.getPriceVnd()
                + " VND. Vui lòng xác nhận hoặc từ chối.",
            null));

    return consignmentMapper.toPriceOfferResponse(savedOffer, item);
  }

  /** UC48, BR-52: người bán chấp nhận đề xuất giảm giá của Film Lab cho tin đăng. */
  @Override
  @Transactional
  public PriceOfferResponse acceptPriceReduction(
      Long listingId, AuthenticatedAccount sellerAccount) {
    ConsignmentListing listing = requireListingForUpdate(listingId);
    ConsignmentItem item = requireItemWithBooking(listing.getConsignmentItemId());
    if (!Objects.equals(item.getBooking().getSellerAccountId(), sellerAccount.id())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND, "Không tìm thấy tin đăng ký gửi.");
    }
    requireListingNotLockedOrSold(listing);
    if (listing.getStatus() != ConsignmentListingStatus.ON_SALE) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Tin đăng không còn ở trạng thái ON_SALE để áp dụng giá mới.");
    }

    PriceOffer offer =
        priceOfferRepository
            .findFirstByConsignmentItemIdAndPurposeAndOfferedByPartyAndStatusOrderByCreatedAtDesc(
                item.getId(),
                PriceOfferPurpose.PRICE_REDUCTION,
                PriceOfferParty.LAB,
                PriceOfferStatus.PENDING)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
                        "Tin đăng không có đề xuất giảm giá nào đang chờ xác nhận."));

    Instant now = clock.instant();
    requireOfferNotExpired(offer, now);

    Long previousPrice = listing.getPriceVnd();
    offer.setStatus(PriceOfferStatus.ACCEPTED);
    offer.setRespondedAt(now);
    PriceOffer savedOffer = priceOfferRepository.save(offer);

    listing.setPriceVnd(savedOffer.getPriceVnd());
    listingRepository.save(listing);
    item.setAgreedPriceVnd(savedOffer.getPriceVnd());
    item.setPriceAgreedAt(now);
    ConsignmentItem savedItem = itemRepository.save(item);
    appendPriceAgreement(savedItem, savedOffer, savedOffer.getOfferedByAccountId(), now);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_OFFER_ACCEPTED,
            AuditTargetType.PRICE_OFFER,
            savedOffer.getId(),
            "Người bán đồng ý giảm giá tin đăng #"
                + listing.getId()
                + " từ "
                + previousPrice
                + " xuống "
                + savedOffer.getPriceVnd()
                + " VND",
            Map.of("priceVnd", previousPrice),
            Map.of(
                "priceVnd", savedOffer.getPriceVnd(),
                "offerStatus", savedOffer.getStatus().name())));

    Long labOwnerId =
        filmLabService.getLabForOrdering(item.getBooking().getFilmLabId()).ownerAccountId();
    eventPublisher.publishEvent(
        new NotificationEvent(
            labOwnerId,
            NotificationType.MARKETPLACE,
            "Người bán đồng ý giảm giá cho " + item.getItemName(),
            "Giá bán tin đăng #"
                + listing.getId()
                + " đã được cập nhật thành "
                + savedOffer.getPriceVnd()
                + " VND.",
            null));

    return consignmentMapper.toPriceOfferResponse(savedOffer, savedItem);
  }

  /** UC48, BR-52: người bán từ chối đề xuất giảm giá, giữ nguyên giá hiện tại. */
  @Override
  @Transactional
  public PriceOfferResponse rejectPriceReduction(
      Long listingId, RejectPriceOfferRequest request, AuthenticatedAccount sellerAccount) {
    ConsignmentListing listing = requireListingForUpdate(listingId);
    ConsignmentItem item = requireItemWithBooking(listing.getConsignmentItemId());
    if (!Objects.equals(item.getBooking().getSellerAccountId(), sellerAccount.id())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND, "Không tìm thấy tin đăng ký gửi.");
    }

    PriceOffer offer =
        priceOfferRepository
            .findFirstByConsignmentItemIdAndPurposeAndOfferedByPartyAndStatusOrderByCreatedAtDesc(
                item.getId(),
                PriceOfferPurpose.PRICE_REDUCTION,
                PriceOfferParty.LAB,
                PriceOfferStatus.PENDING)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
                        "Tin đăng không có đề xuất giảm giá nào đang chờ xác nhận."));

    Instant now = clock.instant();
    requireOfferNotExpired(offer, now);

    offer.setStatus(PriceOfferStatus.REJECTED);
    offer.setRespondedAt(now);
    PriceOffer savedOffer = priceOfferRepository.save(offer);

    String reasonText = request != null && request.reason() != null ? request.reason().strip() : "";
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_OFFER_REJECTED,
            AuditTargetType.PRICE_OFFER,
            savedOffer.getId(),
            reasonText.isEmpty()
                ? "Người bán từ chối đề xuất giảm giá cho tin đăng #" + listing.getId()
                : "Người bán từ chối đề xuất giảm giá: " + reasonText,
            Map.of("offerStatus", PriceOfferStatus.PENDING.name()),
            Map.of(
                "offerStatus", savedOffer.getStatus().name(),
                "priceVnd", listing.getPriceVnd())));

    Long labOwnerId =
        filmLabService.getLabForOrdering(item.getBooking().getFilmLabId()).ownerAccountId();
    eventPublisher.publishEvent(
        new NotificationEvent(
            labOwnerId,
            NotificationType.MARKETPLACE,
            "Người bán từ chối giảm giá cho " + item.getItemName(),
            "Giá bán tin đăng #"
                + listing.getId()
                + " vẫn được giữ nguyên ở mức "
                + listing.getPriceVnd()
                + " VND.",
            null));

    return consignmentMapper.toPriceOfferResponse(savedOffer, item);
  }

  /** UC48: Film Lab tạm ẩn tin đăng đang mở bán và tự thu hồi đề xuất giảm giá đang chờ. */
  @Override
  @Transactional
  public ConsignmentListingDetailResponse hideListing(
      Long listingId, ListingReasonRequest request, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentListing listing = requireOwnedListingForUpdate(listingId, lab.getId());
    requireListingNotLockedOrSold(listing);
    if (listing.getStatus() != ConsignmentListingStatus.ON_SALE
        && listing.getStatus() != ConsignmentListingStatus.DRAFT) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Tin đăng không ở trạng thái cho phép tạm ẩn.");
    }

    String trimmedReason = stripRequired(request.reason(), 10, 500, "Lý do ẩn tin đăng");
    ConsignmentListingStatus beforeStatus = listing.getStatus();
    Instant now = clock.instant();

    listing.setStatus(ConsignmentListingStatus.HIDDEN);
    listing.setHiddenReason(trimmedReason);
    ConsignmentListing saved = listingRepository.saveAndFlush(listing);

    withdrawPendingPriceReductions(saved.getConsignmentItemId(), now);
    ConsignmentItem item = requireItemWithBooking(saved.getConsignmentItemId());
    ConditionReport report = requireConditionReport(item.getId());

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.LISTING_HIDDEN,
            AuditTargetType.CONSIGNMENT_LISTING,
            saved.getId(),
            trimmedReason,
            Map.of("status", beforeStatus.name()),
            Map.of("status", saved.getStatus().name(), "hiddenReason", trimmedReason)));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Tin đăng ký gửi tạm ẩn",
            "Film Lab đã tạm ẩn tin đăng cho thiết bị "
                + item.getItemName()
                + ". Lý do: "
                + trimmedReason,
            null));

    return buildDetailResponse(saved, item, report);
  }

  /** UC48: Film Lab mở lại tin đăng đang HIDDEN nếu chưa hết hạn và thiết bị chưa chờ hoàn trả. */
  @Override
  @Transactional
  public ConsignmentListingDetailResponse unhideListing(
      Long listingId, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentListing listing = requireOwnedListingForUpdate(listingId, lab.getId());
    if (listing.getStatus() != ConsignmentListingStatus.HIDDEN) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Chỉ có thể mở bán lại tin đăng đang ở trạng thái HIDDEN.");
    }
    Instant now = clock.instant();
    if (!listing.getExpiresAt().isAfter(now)) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Tin đăng đã hết thời hạn ký gửi nên không thể mở bán lại.");
    }
    ConsignmentItem item = requireItemWithBooking(listing.getConsignmentItemId());
    if (item.getStatus() == ConsignmentItemStatus.AWAITING_COLLECTION
        || item.getStatus() == ConsignmentItemStatus.COLLECTED
        || item.getStatus() == ConsignmentItemStatus.LOST_OR_DAMAGED
        || item.getStatus() == ConsignmentItemStatus.CANCELLED) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Thiết bị ký gửi không còn đủ điều kiện mở bán lại.");
    }

    listing.setStatus(ConsignmentListingStatus.ON_SALE);
    listing.setHiddenReason(null);
    ConsignmentListing saved = listingRepository.saveAndFlush(listing);
    ConditionReport report = requireConditionReport(item.getId());

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.LISTING_UPDATED,
            AuditTargetType.CONSIGNMENT_LISTING,
            saved.getId(),
            "Mở bán lại tin đăng ký gửi #" + saved.getId(),
            Map.of("status", ConsignmentListingStatus.HIDDEN.name()),
            Map.of("status", saved.getStatus().name())));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Tin đăng ký gửi đã mở bán lại",
            "Film Lab đã mở bán lại tin đăng cho thiết bị " + item.getItemName() + ".",
            null));

    return buildDetailResponse(saved, item, report);
  }

  /** UC48: Film Lab gỡ tin đăng vĩnh viễn và chuyển thiết bị sang chờ người bán nhận lại. */
  @Override
  @Transactional
  public ConsignmentListingDetailResponse removeListing(
      Long listingId, ListingReasonRequest request, AuthenticatedAccount ownerAccount) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccount.id());
    ConsignmentListing listing = requireOwnedListingForUpdate(listingId, lab.getId());
    requireListingNotLockedOrSold(listing);
    if (listing.getStatus() == ConsignmentListingStatus.REMOVED
        || listing.getStatus() == ConsignmentListingStatus.AWAITING_COLLECTION) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT, "Tin đăng đã được gỡ trước đó.");
    }

    String trimmedReason = stripRequired(request.reason(), 10, 500, "Lý do gỡ tin đăng");
    ConsignmentListingStatus beforeStatus = listing.getStatus();
    Instant now = clock.instant();

    listing.setStatus(ConsignmentListingStatus.REMOVED);
    listing.setHiddenReason(trimmedReason);
    ConsignmentListing saved = listingRepository.saveAndFlush(listing);

    withdrawPendingPriceReductions(saved.getConsignmentItemId(), now);

    ConsignmentItem item = requireItemWithBooking(saved.getConsignmentItemId());
    int collectionDays =
        intParam(SystemParameterKey.CONSIGNMENT_COLLECTION_DAYS, COLLECTION_WINDOW_DAYS);
    item.setStatus(ConsignmentItemStatus.AWAITING_COLLECTION);
    item.setClosingReason(ConsignmentClosingReason.WITHDRAWN_BY_SELLER);
    item.setCollectionDueAt(now.plus(Duration.ofDays(collectionDays)));
    ConsignmentItem savedItem = itemRepository.save(item);
    ConditionReport report = requireConditionReport(savedItem.getId());

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.LISTING_REMOVED,
            AuditTargetType.CONSIGNMENT_LISTING,
            saved.getId(),
            trimmedReason,
            Map.of("status", beforeStatus.name()),
            Map.of(
                "status", saved.getStatus().name(),
                "itemStatus", savedItem.getStatus().name(),
                "hiddenReason", trimmedReason)));

    eventPublisher.publishEvent(
        new NotificationEvent(
            savedItem.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Tin đăng ký gửi đã bị gỡ",
            "Film Lab đã gỡ tin đăng cho thiết bị "
                + savedItem.getItemName()
                + ". Vui lòng tới Lab nhận lại thiết bị trong vòng "
                + collectionDays
                + " ngày.",
            null));

    return buildDetailResponse(saved, savedItem, report);
  }

  /**
   * UC65, BR-53: xử lý 3 mốc hết hạn ký gửi theo từng tin đăng trong giao dịch {@code REQUIRES_NEW}
   * độc lập, khoá {@code FOR UPDATE} để chống trùng lặp và bỏ qua {@code LOCKED}/{@code SOLD}.
   */
  @Override
  public int processConsignmentExpiries() {
    Instant now = clock.instant();
    int periodDays =
        intParam(SystemParameterKey.CONSIGNMENT_PERIOD_DAYS, DEFAULT_CONSIGNMENT_PERIOD_DAYS);
    int reminderDay =
        intParam(SystemParameterKey.CONSIGNMENT_REMINDER_DAY, DEFAULT_CONSIGNMENT_REMINDER_DAY);
    int responseDays =
        intParam(SystemParameterKey.CONSIGNMENT_EXPIRY_RESPONSE_DAYS, DEFAULT_EXPIRY_RESPONSE_DAYS);
    int collectionDays =
        intParam(SystemParameterKey.CONSIGNMENT_COLLECTION_DAYS, COLLECTION_WINDOW_DAYS);
    int reminderLeadDays = Math.max(1, periodDays - reminderDay);
    Instant reminderThreshold = now.plus(Duration.ofDays(reminderLeadDays));

    TransactionTemplate requiresNew = new TransactionTemplate(transactionManager);
    requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

    int processed = 0;

    List<Long> reminderIds =
        listingRepository.findIdsNeedingExpiryReminder(
            ConsignmentListingStatus.ON_SALE, now, reminderThreshold);
    for (Long listingId : reminderIds) {
      Boolean done =
          requiresNew.execute(
              status -> sendExpiryReminderInTx(listingId, now, reminderThreshold));
      if (Boolean.TRUE.equals(done)) {
        processed++;
      }
    }

    List<Long> windowIds =
        listingRepository.findIdsNeedingExpiryWindow(ConsignmentListingStatus.ON_SALE, now);
    for (Long listingId : windowIds) {
      Boolean done =
          requiresNew.execute(status -> openExpiryWindowInTx(listingId, now, responseDays));
      if (Boolean.TRUE.equals(done)) {
        processed++;
      }
    }

    List<Long> overdueIds =
        listingRepository.findIdsPastExpiryResponseWindow(ConsignmentListingStatus.ON_SALE, now);
    for (Long listingId : overdueIds) {
      Boolean done =
          requiresNew.execute(status -> autoHideExpiredListingInTx(listingId, now, collectionDays));
      if (Boolean.TRUE.equals(done)) {
        processed++;
      }
    }

    return processed;
  }

  /**
   * UC65, BR-53: người bán chọn phương án xử lý trong cửa sổ 7 ngày khi tin đăng đến hạn 60 ngày.
   */
  @Override
  @Transactional
  public ConsignmentListingDetailResponse submitExpiryChoice(
      Long listingId, ConsignmentExpiryChoiceRequest request, AuthenticatedAccount sellerAccount) {
    ConsignmentListing listing = requireListingForUpdate(listingId);
    ConsignmentItem item = requireItemWithBooking(listing.getConsignmentItemId());
    if (!Objects.equals(item.getBooking().getSellerAccountId(), sellerAccount.id())) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND, "Không tìm thấy tin đăng ký gửi.");
    }
    requireListingNotLockedOrSold(listing);
    if (listing.getStatus() != ConsignmentListingStatus.ON_SALE) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Tin đăng không ở trạng thái đang mở bán để chọn phương án gia hạn.");
    }

    Instant now = clock.instant();
    if (listing.getExpiryResponseDueAt() == null
        || now.isAfter(listing.getExpiryResponseDueAt())
        || listing.getExpiryChoice() != null) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Tin đăng hiện không trong thời hạn chọn phương án hết hạn ký gửi hoặc đã được xử lý.");
    }

    Long labOwnerId =
        filmLabService.getLabForOrdering(item.getBooking().getFilmLabId()).ownerAccountId();

    switch (request.choice()) {
      case EXTEND -> {
        int extensionDays =
            intParam(
                SystemParameterKey.CONSIGNMENT_EXTENSION_DAYS, DEFAULT_CONSIGNMENT_EXTENSION_DAYS);
        Instant previousExpiresAt = listing.getExpiresAt();
        Instant base = previousExpiresAt.isAfter(now) ? previousExpiresAt : now;
        listing.setExpiresAt(base.plus(Duration.ofDays(extensionDays)));
        listing.setExtensionCount((short) (listing.getExtensionCount() + 1));
        listing.setExpiryResponseDueAt(null);
        listing.setReminderSentAt(null);
        listing.setExpiryChoice(null);
        ConsignmentListing saved = listingRepository.saveAndFlush(listing);

        auditLogService.recordSuccess(
            new AuditEntry(
                AuditAction.LISTING_UPDATED,
                AuditTargetType.CONSIGNMENT_LISTING,
                saved.getId(),
                "Người bán gia hạn tin đăng ký gửi thêm " + extensionDays + " ngày",
                Map.of("expiresAt", previousExpiresAt.toString()),
                Map.of(
                    "expiresAt", saved.getExpiresAt().toString(),
                    "extensionCount", saved.getExtensionCount(),
                    "expiryChoice", ConsignmentExpiryChoice.EXTEND.name())));

        eventPublisher.publishEvent(
            new NotificationEvent(
                labOwnerId,
                NotificationType.MARKETPLACE,
                "Người bán đã gia hạn ký gửi cho " + item.getItemName(),
                "Tin đăng #"
                    + saved.getId()
                    + " đã được gia hạn thêm "
                    + extensionDays
                    + " ngày.",
                null));
        return buildDetailResponse(saved, item, requireConditionReport(item.getId()));
      }
      case REDUCE_PRICE -> {
        if (request.newPriceVnd() == null
            || request.newPriceVnd() < 1
            || request.newPriceVnd() >= listing.getPriceVnd()) {
          throw new BusinessException(
              ErrorCode.VALIDATION_ERROR,
              "Giá đề xuất mới phải lớn hơn 0 và thấp hơn giá bán hiện tại ("
                  + listing.getPriceVnd()
                  + " VND).");
        }
        List<PriceOffer> existingPending =
            priceOfferRepository.findByConsignmentItemIdAndPurposeAndStatus(
                item.getId(), PriceOfferPurpose.EXPIRY_REDUCTION, PriceOfferStatus.PENDING);
        if (!existingPending.isEmpty()) {
          throw new BusinessException(
              ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
              "Tin đăng đã có đề xuất giảm giá khi hết hạn đang chờ Film Lab duyệt.");
        }
        List<PriceOffer> previousOffers =
            priceOfferRepository
                .findByConsignmentItemIdAndPurposeAndOfferedByPartyOrderByRoundNumberDesc(
                    item.getId(), PriceOfferPurpose.EXPIRY_REDUCTION, PriceOfferParty.SELLER);
        int maxRounds = intParam(SystemParameterKey.PRICE_OFFER_MAX_ROUNDS, MAX_NEGOTIATION_ROUNDS);
        short nextRound =
            previousOffers.isEmpty()
                ? (short) 1
                : (short) (previousOffers.get(0).getRoundNumber() + 1);
        if (nextRound > maxRounds) {
          throw new BusinessException(
              ErrorCode.CONSIGNMENT_OFFER_MAX_ROUNDS_EXCEEDED,
              "Đã đạt số vòng đề xuất giảm giá tối đa (" + maxRounds + " vòng).");
        }
        String justification =
            request.justification() == null || request.justification().isBlank()
                ? DEFAULT_EXPIRY_REDUCTION_JUSTIFICATION
                : stripRequired(request.justification(), 1, 500, "Lý do đề xuất giảm giá");
        int responseHours =
            intParam(SystemParameterKey.PRICE_OFFER_RESPONSE_HOURS, DEFAULT_OFFER_RESPONSE_HOURS);

        PriceOffer offer = new PriceOffer();
        offer.setConsignmentItemId(item.getId());
        offer.setPurpose(PriceOfferPurpose.EXPIRY_REDUCTION);
        offer.setRoundNumber(nextRound);
        offer.setOfferedByParty(PriceOfferParty.SELLER);
        offer.setOfferedByAccountId(sellerAccount.id());
        offer.setPriceVnd(request.newPriceVnd());
        offer.setJustification(justification);
        offer.setStatus(PriceOfferStatus.PENDING);
        offer.setResponseDueAt(now.plus(Duration.ofHours(responseHours)));
        PriceOffer savedOffer = priceOfferRepository.save(offer);

        listing.setExpiryChoice(ConsignmentExpiryChoice.REDUCE_PRICE);
        ConsignmentListing saved = listingRepository.saveAndFlush(listing);

        auditLogService.recordSuccess(
            new AuditEntry(
                AuditAction.CONSIGNMENT_OFFER_CREATED,
                AuditTargetType.PRICE_OFFER,
                savedOffer.getId(),
                "Người bán đề xuất giảm giá khi hết hạn ký gửi xuống "
                    + savedOffer.getPriceVnd()
                    + " VND cho tin đăng #"
                    + saved.getId(),
                Map.of("priceVnd", saved.getPriceVnd()),
                Map.of(
                    "proposedPriceVnd", savedOffer.getPriceVnd(),
                    "purpose", PriceOfferPurpose.EXPIRY_REDUCTION.name(),
                    "roundNumber", savedOffer.getRoundNumber())));

        eventPublisher.publishEvent(
            new NotificationEvent(
                labOwnerId,
                NotificationType.MARKETPLACE,
                "Người bán đề xuất giảm giá khi hết hạn ký gửi",
                "Người bán đề xuất giảm giá thiết bị "
                    + item.getItemName()
                    + " xuống "
                    + savedOffer.getPriceVnd()
                    + " VND để tiếp tục gia hạn tin đăng #"
                    + saved.getId()
                    + ".",
                null));
        return buildDetailResponse(saved, item, requireConditionReport(item.getId()));
      }
      case TAKE_BACK -> {
        int collectionDays =
            intParam(SystemParameterKey.CONSIGNMENT_COLLECTION_DAYS, COLLECTION_WINDOW_DAYS);
        listing.setExpiryChoice(ConsignmentExpiryChoice.TAKE_BACK);
        listing.setStatus(ConsignmentListingStatus.HIDDEN);
        listing.setHiddenReason(EXPIRED_HIDDEN_REASON);
        ConsignmentListing saved = listingRepository.saveAndFlush(listing);

        withdrawPendingPriceReductions(saved.getConsignmentItemId(), now);

        item.setStatus(ConsignmentItemStatus.AWAITING_COLLECTION);
        item.setClosingReason(ConsignmentClosingReason.TAKEN_BACK_AT_EXPIRY);
        item.setCollectionDueAt(now.plus(Duration.ofDays(collectionDays)));
        ConsignmentItem savedItem = itemRepository.save(item);

        auditLogService.recordSuccess(
            new AuditEntry(
                AuditAction.LISTING_HIDDEN,
                AuditTargetType.CONSIGNMENT_LISTING,
                saved.getId(),
                "Người bán chọn nhận lại thiết bị khi hết hạn ký gửi",
                Map.of("status", ConsignmentListingStatus.ON_SALE.name()),
                Map.of(
                    "status", saved.getStatus().name(),
                    "itemStatus", savedItem.getStatus().name(),
                    "expiryChoice", ConsignmentExpiryChoice.TAKE_BACK.name())));

        eventPublisher.publishEvent(
            new NotificationEvent(
                labOwnerId,
                NotificationType.MARKETPLACE,
                "Người bán yêu cầu nhận lại thiết bị hết hạn ký gửi",
                "Người bán đã chọn nhận lại thiết bị "
                    + savedItem.getItemName()
                    + " (tin đăng #"
                    + saved.getId()
                    + "). Thiết bị đã chuyển sang chờ nhận lại.",
                null));
        return buildDetailResponse(saved, savedItem, requireConditionReport(savedItem.getId()));
      }
    }
    throw new BusinessException(
        ErrorCode.VALIDATION_ERROR, "Phương án xử lý hết hạn ký gửi không hợp lệ.");
  }

  private PriceOfferResponse acceptExpiryReductionOfferByLab(
      PriceOffer offer, ConsignmentItem item, Long labAccountId, Instant now) {
    ConsignmentListing listing =
        listingRepository
            .findByConsignmentItemId(item.getId())
            .flatMap(found -> listingRepository.findByIdForUpdate(found.getId()))
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND, "Không tìm thấy tin đăng ký gửi."));
    requireListingNotLockedOrSold(listing);
    if (listing.getStatus() != ConsignmentListingStatus.ON_SALE) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Tin đăng không còn ở trạng thái ON_SALE để áp dụng giá giảm.");
    }

    int extensionDays =
        intParam(SystemParameterKey.CONSIGNMENT_EXTENSION_DAYS, DEFAULT_CONSIGNMENT_EXTENSION_DAYS);
    Long previousPrice = listing.getPriceVnd();
    Instant previousExpiresAt = listing.getExpiresAt();
    Instant base = previousExpiresAt.isAfter(now) ? previousExpiresAt : now;

    offer.setStatus(PriceOfferStatus.ACCEPTED);
    offer.setRespondedAt(now);
    PriceOffer savedOffer = priceOfferRepository.save(offer);

    listing.setPriceVnd(savedOffer.getPriceVnd());
    listing.setExpiresAt(base.plus(Duration.ofDays(extensionDays)));
    listing.setExtensionCount((short) (listing.getExtensionCount() + 1));
    listing.setExpiryResponseDueAt(null);
    listing.setReminderSentAt(null);
    listing.setExpiryChoice(null);
    listingRepository.saveAndFlush(listing);

    item.setAgreedPriceVnd(savedOffer.getPriceVnd());
    item.setPriceAgreedAt(now);
    ConsignmentItem savedItem = itemRepository.save(item);
    appendPriceAgreement(savedItem, savedOffer, labAccountId, now);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_OFFER_ACCEPTED,
            AuditTargetType.PRICE_OFFER,
            savedOffer.getId(),
            "Lab đồng ý giảm giá hết hạn ký gửi từ "
                + previousPrice
                + " xuống "
                + savedOffer.getPriceVnd()
                + " VND và gia hạn thêm "
                + extensionDays
                + " ngày",
            Map.of(
                "priceVnd", previousPrice,
                "expiresAt", previousExpiresAt.toString()),
            Map.of(
                "priceVnd", savedOffer.getPriceVnd(),
                "expiresAt", listing.getExpiresAt().toString(),
                "extensionCount", listing.getExtensionCount())));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Film Lab đồng ý giảm giá và gia hạn cho " + item.getItemName(),
            "Tin đăng #"
                + listing.getId()
                + " đã cập nhật giá mới "
                + savedOffer.getPriceVnd()
                + " VND và được gia hạn thêm "
                + extensionDays
                + " ngày.",
            null));

    return consignmentMapper.toPriceOfferResponse(savedOffer, savedItem);
  }

  private PriceOfferResponse rejectExpiryReductionOfferByLab(
      PriceOffer offer, ConsignmentItem item, RejectPriceOfferRequest request, Instant now) {
    ConsignmentListing listing =
        listingRepository
            .findByConsignmentItemId(item.getId())
            .flatMap(found -> listingRepository.findByIdForUpdate(found.getId()))
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND, "Không tìm thấy tin đăng ký gửi."));
    requireListingNotLockedOrSold(listing);

    offer.setStatus(PriceOfferStatus.REJECTED);
    offer.setRespondedAt(now);
    PriceOffer savedOffer = priceOfferRepository.save(offer);

    int collectionDays =
        intParam(SystemParameterKey.CONSIGNMENT_COLLECTION_DAYS, COLLECTION_WINDOW_DAYS);
    listing.setStatus(ConsignmentListingStatus.HIDDEN);
    listing.setHiddenReason(EXPIRED_HIDDEN_REASON);
    listingRepository.saveAndFlush(listing);

    item.setStatus(ConsignmentItemStatus.AWAITING_COLLECTION);
    item.setClosingReason(ConsignmentClosingReason.EXPIRED_NO_RESPONSE);
    item.setCollectionDueAt(now.plus(Duration.ofDays(collectionDays)));
    ConsignmentItem savedItem = itemRepository.save(item);

    String reasonText = request != null && request.reason() != null ? request.reason().strip() : "";
    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_OFFER_REJECTED,
            AuditTargetType.PRICE_OFFER,
            savedOffer.getId(),
            reasonText.isEmpty()
                ? "Lab từ chối đề xuất giảm giá hết hạn ký gửi cho tin đăng #" + listing.getId()
                : "Lab từ chối đề xuất giảm giá hết hạn ký gửi: " + reasonText,
            Map.of("offerStatus", PriceOfferStatus.PENDING.name()),
            Map.of(
                "offerStatus", savedOffer.getStatus().name(),
                "listingStatus", listing.getStatus().name(),
                "itemStatus", savedItem.getStatus().name())));

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Film Lab từ chối đề xuất giảm giá cho " + item.getItemName(),
            "Tin đăng #"
                + listing.getId()
                + " đã tạm ẩn do hết hạn ký gửi. Vui lòng tới Lab nhận lại thiết bị trong vòng "
                + collectionDays
                + " ngày.",
            null));

    return consignmentMapper.toPriceOfferResponse(savedOffer, savedItem);
  }

  private boolean sendExpiryReminderInTx(Long listingId, Instant now, Instant reminderThreshold) {
    ConsignmentListing listing = listingRepository.findByIdForUpdate(listingId).orElse(null);
    if (listing == null
        || listing.getStatus() != ConsignmentListingStatus.ON_SALE
        || listing.getReminderSentAt() != null
        || !listing.getExpiresAt().isAfter(now)
        || listing.getExpiresAt().isAfter(reminderThreshold)) {
      return false;
    }
    ConsignmentItem item = itemRepository.findByIdWithBooking(listing.getConsignmentItemId()).orElse(null);
    if (item == null) {
      return false;
    }
    listing.setReminderSentAt(now);
    listingRepository.saveAndFlush(listing);

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Thiết bị ký gửi sắp hết hạn (MSG37)",
            "Tin đăng ký gửi cho thiết bị "
                + item.getItemName()
                + " sắp hết hạn ký gửi. Vui lòng chuẩn bị lựa chọn gia hạn, giảm giá hoặc nhận lại thiết bị.",
            null));
    return true;
  }

  private boolean openExpiryWindowInTx(Long listingId, Instant now, int responseDays) {
    ConsignmentListing listing = listingRepository.findByIdForUpdate(listingId).orElse(null);
    if (listing == null
        || listing.getStatus() != ConsignmentListingStatus.ON_SALE
        || listing.getExpiryResponseDueAt() != null
        || listing.getExpiresAt().isAfter(now)) {
      return false;
    }
    ConsignmentItem item = itemRepository.findByIdWithBooking(listing.getConsignmentItemId()).orElse(null);
    if (item == null) {
      return false;
    }
    listing.setExpiryResponseDueAt(now.plus(Duration.ofDays(responseDays)));
    listingRepository.saveAndFlush(listing);

    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Tin đăng ký gửi đã đến hạn lựa chọn",
            "Tin đăng cho thiết bị "
                + item.getItemName()
                + " đã hết kỳ ký gửi 60 ngày. Vui lòng chọn gia hạn, giảm giá hoặc nhận lại thiết bị trong vòng "
                + responseDays
                + " ngày.",
            null));
    return true;
  }

  private boolean autoHideExpiredListingInTx(Long listingId, Instant now, int collectionDays) {
    ConsignmentListing listing = listingRepository.findByIdForUpdate(listingId).orElse(null);
    if (listing == null
        || listing.getStatus() != ConsignmentListingStatus.ON_SALE
        || listing.getExpiryResponseDueAt() == null
        || listing.getExpiryChoice() != null
        || !now.isAfter(listing.getExpiryResponseDueAt())) {
      return false;
    }
    ConsignmentItem item = itemRepository.findByIdWithBooking(listing.getConsignmentItemId()).orElse(null);
    if (item == null) {
      return false;
    }
    listing.setStatus(ConsignmentListingStatus.HIDDEN);
    listing.setHiddenReason(EXPIRED_HIDDEN_REASON);
    listingRepository.saveAndFlush(listing);

    withdrawPendingPriceReductions(listing.getConsignmentItemId(), now);

    item.setStatus(ConsignmentItemStatus.AWAITING_COLLECTION);
    item.setClosingReason(ConsignmentClosingReason.EXPIRED_NO_RESPONSE);
    item.setCollectionDueAt(now.plus(Duration.ofDays(collectionDays)));
    itemRepository.save(item);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.LISTING_HIDDEN,
            AuditTargetType.CONSIGNMENT_LISTING,
            listing.getId(),
            EXPIRED_HIDDEN_REASON,
            Map.of("status", ConsignmentListingStatus.ON_SALE.name()),
            Map.of(
                "status", ConsignmentListingStatus.HIDDEN.name(),
                "itemStatus", ConsignmentItemStatus.AWAITING_COLLECTION.name(),
                "hiddenReason", EXPIRED_HIDDEN_REASON)));

    Long labOwnerId =
        filmLabService.getLabForOrdering(item.getBooking().getFilmLabId()).ownerAccountId();
    eventPublisher.publishEvent(
        new NotificationEvent(
            item.getBooking().getSellerAccountId(),
            NotificationType.MARKETPLACE,
            "Tin đăng ký gửi đã tự động ẩn do hết hạn",
            "Tin đăng cho thiết bị "
                + item.getItemName()
                + " đã bị ẩn ("
                + EXPIRED_HIDDEN_REASON
                + "). Vui lòng tới Lab nhận lại thiết bị trong vòng "
                + collectionDays
                + " ngày.",
            null));
    eventPublisher.publishEvent(
        new NotificationEvent(
            labOwnerId,
            NotificationType.MARKETPLACE,
            "Tin đăng ký gửi tự động ẩn do hết hạn",
            "Tin đăng #"
                + listing.getId()
                + " cho thiết bị "
                + item.getItemName()
                + " đã quá hạn phản hồi và chuyển sang chờ người bán nhận lại.",
            null));
    return true;
  }

  private Page<ConsignmentListingSummaryResponse> mapListingSummaries(
      Page<ConsignmentListing> page) {
    if (page.isEmpty()) {
      return page.map(l -> null);
    }
    List<ConsignmentListing> listings = page.getContent();
    Set<Long> itemIds =
        listings.stream().map(ConsignmentListing::getConsignmentItemId).collect(Collectors.toSet());
    Set<Long> labIds =
        listings.stream().map(ConsignmentListing::getFilmLabId).collect(Collectors.toSet());

    Map<Long, ConsignmentItem> itemsById =
        itemRepository.findByIdInWithBooking(itemIds).stream()
            .collect(Collectors.toMap(ConsignmentItem::getId, Function.identity()));
    Map<Long, ConditionReport> reportsByItemId =
        reportRepository.findByConsignmentItemIdIn(itemIds).stream()
            .collect(Collectors.toMap(ConditionReport::getConsignmentItemId, Function.identity()));
    Map<Long, FilmLabBriefResponse> labsById =
        filmLabService.getLabBriefs(labIds).stream()
            .collect(Collectors.toMap(FilmLabBriefResponse::id, Function.identity()));
    Map<Long, String> firstPhotoByItem =
        itemPhotoRepository.findByConsignmentItemIdInOrderByDisplayOrderAsc(itemIds).stream()
            .filter(p -> p.getSource() == ConsignmentPhotoSource.INSPECTION)
            .collect(
                Collectors.toMap(
                    ConsignmentItemPhoto::getConsignmentItemId,
                    ConsignmentItemPhoto::getBlobKey,
                    (first, second) -> first));

    return page.map(
        listing ->
            consignmentMapper.toListingSummary(
                listing,
                itemsById.get(listing.getConsignmentItemId()),
                reportsByItemId.get(listing.getConsignmentItemId()),
                labsById.get(listing.getFilmLabId()),
                firstPhotoByItem.get(listing.getConsignmentItemId())));
  }

  private ConsignmentListing requireListingForUpdate(Long listingId) {
    return listingRepository
        .findByIdForUpdate(listingId)
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND, "Không tìm thấy tin đăng ký gửi."));
  }

  private ConsignmentListing requireOwnedListingForUpdate(Long listingId, Long filmLabId) {
    ConsignmentListing listing = requireListingForUpdate(listingId);
    if (!Objects.equals(listing.getFilmLabId(), filmLabId)) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND, "Không tìm thấy tin đăng ký gửi.");
    }
    return listing;
  }

  private static void requireListingNotLockedOrSold(ConsignmentListing listing) {
    if (listing.getStatus() == ConsignmentListingStatus.LOCKED
        || listing.getStatus() == ConsignmentListingStatus.SOLD) {
      throw new BusinessException(
          ErrorCode.LISTING_LOCKED,
          "Tin đăng đang trong giao dịch mua hoặc đã bán nên không thể chỉnh sửa hoặc gỡ bỏ.");
    }
  }

  private void withdrawPendingPriceReductions(Long consignmentItemId, Instant now) {
    List<PriceOffer> pending =
        priceOfferRepository.findByConsignmentItemIdAndPurposeAndStatus(
            consignmentItemId, PriceOfferPurpose.PRICE_REDUCTION, PriceOfferStatus.PENDING);
    for (PriceOffer offer : pending) {
      offer.setStatus(PriceOfferStatus.WITHDRAWN);
      offer.setRespondedAt(now);
      priceOfferRepository.save(offer);
    }
  }

  private ConditionReport requireConditionReport(Long itemId) {
    return reportRepository
        .findByConsignmentItemId(itemId)
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy biên bản kiểm định."));
  }

  private ConsignmentListingDetailResponse buildDetailResponse(
      ConsignmentListing listing, ConsignmentItem item, ConditionReport report) {
    List<ConditionReportCheck> checks =
        reportCheckRepository.findByIdConditionReportId(report.getId());
    List<ConsignmentItemPhoto> photos =
        itemPhotoRepository.findByConsignmentItemIdAndSourceOrderByDisplayOrderAsc(
            item.getId(), ConsignmentPhotoSource.INSPECTION);
    ConditionReportResponse reportDto =
        consignmentMapper.toReportResponse(report, item, checks, photos);
    FilmLabBriefResponse labBrief =
        filmLabService.getLabBriefs(List.of(listing.getFilmLabId())).stream()
            .findFirst()
            .orElse(null);
    return consignmentMapper.toListingDetail(listing, item, labBrief, reportDto);
  }

  private static String stripRequired(String raw, int min, int max, String label) {
    String stripped = raw == null ? "" : raw.strip();
    if (stripped.length() < min || stripped.length() > max) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          label + " phải có độ dài từ " + min + " đến " + max + " ký tự.");
    }
    return stripped;
  }

  /**
   * UC47, UC48, BR-52: ghi thêm phiên bản mới (append-only) vào {@code
   * consignment_price_agreements} mỗi khi Lab và Người bán đạt thỏa thuận giá bán.
   */
  private void appendPriceAgreement(
      ConsignmentItem item, PriceOffer acceptedOffer, Long labAccountId, Instant agreedAt) {
    if (priceAgreementRepository == null) {
      return;
    }
    short nextVersion =
        priceAgreementRepository
            .findTopByConsignmentItemIdOrderByVersionNumberDesc(item.getId())
            .map(latest -> (short) (latest.getVersionNumber() + 1))
            .orElse((short) 1);
    ConsignmentPriceAgreement agreement = new ConsignmentPriceAgreement();
    agreement.setConsignmentItemId(item.getId());
    agreement.setPriceOfferId(acceptedOffer.getId());
    agreement.setReferenceSnapshotId(acceptedOffer.getReferenceSnapshotId());
    agreement.setVersionNumber(nextVersion);
    agreement.setAgreedPriceVnd(acceptedOffer.getPriceVnd());
    agreement.setAgreedByLabAccountId(labAccountId);
    agreement.setAgreedBySellerAccountId(item.getBooking().getSellerAccountId());
    agreement.setAgreedAt(agreedAt);
    priceAgreementRepository.save(agreement);
  }

  private OfferEvaluationResponse applyReferenceSnapshotToOffer(
      PriceOffer offer,
      Long consignmentItemId,
      Long referenceSnapshotId,
      String rawExceptionReason) {
    if (referenceSnapshotId == null || referencePriceEngineService == null) {
      return null;
    }
    ReferencePriceSnapshotResponse snapshot =
        referencePriceEngineService.getSnapshot(referenceSnapshotId);
    if (!Objects.equals(snapshot.consignmentItemId(), consignmentItemId)) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Bản chụp giá tham khảo #"
              + referenceSnapshotId
              + " không thuộc thiết bị ký gửi #"
              + consignmentItemId
              + ".");
    }
    OfferEvaluationResponse evaluation =
        referencePriceEngineService.evaluateOfferAgainstSnapshot(
            referenceSnapshotId, offer.getPriceVnd());
    String trimmedReason =
        rawExceptionReason == null || rawExceptionReason.isBlank()
            ? null
            : rawExceptionReason.strip();
    offer.setReferenceSnapshotId(referenceSnapshotId);
    offer.setExceptionReason(trimmedReason);
    offer.setEvaluatedRuleTags(evaluation.ruleTags());
    return evaluation;
  }

  private void queuePr02ReviewIfTriggered(
      PriceOffer savedOffer, OfferEvaluationResponse evaluation) {
    if (evaluation == null || priceExceptionReviewRepository == null) {
      return;
    }
    String pr02 = PricingRuleCode.PR_02.getCode();
    if (evaluation.ruleTags() == null || !evaluation.ruleTags().contains(pr02)) {
      return;
    }
    PriceExceptionReview review = new PriceExceptionReview();
    review.setReferenceSnapshotId(savedOffer.getReferenceSnapshotId());
    review.setPriceOfferId(savedOffer.getId());
    review.setTriggerRuleCode(pr02);
    review.setStatus(PriceExceptionReviewStatus.PENDING);
    review.setLabJustification(savedOffer.getExceptionReason());
    priceExceptionReviewRepository.save(review);
  }

  private static void putReferenceAuditFields(Map<String, Object> target, PriceOffer offer) {
    if (offer.getReferenceSnapshotId() != null) {
      target.put("referenceSnapshotId", offer.getReferenceSnapshotId());
    }
    if (offer.getEvaluatedRuleTags() != null) {
      target.put("evaluatedRuleTags", offer.getEvaluatedRuleTags());
    }
    if (offer.getExceptionReason() != null) {
      target.put("exceptionReason", offer.getExceptionReason());
    }
  }

  private int intParam(SystemParameterKey key, int fallback) {
    Integer val = systemParameterService.getInteger(key);
    return val != null ? val : fallback;
  }
}
