package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.order.response.LabOrderActionResponse;
import com.fa26se088.filmlink.dto.order.response.LabOrderProgressResponse;
import com.fa26se088.filmlink.dto.order.response.PhotographerOrderProgressResponse;
import com.fa26se088.filmlink.dto.order.response.PhotographerOrderProgressRollResponse;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import java.util.List;

/**
 * UC22 (N-10): ghép cây tiến trình chung ({@link OrderProgressFactory}) với hành động của người xem
 * ({@link LabOrderActionFactory}, {@link AdminOrderActionFactory}). Hàm thuần.
 */
final class LabOrderProgressAssembler {

  private LabOrderProgressAssembler() {}

  /** Cây của Film Lab Owner. */
  static LabOrderProgressResponse assemble(OrderProgressData data) {
    return assemble(data, ProgressAudience.LAB);
  }

  static LabOrderProgressResponse assemble(OrderProgressData data, ProgressAudience audience) {
    ServiceOrder order = data.order();
    return new LabOrderProgressResponse(
        order.getId(),
        order.getOrderCode(),
        order.getStatus(),
        OrderProgressFactory.currentStep(data),
        OrderProgressFactory.blocked(data, audience),
        OrderProgressFactory.steps(data, audience),
        OrderProgressFactory.rolls(data),
        OrderProgressFactory.rollSummary(data),
        actions(data, audience),
        data.now());
  }

  /**
   * UC25: cây của Photographer. Cuộn chỉ giữ tên, trạng thái và số ảnh xem trước; mọi thông tin về
   * link file gốc bị bỏ (BR-18).
   */
  static PhotographerOrderProgressResponse assembleForPhotographer(OrderProgressData data) {
    LabOrderProgressResponse progress = assemble(data, ProgressAudience.PHOTOGRAPHER);
    return new PhotographerOrderProgressResponse(
        progress.orderId(),
        progress.orderCode(),
        progress.status(),
        progress.currentStep(),
        progress.blocked(),
        progress.steps(),
        progress.rolls().stream()
            .map(
                roll ->
                    new PhotographerOrderProgressRollResponse(
                        roll.displayName(), roll.status(), roll.previewCount()))
            .toList(),
        progress.actions(),
        progress.generatedAt());
  }

  private static List<LabOrderActionResponse> actions(
      OrderProgressData data, ProgressAudience audience) {
    return switch (audience) {
      case LAB -> LabOrderActionFactory.actions(data);
      case ADMIN -> AdminOrderActionFactory.actions(data);
      case PHOTOGRAPHER -> List.of();
    };
  }
}
