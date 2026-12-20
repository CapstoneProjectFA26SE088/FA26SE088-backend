package com.fa26se088.filmlink.dto.community.request;

import com.fa26se088.filmlink.entity.community.enums.ForumTopic;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** UC41: nội dung khi tạo và khi sửa thread (sửa thay toàn bộ); bỏ khoảng trắng hai đầu trước. */
public record SaveForumThreadRequest(
    @NotBlank(message = "Nhập tiêu đề.")
        @Size(min = 10, max = 200, message = "Tiêu đề từ 10 tới 200 ký tự.")
        String title,
    @NotBlank(message = "Nhập nội dung.") @Size(max = 5000, message = "Nội dung tối đa 5000 ký tự.")
        String content,
    @NotNull(message = "Chọn chủ đề.") ForumTopic topic) {

  public SaveForumThreadRequest {
    title = title == null ? null : title.strip();
    content = content == null ? null : content.strip();
  }
}
