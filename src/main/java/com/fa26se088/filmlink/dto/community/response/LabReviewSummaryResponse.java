package com.fa26se088.filmlink.dto.community.response;

import java.util.Map;

/**
 * Tổng hợp đánh giá đang hiển thị của một lab.
 *
 * @param averageRating trung bình 1–5 làm tròn 2 chữ số; {@code null} khi chưa có đánh giá
 * @param distribution số đánh giá theo mức sao, luôn đủ khoá "1".."5"
 */
public record LabReviewSummaryResponse(
    Double averageRating, long reviewCount, Map<String, Long> distribution) {}
