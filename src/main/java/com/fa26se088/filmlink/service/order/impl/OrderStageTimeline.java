package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.entity.order.ProcessingStageRecord;
import com.fa26se088.filmlink.entity.order.enums.ProcessingStage;
import java.time.Instant;
import java.util.List;

/**
 * BR-07, UC24: đọc công đoạn từ {@code processing_stage_records}. Hàm thuần, dùng chung cho ghi
 * công đoạn, giao scan ({@link LabServiceOrderServiceImpl}) và cây tiến trình (N-10).
 */
final class OrderStageTimeline {

  private OrderStageTimeline() {}

  /**
   * Công đoạn hiện tại = công đoạn của bản ghi mới nhất, kể cả bản ghi Admin lùi công đoạn. Đơn
   * {@code IN_PROCESSING} luôn có dòng {@code RECEIVED} (ghi lúc xác nhận lịch); nếu thiếu (dữ liệu
   * cũ) thì coi như đang ở {@code RECEIVED}.
   *
   * @param latest bản ghi mới nhất theo ({@code recorded_at}, {@code id}); {@code null} nếu chưa có
   */
  static ProcessingStage currentStage(ProcessingStageRecord latest) {
    return latest == null ? ProcessingStage.RECEIVED : latest.getStage();
  }

  /** Bản ghi mới nhất của timeline xếp tăng dần; {@code null} nếu rỗng. */
  static ProcessingStageRecord latest(List<ProcessingStageRecord> timeline) {
    return timeline.isEmpty() ? null : timeline.getLast();
  }

  /** Thời điểm ghi gần nhất của {@code stage} trong timeline tăng dần; {@code null} nếu chưa ghi. */
  static Instant recordedAt(List<ProcessingStageRecord> timeline, ProcessingStage stage) {
    for (ProcessingStageRecord stageRecord : timeline.reversed()) {
      if (stageRecord.getStage() == stage) {
        return stageRecord.getRecordedAt();
      }
    }
    return null;
  }
}
