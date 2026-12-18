package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.dto.archive.response.SampleConsentFrameResponse;
import java.util.List;

/**
 * UC74: các khung hiện hành của một cuộn kèm trạng thái consent ảnh mẫu.
 *
 * @param lab lab đã xử lý đơn, cũng là lab được cấp consent
 */
public record RollSampleConsentsResponse(
    Long archiveRollId, LabRefResponse lab, List<SampleConsentFrameResponse> frames) {

  public record LabRefResponse(Long id, String name) {}
}
