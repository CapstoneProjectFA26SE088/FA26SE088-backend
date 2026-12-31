package com.fa26se088.filmlink.service.ai;

import com.fa26se088.filmlink.dto.ai.response.ScanQualityQueuedResponse;
import com.fa26se088.filmlink.dto.ai.response.ScanQualityReportResponse;
import java.util.Collection;

/**
 * UC57, BR-30: chấm chất lượng Preview Scan (mờ, phơi sáng, độ phân giải) và cảnh báo nội bộ cho
 * Film Lab Owner. Không chặn giao scan, không trả cho Photographer.
 */
public interface ScanQualityAssessmentService {

  /** Kết quả chấm một ảnh. */
  enum Outcome {
    /** Đã lưu, thuật toán không cảnh báo. */
    ASSESSED,
    /** Đã lưu, thuật toán có cảnh báo (chưa xét LLM). */
    ASSESSED_WITH_WARNING,
    /** Ảnh đã có kết quả từ trước (hoặc luồng khác vừa lưu). */
    SKIPPED,
    /** Không đọc / giải mã / lưu được; không có dòng nào được tạo. */
    FAILED
  }

  /**
   * UC57: giao các ảnh chưa có kết quả cho xử lý nền rồi trả về ngay; gọi lại không tạo dòng trùng.
   * {@code SCAN_QUALITY_ENABLED = 0} hoặc danh sách rỗng thì không làm gì.
   *
   * @return số ảnh vừa đưa vào hàng chờ (không tính ảnh đang được chấm)
   */
  int assessNewPreviews(Collection<Long> scanFileIds);

  /**
   * UC57, BR-30: tải, giải mã, chấm và lưu một ảnh; ảnh mờ hoặc sai phơi sáng được LLM xác nhận lại
   * khi {@code SCAN_QUALITY_LLM_VERIFY_ENABLED = 1}. Không ném lỗi: lỗi trả {@link Outcome#FAILED}.
   */
  Outcome assessOne(Long scanFileId);

  /**
   * UC57: kết quả chấm của mọi ảnh hiện hành trong một đơn thuộc lab mình, theo cuộn rồi số khung.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ORDER_NOT_FOUND} (404) khi
   *     đơn không tồn tại hoặc thuộc lab khác
   */
  ScanQualityReportResponse getOrderReport(Long ownerAccountId, Long orderId);

  /**
   * UC57: chấm các ảnh hiện hành chưa có kết quả của một đơn thuộc lab mình, và gửi LLM xác nhận lại
   * các ảnh đang {@code UNVERIFIED} (khi tính năng xác nhận đang bật).
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ORDER_NOT_FOUND} (404), {@code
   *     SCAN_QUALITY_DISABLED} (409) khi tính năng đang tắt
   */
  ScanQualityQueuedResponse assessMissing(Long ownerAccountId, Long orderId);
}
