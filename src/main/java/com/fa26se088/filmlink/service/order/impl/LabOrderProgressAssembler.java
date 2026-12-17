package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.order.response.LabOrderProgressResponse;
import com.fa26se088.filmlink.entity.order.ServiceOrder;

/**
 * UC22 (N-10): ghép cây tiến trình chung ({@link OrderProgressFactory}) với hành động của lab
 * ({@link LabOrderActionFactory}). Hàm thuần.
 */
final class LabOrderProgressAssembler {

  private LabOrderProgressAssembler() {}

  static LabOrderProgressResponse assemble(OrderProgressData data) {
    ServiceOrder order = data.order();
    return new LabOrderProgressResponse(
        order.getId(),
        order.getOrderCode(),
        order.getStatus(),
        OrderProgressFactory.currentStep(data),
        OrderProgressFactory.blocked(data),
        OrderProgressFactory.steps(data),
        OrderProgressFactory.rolls(data),
        OrderProgressFactory.rollSummary(data),
        LabOrderActionFactory.actions(data),
        data.now());
  }
}
