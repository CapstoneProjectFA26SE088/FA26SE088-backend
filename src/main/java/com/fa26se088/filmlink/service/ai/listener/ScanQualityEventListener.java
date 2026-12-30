package com.fa26se088.filmlink.service.ai.listener;

import com.fa26se088.filmlink.service.ai.ScanQualityAssessmentService;
import com.fa26se088.filmlink.service.archive.event.PreviewScansAddedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * UC57: archive (tầng 2) báo Preview Scan vừa được thêm → ai (tầng 4) chấm chất lượng ở luồng nền.
 *
 * <p>Chạy sau khi upload đã commit, độc lập với {@link ImageAnalysisEventListener} (UC40). Mọi lỗi
 * chỉ log, upload của lab không bị ảnh hưởng; ảnh chưa chấm thì lab yêu cầu chấm lại qua API.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScanQualityEventListener {

  private final ScanQualityAssessmentService scanQualityAssessmentService;

  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
  public void onPreviewScansAdded(PreviewScansAddedEvent event) {
    try {
      scanQualityAssessmentService.assessNewPreviews(event.scanFileIds());
    } catch (RuntimeException ex) {
      log.error(
          "Could not queue scan quality assessment for {} preview scans; upload is unaffected",
          event.scanFileIds().size(),
          ex);
    }
  }
}
