package com.fa26se088.filmlink.controller.notification;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.notification.response.NotificationResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.notification.NotificationService;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Trung tâm thông báo trong app của người dùng đang đăng nhập (UC04). */
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

  private final NotificationService notificationService;

  @GetMapping
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<PageResponse<NotificationResponse>> list(
      @RequestParam(value = "unreadOnly", defaultValue = "false") boolean unreadOnly,
      @PageableDefault(size = 20) Pageable pageable,
      @AuthenticationPrincipal AuthenticatedAccount account) {
    return ResponseEntity.ok(
        PageResponse.from(notificationService.list(account.id(), unreadOnly, pageable)));
  }

  @GetMapping("/unread-count")
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<Map<String, Long>> unreadCount(
      @AuthenticationPrincipal AuthenticatedAccount account) {
    return ResponseEntity.ok(Map.of("count", notificationService.unreadCount(account.id())));
  }

  @PatchMapping("/read-all")
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<Map<String, Integer>> readAll(
      @AuthenticationPrincipal AuthenticatedAccount account) {
    return ResponseEntity.ok(Map.of("updated", notificationService.markAllRead(account.id())));
  }

  @PatchMapping("/{id}/read")
  @PreAuthorize("isAuthenticated()")
  public ResponseEntity<NotificationResponse> read(
      @PathVariable("id") Long id, @AuthenticationPrincipal AuthenticatedAccount account) {
    return ResponseEntity.ok(notificationService.markRead(id, account.id()));
  }
}
