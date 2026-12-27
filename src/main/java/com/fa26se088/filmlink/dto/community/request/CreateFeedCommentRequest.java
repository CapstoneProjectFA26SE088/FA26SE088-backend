package com.fa26se088.filmlink.dto.community.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** UC39: viết hoặc sửa bình luận của bài Photo Feed. */
public record CreateFeedCommentRequest(
    @NotBlank(message = "Nhập nội dung bình luận.")
        @Size(max = 1000, message = "Bình luận tối đa 1000 ký tự.")
        String content) {}
