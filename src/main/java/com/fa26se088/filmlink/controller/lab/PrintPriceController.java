package com.fa26se088.filmlink.controller.lab;

import com.fa26se088.filmlink.dto.lab.request.SavePrintPriceListRequest;
import com.fa26se088.filmlink.dto.lab.response.PrintPriceListResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.lab.PrintPriceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * UC13, BR-63: Film Lab Owner quản lý bảng giá in (khổ ảnh × bậc số lượng) của lab mình. Lab luôn
 * là lab của tài khoản đang đăng nhập ({@code /me}).
 */
@RestController
@RequestMapping("/api/v1/film-labs/me/print-prices")
@RequiredArgsConstructor
@PreAuthorize("hasRole('FILM_LAB_OWNER')")
@Tag(name = "Film Lab Price List", description = "Film Lab Owner quản lý Service Package (UC13)")
public class PrintPriceController {

  private final PrintPriceService printPriceService;

  @GetMapping
  @Operation(
      summary = "Bảng giá in của lab mình (BR-63)",
      description =
          "Theo khổ (nhỏ trước), mỗi khổ các bậc minQuantity tăng dần. sizes rỗng = lab không"
              + " nhận in.")
  public PrintPriceListResponse getMyPrintPrices(
      @AuthenticationPrincipal AuthenticatedAccount account) {
    return printPriceService.getMyPrintPrices(account.id());
  }

  @PutMapping
  @Operation(
      summary = "Thay toàn bộ bảng giá in của lab mình (BR-63)",
      description =
          "Đơn giá áp dụng khi đặt in = bậc có minQuantity lớn nhất ≤ số lượng đặt. Mỗi khổ phải"
              + " ACTIVE (422 LAB_PRINT_SIZE_NOT_ACTIVE) và có bậc minQuantity = 1 (422"
              + " LAB_PRINT_PRICE_BASE_TIER_MISSING, field sizes[i].tiers). minQuantity 1..500,"
              + " không trùng trong khổ; khổ không trùng (400). unitPriceVnd 1..50.000.000. sizes"
              + " rỗng = xoá hết, lab không nhận in. Đơn đã tạo giữ giá đã chụp.")
  public PrintPriceListResponse replaceMyPrintPrices(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestBody SavePrintPriceListRequest request) {
    return printPriceService.replaceMyPrintPrices(account.id(), request);
  }
}
