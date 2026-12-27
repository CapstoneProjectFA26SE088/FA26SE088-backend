package com.fa26se088.filmlink.controller.lab;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.lab.request.SearchLabCustomerRequest;
import com.fa26se088.filmlink.dto.lab.response.LabCustomerOrderResponse;
import com.fa26se088.filmlink.dto.lab.response.LabCustomerResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.lab.LabCustomerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * UC14: Film Lab Owner xem khách hàng của lab mình. Lab luôn là lab của tài khoản đang đăng nhập,
 * không nhận {@code labId} từ client.
 */
@RestController
@RequestMapping("/api/v1/lab/customers")
@RequiredArgsConstructor
@PreAuthorize("hasRole('FILM_LAB_OWNER')")
@Tag(name = "Film Lab Customers", description = "Khách hàng của Film Lab (UC14, SCR-47)")
public class LabCustomerController {

  private final LabCustomerService labCustomerService;

  @GetMapping
  @Operation(
      summary = "Khách đã có ít nhất một đơn với lab, đơn gần nhất trước (UC14, BR-44)",
      description =
          "q (2-100 ký tự): tên khách hoặc mã đơn tại lab; số liệu của khách vẫn tính trên mọi đơn"
              + " tại lab. totalServiceValueVnd bỏ đơn đã huỷ. contactPhone lấy từ đơn gần nhất,"
              + " null khi đơn đó không ghi số. Không có email. q sai độ dài -> 400"
              + " VALIDATION_ERROR; tài khoản chưa có lab -> 404 LAB_NOT_FOUND.")
  public PageResponse<LabCustomerResponse> getMyCustomers(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @ParameterObject @ModelAttribute SearchLabCustomerRequest request,
      @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
    return labCustomerService.getMyCustomers(account.id(), request, pageable);
  }

  @GetMapping("/{accountId}/orders")
  @Operation(
      summary = "Lịch sử đơn của khách tại lab này, mới nhất trước (UC14, BR-44)",
      description =
          "Gồm cả đơn đã huỷ. Khách không có đơn nào với lab -> 404 LAB_CUSTOMER_NOT_FOUND. Xem"
              + " chi tiết đơn ở GET /api/v1/lab/orders/{id}.")
  public PageResponse<LabCustomerOrderResponse> getMyCustomerOrders(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long accountId,
      @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
    return labCustomerService.getMyCustomerOrders(account.id(), accountId, pageable);
  }
}
