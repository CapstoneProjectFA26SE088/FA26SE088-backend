package com.fa26se088.filmlink.service.payment.impl;

import com.fa26se088.filmlink.dto.payment.request.PhotographerTransactionType;
import com.fa26se088.filmlink.dto.payment.response.PhotographerTransactionResponse;
import com.fa26se088.filmlink.dto.payment.response.PhotographerTransactionSummaryResponse;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.payment.PhotographerTransactionService;
import com.fa26se088.filmlink.utils.PageableUtils;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Thực thi tra cứu lịch sử giao dịch và tổng hợp dòng tiền của Photographer (BE2-01, HD-04). */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PhotographerTransactionServiceImpl implements PhotographerTransactionService {

  private static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  private final PhotographerTransactionReader reader;

  @Override
  public Page<PhotographerTransactionResponse> getMyTransactions(
      LocalDate from,
      LocalDate to,
      PhotographerTransactionType type,
      PaymentStatus status,
      Pageable pageable,
      AuthenticatedAccount account) {
    validateDateRange(from, to);
    Pageable safePageable = PageableUtils.unsorted(pageable);
    return reader.findTransactions(
        account.id(), toStartOfDay(from), toNextDayStart(to), type, status, safePageable);
  }

  @Override
  public PhotographerTransactionSummaryResponse getMyTransactionSummary(
      LocalDate from, LocalDate to, AuthenticatedAccount account) {
    validateDateRange(from, to);
    return reader.summarize(account.id(), from, to, toStartOfDay(from), toNextDayStart(to));
  }

  private static void validateDateRange(LocalDate from, LocalDate to) {
    if (from != null && to != null && from.isAfter(to)) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, "Ngày bắt đầu (from) không được lớn hơn ngày kết thúc (to).");
    }
  }

  private static Instant toStartOfDay(LocalDate date) {
    return date != null ? date.atStartOfDay(VIETNAM_ZONE).toInstant() : null;
  }

  private static Instant toNextDayStart(LocalDate date) {
    return date != null ? date.plusDays(1).atStartOfDay(VIETNAM_ZONE).toInstant() : null;
  }
}
