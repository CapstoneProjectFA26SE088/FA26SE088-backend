package com.fa26se088.filmlink.service.moderation;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.moderation.request.SubmitContentReportRequest;
import com.fa26se088.filmlink.dto.moderation.response.MyContentReportResponse;
import org.springframework.data.domain.Pageable;

/** UC49: người dùng báo cáo nội dung vi phạm. */
public interface ContentReportService {

  MyContentReportResponse submit(Long accountId, SubmitContentReportRequest request);

  /** Báo cáo của tôi, mới nhất trước. */
  PageResponse<MyContentReportResponse> getMyReports(Long accountId, Pageable pageable);
}
