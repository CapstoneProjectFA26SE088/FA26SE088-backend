package com.fa26se088.filmlink.service.marketplace.impl;

import com.fa26se088.filmlink.dto.account.response.AccountBriefResponse;
import com.fa26se088.filmlink.dto.lab.response.FilmLabBriefResponse;
import com.fa26se088.filmlink.dto.marketplace.response.BuyerSaleListingBrief;
import com.fa26se088.filmlink.dto.marketplace.response.BuyerSaleResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConditionReportResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentHandoverResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemDetailResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemOverviewResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentPriceAgreementResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentSaleResponse;
import com.fa26se088.filmlink.dto.marketplace.response.LabBookingSummaryResponse;
import com.fa26se088.filmlink.dto.marketplace.response.LabSaleSummaryResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ListingBriefResponse;
import com.fa26se088.filmlink.dto.marketplace.response.PendingOfferResponse;
import com.fa26se088.filmlink.dto.marketplace.response.PriceOfferResponse;
import com.fa26se088.filmlink.dto.marketplace.response.SellerBookingSummaryResponse;
import com.fa26se088.filmlink.dto.marketplace.response.SellerSaleSummaryResponse;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.marketplace.ConditionReport;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentBooking;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItem;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentItemPhoto;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentListing;
import com.fa26se088.filmlink.entity.marketplace.ConsignmentSale;
import com.fa26se088.filmlink.entity.marketplace.PriceOffer;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentBookingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentPhotoSource;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.PriceOfferStatus;
import com.fa26se088.filmlink.entity.payment.enums.PayoutStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.marketplace.ConsignmentMapper;
import com.fa26se088.filmlink.repository.marketplace.ConditionReportCheckRepository;
import com.fa26se088.filmlink.repository.marketplace.ConditionReportRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentBookingRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentHandoverPhotoRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentHandoverRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemPhotoRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentItemRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentListingRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentPriceAgreementRepository;
import com.fa26se088.filmlink.repository.marketplace.ConsignmentSaleRepository;
import com.fa26se088.filmlink.repository.marketplace.PriceOfferRepository;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.account.UserAccountService;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentQueryService;
import com.fa26se088.filmlink.service.payment.PayoutService;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Hiện thực {@link ConsignmentQueryService}. Mỗi trang gom dữ liệu liên quan bằng truy vấn {@code
 * IN} theo lô để không phát sinh N+1.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ConsignmentQueryServiceImpl implements ConsignmentQueryService {

  private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private final ConsignmentBookingRepository bookingRepository;
  private final ConsignmentItemRepository itemRepository;
  private final ConsignmentListingRepository listingRepository;
  private final ConsignmentSaleRepository saleRepository;
  private final ConsignmentHandoverRepository handoverRepository;
  private final ConsignmentHandoverPhotoRepository handoverPhotoRepository;
  private final PriceOfferRepository offerRepository;
  private final ConsignmentPriceAgreementRepository priceAgreementRepository;
  private final ConditionReportRepository reportRepository;
  private final ConditionReportCheckRepository checkRepository;
  private final ConsignmentItemPhotoRepository photoRepository;
  private final ConsignmentMapper consignmentMapper;
  private final UserAccountService userAccountService;
  private final FilmLabService filmLabService;
  private final LabAccessService labAccessService;
  private final PayoutService payoutService;

  @Override
  public Page<SellerBookingSummaryResponse> listSellerBookings(
      AuthenticatedAccount seller, ConsignmentBookingStatus status, Pageable pageable) {
    Pageable sorted = newestFirst(pageable);
    Page<ConsignmentBooking> page =
        status == null
            ? bookingRepository.findBySellerAccountId(seller.id(), sorted)
            : bookingRepository.findBySellerAccountIdAndStatus(seller.id(), status, sorted);
    Map<Long, String> labNames = labNames(ids(page.getContent(), ConsignmentBooking::getFilmLabId));
    Map<Long, Long> itemCountByBooking =
        itemRepository
            .findByBookingIdIn(ids(page.getContent(), ConsignmentBooking::getId))
            .stream()
            .collect(Collectors.groupingBy(i -> i.getBooking().getId(), Collectors.counting()));
    return page.map(
        b ->
            new SellerBookingSummaryResponse(
                b.getId(),
                b.getBookingCode(),
                b.getFilmLabId(),
                labNames.get(b.getFilmLabId()),
                b.getSlotStartAt(),
                b.getSlotEndAt(),
                b.getStatus(),
                b.getCheckedInAt(),
                itemCountByBooking.getOrDefault(b.getId(), 0L).intValue()));
  }

  @Override
  public Page<ConsignmentItemOverviewResponse> listSellerItems(
      AuthenticatedAccount seller, ConsignmentItemStatus status, Pageable pageable) {
    Pageable sorted = newestFirst(pageable);
    Page<ConsignmentItem> page =
        status == null
            ? itemRepository.findBySeller(seller.id(), sorted)
            : itemRepository.findBySellerAndStatus(seller.id(), status, sorted);
    return toOverviews(page);
  }

  @Override
  public ConsignmentItemDetailResponse getSellerItem(AuthenticatedAccount seller, Long itemId) {
    ConsignmentItem item = requireItem(itemId);
    if (!Objects.equals(item.getBooking().getSellerAccountId(), seller.id())) {
      throw itemNotFound();
    }
    return toDetail(item);
  }

  @Override
  public Page<SellerSaleSummaryResponse> listSellerSales(
      AuthenticatedAccount seller, Pageable pageable) {
    Page<ConsignmentSale> page = saleRepository.findBySeller(seller.id(), newestFirst(pageable));
    Map<Long, String> itemNameBySale = itemNamesBySale(page.getContent());
    Map<Long, PayoutStatus> payoutStatus =
        payoutService.getPayoutStatusBySaleIds(ids(page.getContent(), ConsignmentSale::getId));
    return page.map(
        s ->
            new SellerSaleSummaryResponse(
                s.getId(),
                s.getSaleCode(),
                itemNameBySale.get(s.getId()),
                s.getStatus(),
                s.getItemPriceVnd(),
                s.getConsignmentFeeVnd(),
                s.getCommissionVnd(),
                s.getSellerPayoutVnd(),
                s.getHandedOverAt(),
                s.getReturnWindowEndsAt(),
                payoutStatus.get(s.getId())));
  }

  @Override
  public List<LabBookingSummaryResponse> listLabBookings(
      AuthenticatedAccount owner, LocalDate date, ConsignmentBookingStatus status) {
    FilmLab lab = labAccessService.requireOwnedLab(owner.id());
    Instant start = date.atStartOfDay(VIETNAM_ZONE).toInstant();
    Instant end = date.plusDays(1).atStartOfDay(VIETNAM_ZONE).toInstant();
    Set<ConsignmentBookingStatus> statuses =
        status == null ? EnumSet.allOf(ConsignmentBookingStatus.class) : EnumSet.of(status);
    List<ConsignmentBooking> bookings =
        bookingRepository
            .findByFilmLabIdAndStatusInAndSlotStartAtGreaterThanEqualAndSlotStartAtLessThanOrderBySlotStartAtAsc(
                lab.getId(), statuses, start, end);
    Map<Long, AccountBriefResponse> sellers =
        userAccountService.getAccountBriefs(ids(bookings, ConsignmentBooking::getSellerAccountId));
    Map<Long, String> itemNameByBooking =
        itemRepository.findByBookingIdIn(ids(bookings, ConsignmentBooking::getId)).stream()
            .collect(
                Collectors.toMap(
                    i -> i.getBooking().getId(),
                    ConsignmentItem::getItemName,
                    (first, second) -> first));
    return bookings.stream()
        .map(
            b -> {
              AccountBriefResponse seller = sellers.get(b.getSellerAccountId());
              return new LabBookingSummaryResponse(
                  b.getId(),
                  b.getBookingCode(),
                  b.getSellerAccountId(),
                  seller != null ? seller.fullName() : null,
                  b.getSlotStartAt(),
                  b.getStatus(),
                  itemNameByBooking.get(b.getId()));
            })
        .toList();
  }

  @Override
  public Page<ConsignmentItemOverviewResponse> listLabItems(
      AuthenticatedAccount owner, ConsignmentItemStatus status, Pageable pageable) {
    FilmLab lab = labAccessService.requireOwnedLab(owner.id());
    Pageable sorted = newestFirst(pageable);
    Page<ConsignmentItem> page =
        status == null
            ? itemRepository.findByLab(lab.getId(), sorted)
            : itemRepository.findByLabAndStatus(lab.getId(), status, sorted);
    return toOverviews(page);
  }

  @Override
  public ConsignmentItemDetailResponse getLabItem(AuthenticatedAccount owner, Long itemId) {
    FilmLab lab = labAccessService.requireOwnedLab(owner.id());
    ConsignmentItem item = requireItem(itemId);
    if (!Objects.equals(item.getBooking().getFilmLabId(), lab.getId())) {
      throw itemNotFound();
    }
    return toDetail(item);
  }

  @Override
  public List<ConsignmentPriceAgreementResponse> listLabItemPriceAgreements(
      AuthenticatedAccount owner, Long itemId) {
    FilmLab lab = labAccessService.requireOwnedLab(owner.id());
    ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(itemId)
            .filter(i -> Objects.equals(i.getBooking().getFilmLabId(), lab.getId()))
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));
    return priceAgreementRepository
        .findByConsignmentItemIdOrderByVersionNumberAsc(item.getId())
        .stream()
        .map(consignmentMapper::toPriceAgreementResponse)
        .toList();
  }

  @Override
  public Page<LabSaleSummaryResponse> listLabSales(
      AuthenticatedAccount owner, ConsignmentSaleStatus status, Pageable pageable) {
    FilmLab lab = labAccessService.requireOwnedLab(owner.id());
    Pageable sorted = newestFirst(pageable);
    Page<ConsignmentSale> page =
        status == null
            ? saleRepository.findByFilmLabId(lab.getId(), sorted)
            : saleRepository.findByFilmLabIdAndStatus(lab.getId(), status, sorted);
    Map<Long, String> itemNameBySale = itemNamesBySale(page.getContent());
    Map<Long, AccountBriefResponse> buyers =
        userAccountService.getAccountBriefs(
            ids(page.getContent(), ConsignmentSale::getBuyerAccountId));
    return page.map(
        s -> {
          AccountBriefResponse buyer = buyers.get(s.getBuyerAccountId());
          return new LabSaleSummaryResponse(
              s.getId(),
              s.getSaleCode(),
              itemNameBySale.get(s.getId()),
              s.getBuyerAccountId(),
              buyer != null ? buyer.fullName() : null,
              s.getPaymentMethod(),
              s.getHandoverMethod(),
              s.getStatus(),
              s.getTotalVnd(),
              s.getPaymentDueAt());
        });
  }

  @Override
  public BuyerSaleResponse getBuyerSale(AuthenticatedAccount buyer, Long saleId) {
    ConsignmentSale sale =
        saleRepository
            .findById(saleId)
            .filter(s -> Objects.equals(s.getBuyerAccountId(), buyer.id()))
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_SALE_NOT_FOUND,
                        "Không tìm thấy giao dịch mua ký gửi."));
    return toBuyerSales(List.of(sale)).get(0);
  }

  @Override
  public Page<BuyerSaleResponse> listBuyerSales(AuthenticatedAccount buyer, Pageable pageable) {
    Page<ConsignmentSale> page =
        saleRepository.findByBuyerAccountId(buyer.id(), newestFirst(pageable));
    List<BuyerSaleResponse> content = toBuyerSales(page.getContent());
    return new PageImpl<>(content, page.getPageable(), page.getTotalElements());
  }

  @Override
  public ConsignmentSaleResponse getAdminSaleDetail(Long saleId) {
    ConsignmentSale sale =
        saleRepository
            .findById(saleId)
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_SALE_NOT_FOUND,
                        "Không tìm thấy giao dịch mua ký gửi."));
    ConsignmentListing listing =
        listingRepository
            .findById(sale.getConsignmentListingId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_LISTING_NOT_FOUND,
                        "Không tìm thấy tin đăng ký gửi."));
    ConsignmentItem item =
        itemRepository
            .findByIdWithBooking(listing.getConsignmentItemId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi."));
    ConsignmentHandoverResponse handoverDto =
        handoverRepository
            .findByConsignmentSaleId(sale.getId())
            .map(
                h ->
                    consignmentMapper.toHandoverResponse(
                        h,
                        handoverPhotoRepository.findByConsignmentHandoverIdOrderByDisplayOrderAsc(
                            h.getId())))
            .orElse(null);
    return consignmentMapper.toSaleResponse(sale, listing, item, null, handoverDto);
  }

  private List<BuyerSaleResponse> toBuyerSales(List<ConsignmentSale> sales) {
    Map<Long, ConsignmentListing> listings =
        listingRepository.findAllById(ids(sales, ConsignmentSale::getConsignmentListingId)).stream()
            .collect(Collectors.toMap(ConsignmentListing::getId, Function.identity()));
    Set<Long> itemIds =
        listings.values().stream()
            .map(ConsignmentListing::getConsignmentItemId)
            .collect(Collectors.toSet());
    Map<Long, String> thumbnails = firstPhotoUrls(itemIds);
    Map<Long, String> labNames = labNames(ids(sales, ConsignmentSale::getFilmLabId));
    return sales.stream()
        .map(
            s -> {
              ConsignmentListing listing = listings.get(s.getConsignmentListingId());
              String title = listing != null ? listing.getTitle() : null;
              String thumbnailUrl =
                  listing != null ? thumbnails.get(listing.getConsignmentItemId()) : null;
              BuyerSaleListingBrief listingBrief =
                  new BuyerSaleListingBrief(s.getConsignmentListingId(), title, thumbnailUrl);
              return new BuyerSaleResponse(
                  s.getId(),
                  s.getSaleCode(),
                  s.getStatus(),
                  listingBrief,
                  s.getConsignmentListingId(),
                  title,
                  thumbnailUrl,
                  s.getFilmLabId(),
                  labNames.get(s.getFilmLabId()),
                  s.getPaymentMethod(),
                  s.getHandoverMethod(),
                  s.getTotalVnd(),
                  s.getPaymentDueAt(),
                  s.getHandedOverAt(),
                  s.getCancellationReason());
            })
        .toList();
  }

  private Page<ConsignmentItemOverviewResponse> toOverviews(Page<ConsignmentItem> page) {
    List<ConsignmentItem> items = page.getContent();
    Set<Long> itemIds = ids(items, ConsignmentItem::getId);
    Map<Long, String> labNames = labNames(ids(items, i -> i.getBooking().getFilmLabId()));
    Map<Long, AccountBriefResponse> sellers =
        userAccountService.getAccountBriefs(ids(items, i -> i.getBooking().getSellerAccountId()));
    Map<Long, PriceOffer> pendingOffers =
        offerRepository.findByConsignmentItemIdInAndStatus(itemIds, PriceOfferStatus.PENDING)
            .stream()
            .collect(
                Collectors.toMap(
                    PriceOffer::getConsignmentItemId,
                    Function.identity(),
                    (a, b) -> a.getId() > b.getId() ? a : b));
    Map<Long, ConsignmentListing> listingsByItem =
        listingRepository.findByConsignmentItemIdIn(itemIds).stream()
            .collect(Collectors.toMap(ConsignmentListing::getConsignmentItemId, Function.identity()));
    Map<Long, ConsignmentSale> salesByListing =
        saleRepository
            .findByConsignmentListingIdIn(ids(listingsByItem.values(), ConsignmentListing::getId))
            .stream()
            .collect(
                Collectors.toMap(
                    ConsignmentSale::getConsignmentListingId,
                    Function.identity(),
                    ConsignmentQueryServiceImpl::preferActiveSale));
    Map<Long, ConditionReport> reports =
        reportRepository.findByConsignmentItemIdIn(itemIds).stream()
            .collect(Collectors.toMap(ConditionReport::getConsignmentItemId, Function.identity()));
    return page.map(
        item ->
            overview(
                item,
                labNames,
                sellers.get(item.getBooking().getSellerAccountId()),
                pendingOffers.get(item.getId()),
                listingsByItem.get(item.getId()),
                salesByListing,
                reports.get(item.getId())));
  }

  private ConsignmentItemOverviewResponse overview(
      ConsignmentItem item,
      Map<Long, String> labNames,
      AccountBriefResponse seller,
      PriceOffer pendingOffer,
      ConsignmentListing listing,
      Map<Long, ConsignmentSale> salesByListing,
      ConditionReport report) {
    ConsignmentSale sale = listing != null ? salesByListing.get(listing.getId()) : null;
    Long labId = item.getBooking().getFilmLabId();
    return new ConsignmentItemOverviewResponse(
        item.getId(),
        item.getItemName(),
        item.getItemType(),
        item.getStatus(),
        item.getClosingReason(),
        labId,
        labNames.get(labId),
        item.getBooking().getSellerAccountId(),
        seller != null ? seller.fullName() : null,
        report != null ? report.getOverallGrade() : null,
        item.getDesiredPriceVnd(),
        item.getAgreedPriceVnd(),
        pendingOffer == null
            ? null
            : new PendingOfferResponse(
                pendingOffer.getId(),
                pendingOffer.getRoundNumber(),
                pendingOffer.getOfferedByParty(),
                pendingOffer.getPriceVnd(),
                pendingOffer.getJustification(),
                pendingOffer.getResponseDueAt()),
        listing == null
            ? null
            : new ListingBriefResponse(listing.getId(), listing.getStatus(), listing.getPriceVnd()),
        listing != null ? listing.getId() : null,
        listing != null ? listing.getStatus() : null,
        sale != null ? sale.getStatus() : null,
        sale != null ? sale.getSellerPayoutVnd() : null);
  }

  private ConsignmentItemDetailResponse toDetail(ConsignmentItem item) {
    Long sellerId = item.getBooking().getSellerAccountId();
    AccountBriefResponse seller =
        userAccountService.getAccountBriefs(Set.of(sellerId)).get(sellerId);
    ConsignmentItemOverviewResponse overview =
        toOverviews(new PageImpl<>(List.of(item))).getContent().get(0);
    List<PriceOfferResponse> offers =
        offerRepository.findByConsignmentItemIdOrderByCreatedAtAsc(item.getId()).stream()
            .map(o -> consignmentMapper.toPriceOfferResponse(o, item))
            .toList();
    ConditionReportResponse report =
        reportRepository
            .findByConsignmentItemId(item.getId())
            .map(
                r ->
                    consignmentMapper.toReportResponse(
                        r,
                        item,
                        checkRepository.findByIdConditionReportId(r.getId()),
                        photoRepository.findByConsignmentItemIdAndSourceOrderByDisplayOrderAsc(
                            item.getId(), ConsignmentPhotoSource.INSPECTION)))
            .orElse(null);
    return new ConsignmentItemDetailResponse(
        overview,
        seller != null ? seller.fullName() : null,
        seller != null ? seller.phoneNumber() : null,
        item.getSellerDescription(),
        offers,
        report);
  }

  private Map<Long, String> itemNamesBySale(List<ConsignmentSale> sales) {
    Map<Long, ConsignmentListing> listings =
        listingRepository.findAllById(ids(sales, ConsignmentSale::getConsignmentListingId)).stream()
            .collect(Collectors.toMap(ConsignmentListing::getId, Function.identity()));
    Map<Long, String> itemNames =
        itemRepository
            .findByIdInWithBooking(
                listings.values().stream()
                    .map(ConsignmentListing::getConsignmentItemId)
                    .collect(Collectors.toSet()))
            .stream()
            .collect(Collectors.toMap(ConsignmentItem::getId, ConsignmentItem::getItemName));
    Map<Long, String> result = new HashMap<>();
    for (ConsignmentSale sale : sales) {
      ConsignmentListing listing = listings.get(sale.getConsignmentListingId());
      if (listing != null) {
        result.put(sale.getId(), itemNames.get(listing.getConsignmentItemId()));
      }
    }
    return result;
  }

  private Map<Long, String> firstPhotoUrls(Collection<Long> itemIds) {
    if (itemIds.isEmpty()) {
      return Map.of();
    }
    Map<Long, String> result = new HashMap<>();
    for (ConsignmentItemPhoto photo :
        photoRepository.findByConsignmentItemIdInOrderByDisplayOrderAsc(itemIds)) {
      if (photo.getSource() == ConsignmentPhotoSource.INSPECTION) {
        result.putIfAbsent(
            photo.getConsignmentItemId(),
            consignmentMapper.toItemPhotoResponse(photo).downloadUrl());
      }
    }
    return result;
  }

  private Map<Long, String> labNames(Set<Long> labIds) {
    if (labIds.isEmpty()) {
      return Map.of();
    }
    return filmLabService.getLabBriefs(labIds).stream()
        .collect(Collectors.toMap(FilmLabBriefResponse::id, FilmLabBriefResponse::labName));
  }

  private ConsignmentItem requireItem(Long itemId) {
    return itemRepository.findByIdWithBooking(itemId).orElseThrow(this::itemNotFound);
  }

  private BusinessException itemNotFound() {
    return new BusinessException(
        ErrorCode.CONSIGNMENT_ITEM_NOT_FOUND, "Không tìm thấy thiết bị ký gửi.");
  }

  /** Giao dịch đang hiệu lực (không bị huỷ) thắng giao dịch đã huỷ; cùng loại thì mới hơn thắng. */
  private static ConsignmentSale preferActiveSale(ConsignmentSale a, ConsignmentSale b) {
    boolean aActive = a.getStatus() != ConsignmentSaleStatus.CANCELLED;
    boolean bActive = b.getStatus() != ConsignmentSaleStatus.CANCELLED;
    if (aActive != bActive) {
      return aActive ? a : b;
    }
    return a.getId() > b.getId() ? a : b;
  }

  private static Pageable newestFirst(Pageable pageable) {
    return PageRequest.of(
        pageable.getPageNumber(),
        pageable.getPageSize(),
        Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
  }

  private static <T> Set<Long> ids(Collection<T> source, Function<T, Long> idOf) {
    return source.stream().map(idOf).filter(Objects::nonNull).collect(Collectors.toSet());
  }
}
