package com.fa26se088.filmlink.dto.ai.response;

/**
 * UC18 (N-04): một tiêu chí trong điểm gợi ý của một lab. Tổng {@code points} của các tiêu chí
 * {@code included} bằng {@code score} của lab, sai lệch tối đa ±0,2 do làm tròn.
 *
 * @param label tên tiếng Việt của tiêu chí
 * @param weight trọng số danh định (tổng năm tiêu chí = 100)
 * @param included {@code false} khi tiêu chí bị bỏ: chỉ {@code DISTANCE}, khi không gửi toạ độ
 * @param effectiveWeight trọng số thực tế (%) sau khi chia lại, 1 chữ số thập phân; {@code null}
 *     khi {@code included = false}
 * @param value điểm thành phần 0..1, 2 chữ số thập phân; {@code null} khi {@code included = false}
 * @param points đóng góp vào {@code score}, 1 chữ số thập phân; {@code null} khi {@code included =
 *     false}
 * @param neutral thiếu dữ liệu nên dùng mức trung tính
 * @param evidence một câu tiếng Việt nêu dữ liệu đã dùng, do server viết (không phải LLM)
 */
public record RecommendationCriterionResponse(
    RecommendationCriterionCode code,
    String label,
    double weight,
    boolean included,
    Double effectiveWeight,
    Double value,
    Double points,
    boolean neutral,
    String evidence) {}
