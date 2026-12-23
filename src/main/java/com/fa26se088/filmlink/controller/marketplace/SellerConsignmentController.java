package com.fa26se088.filmlink.controller.marketplace;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.marketplace.request.CancelConsignmentRequest;
import com.fa26se088.filmlink.dto.marketplace.request.ConsignmentExpiryChoiceRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CounterPriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CreateConsignmentBookingRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RejectPriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentBookingResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemDetailResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemOverviewResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentListingDetailResponse;
import com.fa26se088.filmlink.dto.marketplace.response.PriceOfferResponse;
import com.fa26se088.filmlink.dto.marketplace.response.SellerBookingSummaryResponse;
import com.fa26se088.filmlink.dto.marketplace.response.SellerSaleSummaryResponse;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentBookingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.marketplace.ConsignmentInspectionService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentListingService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentQueryService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Người bán đặt lịch mang thiết bị tới Lab và xác nhận đề xuất giá ký gửi (UC45, UC47). */
@RestController
@RequestMapping("/api/v1/consignments")
@RequiredArgsConstructor
public class SellerConsignmentController {

  private final ConsignmentInspectionService inspectionService;
  private final ConsignmentListingService listingService;
  private final ConsignmentQueryService queryService;

  /** Đặt lịch hẹn mang thiết bị cũ tới Film Lab để kiểm định ký gửi. */
  @PostMapping("/bookings")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<ConsignmentBookingResponse> createBooking(
      @Valid @RequestBody CreateConsignmentBookingRequest request,
      @AuthenticationPrincipal AuthenticatedAccount seller) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(inspectionService.createBooking(request, seller));
  }

  /** Người bán huỷ lịch hẹn ký gửi khi đang ở trạng thái BOOKED (UH-43, P-13). */
  @PostMapping("/bookings/{id}/cancel")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<ConsignmentBookingResponse> cancelBooking(
      @PathVariable("id") Long bookingId,
      @Valid @RequestBody(required = false) CancelConsignmentRequest request,
      @AuthenticationPrincipal AuthenticatedAccount seller) {
    return ResponseEntity.ok(inspectionService.cancelBooking(bookingId, request, seller));
  }

  /** Người bán chấp nhận mức giá đề xuất của Film Lab. */
  @PostMapping("/offers/{id}/accept")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<PriceOfferResponse> acceptOffer(
      @PathVariable("id") Long offerId, @AuthenticationPrincipal AuthenticatedAccount seller) {
    return ResponseEntity.ok(listingService.acceptOffer(offerId, seller));
  }

  /** Người bán phản đề xuất mức giá khác cho Film Lab (UC47, tối đa 3 vòng). */
  @PostMapping("/offers/{id}/counter")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<PriceOfferResponse> counterOffer(
      @PathVariable("id") Long offerId,
      @Valid @RequestBody CounterPriceOfferRequest request,
      @AuthenticationPrincipal AuthenticatedAccount seller) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(listingService.counterOfferBySeller(offerId, request, seller));
  }

  /** Người bán từ chối đề xuất giá và chấm dứt thương lượng (UH-45). */
  @PostMapping("/offers/{id}/reject")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<PriceOfferResponse> rejectOffer(
      @PathVariable("id") Long offerId,
      @Valid @RequestBody(required = false) RejectPriceOfferRequest request,
      @AuthenticationPrincipal AuthenticatedAccount seller) {
    return ResponseEntity.ok(listingService.rejectOfferBySeller(offerId, request, seller));
  }

  @GetMapping("/bookings")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<PageResponse<SellerBookingSummaryResponse>> listBookings(
      @RequestParam(value = "status", required = false) ConsignmentBookingStatus status,
      @PageableDefault(size = 20) Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount seller) {
    return ResponseEntity.ok(
        PageResponse.from(queryService.listSellerBookings(seller, status, pageable)));
  }

  @GetMapping("/items")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<PageResponse<ConsignmentItemOverviewResponse>> listItems(
      @RequestParam(value = "status", required = false) ConsignmentItemStatus status,
      @PageableDefault(size = 20) Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount seller) {
    return ResponseEntity.ok(
        PageResponse.from(queryService.listSellerItems(seller, status, pageable)));
  }

  @GetMapping("/items/{id}")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<ConsignmentItemDetailResponse> getItem(
      @PathVariable("id") Long itemId, @AuthenticationPrincipal AuthenticatedAccount seller) {
    return ResponseEntity.ok(queryService.getSellerItem(seller, itemId));
  }

  @GetMapping("/sales")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<PageResponse<SellerSaleSummaryResponse>> listSales(
      @PageableDefault(size = 20) Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount seller) {
    return ResponseEntity.ok(PageResponse.from(queryService.listSellerSales(seller, pageable)));
  }

  @Operation(
      summary = "Người bán đồng ý đề xuất giảm giá tin đăng (UC48, BR-52)",
      description =
          "Chấp nhận đề xuất giảm giá đang chờ của Film Lab và cập nhật giá tin đăng đang ON_SALE.")
  @PostMapping("/listings/{id}/price-reduction/accept")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<PriceOfferResponse> acceptPriceReduction(
      @PathVariable("id") Long listingId, @AuthenticationPrincipal AuthenticatedAccount seller) {
    return ResponseEntity.ok(listingService.acceptPriceReduction(listingId, seller));
  }

  @Operation(
      summary = "Người bán từ chối đề xuất giảm giá tin đăng (UC48, BR-52)",
      description = "Từ chối đề xuất giảm giá đang chờ và giữ nguyên giá bán hiện tại.")
  @PostMapping("/listings/{id}/price-reduction/reject")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<PriceOfferResponse> rejectPriceReduction(
      @PathVariable("id") Long listingId,
      @Valid @RequestBody(required = false) RejectPriceOfferRequest request,
      @AuthenticationPrincipal AuthenticatedAccount seller) {
    return ResponseEntity.ok(listingService.rejectPriceReduction(listingId, request, seller));
  }

  @Operation(
      summary = "Người bán chọn phương án khi tin đăng ký gửi hết hạn (UC65, BR-53)",
      description =
          "Chọn EXTEND (gia hạn thêm 30 ngày), REDUCE_PRICE (mở đề xuất giảm giá EXPIRY_REDUCTION"
              + " gửi Lab duyệt) hoặc TAKE_BACK (ẩn tin đăng và nhận lại thiết bị) trong cửa sổ"
              + " 7 ngày. Trả 404 nếu không sở hữu, 409 nếu tin LOCKED/SOLD hoặc ngoài cửa sổ.")
  @PostMapping("/listings/{id}/expiry-choice")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<ConsignmentListingDetailResponse> submitExpiryChoice(
      @PathVariable("id") Long listingId,
      @Valid @RequestBody ConsignmentExpiryChoiceRequest request,
      @AuthenticationPrincipal AuthenticatedAccount seller) {
    return ResponseEntity.ok(listingService.submitExpiryChoice(listingId, request, seller));
  }
}
