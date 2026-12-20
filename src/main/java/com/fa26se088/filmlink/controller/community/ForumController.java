package com.fa26se088.filmlink.controller.community;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.community.request.AcceptForumAnswerRequest;
import com.fa26se088.filmlink.dto.community.request.SaveForumAnswerRequest;
import com.fa26se088.filmlink.dto.community.request.SaveForumThreadRequest;
import com.fa26se088.filmlink.dto.community.response.ForumAnswerResponse;
import com.fa26se088.filmlink.dto.community.response.ForumThreadResponse;
import com.fa26se088.filmlink.dto.community.response.ForumThreadSummaryResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.community.ForumAnswerService;
import com.fa26se088.filmlink.service.community.ForumThreadService;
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

/**
 * UC41: Photographer, Photography Expert và Film Lab Owner tạo, sửa, gỡ thread và câu trả lời của
 * mình, chọn câu trả lời hay nhất. Admin, Moderator nhận 403.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('PHOTOGRAPHER', 'FILM_LAB_OWNER')")
@Tag(name = "Forum", description = "Thread và câu trả lời của Forum (UC41)")
public class ForumController {

  private final ForumThreadService forumThreadService;
  private final ForumAnswerService forumAnswerService;

  @PostMapping("/forum/threads")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Tạo thread: title 10–200, content 1–5000 ký tự, topic bắt buộc (UC41)")
  public ForumThreadResponse createThread(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestBody SaveForumThreadRequest request) {
    return forumThreadService.create(account.id(), request);
  }

  @PutMapping("/forum/threads/{threadId}")
  @Operation(
      summary = "Sửa thread của mình (UC41)",
      description =
          "Thay toàn bộ title, content, topic. Không phải của mình hoặc đã gỡ → 404"
              + " FORUM_THREAD_NOT_FOUND; đang bị ẩn → 409 FORUM_CONTENT_NOT_VISIBLE; đã khoá → 409"
              + " FORUM_THREAD_LOCKED.")
  public ForumThreadResponse updateThread(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long threadId,
      @Valid @RequestBody SaveForumThreadRequest request) {
    return forumThreadService.update(account.id(), threadId, request);
  }

  @DeleteMapping("/forum/threads/{threadId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Gỡ thread của mình (REMOVED, không xoá vật lý); gỡ lại vẫn 204 (UC41)")
  public void removeThread(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long threadId) {
    forumThreadService.remove(account.id(), threadId);
  }

  @GetMapping("/me/forum/threads")
  @Operation(summary = "Thread của tôi kèm status VISIBLE / HIDDEN, trừ thread đã gỡ (UC41)")
  public PageResponse<ForumThreadSummaryResponse> getMyThreads(
      @AuthenticationPrincipal AuthenticatedAccount account, @ParameterObject Pageable pageable) {
    return forumThreadService.getMyThreads(account.id(), pageable);
  }

  @PutMapping("/forum/threads/{threadId}/accepted-answer")
  @Operation(
      summary = "Chọn hoặc đổi câu trả lời hay nhất trên thread của mình (UC41)",
      description =
          "Câu trả lời không thuộc thread, không hiển thị hoặc của chính mình → 422"
              + " FORUM_ANSWER_NOT_ACCEPTABLE. Thread đã khoá vẫn chọn được.")
  public ForumThreadResponse acceptAnswer(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long threadId,
      @Valid @RequestBody AcceptForumAnswerRequest request) {
    return forumThreadService.acceptAnswer(account.id(), threadId, request.answerId());
  }

  @DeleteMapping("/forum/threads/{threadId}/accepted-answer")
  @Operation(summary = "Bỏ chọn câu trả lời hay nhất; chưa chọn vẫn 200 (UC41)")
  public ForumThreadResponse clearAcceptedAnswer(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long threadId) {
    return forumThreadService.clearAcceptedAnswer(account.id(), threadId);
  }

  @PostMapping("/forum/threads/{threadId}/answers")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(summary = "Trả lời thread, 1–5000 ký tự; đã khoá → 409 FORUM_THREAD_LOCKED (UC41)")
  public ForumAnswerResponse createAnswer(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long threadId,
      @Valid @RequestBody SaveForumAnswerRequest request) {
    return forumAnswerService.create(account.id(), threadId, request);
  }

  @PutMapping("/forum/answers/{answerId}")
  @Operation(
      summary = "Sửa câu trả lời của mình (UC41)",
      description =
          "Không phải của mình, đã gỡ hoặc thread không hiển thị → 404 FORUM_ANSWER_NOT_FOUND; câu"
              + " trả lời đang bị ẩn → 409 FORUM_CONTENT_NOT_VISIBLE; thread đã khoá → 409"
              + " FORUM_THREAD_LOCKED.")
  public ForumAnswerResponse updateAnswer(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long answerId,
      @Valid @RequestBody SaveForumAnswerRequest request) {
    return forumAnswerService.update(account.id(), answerId, request);
  }

  @DeleteMapping("/forum/answers/{answerId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(summary = "Gỡ câu trả lời của mình; đang là câu hay nhất thì bỏ chọn (UC41)")
  public void removeAnswer(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long answerId) {
    forumAnswerService.remove(account.id(), answerId);
  }
}
