package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.service.moderation.ComplaintService;
import com.fa26se088.filmlink.service.payment.event.PayAtLabCollectionDisputedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * UC31 → UC51: lắng nghe {@link PayAtLabCollectionDisputedEvent} (tầng 2 → tầng 4) trong cùng
 * transaction để tự động mở hoặc gộp khiếu nại {@code PAYMENT_DISPUTE}.
 */
@Component
@RequiredArgsConstructor
public class ComplaintEventListener {

  private final ComplaintService complaintService;

  @EventListener
  @Transactional(propagation = Propagation.MANDATORY)
  public void onPayAtLabCollectionDisputed(PayAtLabCollectionDisputedEvent event) {
    complaintService.openOrMergePayAtLabDispute(
        event.serviceOrderId(), event.photographerAccountId(), event.reason());
  }
}
