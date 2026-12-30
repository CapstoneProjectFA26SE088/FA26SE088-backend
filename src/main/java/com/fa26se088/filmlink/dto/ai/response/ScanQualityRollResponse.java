package com.fa26se088.filmlink.dto.ai.response;

import java.util.List;

/** UC57: các ảnh hiện hành của một cuộn, theo số khung; cuộn chưa có ảnh thì {@code frames} rỗng. */
public record ScanQualityRollResponse(Long filmRollId, List<ScanQualityFrameResponse> frames) {}
