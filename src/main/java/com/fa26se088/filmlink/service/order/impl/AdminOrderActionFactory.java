package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.order.response.LabOrderActionCode;
import com.fa26se088.filmlink.dto.order.response.LabOrderActionResponse;
import java.util.List;

/** UC24 (N-11): hành động của Admin trên đơn. Hàm thuần; điều kiện ở {@link StageRevertPolicy}. */
final class AdminOrderActionFactory {

  private AdminOrderActionFactory() {}

  static List<LabOrderActionResponse> actions(OrderProgressData data) {
    if (!StageRevertPolicy.canRevert(data.order().getStatus(), data.currentStage())) {
      return List.of();
    }
    return List.of(
        new LabOrderActionResponse(
            LabOrderActionCode.REVERT_STAGE,
            "Lùi công đoạn",
            "POST",
            "/api/v1/admin/orders/" + data.order().getId() + "/stages/revert",
            null,
            true,
            null));
  }
}
