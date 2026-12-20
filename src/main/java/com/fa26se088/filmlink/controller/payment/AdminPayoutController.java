package com.fa26se088.filmlink.controller.payment;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.AdminPayoutFilter;
import com.fa26se088.filmlink.dto.payment.request.FailPayoutRequest;
import com.fa26se088.filmlink.dto.payment.response.PayoutResponse;
import com.fa26se088.filmlink.entity.payment.enums.PayoutRecipientType;
import com.fa26se088.filmlink.entity.payment.enums.PayoutStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.payment.PayoutService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Admin giám sát và ghi nhận chuyển khoản chi trả cho lab / người bán ký gửi (UC35, UC36, UH-24). */
@RestController
@RequestMapping("/api/v1/admin/payouts")
@RequiredArgsConstructor
@Tag(name = "Payouts (Admin)", description = "Admin giám sát và thực thi đợt giải ngân (UC35, UC36)")
public class AdminPayoutController {

  private final PayoutService payoutService;

  /** Tra cứu danh sách đợt chi trả toàn hệ thống có phân trang và bộ lọc mở rộng. */
  @GetMapping
  @PreAuthorize("hasRole('ADMIN')")
  @Operation(
      summary = "[Admin] Danh sách đợt chi trả toàn hệ thống, lọc theo trạng thái, loại người nhận, lab, mã payout và thời gian")
  public ResponseEntity<PageResponse<PayoutResponse>> list(
      @RequestParam(value = "status", required = false) PayoutStatus status,
      @RequestParam(value = "recipientType", required = false) PayoutRecipientType recipientType,
      @RequestParam(value = "filmLabId", required = false) Long filmLabId,
      @RequestParam(value = "payoutCode", required = false) String payoutCode,
      @RequestParam(value = "from", required = false) Instant from,
      @RequestParam(value = "to", required = false) Instant to,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount admin) {
    AdminPayoutFilter filter =
        new AdminPayoutFilter(status, recipientType, filmLabId, payoutCode, from, to);
    return ResponseEntity.ok(
        PageResponse.from(payoutService.getAllPayouts(filter, pageable, admin)));
  }

  /** Xem chi tiết một đợt chi trả và danh sách các dòng đơn hàng / ký gửi bên trong. */
  @GetMapping("/{id}")
  @PreAuthorize("hasRole('ADMIN')")
  @Operation(summary = "[Admin] Chi tiết đợt chi trả kèm từng dòng đơn/ký gửi và phân rã hoa hồng")
  public ResponseEntity<PayoutResponse> detail(
      @PathVariable("id") Long id, @AuthenticationPrincipal AuthenticatedAccount admin) {
    return ResponseEntity.ok(payoutService.getPayoutById(id, admin));
  }

  /** Ghi nhận đã chuyển khoản giải ngân kèm file biên lai chứng từ (BR-31). */
  @PostMapping(path = "/{id}/paid", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @PreAuthorize("hasRole('ADMIN')")
  @Operation(summary = "[Admin] Ghi nhận đã chuyển khoản kèm biên lai (PENDING -> PAID)")
  public ResponseEntity<PayoutResponse> markPaid(
      @PathVariable("id") Long id,
      @RequestPart(value = "receipt", required = false) MultipartFile receipt,
      @AuthenticationPrincipal AuthenticatedAccount admin) {
    return ResponseEntity.ok(payoutService.markPaid(id, receipt, admin));
  }

  /** Ghi nhận chuyển khoản thất bại để người nhận cập nhật lại tài khoản ngân hàng (UH-24). */
  @PostMapping("/{id}/failed")
  @PreAuthorize("hasRole('ADMIN')")
  @Operation(summary = "[Admin] Ghi nhận chuyển khoản thất bại kèm lý do (PENDING -> FAILED, UH-24)")
  public ResponseEntity<PayoutResponse> markFailed(
      @PathVariable("id") Long id,
      @Valid @RequestBody FailPayoutRequest request,
      @AuthenticationPrincipal AuthenticatedAccount admin) {
    return ResponseEntity.ok(payoutService.markFailed(id, request, admin));
  }

  /** Đưa đợt chi trả thất bại về PENDING và làm mới snapshot STK ngân hàng (UH-24). */
  @PostMapping("/{id}/retry")
  @PreAuthorize("hasRole('ADMIN')")
  @Operation(summary = "[Admin] Đặt lại đợt chi trả thất bại về PENDING sau khi người nhận cập nhật STK")
  public ResponseEntity<PayoutResponse> retry(
      @PathVariable("id") Long id, @AuthenticationPrincipal AuthenticatedAccount admin) {
    return ResponseEntity.ok(payoutService.retryPayout(id, admin));
  }
}
