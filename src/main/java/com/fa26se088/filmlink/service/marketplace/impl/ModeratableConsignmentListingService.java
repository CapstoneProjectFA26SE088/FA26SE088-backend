package com.fa26se088.filmlink.service.marketplace.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.community.response.ModerationContextResponse;
import com.fa26se088.filmlink.dto.lab.response.FilmLabBriefResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItemPhoto;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentListing;
import com.fa26se088.filmlink.entity.marketplace.PriceOffer;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentClosingReason;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentListingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentPhotoSource;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferPurpose;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemPhotoRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentListingRepository;
import com.fa26se088.filmlink.repository.marketplace.PriceOfferRepository;
import com.fa26se088.filmlink.service.community.ModeratableContentService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Cổng kiểm duyệt cho tin đăng ký gửi ({@code CONSIGNMENT_LISTING}, UC48, UC50, UH-32). Khi
 * Moderator gỡ tin đăng ({@code REMOVED}), thiết bị tự chuyển sang {@code AWAITING_COLLECTION}, thu
 * hồi đề xuất giảm giá đang chờ và thông báo cho cả Lab lẫn người bán.
 */
@Service
@RequiredArgsConstructor
class ModeratableConsignmentListingService implements ModeratableContentService {

  private static final int DEFAULT_COLLECTION_DAYS = 7;

  private final ConsignmentListingRepository listingRepository;
  private final ConsignmentItemRepository itemRepository;
  private final ConsignmentItemPhotoRepository itemPhotoRepository;
  private final PriceOfferRepository priceOfferRepository;
  private final FilmLabService filmLabService;
  private final StorageClient storageClient;
  private final SystemParameterService systemParameterService;
  private final ApplicationEventPublisher eventPublisher;
  private final NamedParameterJdbcTemplate jdbc;
  private final Clock clock;

  @Override
  public ModeratableContentType targetType() {
    return ModeratableContentType.CONSIGNMENT_LISTING;
  }

  @Override
  @Transactional(readOnly = true)
  public List<ContentSnapshot> findAll(Collection<Long> ids) {
    if (ids == null || ids.isEmpty()) {
      return List.of();
    }
    return toSnapshots(listingRepository.findAllById(ids));
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<ContentSnapshot> lock(Long id) {
    return listingRepository
        .findByIdForUpdate(id)
        .map(listing -> toSnapshots(List.of(listing)).getFirst());
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void changeStatus(Long id, ContentStatus expected, ContentStatus next) {
    ConsignmentListing listing = listingRepository.findByIdForUpdate(id).orElseThrow();
    ContentStatus current = toContentStatus(listing.getStatus());
    if (current != expected) {
      throw new IllegalStateException(
          targetType() + " " + id + " đang là " + current + ", không phải " + expected);
    }

    Instant now = clock.instant();
    ConsignmentItem item = itemRepository.findByIdWithBooking(listing.getConsignmentItemId()).orElse(null);

    switch (next) {
      case HIDDEN -> {
        listing.setStatus(ConsignmentListingStatus.HIDDEN);
        listing.setHiddenReason("Tin đăng bị tạm ẩn bởi kiểm duyệt viên.");
        withdrawPendingPriceReductions(listing.getConsignmentItemId(), now);
      }
      case REMOVED -> {
        listing.setStatus(ConsignmentListingStatus.REMOVED);
        listing.setHiddenReason("Tin đăng bị gỡ bởi kiểm duyệt viên.");
        withdrawPendingPriceReductions(listing.getConsignmentItemId(), now);
        if (item != null
            && item.getStatus() != ConsignmentItemStatus.SOLD
            && item.getStatus() != ConsignmentItemStatus.COLLECTED) {
          Integer configured =
              systemParameterService.getInteger(SystemParameterKey.CONSIGNMENT_COLLECTION_DAYS);
          int collectionDays = configured != null ? configured : DEFAULT_COLLECTION_DAYS;
          item.setStatus(ConsignmentItemStatus.AWAITING_COLLECTION);
          item.setClosingReason(ConsignmentClosingReason.REMOVED_BY_MODERATOR);
          item.setCollectionDueAt(now.plus(Duration.ofDays(collectionDays)));
          itemRepository.save(item);
        }
        if (item != null) {
          Long labOwnerId =
              filmLabService.getLabForOrdering(listing.getFilmLabId()).ownerAccountId();
          eventPublisher.publishEvent(
              new NotificationEvent(
                  labOwnerId,
                  NotificationType.MARKETPLACE,
                  "Tin đăng ký gửi bị gỡ bởi kiểm duyệt viên",
                  "Tin đăng #"
                      + listing.getId()
                      + " cho thiết bị "
                      + item.getItemName()
                      + " đã bị gỡ. Thiết bị chuyển sang chờ hoàn trả cho người bán.",
                  null));
          eventPublisher.publishEvent(
              new NotificationEvent(
                  item.getBooking().getSellerAccountId(),
                  NotificationType.MARKETPLACE,
                  "Tin đăng ký gửi bị gỡ bởi kiểm duyệt viên",
                  "Tin đăng #"
                      + listing.getId()
                      + " cho thiết bị "
                      + item.getItemName()
                      + " đã bị gỡ. Vui lòng liên hệ Lab để nhận lại thiết bị.",
                  null));
        }
      }
      case VISIBLE -> {
        listing.setStatus(ConsignmentListingStatus.ON_SALE);
        listing.setHiddenReason(null);
        if (item != null
            && item.getStatus() == ConsignmentItemStatus.AWAITING_COLLECTION
            && item.getClosingReason() == ConsignmentClosingReason.REMOVED_BY_MODERATOR) {
          item.setStatus(ConsignmentItemStatus.LISTED);
          item.setClosingReason(null);
          item.setCollectionDueAt(null);
          itemRepository.save(item);
        }
      }
    }
    listingRepository.saveAndFlush(listing);
  }

  private List<ContentSnapshot> toSnapshots(List<ConsignmentListing> listings) {
    if (listings.isEmpty()) {
      return List.of();
    }
    Set<Long> labIds =
        listings.stream().map(ConsignmentListing::getFilmLabId).collect(Collectors.toSet());
    Set<Long> itemIds =
        listings.stream().map(ConsignmentListing::getConsignmentItemId).collect(Collectors.toSet());

    Map<Long, FilmLabBriefResponse> labsById =
        filmLabService.getLabBriefs(labIds).stream()
            .collect(Collectors.toMap(FilmLabBriefResponse::id, Function.identity()));
    Map<Long, Long> ownerByLabId = findLabOwners(labIds);
    Map<Long, AuthorRow> authorsById = findAuthors(ownerByLabId.values());

    Map<Long, List<URI>> imagesByItem =
        itemPhotoRepository.findByConsignmentItemIdInOrderByDisplayOrderAsc(itemIds).stream()
            .filter(photo -> photo.getSource() == ConsignmentPhotoSource.INSPECTION)
            .collect(
                Collectors.groupingBy(
                    ConsignmentItemPhoto::getConsignmentItemId,
                    Collectors.mapping(
                        photo -> storageClient.signedUrl(photo.getBlobKey()),
                        Collectors.toList())));

    return listings.stream()
        .map(
            listing -> {
              Long ownerId = ownerByLabId.get(listing.getFilmLabId());
              AuthorRow author = ownerId != null ? authorsById.get(ownerId) : null;
              FilmLabBriefResponse lab = labsById.get(listing.getFilmLabId());
              ModerationContextResponse context =
                  new ModerationContextResponse(
                      null,
                      null,
                      listing.getFilmLabId(),
                      lab != null ? lab.labName() : null,
                      null,
                      null,
                      null,
                      null);
              return new ContentSnapshot(
                  ModeratableContentType.CONSIGNMENT_LISTING,
                  listing.getId(),
                  toContentStatus(listing.getStatus()),
                  ownerId != null ? ownerId : 0L,
                  author != null ? author.displayName() : "Film Lab",
                  author != null ? author.role() : UserAccountRole.FILM_LAB_OWNER,
                  listing.getTitle() + "\n" + listing.getDescription(),
                  imagesByItem.getOrDefault(listing.getConsignmentItemId(), List.of()),
                  context,
                  listing.getCreatedAt(),
                  listing.getUpdatedAt(),
                  revisionOf(listing.getUpdatedAt(), listing.getVersion()));
            })
        .toList();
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

  private Map<Long, Long> findLabOwners(Collection<Long> labIds) {
    if (labIds.isEmpty()) {
      return Map.of();
    }
    return jdbc.query(
            "SELECT id, owner_account_id FROM film_labs WHERE id IN (:ids)",
            new MapSqlParameterSource("ids", labIds),
            (rs, rowNum) -> Map.entry(rs.getLong("id"), rs.getLong("owner_account_id")))
        .stream()
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  private Map<Long, AuthorRow> findAuthors(Collection<Long> accountIds) {
    if (accountIds.isEmpty()) {
      return Map.of();
    }
    return jdbc.query(
            "SELECT id, full_name, role FROM user_accounts WHERE id IN (:ids)",
            new MapSqlParameterSource("ids", accountIds),
            (rs, rowNum) ->
                new AuthorRow(
                    rs.getLong("id"),
                    rs.getString("full_name"),
                    UserAccountRole.valueOf(rs.getString("role"))))
        .stream()
        .collect(Collectors.toMap(AuthorRow::id, Function.identity()));
  }

  private static ContentStatus toContentStatus(ConsignmentListingStatus status) {
    return switch (status) {
      case ON_SALE -> ContentStatus.VISIBLE;
      case REMOVED, AWAITING_COLLECTION -> ContentStatus.REMOVED;
      case DRAFT, HIDDEN, LOCKED, SOLD -> ContentStatus.HIDDEN;
    };
  }

  private static String revisionOf(Instant updatedAt, Integer version) {
    long sec = updatedAt != null ? updatedAt.getEpochSecond() : 0L;
    int nano = updatedAt != null ? updatedAt.getNano() : 0;
    int ver = version != null ? version : 0;
    return Long.toString(sec, 36) + "-" + Integer.toString(nano, 36) + "-" + ver;
  }

  private record AuthorRow(Long id, String displayName, UserAccountRole role) {}
}
