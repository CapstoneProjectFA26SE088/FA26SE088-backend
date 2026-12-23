package com.fa26se088.filmlink.service.marketplace;

import com.fa26se088.filmlink.dto.marketplace.request.ConsignmentExpiryChoiceRequest;
import com.fa26se088.filmlink.dto.marketplace.request.ConsignmentListingFilter;
import com.fa26se088.filmlink.dto.marketplace.request.CounterPriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CreatePriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.ListingReasonRequest;
import com.fa26se088.filmlink.dto.marketplace.request.ProposeListingPriceReductionRequest;
import com.fa26se088.filmlink.dto.marketplace.request.PublishConsignmentListingRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RejectPriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.UpdateConsignmentListingRequest;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentListingDetailResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentListingSummaryResponse;
import com.fa26se088.filmlink.dto.marketplace.response.PriceOfferResponse;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentListingStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Đề xuất giá, chốt giá ký gửi và xuất bản tin đăng công khai (F-21, UC47, UC48, UC61). */
public interface ConsignmentListingService {

  /** Lab gửi đề xuất giá bán lần đầu sau khi kiểm định ACCEPTED (UC47). */
  PriceOfferResponse createInitialOffer(
      Long itemId, CreatePriceOfferRequest request, AuthenticatedAccount ownerAccount);

  /** Người bán đồng ý đề xuất giá của Lab (UC47, BR-52). */
  PriceOfferResponse acceptOffer(Long offerId, AuthenticatedAccount sellerAccount);

  /** Người bán phản đề xuất mức giá khác cho Lab (UC47, tối đa 3 vòng). */
  PriceOfferResponse counterOfferBySeller(
      Long offerId, CounterPriceOfferRequest request, AuthenticatedAccount sellerAccount);

  /** Người bán từ chối đề xuất giá và chấm dứt thương lượng -> AWAITING_COLLECTION (UH-45). */
  PriceOfferResponse rejectOfferBySeller(
      Long offerId, RejectPriceOfferRequest request, AuthenticatedAccount sellerAccount);

  /** Lab đồng ý mức giá phản đề xuất của người bán -> READY_TO_LIST (UC47, BR-52). */
  PriceOfferResponse acceptOfferByLab(Long offerId, AuthenticatedAccount ownerAccount);

  /** Lab gửi đề xuất giá vòng tiếp theo (tối đa vòng 3) phản hồi người bán (UC47). */
  PriceOfferResponse counterOfferByLab(
      Long offerId, CreatePriceOfferRequest request, AuthenticatedAccount ownerAccount);

  /** Lab từ chối mức giá phản đề xuất của người bán -> AWAITING_COLLECTION (UH-45). */
  PriceOfferResponse rejectOfferByLab(
      Long offerId, RejectPriceOfferRequest request, AuthenticatedAccount ownerAccount);

  /** Lab xác nhận người bán đã tới nhận lại thiết bị từ trạng thái AWAITING_COLLECTION (UH-45). */
  ConsignmentItemResponse markItemCollected(Long itemId, AuthenticatedAccount ownerAccount);

  /** Lab xuất bản tin đăng bán công khai kèm biên bản kiểm định (UC48, BR-51, BR-53). */
  ConsignmentListingDetailResponse publishListing(
      Long itemId, PublishConsignmentListingRequest request, AuthenticatedAccount ownerAccount);

  /** Danh sách tin đăng ký gửi đang mở bán công khai (UC61). */
  Page<ConsignmentListingSummaryResponse> listPublicListings(Pageable pageable);

  /** UC61: như trên nhưng lọc theo loại, khoảng giá, hạng, lab và sắp xếp theo giá / mới nhất. */
  Page<ConsignmentListingSummaryResponse> listPublicListings(
      ConsignmentListingFilter filter, Pageable pageable);

  /** Chi tiết tin đăng ký gửi công khai kèm Condition Report (UC61). */
  ConsignmentListingDetailResponse getPublicListingDetail(Long listingId);

  /**
   * UC47, UH-45: các đề xuất giá {@code PENDING} quá hạn {@code response_due_at} (72 giờ) chuyển
   * sang {@code EXPIRED}, thiết bị sang {@code AWAITING_COLLECTION} ({@code EXPIRED_NO_RESPONSE}).
   * Idempotent; trả về số đề xuất đã xử lý.
   */
  int expireOverdueOffers();

  /** UC48: danh sách tin đăng ký gửi của Lab, có thể lọc theo trạng thái. */
  Page<ConsignmentListingSummaryResponse> listLabListings(
      ConsignmentListingStatus status, Pageable pageable, AuthenticatedAccount ownerAccount);

  /** UC48, BR-52: cập nhật tiêu đề, mô tả, phương thức nhận (không sửa giá trực tiếp). */
  ConsignmentListingDetailResponse updateListing(
      Long listingId, UpdateConsignmentListingRequest request, AuthenticatedAccount ownerAccount);

  /** UC48, BR-52: Film Lab đề xuất giảm giá cho tin đăng đang mở bán (gửi người bán duyệt). */
  PriceOfferResponse proposePriceReduction(
      Long listingId,
      ProposeListingPriceReductionRequest request,
      AuthenticatedAccount ownerAccount);

  /** UC48, BR-52: người bán chấp nhận đề xuất giảm giá cho tin đăng. */
  PriceOfferResponse acceptPriceReduction(Long listingId, AuthenticatedAccount sellerAccount);

  /** UC48, BR-52: người bán từ chối đề xuất giảm giá, giữ nguyên giá đang mở bán. */
  PriceOfferResponse rejectPriceReduction(
      Long listingId, RejectPriceOfferRequest request, AuthenticatedAccount sellerAccount);

  /** UC48: Film Lab tạm ẩn tin đăng (không áp dụng khi LOCKED/SOLD). */
  ConsignmentListingDetailResponse hideListing(
      Long listingId, ListingReasonRequest request, AuthenticatedAccount ownerAccount);

  /** UC48: Film Lab mở bán lại tin đăng đang tạm ẩn nếu chưa hết hạn và chưa chờ hoàn trả. */
  ConsignmentListingDetailResponse unhideListing(
      Long listingId, AuthenticatedAccount ownerAccount);

  /** UC48: Film Lab gỡ tin đăng vĩnh viễn và chuyển thiết bị sang AWAITING_COLLECTION. */
  ConsignmentListingDetailResponse removeListing(
      Long listingId, ListingReasonRequest request, AuthenticatedAccount ownerAccount);

  /**
   * UC65, BR-53: xử lý nhắc ngày 45, mở cửa sổ lựa chọn 7 ngày khi đến hạn ngày 60 và tự ẩn tin
   * đăng quá hạn phản hồi. Trả về tổng số lượt xử lý.
   */
  int processConsignmentExpiries();

  /** UC65, BR-53: người bán chọn phương án xử lý khi tin đăng đến hạn (EXTEND/REDUCE_PRICE/TAKE_BACK). */
  ConsignmentListingDetailResponse submitExpiryChoice(
      Long listingId, ConsignmentExpiryChoiceRequest request, AuthenticatedAccount sellerAccount);
}
