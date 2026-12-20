package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.dto.archive.response.SampleConsentFrameResponse;
import java.util.List;

/** UC74: trạng thái consent sau cập nhật của mọi khung có trong request. */
public record UpdateSampleConsentsResponse(List<SampleConsentFrameResponse> frames) {}
