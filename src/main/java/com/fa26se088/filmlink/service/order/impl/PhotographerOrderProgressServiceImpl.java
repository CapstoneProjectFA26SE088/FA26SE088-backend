package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.order.response.PhotographerOrderProgressResponse;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.order.PhotographerOrderProgressService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** UC25 (N-10): cây tiến trình của Photographer, cùng dữ liệu và quy tắc với cây của lab. */
@Service
@RequiredArgsConstructor
public class PhotographerOrderProgressServiceImpl implements PhotographerOrderProgressService {

  private final ServiceOrderRepository serviceOrderRepository;
  private final OrderProgressDataLoader orderProgressDataLoader;

  /** UC25, CR-14: đơn của người khác trả 404 như đơn không tồn tại. */
  @Override
  @Transactional(readOnly = true)
  public PhotographerOrderProgressResponse getProgress(Long photographerAccountId, Long orderId) {
    ServiceOrder order =
        serviceOrderRepository
            .findByIdAndPhotographerAccountId(orderId, photographerAccountId)
            .orElseThrow(LabServiceOrderServiceImpl::orderNotFound);
    return LabOrderProgressAssembler.assembleForPhotographer(orderProgressDataLoader.load(order));
  }
}
