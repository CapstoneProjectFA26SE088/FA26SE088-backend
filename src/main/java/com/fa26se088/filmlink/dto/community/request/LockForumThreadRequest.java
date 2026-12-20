package com.fa26se088.filmlink.dto.community.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** UC41: Moderator khoá thread; lý do được gửi cho tác giả và ghi vào audit log. */
public record LockForumThreadRequest(
    @NotBlank(message = "Nhập lý do khoá.")
        @Size(min = 10, max = 300, message = "Lý do khoá từ 10 tới 300 ký tự.")
        String reason) {

  public LockForumThreadRequest {
    reason = reason == null ? null : reason.strip();
  }
}
