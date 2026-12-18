package com.fa26se088.filmlink.controller.account;

import com.fa26se088.filmlink.dto.account.request.SubmitExpertApplicationRequest;
import com.fa26se088.filmlink.dto.account.response.ExpertApplicationResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.account.ExpertApplicationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** UC09: Photographer nộp và theo dõi hồ sơ nâng cấp Photography Expert (BR-02). */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PHOTOGRAPHER')")
@Tag(name = "Expert Applications", description = "Hồ sơ nâng cấp Photography Expert (UC09)")
public class ExpertApplicationController {

  private final ExpertApplicationService expertApplicationService;

  @PostMapping("/expert-applications")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Nộp hồ sơ nâng cấp Expert",
      description =
          "UC09. portfolioUrls: 1–3 link http/https, tổng ≤ 500 ký tự; experienceSummary 50–2000 ký"
              + " tự. Đang có hồ sơ chờ → 409 EXPERT_APPLICATION_PENDING_EXISTS; đã là Expert → 409"
              + " EXPERT_ALREADY_GRANTED.")
  public ExpertApplicationResponse submit(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestBody SubmitExpertApplicationRequest request) {
    return expertApplicationService.submit(account.id(), request);
  }

  @GetMapping("/me/expert-application")
  @Operation(
      summary = "Hồ sơ Expert gần nhất của tôi, kèm lý do nếu bị từ chối (UC09)",
      description = "Chưa nộp lần nào → 404 RESOURCE_NOT_FOUND.")
  public ExpertApplicationResponse getLatest(
      @AuthenticationPrincipal AuthenticatedAccount account) {
    return expertApplicationService.getLatest(account.id());
  }
}
