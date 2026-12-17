package com.fa26se088.filmlink.dto.ai.response;

import java.util.List;

/**
 * UC18 (N-04): "AI gợi ý lab dựa trên gì?". Nội dung tĩnh, giống nhau cho mọi user.
 *
 * @param scoreRange khoảng giá trị của {@code score}
 * @param deterministic cùng dữ liệu luôn cho cùng điểm
 * @param neutralValue điểm thành phần khi thiếu dữ liệu
 * @param hardFilters điều kiện lọc trước khi chấm
 * @param exclusions lab bị loại khỏi gợi ý (BR-11)
 * @param notUsed dữ liệu không dùng để chấm (BR-28)
 * @param aiRole phần việc của LLM
 */
public record LabRecommendationCriteriaResponse(
    String scoreRange,
    boolean deterministic,
    List<RecommendationCriterionDescriptionResponse> criteria,
    double neutralValue,
    String neutralRule,
    String missingLocationRule,
    List<String> hardFilters,
    List<String> exclusions,
    List<String> notUsed,
    String tieBreak,
    String aiRole) {}
