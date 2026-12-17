package com.fa26se088.filmlink.service.ai;

import com.fa26se088.filmlink.dto.ai.request.ConfirmImageAnalysisRequest;
import com.fa26se088.filmlink.dto.ai.response.ImageAnalysisResponse;
import com.fa26se088.filmlink.dto.ai.response.SimilarImageResponse;
import java.util.Collection;
import java.util.List;

/**
 * UC40 (F-24), BR-67, BR-04, UH-08: phân tích ảnh xem trước trong Digital Film Archive, gợi ý dòng
 * phim + style tag. AI chỉ gợi ý; Photographer xác nhận hoặc sửa.
 */
public interface ImageAnalysisService {

  /** Số dòng tối đa mỗi lần job thử lại. */
  int RETRY_BATCH_SIZE = 50;

  /**
   * UC40: tạo dòng {@code PENDING} cho các ảnh vừa thêm (bỏ qua ảnh đã có dòng) rồi giao xử lý nền.
   * Trả về ngay, không chờ AI. Transaction riêng (gọi được từ listener after-commit).
   */
  void analyzeNewPreviews(Collection<Long> scanFileIds);

  /**
   * UC40 (TC-F24-01 "yêu cầu phân tích"): mọi ảnh xem trước hiện hành của cuộn chưa {@code
   * COMPLETED} được đưa vào xử lý nền ngay; ảnh chưa có dòng → tạo {@code PENDING}; dòng {@code
   * FAILED} → đặt lại {@code PENDING}, {@code attempt_count = 0}.
   *
   * @return trạng thái hiện tại của các phân tích trong cuộn (thường còn {@code PENDING})
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ARCHIVE_ROLL_NOT_FOUND} (404)
   *     khi cuộn không nằm trong archive của Photographer; {@code AI_PROVIDER_UNAVAILABLE} (503)
   *     khi tính năng đang tắt ({@code filmlink.ai.image-analysis.enabled}); {@code
   *     AI_IMAGE_ANALYSIS_QUOTA_EXCEEDED} (429) khi vượt số ảnh mỗi ngày, không ảnh nào được gửi
   */
  List<ImageAnalysisResponse> requestAnalysis(Long photographerAccountId, Long archiveRollId);

  /**
   * UC40, BR-04: phân tích của các ảnh xem trước hiện hành trong cuộn, theo số khung.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ARCHIVE_ROLL_NOT_FOUND} (404)
   */
  List<ImageAnalysisResponse> getAnalyses(Long photographerAccountId, Long archiveRollId);

  /**
   * UC40, BR-67: Photographer xác nhận tag và (tuỳ chọn) sửa dòng phim. Xác nhận lại thì ghi đè.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code AI_IMAGE_ANALYSIS_NOT_FOUND}
   *     (404), {@code AI_IMAGE_ANALYSIS_NOT_READY} (409, chưa {@code COMPLETED}), {@code
   *     VALIDATION_ERROR} (400, tag ngoài bộ cố định hoặc dòng phim không tồn tại)
   */
  ImageAnalysisResponse confirm(
      Long photographerAccountId, Long analysisId, ConfirmImageAnalysisRequest request);

  /**
   * UC40, BR-04: các ảnh giống ảnh này nhất trong archive của chính Photographer, giống nhất trước.
   * Chỉ dùng embedding đã lưu, không gọi LLM.
   *
   * @param limit số ảnh tối đa, 1–20 (controller kiểm)
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code AI_IMAGE_ANALYSIS_NOT_FOUND}
   *     (404), {@code AI_IMAGE_ANALYSIS_NOT_READY} (409, ảnh nguồn chưa có embedding)
   */
  List<SimilarImageResponse> findSimilar(Long photographerAccountId, Long analysisId, int limit);

  /** UC40: tạo lại embedding ở luồng nền, trả về ngay. Lỗi thì job bổ sung sau. */
  void refreshEmbedding(Long analysisId);

  /**
   * UH-08: xử lý lại tối đa {@value #RETRY_BATCH_SIZE} dòng {@code RETRYING} (và {@code PENDING}
   * bị bỏ dở), cũ nhất trước, rồi bổ sung embedding cho tối đa {@value #RETRY_BATCH_SIZE} dòng
   * {@code COMPLETED} còn thiếu (UC40). Mỗi dòng độc lập. Tính năng tắt thì không làm gì; chạy quá
   * lâu (tính chung cả hai phần) thì dừng giữa chừng, phần còn lại để lần sau.
   *
   * @return số dòng đã xử lý (phân tích lại + đã bổ sung embedding)
   */
  int retryQueued();
}
