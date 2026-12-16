package com.fa26se088.filmlink.controller.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.response.ExpertArticleResponse;
import com.fa26se088.filmlink.entity.community.enums.ExpertArticleCategory;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.community.ExpertArticleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * UC05, UC42: đọc bài Expert không cần đăng nhập. Gửi kèm access token thì {@code editable} và
 * {@code kbRejectionReason} tính theo người gọi.
 */
@RestController
@RequestMapping("/api/v1/public/expert-articles")
@RequiredArgsConstructor
@Tag(name = "Expert Articles (Public)", description = "Đọc bài Photography Expert (UC05, UC42)")
public class PublicExpertArticleController {

  private final ExpertArticleService expertArticleService;

  @GetMapping
  @Operation(
      summary = "Bài đang hiển thị, mới nhất trước; không có content",
      description =
          "category: lọc theo loại bài. q: tìm trong tiêu đề, không phân biệt hoa thường.")
  public PageResponse<ExpertArticleResponse> getArticles(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @RequestParam(required = false) ExpertArticleCategory category,
      @RequestParam(required = false) String q,
      @ParameterObject Pageable pageable) {
    return expertArticleService.getPublicArticles(account, category, q, pageable);
  }

  @GetMapping("/{id}")
  @Operation(summary = "Chi tiết bài đang hiển thị; bài đã ẩn / gỡ → 404")
  public ExpertArticleResponse getArticle(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return expertArticleService.getPublicArticle(account, id);
  }
}
