package com.fa26se088.filmlink.controller.marketplace;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.BulkImportObservationsRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.MarketObservationFilter;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.ReviewPriceExceptionRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.request.UpdateObservationEligibilityRequest;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.BulkImportObservationsResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.MarketObservationResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.PriceExceptionReviewResponse;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.ObservationEligibility;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceExceptionReviewStatus;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceObservationSource;
import com.fa26se088.filmlink.entity.marketplace.pricing.enums.PriceSpaceType;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.marketplace.pricing.MarketObservationService;
import com.fa26se088.filmlink.service.marketplace.pricing.PriceExceptionReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Quản trị dữ liệu quan sát giá thị trường của Reference Price Engine dành cho Admin. */
@RestController
@RequestMapping("/api/v1/admin/reference-prices")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(
    name = "Reference Price Engine (Admin)",
    description = "Quản trị dữ liệu quan sát giá thị trường cho FilmLink Reference Price Engine")
public class AdminReferencePriceController {

  private final MarketObservationService marketObservationService;
  private final PriceExceptionReviewService priceExceptionReviewService;

  @Operation(
      summary = "[Admin] Nhập hàng loạt quan sát giá thị trường bên ngoài",
      description =
          "Chạy từng bản ghi qua bộ chuẩn hóa Layer 1 (lọc nhiễu, fixed-lens whitelist, phát hiện"
              + " combo) và bỏ qua bản ghi trùng (sourceType, externalRef) một cách lũy đẳng.")
  @PostMapping("/observations/import")
  public ResponseEntity<BulkImportObservationsResponse> importObservations(
      @Valid @RequestBody BulkImportObservationsRequest request,
      @AuthenticationPrincipal AuthenticatedAccount account) {
    Long adminId = account != null ? account.id() : null;
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(marketObservationService.importExternalObservations(request, adminId));
  }

  @Operation(
      summary = "[Admin] Tra cứu danh sách quan sát giá thị trường",
      description =
          "Lọc theo nguồn dữ liệu, không gian giá, eligibility, cờ nhiễu/combo, hãng và mã model"
              + " chuẩn hóa; phân trang mới nhất theo observedAt.")
  @GetMapping("/observations")
  public ResponseEntity<PageResponse<MarketObservationResponse>> searchObservations(
      @RequestParam(value = "sourceType", required = false) PriceObservationSource sourceType,
      @RequestParam(value = "priceSpace", required = false) PriceSpaceType priceSpace,
      @RequestParam(value = "eligibility", required = false) ObservationEligibility eligibility,
      @RequestParam(value = "isNoise", required = false) Boolean isNoise,
      @RequestParam(value = "isComboBundle", required = false) Boolean isComboBundle,
      @RequestParam(value = "brand", required = false) String brand,
      @RequestParam(value = "normalizedModel", required = false) String normalizedModel,
      @PageableDefault(size = 20, sort = "observedAt", direction = Sort.Direction.DESC)
          Pageable pageable) {
    MarketObservationFilter filter =
        new MarketObservationFilter(
            sourceType,
            priceSpace,
            eligibility,
            isNoise,
            isComboBundle,
            brand,
            normalizedModel);
    return ResponseEntity.ok(marketObservationService.searchObservations(filter, pageable));
  }

  @Operation(
      summary = "[Admin] Cập nhật trạng thái eligibility của quan sát giá thị trường",
      description =
          "Cho phép Admin chuyển đổi trạng thái ELIGIBLE / NEEDS_REVIEW / EXCLUDED kèm audit log.")
  @PatchMapping("/observations/{id}/eligibility")
  public ResponseEntity<MarketObservationResponse> updateEligibility(
      @PathVariable("id") Long observationId,
      @Valid @RequestBody UpdateObservationEligibilityRequest request,
      @AuthenticationPrincipal AuthenticatedAccount account) {
    Long adminId = account != null ? account.id() : null;
    return ResponseEntity.ok(
        marketObservationService.updateEligibility(observationId, request, adminId));
  }

  @Operation(
      summary = "[Admin] Danh sách hàng đợi rà soát ngoại lệ giá (PR-02 / PR-08)",
      description =
          "Phân trang các bản ghi ngoại lệ giá (PR-02 vượt biên cực đoan, PR-08 cụm tin spam), lọc"
              + " tùy chọn theo trạng thái và mã quy tắc.")
  @GetMapping("/exception-reviews")
  public ResponseEntity<PageResponse<PriceExceptionReviewResponse>> listExceptionReviews(
      @RequestParam(value = "status", required = false) PriceExceptionReviewStatus status,
      @RequestParam(value = "triggerRuleCode", required = false) String triggerRuleCode,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable) {
    return ResponseEntity.ok(
        priceExceptionReviewService.listReviews(status, triggerRuleCode, pageable));
  }

  @Operation(
      summary = "[Admin] Xem chi tiết bản ghi rà soát ngoại lệ giá",
      description = "Trả về chi tiết bản ghi rà soát ngoại lệ giá kèm ngữ cảnh snapshot bất biến.")
  @GetMapping("/exception-reviews/{id}")
  public ResponseEntity<PriceExceptionReviewResponse> getExceptionReview(
      @PathVariable("id") Long reviewId) {
    return ResponseEntity.ok(priceExceptionReviewService.getReview(reviewId));
  }

  @Operation(
      summary = "[Admin] Kết luận rà soát ngoại lệ giá (ACKNOWLEDGED / FLAGGED)",
      description =
          "Cập nhật trạng thái rà soát ngoại lệ giá kèm ghi chú của Admin và lưu audit log"
              + " trước/sau.")
  @PatchMapping("/exception-reviews/{id}")
  public ResponseEntity<PriceExceptionReviewResponse> reviewException(
      @PathVariable("id") Long reviewId,
      @Valid @RequestBody ReviewPriceExceptionRequest request,
      @AuthenticationPrincipal AuthenticatedAccount account) {
    Long adminId = account != null ? account.id() : null;
    return ResponseEntity.ok(
        priceExceptionReviewService.reviewException(reviewId, request, adminId));
  }
}
