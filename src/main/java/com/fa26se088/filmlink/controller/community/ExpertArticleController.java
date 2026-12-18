package com.fa26se088.filmlink.controller.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.SaveExpertArticleRequest;
import com.fa26se088.filmlink.dto.community.response.ExpertArticleResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.community.ExpertArticleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** UC42, UC43: Photography Expert viết bài và đề xuất bài vào Knowledge Base. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PHOTOGRAPHY_EXPERT')")
@Tag(name = "Expert Articles", description = "Bài viết của Photography Expert (UC42, UC43)")
public class ExpertArticleController {

  private final ExpertArticleService expertArticleService;

  @PostMapping("/expert-articles")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Đăng bài, hiện công khai ngay",
      description =
          "UC42. title 10–200, content 100–30000 ký tự (Markdown), category: TUTORIAL, FILM_REVIEW,"
              + " CAMERA_REVIEW, LENS_REVIEW.")
  public ExpertArticleResponse create(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestBody SaveExpertArticleRequest request) {
    return expertArticleService.create(account, request);
  }

  @PutMapping("/expert-articles/{id}")
  @Operation(
      summary = "Sửa bài của mình (thay toàn bộ)",
      description =
          "UC42. Bài đang trong Knowledge Base (APPROVED) tự về PENDING_REVIEW và chatbot ngừng"
              + " trích cho tới khi duyệt lại. Bài đã gỡ / bị ẩn hoặc của người khác → 404.")
  public ExpertArticleResponse update(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody SaveExpertArticleRequest request) {
    return expertArticleService.update(account, id, request);
  }

  @DeleteMapping("/expert-articles/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Gỡ bài của mình (chuyển REMOVED, không xoá vật lý); gỡ lại vẫn 204 (UC42)")
  public void remove(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    expertArticleService.remove(account.id(), id);
  }

  @PostMapping("/expert-articles/{id}/knowledge-base-submission")
  @Operation(
      summary = "Đề xuất bài vào Knowledge Base của chatbot",
      description =
          "UC43. Bài không PUBLISHED, đang PENDING_REVIEW hoặc đã APPROVED → 409"
              + " ARTICLE_KB_SUBMISSION_INVALID.")
  public ExpertArticleResponse submitToKnowledgeBase(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return expertArticleService.submitToKnowledgeBase(account, id);
  }

  @GetMapping("/me/expert-articles")
  @Operation(summary = "Bài của tôi, mọi trạng thái, mới nhất trước; không có content (UC42)")
  public PageResponse<ExpertArticleResponse> getMyArticles(
      @AuthenticationPrincipal AuthenticatedAccount account, @ParameterObject Pageable pageable) {
    return expertArticleService.getMyArticles(account, pageable);
  }
}
