package com.fa26se088.filmlink.controller.archive;

import com.fa26se088.filmlink.dto.archive.request.SearchAdminScanCopyDeletionRequest;
import com.fa26se088.filmlink.dto.archive.response.AdminScanCopyDeletionResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.service.archive.ScanCopyDeletionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** UC75, BR-65: Admin theo dõi lab chậm xác nhận xoá bản sao scan. */
@RestController
@RequestMapping("/api/v1/admin/scan-copy-deletions")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Scan Copy Deletions (Admin)", description = "Theo dõi xoá bản sao scan (UC75)")
public class AdminScanCopyDeletionController {

  private final ScanCopyDeletionService scanCopyDeletionService;

  @GetMapping
  @Operation(
      summary = "[Admin] Nghĩa vụ xoá bản sao scan của mọi lab, hạn sớm nhất trước",
      description =
          "UC75, BR-65. Chỉ đọc. overdueOnly = true: chỉ đơn chưa xác nhận sau hạn 7 ngày; mặc định"
              + " false. openComplaint = true: đơn có khiếu nại đang mở nên lab chưa xác nhận được."
              + " size 1–100, mặc định 20.")
  public PageResponse<AdminScanCopyDeletionResponse> search(
      @Valid @ParameterObject @ModelAttribute SearchAdminScanCopyDeletionRequest request) {
    return scanCopyDeletionService.searchForAdmin(request);
  }
}
