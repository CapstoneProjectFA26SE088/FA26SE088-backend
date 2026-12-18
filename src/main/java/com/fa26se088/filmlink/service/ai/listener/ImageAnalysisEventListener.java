package com.fa26se088.filmlink.service.ai.listener;

import com.fa26se088.filmlink.service.ai.ImageAnalysisService;
import com.fa26se088.filmlink.service.ai.event.ImageAnalysisConfirmedEvent;
import com.fa26se088.filmlink.service.ai.impl.ImageAnalysisProperties;
import com.fa26se088.filmlink.service.archive.event.PreviewScansAddedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * UC40: archive (tầng 2) báo ảnh xem trước vừa được thêm → ai (tầng 4) phân tích <b>bất đồng bộ</b>.
 *
 * <p>Chạy sau khi upload đã commit. Mọi lỗi ở đây chỉ log: upload của lab không bao giờ hỏng hay
 * phải chờ vì AI (TC-F24-03 "archive vẫn dùng được"); ảnh chưa có dòng phân tích thì Photographer
 * vẫn yêu cầu phân tích được qua API.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ImageAnalysisEventListener {

  private final ImageAnalysisService imageAnalysisService;
  private final ImageAnalysisProperties properties;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onPreviewScansAdded(PreviewScansAddedEvent event) {
    if (!properties.enabled()) {
      return;
    }
    try {
      imageAnalysisService.analyzeNewPreviews(event.scanFileIds());
    } catch (RuntimeException ex) {
      log.error(
          "Could not queue image analysis for {} preview scans; upload is unaffected",
          event.scanFileIds().size(),
          ex);
    }
  }

  /** UC40, BR-67: nội dung ảnh theo lựa chọn của Photographer → tạo lại embedding sau commit. */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onAnalysisConfirmed(ImageAnalysisConfirmedEvent event) {
    if (properties.enabled()) {
      imageAnalysisService.refreshEmbedding(event.analysisId());
    }
  }
}
