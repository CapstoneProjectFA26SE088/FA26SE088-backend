package com.fa26se088.filmlink.service.order.impl;

import com.fa26se088.filmlink.dto.order.response.LabOrderProgressResponse;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.repository.order.ServiceOrderRepository;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.order.LabOrderProgressService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * UC22 (N-10): kiểm đơn thuộc lab mình, nạp dữ liệu qua {@link OrderProgressDataLoader} rồi giao
 * cho {@link LabOrderProgressAssembler}. Không ghi DB, không audit.
 */
@Service
@RequiredArgsConstructor
public class LabOrderProgressServiceImpl implements LabOrderProgressService {

  private final ServiceOrderRepository serviceOrderRepository;
  private final LabAccessService labAccessService;
  private final OrderProgressDataLoader orderProgressDataLoader;

  /** UC22, CR-14: đơn thuộc lab khác trả 404 như đơn không tồn tại. */
  @Override
  @Transactional(readOnly = true)
  public LabOrderProgressResponse getProgress(Long ownerAccountId, Long orderId) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    ServiceOrder order =
        serviceOrderRepository
            .findByIdAndFilmLabId(orderId, lab.getId())
            .orElseThrow(LabServiceOrderServiceImpl::orderNotFound);
    return LabOrderProgressAssembler.assemble(orderProgressDataLoader.load(order));
  }
}
