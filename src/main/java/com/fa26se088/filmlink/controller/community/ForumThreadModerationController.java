package com.fa26se088.filmlink.controller.community;

import com.fa26se088.filmlink.dto.community.request.LockForumThreadRequest;
import com.fa26se088.filmlink.dto.community.response.ForumThreadResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.community.ForumThreadService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** UC41, BR-15: Moderator (và Admin, BR-05) khoá, mở khoá thread. Ẩn, gỡ đi qua cổng UC50. */
@RestController
@RequestMapping("/api/v1/moderation/forum-threads/{threadId}")
@RequiredArgsConstructor
@PreAuthorize("hasRole('MODERATOR')")
@Tag(name = "Forum Moderation", description = "Khoá và mở khoá thread của Forum (UC41)")
public class ForumThreadModerationController {

  private final ForumThreadService forumThreadService;

  @PostMapping("/lock")
  @Operation(
      summary = "Khoá thread, lý do 10–300 ký tự gửi cho tác giả (UC41)",
      description = "Đã khoá → 409 FORUM_THREAD_LOCK_INVALID.")
  public ForumThreadResponse lock(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long threadId,
      @Valid @RequestBody LockForumThreadRequest request) {
    return forumThreadService.lock(account.id(), threadId, request);
  }

  @PostMapping("/unlock")
  @Operation(summary = "Mở khoá thread; chưa khoá → 409 FORUM_THREAD_LOCK_INVALID (UC41)")
  public ForumThreadResponse unlock(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long threadId) {
    return forumThreadService.unlock(account.id(), threadId);
  }
}
