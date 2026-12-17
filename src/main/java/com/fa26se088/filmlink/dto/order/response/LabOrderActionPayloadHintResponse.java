package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.entity.order.enums.ProcessingStage;

/** UC24 (N-10): giá trị gợi ý cho body của hành động {@code RECORD_NEXT_STAGE}. */
public record LabOrderActionPayloadHintResponse(ProcessingStage stage) {}
