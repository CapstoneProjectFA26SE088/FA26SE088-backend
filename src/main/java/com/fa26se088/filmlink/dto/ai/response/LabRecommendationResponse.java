package com.fa26se088.filmlink.dto.ai.response;

import java.time.Instant;
import java.util.List;

/**
 * UC18: danh sách lab gợi ý (tối đa {@code RECOMMENDATION_MAX_RESULTS}), điểm giảm dần.
 *
 * @param fallback {@code true} khi LLM không viết được lý do (hết giờ, lỗi, chưa cấu hình, JSON
 *     sai): thứ tự và điểm vẫn như cũ, lý do là câu rule-based, FE hiện nhãn dự phòng (UH-08)
 * @param messageCode {@code MSG29} khi {@code fallback = true}, ngược lại {@code null}
 * @param coldStart user chưa có đơn nào: gợi ý dựa trên bộ lọc, khoảng cách, rating
 * @param radiusKm bán kính đã yêu cầu (km); {@code null} khi không gửi toạ độ
 * @param radiusExpandedTo bán kính đã tự nới một bậc (10 → 20 → 50) vì trong bán kính yêu cầu không
 *     còn lab nào; {@code null} khi không nới
 * @param notice câu báo cho user khi đã nới bán kính; {@code null} khi không nới
 * @param generatedAt thời điểm tính kết quả (UTC)
 * @param cached kết quả lấy từ cache 15 phút của user ({@code RECOMMENDATION_CACHE_MINUTES})
 */
public record LabRecommendationResponse(
    List<LabRecommendationItemResponse> items,
    boolean fallback,
    String messageCode,
    boolean coldStart,
    Double radiusKm,
    Double radiusExpandedTo,
    String notice,
    Instant generatedAt,
    boolean cached) {}
