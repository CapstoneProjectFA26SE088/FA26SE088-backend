package com.fa26se088.filmlink.controller.marketplace;

import com.fa26se088.filmlink.dto.marketplace.response.ConsignmentSaleResponse;
import com.fa26se088.filmlink.service.marketplace.ConsignmentQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Admin tra cứu chi tiết giao dịch ký gửi phục vụ đối soát dòng tiền / chi trả (UC64). */
@RestController
@RequestMapping("/api/v1/admin/consignment-sales")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(
    name = "Consignment Sales (Admin)",
    description = "Admin tra cứu chi tiết giao dịch ký gửi phục vụ đối soát (UC64)")
public class AdminConsignmentController {

  private final ConsignmentQueryService queryService;

  @GetMapping("/{id}")
  @Operation(
      summary = "[Admin] Xem chi tiết giao dịch ký gửi kèm phân chia phí, hoa hồng và bàn giao")
  public ConsignmentSaleResponse getSaleDetail(@PathVariable("id") Long id) {
    return queryService.getAdminSaleDetail(id);
  }
}
