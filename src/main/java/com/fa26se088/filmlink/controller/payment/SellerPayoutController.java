package com.fa26se088.filmlink.controller.payment;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.response.PayoutResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.payment.PayoutService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Người bán ký gửi xem các đợt chi trả của chính mình (UC64). */
@RestController
@RequestMapping("/api/v1/me/payouts")
@RequiredArgsConstructor
public class SellerPayoutController {

  private final PayoutService payoutService;

  /** Danh sách đợt chi trả dành cho tài khoản đang đăng nhập, mới nhất trước. */
  @GetMapping
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<PageResponse<PayoutResponse>> myPayouts(
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount account) {
    return ResponseEntity.ok(PageResponse.from(payoutService.getMySellerPayouts(pageable, account)));
  }
}