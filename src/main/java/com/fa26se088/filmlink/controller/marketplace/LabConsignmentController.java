package com.fa26se088.filmlink.controller.marketplace;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.ReferencePriceSnapshotResponse;
import com.fa26se088.filmlink.dto.marketplace.request.CancelConsignmentRequest;
import com.fa26se088.filmlink.dto.marketplace.request.CreatePriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.ListingReasonRequest;
import com.fa26se088.filmlink.dto.marketplace.request.ProposeListingPriceReductionRequest;
import com.fa26se088.filmlink.dto.marketplace.request.PublishConsignmentListingRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RecordConditionReportRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RecordConsignmentHandoverRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RejectConsignmentReturnRequest;
import com.fa26se088.filmlink.dto.marketplace.request.RejectPriceOfferRequest;
import com.fa26se088.filmlink.dto.marketplace.request.UpdateConsignmentListingRequest;
import com.fa26se088.filmlink.dto.marketplace.response.ConditionReportResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentBookingResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemDetailResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemOverviewResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentItemResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentListingDetailResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentListingSummaryResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentPriceAgreementResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentReturnRequestResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentSaleResponse;
import com.fa26se088.filmlink.dto.marketplace.response.LabBookingSummaryResponse;
import com.fa26se088.filmlink.dto.marketplace.response.LabSaleSummaryResponse;
import com.fa26se088.filmlink.dto.marketplace.response.PriceOfferResponse;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentBookingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentItemStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentListingStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentReturnRequestStatus;
import com.fa26se088.filmlink.entity.marketplace.enums.ConsignmentSaleStatus;
import io.swagger.v3.oas.annotations.Operation;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.marketplace.ConsignmentInspectionService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentListingService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentQueryService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentReturnService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentSaleService;
import com.fa26se088.filmlink.service.marketplace.pricing.ReferencePriceEngineService;
import jakarta.validation.Valid;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Hàng đợi tác vụ ký gửi tại quầy dành cho Chủ Film Lab (UC46, UC47, UC48, UC63). */
@RestController
@RequestMapping("/api/v1/lab/consignments")
@RequiredArgsConstructor
public class LabConsignmentController {

  private final ConsignmentInspectionService inspectionService;
  private final ConsignmentListingService listingService;
  private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private final ConsignmentSaleService saleService;
  private final ConsignmentQueryService queryService;
  private final ConsignmentReturnService returnService;
  private final ReferencePriceEngineService referencePriceEngineService;
  private final Clock clock;

  /** Check-in lịch hẹn khi người bán mang thiết bị tới quầy Lab. */
  @PostMapping("/bookings/{id}/check-in")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentBookingResponse> checkInBooking(
      @PathVariable("id") Long bookingId, @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(inspectionService.checkInBooking(bookingId, owner));
  }

  /** Lập biên bản kiểm định thiết bị kèm tối thiểu 4 ảnh bằng chứng thực tế. */
  @PostMapping(
      path = "/items/{id}/condition-report",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConditionReportResponse> recordConditionReport(
      @PathVariable("id") Long itemId,
      @Valid @RequestPart("data") RecordConditionReportRequest data,
      @RequestPart(value = "photos", required = false) List<MultipartFile> photos,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(inspectionService.recordConditionReport(itemId, data, photos, owner));
  }

  /** Đánh giá giá tham khảo V4.0 và tạo bản chụp bất biến phục vụ thương lượng giá (UC46 -> UC47). */
  @Operation(
      summary = "Tính giá tham khảo thị trường cho thiết bị ký gửi (UC46 -> UC47)",
      description =
          "Chạy FilmLink Reference Price Engine (V4.0) trên thiết bị đã có biên bản kiểm định"
              + " ACCEPTED, lưu snapshot bất biến và trả về dải giá tham khảo mang tính tham vấn"
              + " (block = false).")
  @GetMapping("/items/{id}/reference-price")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ReferencePriceSnapshotResponse> evaluateReferencePrice(
      @PathVariable("id") Long itemId, @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(referencePriceEngineService.evaluateForLabItem(itemId, owner));
  }

  /** Truy xuất bản chụp giá tham khảo bất biến đã lưu để đối chiếu trong UC47. */
  @Operation(
      summary = "Xem lại bản chụp giá tham khảo bất biến (UC47)",
      description =
          "Trả về snapshot giá tham khảo đã đóng băng gắn với thiết bị thuộc Film Lab đang đăng nhập.")
  @GetMapping("/reference-price-snapshots/{snapshotId}")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ReferencePriceSnapshotResponse> getReferencePriceSnapshot(
      @PathVariable("snapshotId") Long snapshotId,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(referencePriceEngineService.getSnapshotForLab(snapshotId, owner));
  }

  /** Gửi đề xuất giá bán lần đầu cho thiết bị sau khi kiểm định ACCEPTED. */
  @PostMapping("/items/{id}/offers")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<PriceOfferResponse> createInitialOffer(
      @PathVariable("id") Long itemId,
      @Valid @RequestBody CreatePriceOfferRequest request,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(listingService.createInitialOffer(itemId, request, owner));
  }

  /** Film Lab đồng ý mức giá phản đề xuất của người bán (UC47, BR-52). */
  @PostMapping("/offers/{id}/accept")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<PriceOfferResponse> acceptOffer(
      @PathVariable("id") Long offerId, @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(listingService.acceptOfferByLab(offerId, owner));
  }

  /** Film Lab gửi đề xuất giá vòng tiếp theo (tối đa vòng 3) phản hồi người bán (UC47). */
  @PostMapping("/offers/{id}/counter")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<PriceOfferResponse> counterOffer(
      @PathVariable("id") Long offerId,
      @Valid @RequestBody CreatePriceOfferRequest request,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(listingService.counterOfferByLab(offerId, request, owner));
  }

  /** Film Lab từ chối mức giá phản đề xuất của người bán -> AWAITING_COLLECTION (UH-45). */
  @PostMapping("/offers/{id}/reject")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<PriceOfferResponse> rejectOffer(
      @PathVariable("id") Long offerId,
      @Valid @RequestBody(required = false) RejectPriceOfferRequest request,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(listingService.rejectOfferByLab(offerId, request, owner));
  }

  /** Film Lab xác nhận người bán đã tới nhận lại thiết bị từ AWAITING_COLLECTION (UH-45). */
  @PostMapping("/items/{id}/collect")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentItemResponse> markItemCollected(
      @PathVariable("id") Long itemId, @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(listingService.markItemCollected(itemId, owner));
  }

  /** Film Lab báo thiết bị ký gửi bị mất hoặc hư hỏng tại Lab -> LOST_OR_DAMAGED (BR-50, P-13). */
  @PostMapping("/items/{id}/lost-or-damaged")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentItemResponse> markItemLostOrDamaged(
      @PathVariable("id") Long itemId,
      @Valid @RequestBody(required = false) CancelConsignmentRequest request,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(saleService.markItemLostOrDamaged(itemId, request, owner));
  }

  /** Xuất bản tin đăng bán công khai cho thiết bị đã thống nhất giá với người bán. */
  @PostMapping("/items/{id}/listing")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentListingDetailResponse> publishListing(
      @PathVariable("id") Long itemId,
      @Valid @RequestBody PublishConsignmentListingRequest request,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(listingService.publishListing(itemId, request, owner));
  }

  /** Bàn giao thiết bị cho người mua tại quầy Lab kèm ảnh bằng chứng tình trạng. */
  @PostMapping(path = "/sales/{id}/handover", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentSaleResponse> recordHandover(
      @PathVariable("id") Long saleId,
      @Valid @RequestPart(value = "data", required = false) RecordConsignmentHandoverRequest data,
      @RequestPart(value = "photos", required = false) List<MultipartFile> photos,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(saleService.recordHandover(saleId, data, photos, owner));
  }

  /** Film Lab huỷ giao dịch đang chờ bàn giao (AWAITING_HANDOVER); hoàn tiền nếu đã trả ONLINE. */
  @PostMapping("/sales/{id}/cancel")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentSaleResponse> cancelSale(
      @PathVariable("id") Long saleId,
      @Valid @RequestBody(required = false) CancelConsignmentRequest request,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(saleService.cancelSaleByLab(saleId, request, owner));
  }

  @GetMapping("/bookings")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<List<LabBookingSummaryResponse>> listBookings(
      @RequestParam(value = "date", required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate date,
      @RequestParam(value = "status", required = false) ConsignmentBookingStatus status,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    LocalDate day = date != null ? date : LocalDate.now(clock.withZone(VIETNAM_ZONE));
    return ResponseEntity.ok(queryService.listLabBookings(owner, day, status));
  }

  @GetMapping("/items")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<PageResponse<ConsignmentItemOverviewResponse>> listItems(
      @RequestParam(value = "status", required = false) ConsignmentItemStatus status,
      @PageableDefault(size = 20) Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(PageResponse.from(queryService.listLabItems(owner, status, pageable)));
  }

  @GetMapping("/items/{id}")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentItemDetailResponse> getItem(
      @PathVariable("id") Long itemId, @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(queryService.getLabItem(owner, itemId));
  }

  @Operation(
      summary = "Lịch sử các phiên bản chốt giá ký gửi của thiết bị (UC47, UC48, BR-52)",
      description =
          "Trả về danh sách các bản ghi chốt giá bất biến (append-only) theo thứ tự versionNumber"
              + " tăng dần, kèm referenceSnapshotId truy vết.")
  @GetMapping("/items/{id}/price-agreements")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<List<ConsignmentPriceAgreementResponse>> listItemPriceAgreements(
      @PathVariable("id") Long itemId, @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(queryService.listLabItemPriceAgreements(owner, itemId));
  }

  @GetMapping("/sales")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<PageResponse<LabSaleSummaryResponse>> listSales(
      @RequestParam(value = "status", required = false) ConsignmentSaleStatus status,
      @PageableDefault(size = 20) Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(PageResponse.from(queryService.listLabSales(owner, status, pageable)));
  }

  @Operation(
      summary = "Danh sách tin đăng ký gửi của Film Lab (UC48)",
      description = "Lọc tin đăng của chính Lab theo trạng thái (tuỳ chọn), phân trang mới nhất.")
  @GetMapping("/listings")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<PageResponse<ConsignmentListingSummaryResponse>> listListings(
      @RequestParam(value = "status", required = false) ConsignmentListingStatus status,
      @PageableDefault(size = 20) Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(
        PageResponse.from(listingService.listLabListings(status, pageable, owner)));
  }

  @Operation(
      summary = "Cập nhật thông tin tin đăng ký gửi (UC48, BR-52)",
      description =
          "Cập nhật tiêu đề, mô tả và hình thức nhận hàng (không sửa giá trực tiếp). "
              + "Mã lỗi: LISTING_LOCKED (409), LISTING_VERSION_CONFLICT (409).")
  @PutMapping("/listings/{id}")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentListingDetailResponse> updateListing(
      @PathVariable("id") Long listingId,
      @Valid @RequestBody UpdateConsignmentListingRequest request,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(listingService.updateListing(listingId, request, owner));
  }

  @Operation(
      summary = "Đề xuất giảm giá tin đăng ký gửi (UC48, BR-52)",
      description =
          "Film Lab đề xuất mức giá mới thấp hơn giá hiện tại kèm lý do 20-1000 ký tự để người bán"
              + " xác nhận (tối đa 3 vòng). Mã lỗi: LISTING_LOCKED, CONSIGNMENT_OFFER_MAX_ROUNDS_EXCEEDED.")
  @PostMapping("/listings/{id}/price-reduction")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<PriceOfferResponse> proposePriceReduction(
      @PathVariable("id") Long listingId,
      @Valid @RequestBody ProposeListingPriceReductionRequest request,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(listingService.proposePriceReduction(listingId, request, owner));
  }

  @Operation(
      summary = "Tạm ẩn tin đăng ký gửi (UC48)",
      description =
          "Chuyển tin đăng sang HIDDEN kèm lý do và tự thu hồi đề xuất giảm giá đang chờ. "
              + "Mã lỗi: LISTING_LOCKED (409).")
  @PostMapping("/listings/{id}/hide")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentListingDetailResponse> hideListing(
      @PathVariable("id") Long listingId,
      @Valid @RequestBody ListingReasonRequest request,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(listingService.hideListing(listingId, request, owner));
  }

  @Operation(
      summary = "Mở bán lại tin đăng đang tạm ẩn (UC48)",
      description =
          "Chuyển tin đăng từ HIDDEN về ON_SALE nếu chưa hết hạn và thiết bị chưa chờ hoàn trả.")
  @PostMapping("/listings/{id}/unhide")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentListingDetailResponse> unhideListing(
      @PathVariable("id") Long listingId, @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(listingService.unhideListing(listingId, owner));
  }

  @Operation(
      summary = "Gỡ tin đăng ký gửi vĩnh viễn (UC48)",
      description =
          "Chuyển tin đăng sang REMOVED, thiết bị sang AWAITING_COLLECTION và thu hồi đề xuất giảm"
              + " giá đang chờ. Mã lỗi: LISTING_LOCKED (409).")
  @PostMapping("/listings/{id}/remove")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentListingDetailResponse> removeListing(
      @PathVariable("id") Long listingId,
      @Valid @RequestBody ListingReasonRequest request,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(listingService.removeListing(listingId, request, owner));
  }

  @Operation(
      summary = "Danh sách yêu cầu trả hàng ký gửi của Film Lab (UC66)",
      description = "Lọc theo trạng thái (tuỳ chọn), phân trang mới nhất trước.")
  @GetMapping("/return-requests")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<PageResponse<ConsignmentReturnRequestResponse>> listReturnRequests(
      @RequestParam(value = "status", required = false) ConsignmentReturnRequestStatus status,
      @PageableDefault(size = 20) Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(
        PageResponse.from(returnService.listLabReturnRequests(status, pageable, owner)));
  }

  @Operation(
      summary = "Film Lab chấp nhận yêu cầu trả hàng ký gửi (UC66, BR-56)",
      description =
          "Chuyển trạng thái sang ACCEPTED, tạo hoàn tiền cho người mua, miễn phí ký gửi của Lab"
              + " và huỷ khoản giải ngân chưa chi trả.")
  @PostMapping("/return-requests/{id}/accept")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentReturnRequestResponse> acceptReturnRequest(
      @PathVariable("id") Long returnRequestId,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(returnService.acceptReturnRequest(returnRequestId, owner));
  }

  @Operation(
      summary = "Film Lab từ chối yêu cầu trả hàng ký gửi và chuyển Admin phân xử (UC66, BR-47)",
      description = "Chuyển trạng thái sang ESCALATED và tự động tạo khiếu nại ITEM_CONDITION.")
  @PostMapping("/return-requests/{id}/reject")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentReturnRequestResponse> rejectReturnRequest(
      @PathVariable("id") Long returnRequestId,
      @Valid @RequestBody RejectConsignmentReturnRequest request,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(returnService.rejectReturnRequest(returnRequestId, request, owner));
  }

  @Operation(
      summary = "Film Lab xác nhận đã nhận lại thiết bị trả hàng (UC66)",
      description =
          "Chuyển yêu cầu trả hàng từ ACCEPTED sang COMPLETED và chuyển thiết bị sang"
              + " AWAITING_COLLECTION để người bán tới nhận lại.")
  @PostMapping("/return-requests/{id}/complete")
  @PreAuthorize("hasRole('FILM_LAB_OWNER')")
  public ResponseEntity<ConsignmentReturnRequestResponse> completeReturnRequest(
      @PathVariable("id") Long returnRequestId,
      @AuthenticationPrincipal AuthenticatedAccount owner) {
    return ResponseEntity.ok(returnService.completeReturnRequest(returnRequestId, owner));
  }
}
