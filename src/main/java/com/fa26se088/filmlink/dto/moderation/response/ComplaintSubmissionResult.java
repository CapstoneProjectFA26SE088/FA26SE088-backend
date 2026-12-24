package com.fa26se088.filmlink.dto.moderation.response;

/** Kết quả gửi khiếu nại: {@code merged = true} trả HTTP 200, {@code false} trả HTTP 201 (UC51). */
public record ComplaintSubmissionResult(ComplaintDetailResponse complaint, boolean merged) {}
