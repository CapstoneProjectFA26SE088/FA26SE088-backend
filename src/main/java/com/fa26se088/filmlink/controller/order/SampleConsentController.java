package com.fa26se088.filmlink.controller.order;

import com.fa26se088.filmlink.dto.order.request.UpdateSampleConsentsRequest;
import com.fa26se088.filmlink.dto.order.response.RollSampleConsentsResponse;
import com.fa26se088.filmlink.dto.order.response.UpdateSampleConsentsResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.order.SampleConsentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * UC74, BR-66: Photographer quản lý consent ảnh mẫu trong Digital Film Archive của mình. Ở domain
 * order cùng {@link DigitalFilmArchiveController} vì quyền dựa trên đơn.
 */
@RestController
@RequestMapping("/api/v1/me/archive")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PHOTOGRAPHER')")
@Tag(name = "Sample Image Consent", description = "Cho phép lab dùng ảnh làm ảnh mẫu (UC74)")
public class SampleConsentController {

  private final SampleConsentService sampleConsentService;

  @GetMapping("/rolls/{archiveRollId}/sample-consents")
  @Operation(
      summary = "Các khung của cuộn kèm trạng thái consent ảnh mẫu",
      description =
          "UC74, BR-66. consent = GRANTED hoặc NONE (mặc định). previewUrl là link ký 15 phút. Cuộn"
              + " không tồn tại hoặc của người khác → 404 ARCHIVE_ROLL_NOT_FOUND; đơn chưa"
              + " DELIVERED / CLOSED → 409 SCAN_CONSENT_NOT_ALLOWED.")
  public RollSampleConsentsResponse getRollConsents(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long archiveRollId) {
    return sampleConsentService.getRollConsents(account.id(), archiveRollId);
  }

  @PutMapping("/sample-consents")
  @Operation(
      summary = "Cấp / thu hồi consent ảnh mẫu theo khung",
      description =
          "UC74, BR-66. Tổng hai danh sách 1–50 scanFileId, một id không nằm ở cả hai → sai thì 400"
              + " VALIDATION_ERROR. Một khung sai thì không ghi gì: khung không tồn tại hoặc của"
              + " người khác → 404 ARCHIVE_ROLL_NOT_FOUND; đơn chưa DELIVERED / CLOSED → 409"
              + " SCAN_CONSENT_NOT_ALLOWED kèm scanFileIds. Cấp lại hoặc thu hồi khi chưa cấp là"
              + " idempotent. Trả trạng thái mới của mọi khung trong request. Thu hồi xong FE hiện"
              + " MSG45.")
  public UpdateSampleConsentsResponse updateConsents(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestBody UpdateSampleConsentsRequest request) {
    return sampleConsentService.updateConsents(account.id(), request);
  }
}
