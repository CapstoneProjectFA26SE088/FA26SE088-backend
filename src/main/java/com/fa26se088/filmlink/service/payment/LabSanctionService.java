package com.fa26se088.filmlink.service.payment;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.CreateManualDebtReminderRequest;
import com.fa26se088.filmlink.dto.payment.response.CommissionDebtReminderResponse;
import com.fa26se088.filmlink.dto.payment.response.LabSanctionResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import org.springframework.data.domain.Pageable;

/** Quản lý chế tài nợ hoa hồng quá hạn (UC34, BR-21) và lịch sử nhắc nợ (BR-22). */
public interface LabSanctionService {

  /** UC34, BR-21: đánh giá các kỳ nợ quá hạn hằng ngày để áp dụng / nâng mức chế tài 1..3. */
  int evaluateOverdueSanctions();

  /** BR-22: gửi nhắc nợ tự động vào các mốc quá hạn ngày 1, 5, 8 (idempotent theo ngày mốc). */
  int sendDueAutoReminders();

  /** BR-21: gỡ chế tài đang hiệu lực của Lab nếu mọi kỳ nợ quá hạn của Lab đã được thanh toán đủ. */
  boolean liftIfNoOverdueDebts(Long filmLabId);

  /** BR-22: Admin ghi nhận kết quả liên hệ nhắc nợ thủ công vào hồ sơ kỳ nợ. */
  CommissionDebtReminderResponse recordManualReminder(
      Long debtId, CreateManualDebtReminderRequest request, AuthenticatedAccount adminAccount);

  /** Admin tra cứu danh sách chế tài nợ hoa hồng (hiệu lực hoặc toàn bộ lịch sử). */
  PageResponse<LabSanctionResponse> listSanctions(
      Boolean activeOnly,
      Short sanctionLevel,
      Long filmLabId,
      Pageable pageable,
      AuthenticatedAccount adminAccount);
}
