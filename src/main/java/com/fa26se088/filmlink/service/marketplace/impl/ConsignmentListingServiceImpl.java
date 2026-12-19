package com.fa26se088.filmlink.service.marketplace.impl;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.dto.lab.response.FilmLabBriefResponse;
import com.fa26se088.filmlink.dto.marketplace.request.ConsignmentListingFilter;
import com.fa26se088.filmlink.dto.marketplace.request.CounterPriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CreatePriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.PublishConsignmentListingRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RejectPriceOfferRequest;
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
import com.fa26se088.filmlink.entity.marketplace.PriceOffer;
import com.fa26se088.filmlink.entity.marketplace.enums.ConditionConclusion;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentClosingReason;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentListingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentPhotoSource;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferParty;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferPurpose;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferStatus;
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
import com.fa26se088.filmlink.repository.marketplace.PriceOfferRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentListingService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Đề xuất giá, chốt giá ký gửi và xuất bản tin đăng công khai (F-21, UC47, UC48, UC61). */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConsignmentListingServiceImpl implements ConsignmentListingService {

  private static final int DEFAULT_OFFER_RESPONSE_HOURS = 72;
  private static final int DEFAULT_CONSIGNMENT_PERIOD_DAYS = 60;
  private static final int MAX_NEGOTIATION_ROUNDS = 3;
  private static final int COLLECTION_WINDOW_DAYS = 7;

  private final ConsignmentItemRepository itemRepository;
  private final ConditionReportRepository reportRepository;
  private final ConditionReportCheckRepository reportCheckRepository;
  private final ConsignmentItemPhotoRepository itemPhotoRepository;
  private final PriceOfferRepository priceOfferRepository;
  private final ConsignmentListingRepository listingRepository;
  private final ConsignmentMapper consignmentMapper;
  private final FilmLabService filmLabService;
  private final LabAccessService labAccessService;
  private final SystemParameterService systemParameterService;
  private final AuditLogService auditLogService;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;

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
    PriceOffer savedOffer = priceOfferRepository.save(offer);

    item.setStatus(ConsignmentItemStatus.AWAITING_SELLER_CONFIRMATION);
    ConsignmentItem savedItem = itemRepository.save(item);

    auditLogService.recordSuccess(
        new AuditEntry(
            AuditAction.CONSIGNMENT_OFFER_CREATED,
            AuditTargetType.PRICE_OFFER,
            savedOffer.getId(),
            "Lab đề xuất giá " + savedOffer.getPriceVnd() + " VND cho thiết bị #" + item.getId(),
            Map.of("itemStatus", ConsignmentItemStatus.AWAITING_INSPECTION.name()),
            Map.of(
                "itemStatus", savedItem.getStatus().name(),
                "priceVnd", savedOffer.getPriceVnd())));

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
        || offer.getOfferedByParty() != PriceOfferParty.SELLER
        || item.getStatus() != ConsignmentItemStatus.NEGOTIATING) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Đề xuất giá không ở trạng thái chờ Film Lab chấp nhận.");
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
    PriceOffer savedCounter = priceOfferRepository.save(counter);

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
            Map.of(
                "roundNumber", nextRound,
                "priceVnd", savedCounter.getPriceVnd(),
                "itemStatus", item.getStatus().name())));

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
        || offer.getOfferedByParty() != PriceOfferParty.SELLER
        || item.getStatus() != ConsignmentItemStatus.NEGOTIATING) {
      throw new BusinessException(
          ErrorCode.CONSIGNMENT_STATUS_CONFLICT,
          "Đề xuất giá không ở trạng thái cho phép Film Lab từ chối.");
    }

    Instant now = clock.instant();
    requireOfferNotExpired(offer, now);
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

  private int intParam(SystemParameterKey key, int fallback) {
    Integer val = systemParameterService.getInteger(key);
    return val != null ? val : fallback;
  }
}
