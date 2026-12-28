package com.fa26se088.filmlink.dto.community.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import java.net.URI;
import java.time.Instant;

/**
 * Trang cá nhân công khai (LI-01); không có email, số điện thoại (NFR-PRI-04).
 *
 * @param expert BR-02: huy hiệu Expert
 * @param memberSince thời điểm tạo tài khoản
 * @param labId chỉ có khi là Film Lab Owner đã có lab
 * @param labName đi cùng {@code labId}
 */
public record PublicProfileResponse(
    Long accountId,
    String displayName,
    URI avatarUrl,
    UserAccountRole role,
    boolean expert,
    Instant memberSince,
    @JsonInclude(JsonInclude.Include.NON_NULL) Long labId,
    @JsonInclude(JsonInclude.Include.NON_NULL) String labName,
    Stats stats,
    @JsonInclude(JsonInclude.Include.NON_NULL) URI coverUrl) {

  /** Constructor tương thích ngược không truyền {@code coverUrl}. */
  public PublicProfileResponse(
      Long accountId,
      String displayName,
      URI avatarUrl,
      UserAccountRole role,
      boolean expert,
      Instant memberSince,
      Long labId,
      String labName,
      Stats stats) {
    this(accountId, displayName, avatarUrl, role, expert, memberSince, labId, labName, stats, null);
  }

  /** Chỉ đếm nội dung đang hiển thị; với câu trả lời thì thread cũng phải đang hiển thị. */
  public record Stats(
      long feedPosts, long forumThreads, long forumAnswers, long acceptedAnswers) {}
}
