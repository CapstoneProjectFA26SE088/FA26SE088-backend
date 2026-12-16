package com.fa26se088.filmlink.dto.moderation.request;

import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.enums.ViolationType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** UC49: báo cáo một nội dung. */
public record SubmitContentReportRequest(
    @NotNull(message = "Chọn loại nội dung.") ModeratableContentType targetType,
    @NotNull(message = "Thiếu nội dung cần báo cáo.") Long targetId,
    @NotNull(message = "Chọn loại vi phạm.") ViolationType violationType,
    @Size(max = 500, message = "Mô tả tối đa 500 ký tự.") String description) {}
