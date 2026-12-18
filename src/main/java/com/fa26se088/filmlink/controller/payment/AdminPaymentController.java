package com.fa26se088.filmlink.controller.payment;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.AdminPaymentFilter;
import com.fa26se088.filmlink.dto.payment.response.AdminPaymentResponse;
import com.fa26se088.filmlink.dto.payment.response.PaymentGatewayEventResponse;
import com.fa26se088.filmlink.entity.payment.enums.PaymentDirection;
import com.fa26se088.filmlink.entity.payment.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.payment.AdminPaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Admin tra cứu sổ cái thanh toán, sự kiện cổng và hoàn tiền thủ công (SCR-58, UH-24). */
@RestController
@RequestMapping("/api/v1/admin/payments")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(
    name = "Payments (Admin)",
    description = "Sổ cái giao dịch thanh toán toàn sàn và hàng đợi hoàn tiền thủ công (SCR-58)")
public class AdminPaymentController {

  private final AdminPaymentService adminPaymentService;

  @GetMapping
  @Operation(
      summary =
          "[Admin] Sổ cái giao dịch thanh toán / hoàn tiền / nộp nợ toàn sàn (lọc status=AWAITING_MANUAL cho hàng đợi hoàn tiền thủ công)")
  public PageResponse<AdminPaymentResponse> search(
      @RequestParam(required = false) String transactionCode,
      @RequestParam(required = false) Long serviceOrderId,
      @RequestParam(required = false) Long consignmentSaleId,
      @RequestParam(required = false) Long commissionDebtId,
      @RequestParam(required = false) Long counterpartyAccountId,
      @RequestParam(required = false) PaymentPurpose purpose,
      @RequestParam(required = false) PaymentDirection direction,
      @RequestParam(required = false) PaymentMethod method,
      @RequestParam(required = false) PaymentStatus status,
      @RequestParam(required = false) Instant from,
      @RequestParam(required = false) Instant to,
      @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
          Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount admin) {
    AdminPaymentFilter filter =
        new AdminPaymentFilter(
            transactionCode,
            serviceOrderId,
            consignmentSaleId,
            commissionDebtId,
            counterpartyAccountId,
            purpose,
            direction,
            method,
            status,
            from,
            to);
    return adminPaymentService.searchPayments(filter, pageable, admin);
  }

  @PostMapping(path = "/{id}/manual-refund", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(
      summary = "[Admin] Ghi nhận đã chuyển khoản hoàn tiền thủ công kèm biên lai (UH-24, SCR-58)")
  public AdminPaymentResponse completeManualRefund(
      @PathVariable("id") Long id,
      @RequestPart(value = "receipt", required = false) MultipartFile receipt,
      @AuthenticationPrincipal AuthenticatedAccount admin) {
    return adminPaymentService.completeManualRefund(id, receipt, admin);
  }

  @GetMapping("/{id}/gateway-events")
  @Operation(
      summary = "[Admin] Xem lịch sử callback gốc từ cổng thanh toán (IPN / RETURN / QUERY)")
  public List<PaymentGatewayEventResponse> getGatewayEvents(
      @PathVariable("id") Long id, @AuthenticationPrincipal AuthenticatedAccount admin) {
    return adminPaymentService.getGatewayEvents(id, admin);
  }
}
