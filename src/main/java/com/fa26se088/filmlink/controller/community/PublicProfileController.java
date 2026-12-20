package com.fa26se088.filmlink.controller.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.response.FeedPostResponse;
import com.fa26se088.filmlink.dto.community.response.PublicProfileResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.community.PublicProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** UC05, LI-01: trang cá nhân công khai, không cần đăng nhập. */
@RestController
@RequestMapping("/api/v1/public/users/{accountId}")
@RequiredArgsConstructor
@Tag(name = "Public Profile", description = "Trang cá nhân công khai (LI-01)")
public class PublicProfileController {

  private final PublicProfileService publicProfileService;

  @GetMapping
  @Operation(
      summary = "Hồ sơ công khai và số liệu cộng đồng",
      description =
          "Chỉ Photographer, Photography Expert, Film Lab Owner đang ACTIVE; mọi trường hợp khác →"
              + " 404 PUBLIC_PROFILE_NOT_FOUND. labId, labName chỉ có khi là Film Lab Owner.")
  public PublicProfileResponse getProfile(@PathVariable Long accountId) {
    return publicProfileService.getProfile(accountId);
  }

  @GetMapping("/feed/posts")
  @Operation(summary = "Bài Photo Feed đang hiển thị của người này, mới nhất trước")
  public PageResponse<FeedPostResponse> getFeedPosts(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long accountId,
      @ParameterObject Pageable pageable) {
    return publicProfileService.getFeedPosts(
        account == null ? null : account.id(), accountId, pageable);
  }
}
