package com.fa26se088.filmlink.service.payment;

import com.fa26se088.filmlink.dto.payment.request.PhotographerTransactionType;
import com.fa26se088.filmlink.dto.payment.response.PhotographerTransactionResponse;
import com.fa26se088.filmlink.dto.payment.response.PhotographerTransactionSummaryResponse;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import java.time.LocalDate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Service lịch sử giao dịch và tổng hợp dòng tiền của Photographer (BE2-01, HD-04). */
public interface PhotographerTransactionService {

  /** Danh sách giao dịch của chính Photographer đang đăng nhập (phân trang). */
  Page<PhotographerTransactionResponse> getMyTransactions(
      LocalDate from,
      LocalDate to,
      PhotographerTransactionType type,
      PaymentStatus status,
      Pageable pageable,
      AuthenticatedAccount account);

  /** Tổng hợp số tiền đã thanh toán, đã được hoàn và phí huỷ của chính Photographer. */
  PhotographerTransactionSummaryResponse getMyTransactionSummary(
      LocalDate from, LocalDate to, AuthenticatedAccount account);
}
