package com.fa26se088.filmlink.dto.ai.response;

/**
 * UC18 (N-04): mô tả cách chấm một tiêu chí gợi ý lab.
 *
 * @param weight trọng số danh định (tổng năm tiêu chí = 100)
 * @param description cách tính điểm thành phần 0..1
 */
public record RecommendationCriterionDescriptionResponse(
    RecommendationCriterionCode code, String label, double weight, String description) {}
