package com.fa26se088.filmlink.service.ai;

import com.fa26se088.filmlink.dto.ai.request.SuggestScanPrintProfileRequest;
import com.fa26se088.filmlink.dto.ai.response.ScanPrintProfileRangesResponse;
import com.fa26se088.filmlink.dto.ai.response.ScanPrintProfileResponse;

/** UC77 (F-26), BR-71: AI đề xuất profile scan + in từ mô tả màu mong muốn của Photographer. */
public interface ScanPrintProfileService {

  /**
   * BR-71: đề xuất profile; không ghi DB (profile chỉ được lưu khi tạo đơn).
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code LAB_NOT_FOUND} (404) khi lab
   *     không tồn tại; {@code AI_PROFILE_NOT_RELEVANT} (422) khi mô tả không nói về màu / look
   */
  ScanPrintProfileResponse suggest(SuggestScanPrintProfileRequest request);

  /** BR-71: khoảng giá trị của từng trường để dựng slider. */
  ScanPrintProfileRangesResponse ranges();
}
