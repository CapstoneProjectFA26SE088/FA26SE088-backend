package com.fa26se088.filmlink.dto.ai.response;

import java.util.List;

/**
 * Một lab được gợi ý (UC18).
 *
 * @param address địa chỉ đầy đủ "số nhà đường, quận, tỉnh"
 * @param distanceKm khoảng cách (km, 2 chữ số); {@code null} khi không gửi toạ độ
 * @param score điểm phù hợp 0..100 (1 chữ số thập phân), do server tính tất định; <b>không</b> dùng
 *     mức hoa hồng (BR-28)
 * @param reason một câu lý do tiếng Việt: của AI, hoặc câu rule-based khi {@code fallback = true}
 * @param sponsored lab được ưu tiên nhờ gói Subscription (BR-28); chưa có Subscription nên luôn
 *     {@code false}
 * @param averageRating điểm Lab Review trung bình (1–5); {@code null} khi chưa có review
 * @param onTimeRate tỉ lệ trả đúng hạn 90 ngày (0..1, BR-43); {@code null} khi chưa đủ dữ liệu
 * @param minPriceVnd giá thấp nhất trong các gói khớp bộ lọc
 * @param criteria điểm từng tiêu chí tạo nên {@code score}: luôn đủ năm phần tử, đúng thứ tự {@link
 *     RecommendationCriterionCode}
 */
public record LabRecommendationItemResponse(
    Long labId,
    String name,
    String address,
    Double distanceKm,
    double score,
    String reason,
    boolean sponsored,
    Double averageRating,
    Double onTimeRate,
    Long minPriceVnd,
    List<RecommendationCriterionResponse> criteria) {}
