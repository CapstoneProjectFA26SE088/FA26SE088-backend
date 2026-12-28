package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.service.marketplace.event.ConsignmentReturnEscalatedEvent;
import com.fa26se088.filmlink.service.moderation.ComplaintService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lắng nghe {@link ConsignmentReturnEscalatedEvent} từ domain {@code marketplace} (tầng 3) và tự
 * động mở khiếu nại {@code ITEM_CONDITION} trong domain {@code moderation} (tầng 4) trong cùng
 * transaction (UC66, BR-47).
 */
@Component
@RequiredArgsConstructor
class ConsignmentReturnEscalatedListener {

  private final ComplaintService complaintService;

  @EventListener
  @Transactional(propagation = Propagation.MANDATORY)
  void onConsignmentReturnEscalated(ConsignmentReturnEscalatedEvent event) {
    complaintService.openConsignmentReturnComplaint(
        event.consignmentSaleId(),
        event.buyerAccountId(),
        event.reason(),
        event.labNote());
  }
}
