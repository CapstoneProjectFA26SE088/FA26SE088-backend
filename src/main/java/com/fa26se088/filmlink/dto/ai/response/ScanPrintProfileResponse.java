package com.fa26se088.filmlink.dto.ai.response;

import com.fa26se088.filmlink.dto.common.profile.ProfileSource;
import com.fa26se088.filmlink.dto.common.profile.ScanPrintProfile;
import java.util.List;
import java.util.Map;

/**
 * UC77, BR-71: profile scan + in đề xuất cho Photographer xem / sửa rồi xác nhận khi tạo đơn. AI chỉ
 * là gợi ý (BR-67).
 *
 * @param source {@code AI}; hoặc {@code LAB_DEFAULT} / {@code NEUTRAL} khi AI không khả dụng
 * @param profile giá trị scan + in, đã kẹp vào khoảng cho phép
 * @param explanations đủ 10 trường → một câu giải thích tiếng Việt (≤ 80 ký tự); trường bằng 0
 *     (giấy LUSTRE) là "Giữ nguyên"; rỗng khi không phải AI
 * @param fallbackMessage MSG42 kèm tên lab khi {@code source ≠ AI}; {@code null} khi AI
 * @param clampedFields các trường AI trả ngoài khoảng và đã bị kẹp về biên (FE báo nhẹ)
 */
public record ScanPrintProfileResponse(
    ProfileSource source,
    ScanPrintProfile profile,
    Map<String, String> explanations,
    String fallbackMessage,
    List<String> clampedFields) {}
