package com.fa26se088.filmlink.dto.community.request;

import jakarta.validation.constraints.NotNull;

/** UC41: tác giả thread chọn câu trả lời hay nhất. */
public record AcceptForumAnswerRequest(
    @NotNull(message = "Chọn câu trả lời.") Long answerId) {}
