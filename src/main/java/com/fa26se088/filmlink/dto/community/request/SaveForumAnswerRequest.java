package com.fa26se088.filmlink.dto.community.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** UC41: nội dung khi trả lời và khi sửa câu trả lời; bỏ khoảng trắng hai đầu trước khi kiểm. */
public record SaveForumAnswerRequest(
    @NotBlank(message = "Nhập câu trả lời.")
        @Size(max = 5000, message = "Câu trả lời tối đa 5000 ký tự.")
        String content) {

  public SaveForumAnswerRequest {
    content = content == null ? null : content.strip();
  }
}
