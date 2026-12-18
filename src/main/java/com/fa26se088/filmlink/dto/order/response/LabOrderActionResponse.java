package com.fa26se088.filmlink.dto.order.response;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * UC22 (N-10): một hành động của Film Lab Owner (hoặc Admin) ở trạng thái hiện tại của đơn.
 *
 * @param payloadHint chỉ có ở {@code RECORD_NEXT_STAGE}, khác → {@code null}
 * @param enabled {@code true} vẫn có thể bị từ chối lúc thực thi (ví dụ máy không {@code ACTIVE})
 * @param disabledReason lý do khi {@code enabled = false}, khác → {@code null}
 */
public record LabOrderActionResponse(
    LabOrderActionCode code,
    @Schema(example = "Chuyển sang: Sấy phim") String label,
    @Schema(example = "POST") String method,
    @Schema(example = "/api/v1/lab/orders/112/stages") String path,
    LabOrderActionPayloadHintResponse payloadHint,
    boolean enabled,
    String disabledReason) {}
