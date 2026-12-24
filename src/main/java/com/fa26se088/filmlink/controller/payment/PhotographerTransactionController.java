package com.fa26se088.filmlink.controller.payment;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.PhotographerTransactionType;
import com.fa26se088.filmlink.dto.payment.response.PhotographerTransactionResponse;
import com.fa26se088.filmlink.dto.payment.response.PhotographerTransactionSummaryResponse;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.payment.PhotographerTransactionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Photographer xem lịch sử giao dịch và tổng hợp dòng tiền của chính mình (BE2-01, HD-04). */
@RestController
@RequestMapping("/api/v1/me/transactions")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('PHOTOGRAPHER', 'PHOTOGRAPHY_EXPERT')")
@Tag(
    name = "Photographer Transactions",
    description = "Lịch sử giao dịch và tổng hợp dòng tiền của Photographer (BE2-01, HD-04)")
public class PhotographerTransactionController {

  private final PhotographerTransactionService transactionService;

  @GetMapping
  @Operation(
      summary = "Lịch sử giao dịch của Photographer đang đăng nhập (BE2-01, HD-04)",
      description =
          "Hợp nhất thanh toán đơn dịch vụ, hoàn tiền, phí huỷ đơn và giao dịch mua hàng ký gửi"
              + " của chính tài khoản đang đăng nhập. Lỗi: VALIDATION_ERROR (400) nếu from > to.")
  public ResponseEntity<PageResponse<PhotographerTransactionResponse>> getMyTransactions(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @RequestParam(required = false) PhotographerTransactionType type,
      @RequestParam(required = false) PaymentStatus status,
      @PageableDefault(size = 20) Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount account) {
    return ResponseEntity.ok(
        PageResponse.from(
            transactionService.getMyTransactions(from, to, type, status, pageable, account)));
  }

  @GetMapping("/summary")
  @Operation(
      summary = "Tổng hợp dòng tiền của Photographer theo khoảng thời gian (BE2-01, HD-04)",
      description =
          "Tổng hợp các giao dịch SUCCEEDED (tổng đã thanh toán, tổng đã được hoàn) và phí huỷ"
              + " (chỉ số tham khảo, không cộng chồng vào tổng đã thanh toán).")
  public ResponseEntity<PhotographerTransactionSummaryResponse> getMyTransactionSummary(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
      @AuthenticationPrincipal AuthenticatedAccount account) {
    return ResponseEntity.ok(transactionService.getMyTransactionSummary(from, to, account));
  }
}
