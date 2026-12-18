package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.order.response.LabOrderActionCode;
import com.fa26se088.filmlink.dto.order.response.LabOrderActionPayloadHintResponse;
import com.fa26se088.filmlink.dto.order.response.LabOrderActionResponse;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.enums.ProcessingStage;
import com.fa26se088.filmlink.service.order.impl.ScanDeliveryPolicy.IncompleteRoll;
import java.util.ArrayList;
import java.util.List;

/**
 * UC22 (N-10): hành động của Film Lab Owner theo trạng thái đơn. Hàm thuần, không truy vấn. Điều
 * kiện từ chối dùng chung {@code REJECTABLE_BY_LAB} với {@code reject}; điều kiện giao scan dùng
 * chung {@link ScanDeliveryPolicy} với {@code deliverScans}. Không kiểm máy {@code ACTIVE}: việc đó
 * chỉ kiểm lúc ghi công đoạn.
 */
final class LabOrderActionFactory {

  private static final String GET = "GET";
  private static final String POST = "POST";
  private static final String PUT = "PUT";

  private LabOrderActionFactory() {}

  static List<LabOrderActionResponse> actions(OrderProgressData data) {
    String path = "/api/v1/lab/orders/" + data.order().getId();
    List<LabOrderActionResponse> actions = new ArrayList<>(statusActions(data, path));
    if (LabServiceOrderServiceImpl.REJECTABLE_BY_LAB.contains(data.order().getStatus())) {
      actions.add(enabled(LabOrderActionCode.REJECT, "Từ chối đơn", POST, path + "/reject"));
    }
    return actions;
  }

  /** Hành động riêng của từng trạng thái, chưa gồm {@code REJECT}. */
  private static List<LabOrderActionResponse> statusActions(OrderProgressData data, String path) {
    return switch (data.order().getStatus()) {
      case AWAITING_LAB_CONFIRMATION ->
          List.of(enabled(LabOrderActionCode.ACCEPT, "Nhận đơn", POST, path + "/accept"));
      case AWAITING_FILM ->
          List.of(
              enabled(
                  LabOrderActionCode.CONFIRM_RECEIPT,
                  "Xác nhận nhận phim",
                  POST,
                  path + "/receipt"));
      case AWAITING_MACHINE_ASSIGNMENT ->
          List.of(
              enabled(
                  LabOrderActionCode.VIEW_SCHEDULE_PROPOSAL,
                  "Xem ngày hẹn trả đề xuất",
                  GET,
                  path + "/schedule-proposal"),
              enabled(
                  LabOrderActionCode.CONFIRM_SCHEDULE,
                  "Xác nhận ngày hẹn trả",
                  POST,
                  path + "/schedule-confirmation"));
      case IN_PROCESSING -> processingActions(data, path);
      case READY_FOR_HANDOVER -> List.of(returnFilm(path));
      case CANCELLED -> data.filmReturnPending() ? List.of(returnFilm(path)) : List.of();
      case AWAITING_PAYMENT, AWAITING_TOP_UP, DELIVERED, CLOSED, SUSPENDED -> List.of();
    };
  }

  private static List<LabOrderActionResponse> processingActions(
      OrderProgressData data, String path) {
    List<LabOrderActionResponse> actions = new ArrayList<>();
    data.currentStage().next().ifPresent(next -> actions.add(recordNextStage(next, path)));
    List<FilmRoll> received = ScanDeliveryPolicy.receivedRolls(data.rolls());
    for (FilmRoll roll : received) {
      String rollPath = path + "/rolls/" + roll.getId();
      String rollName = "cuộn #" + roll.getRollSequence();
      actions.add(
          enabled(
              LabOrderActionCode.UPLOAD_SCANS,
              "Tải ảnh xem trước " + rollName,
              POST,
              rollPath + "/scans"));
      actions.add(
          enabled(
              LabOrderActionCode.SET_FULL_RESOLUTION_LINK,
              "Gửi link file gốc " + rollName,
              PUT,
              rollPath + "/full-resolution-link"));
      actions.add(
          enabled(
              LabOrderActionCode.RECORD_DAMAGE,
              "Ghi nhận hỏng " + rollName,
              POST,
              rollPath + "/damage"));
    }
    String disabledReason = scanDeliveryDisabledReason(data, received);
    actions.add(
        new LabOrderActionResponse(
            LabOrderActionCode.DELIVER_SCANS,
            "Giao scan",
            POST,
            path + "/scan-delivery",
            null,
            disabledReason == null,
            disabledReason));
    return actions;
  }

  private static LabOrderActionResponse recordNextStage(ProcessingStage next, String path) {
    return new LabOrderActionResponse(
        LabOrderActionCode.RECORD_NEXT_STAGE,
        "Chuyển sang: " + next.getVietnameseName(),
        POST,
        path + "/stages",
        new LabOrderActionPayloadHintResponse(next),
        true,
        null);
  }

  /** BR-07 rồi BR-08, cùng thứ tự kiểm với {@code deliverScans}; {@code null} = giao được. */
  private static String scanDeliveryDisabledReason(
      OrderProgressData data, List<FilmRoll> received) {
    if (!ScanDeliveryPolicy.isStageReady(data.currentStage())) {
      return "Chỉ giao scan được sau công đoạn QC.";
    }
    List<IncompleteRoll> incomplete =
        ScanDeliveryPolicy.incompleteRolls(received, data.scanStatuses());
    return incomplete.isEmpty()
        ? null
        : ScanDeliveryPolicy.incompleteMessage(data.order().getOrderCode(), incomplete);
  }

  private static LabOrderActionResponse returnFilm(String path) {
    return enabled(LabOrderActionCode.RETURN_FILM, "Trả phim", POST, path + "/film-return");
  }

  private static LabOrderActionResponse enabled(
      LabOrderActionCode code, String label, String method, String path) {
    return new LabOrderActionResponse(code, label, method, path, null, true, null);
  }
}
