package com.fa26se088.filmlink.dto.community.request;

import com.fa26se088.filmlink.entity.community.enums.ExpertArticleCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** UC42: nội dung khi đăng bài và khi sửa bài (sửa thay toàn bộ). {@code content} là Markdown. */
public record SaveExpertArticleRequest(
    @NotBlank(message = "Nhập tiêu đề.")
        @Size(min = 10, max = 200, message = "Tiêu đề từ 10 tới 200 ký tự.")
        String title,
    @NotNull(message = "Chọn loại bài.") ExpertArticleCategory category,
    @NotBlank(message = "Nhập nội dung bài.")
        @Size(min = 100, max = 30000, message = "Nội dung từ 100 tới 30000 ký tự.")
        String content) {}
