package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.archive.response.RollScanStatusResponse;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.enums.FilmRollStatus;
import com.fa26se088.filmlink.entity.order.enums.ProcessingStage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * UC26, BR-07, BR-08: điều kiện giao scan. Hàm thuần, dùng chung cho {@code deliverScans} và hành
 * động {@code DELIVER_SCANS} của cây tiến trình (N-10) để nút bấm và API không lệch nhau.
 */
final class ScanDeliveryPolicy {

  private ScanDeliveryPolicy() {}

  /** BR-07: chỉ giao scan sau công đoạn {@code QC}. */
  static boolean isStageReady(ProcessingStage current) {
    return current == ProcessingStage.QC;
  }

  /** BR-08: chỉ cuộn lab đã nhận mới cần ảnh và link. */
  static List<FilmRoll> receivedRolls(List<FilmRoll> rolls) {
    return rolls.stream().filter(roll -> roll.getStatus() == FilmRollStatus.RECEIVED).toList();
  }

  /**
   * BR-08: các cuộn chưa có ≥ 1 ảnh xem trước hoặc chưa có link đã kiểm; rỗng = đủ điều kiện.
   *
   * @param receivedRolls kết quả của {@link #receivedRolls}
   */
  static List<IncompleteRoll> incompleteRolls(
      List<FilmRoll> receivedRolls, Map<Long, RollScanStatusResponse> statuses) {
    List<IncompleteRoll> incomplete = new ArrayList<>();
    for (FilmRoll roll : receivedRolls) {
      RollScanStatusResponse status = statuses.get(roll.getId());
      boolean missingPreview = status == null || status.previewCount() == 0;
      boolean missingLink = status == null || !status.hasVerifiedLink();
      if (missingPreview || missingLink) {
        incomplete.add(
            new IncompleteRoll(roll.getId(), roll.getRollSequence(), missingPreview, missingLink));
      }
    }
    return incomplete;
  }

  /** Câu báo lỗi liệt kê từng cuộn thiếu gì. */
  static String incompleteMessage(String orderCode, List<IncompleteRoll> incomplete) {
    return "Chưa giao scan được đơn "
        + orderCode
        + ": "
        + incomplete.stream().map(IncompleteRoll::describe).collect(Collectors.joining("; "))
        + ".";
  }

  record IncompleteRoll(
      Long filmRollId, Short rollSequence, boolean missingPreview, boolean missingLink) {

    private String describe() {
      List<String> missing = new ArrayList<>();
      if (missingPreview) {
        missing.add("ảnh xem trước");
      }
      if (missingLink) {
        missing.add("link file gốc");
      }
      return "cuộn #" + rollSequence + " thiếu " + String.join(" và ", missing);
    }
  }
}
