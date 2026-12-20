package com.fa26se088.filmlink.controller.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.response.ForumAnswerResponse;
import com.fa26se088.filmlink.dto.community.response.ForumThreadResponse;
import com.fa26se088.filmlink.dto.community.response.ForumThreadSummaryResponse;
import com.fa26se088.filmlink.entity.community.enums.ForumTopic;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.community.ForumAnswerService;
import com.fa26se088.filmlink.service.community.ForumThreadService;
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
 * UC05, UC41: xem Forum không cần đăng nhập. Gửi kèm access token thì {@code editable}, {@code
 * deletable} tính theo người gọi; không có token thì đều {@code false}.
 */
@RestController
@RequestMapping("/api/v1/public/forum/threads")
@RequiredArgsConstructor
@Tag(name = "Forum (Public)", description = "Xem thread và câu trả lời của Forum (UC05, UC41)")
public class PublicForumController {

  private final ForumThreadService forumThreadService;
  private final ForumAnswerService forumAnswerService;

  @GetMapping
  @Operation(
      summary = "Thread đang hiển thị, mới nhất trước",
      description =
          "q: tìm trong tiêu đề, 2–100 ký tự, không phân biệt hoa thường. unansweredOnly: chỉ"
              + " thread chưa có câu trả lời đang hiển thị.")
  public PageResponse<ForumThreadSummaryResponse> getThreads(
      @RequestParam(required = false) ForumTopic topic,
      @RequestParam(defaultValue = "false") boolean unansweredOnly,
      @RequestParam(required = false) String q,
      @ParameterObject Pageable pageable) {
    return forumThreadService.getThreads(topic, unansweredOnly, q, pageable);
  }

  @GetMapping("/{threadId}")
  @Operation(summary = "Chi tiết thread; đã ẩn / gỡ → 404 FORUM_THREAD_NOT_FOUND")
  public ForumThreadResponse getThread(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long threadId) {
    return forumThreadService.getThread(viewerId(account), threadId);
  }

  @GetMapping("/{threadId}/answers")
  @Operation(summary = "Câu trả lời đang hiển thị: câu hay nhất đứng đầu, còn lại cũ nhất trước")
  public PageResponse<ForumAnswerResponse> getAnswers(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long threadId,
      @ParameterObject Pageable pageable) {
    return forumAnswerService.getAnswers(viewerId(account), threadId, pageable);
  }

  private static Long viewerId(AuthenticatedAccount account) {
    return account == null ? null : account.id();
  }
}
