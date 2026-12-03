package com.fa26se088.filmlink.service.masterdata.impl;

import com.fa26se088.filmlink.dto.masterdata.response.PrintSizeResponse;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import com.fa26se088.filmlink.mapper.masterdata.PrintSizeMapper;
import com.fa26se088.filmlink.repository.masterdata.PrintSizeRepository;
import com.fa26se088.filmlink.service.masterdata.PrintSizeService;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PrintSizeServiceImpl implements PrintSizeService {

  private final PrintSizeRepository printSizeRepository;
  private final PrintSizeMapper printSizeMapper;

  /** BR-16: chỉ khổ ACTIVE. */
  @Override
  @Transactional(readOnly = true)
  public List<PrintSizeResponse> getActivePrintSizes() {
    return printSizeRepository
        .findByStatusOrderByWidthMmAscHeightMmAscIdAsc(CatalogStatus.ACTIVE)
        .stream()
        .map(printSizeMapper::toResponse)
        .toList();
  }

  /** BR-16: chỉ khổ ACTIVE trong {@code ids}. */
  @Override
  @Transactional(readOnly = true)
  public List<PrintSizeResponse> getActivePrintSizes(Collection<Long> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    return printSizeRepository
        .findByIdInAndStatusOrderByWidthMmAscHeightMmAscIdAsc(ids, CatalogStatus.ACTIVE)
        .stream()
        .map(printSizeMapper::toResponse)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public List<PrintSizeResponse> getPrintSizes(Collection<Long> ids) {
    if (ids.isEmpty()) {
      return List.of();
    }
    return printSizeRepository.findByIdInOrderByWidthMmAscHeightMmAscIdAsc(ids).stream()
        .map(printSizeMapper::toResponse)
        .toList();
  }
}
