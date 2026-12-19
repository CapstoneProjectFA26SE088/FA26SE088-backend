package com.fa26se088.filmlink.controller.marketplace;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.marketplace.request.CancelConsignmentRequest;
import com.fa26se088.filmlink.dto.marketplace.response.BuyerSaleResponse;
import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentSaleResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.marketplace.ConsignmentQueryService;
import com.fa26se088.filmlink.service.marketplace.ConsignmentSaleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Người mua xem giao dịch ký gửi của chính mình (trang kết quả VNPay, UC62). */
@RestController
@RequestMapping("/api/v1/consignment-sales")
@RequiredArgsConstructor
public class BuyerConsignmentSaleController {

  private final ConsignmentQueryService queryService;
  private final ConsignmentSaleService saleService;

  @GetMapping
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<PageResponse<BuyerSaleResponse>> list(
      @PageableDefault(size = 20) Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount buyer) {
    return ResponseEntity.ok(PageResponse.from(queryService.listBuyerSales(buyer, pageable)));
  }

  @GetMapping("/{id}")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<BuyerSaleResponse> get(
      @PathVariable("id") Long saleId, @AuthenticationPrincipal AuthenticatedAccount buyer) {
    return ResponseEntity.ok(queryService.getBuyerSale(buyer, saleId));
  }

  /** Người mua huỷ giao dịch đang chờ bàn giao (AWAITING_HANDOVER); hoàn tiền nếu đã trả ONLINE. */
  @PostMapping("/{id}/cancel")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  public ResponseEntity<ConsignmentSaleResponse> cancel(
      @PathVariable("id") Long saleId,
      @Valid @RequestBody(required = false) CancelConsignmentRequest request,
      @AuthenticationPrincipal AuthenticatedAccount buyer) {
    return ResponseEntity.ok(saleService.cancelSaleByBuyer(saleId, request, buyer));
  }
}
