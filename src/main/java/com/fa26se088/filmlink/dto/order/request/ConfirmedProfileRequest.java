package com.fa26se088.filmlink.dto.order.request;

import com.fa26se088.filmlink.dto.common.profile.ProfileSource;
import com.fa26se088.filmlink.dto.common.profile.ScanPrintProfile;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

/**
 * UC77, BR-71: profile scan + in Photographer đã xác nhận trước khi tạo đơn. Server kẹp lại mọi giá
 * trị vào khoảng (không tin client), rồi chép {@code scan} vào mọi cuộn và {@code print} vào mọi
 * dòng in. Báo giá bỏ qua trường này (BR-63: profile không đổi giá).
 *
 * @param profile giá trị scan + in (lấy từ {@code POST /api/v1/ai/scan-print-profiles}, có thể đã
 *     chỉnh slider)
 * @param source nguồn: giữ {@code AI} kể cả khi đã chỉnh; gửi {@code MANUAL} khi tự chỉnh
 */
public record ConfirmedProfileRequest(
    @NotNull ScanPrintProfile profile,
    @Schema(example = "AI") @NotNull ProfileSource source) {}
