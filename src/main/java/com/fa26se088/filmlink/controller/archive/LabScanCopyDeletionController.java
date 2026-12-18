package com.fa26se088.filmlink.controller.archive;

import com.fa26se088.filmlink.dto.archive.request.ConfirmScanCopyDeletionsRequest;
import com.fa26se088.filmlink.dto.archive.request.SearchScanCopyDeletionRequest;
import com.fa26se088.filmlink.dto.archive.response.ScanCopyDeletionResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.archive.ScanCopyDeletionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** UC75, BR-65: Film Lab Owner xác nhận đã xoá bản sao scan hết thời hạn lưu. */
@RestController
@RequestMapping("/api/v1/lab/scan-copy-deletions")
@RequiredArgsConstructor
@PreAuthorize("hasRole('FILM_LAB_OWNER')")
@Tag(name = "Scan Copy Deletions (Lab)", description = "Xác nhận xoá bản sao scan (UC75)")
public class LabScanCopyDeletionController {

  private final ScanCopyDeletionService scanCopyDeletionService;

  @GetMapping
  @Operation(
      summary = "Đơn cần xoá bản sao scan của lab tôi, hạn sớm nhất trước",
      description =
          "UC75, BR-65. state: DUE (đã tới hạn, trễ chưa quá 7 ngày), OVERDUE (trễ quá 7 ngày, đã"
              + " bị gắn cờ cho Admin), CONFIRMED, ALL (mặc định, gồm cả đơn chưa tới hạn)."
              + " excludedSampleFrames là số khung khách cho làm ảnh mẫu, lab được giữ lại. size"
              + " 1–100, mặc định 20.")
  public PageResponse<ScanCopyDeletionResponse> getMyDeletions(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @ParameterObject @ModelAttribute SearchScanCopyDeletionRequest request) {
    return scanCopyDeletionService.getMyDeletions(account.id(), request);
  }

  @PostMapping("/confirm")
  @Operation(
      summary = "Xác nhận đã xoá bản sao scan của một hoặc nhiều đơn (không rút lại được)",
      description =
          "UC75, BR-65, BR-32. 1–50 đơn, note tối đa 500 ký tự (ghi vào audit). Một đơn sai thì"
              + " không xác nhận đơn nào → 409 SCAN_DELETION_NOT_CONFIRMABLE kèm orders:"
              + " [{orderId, orderCode, reason}], reason = NOT_FOUND (không có hoặc của lab khác),"
              + " NOT_DUE, ALREADY_CONFIRMED, OPEN_COMPLAINT. Trả các đơn vừa xác nhận.")
  public List<ScanCopyDeletionResponse> confirm(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestBody ConfirmScanCopyDeletionsRequest request) {
    return scanCopyDeletionService.confirm(account.id(), request);
  }
}
