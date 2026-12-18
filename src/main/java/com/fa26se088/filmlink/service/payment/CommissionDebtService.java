package com.fa26se088.filmlink.service.payment;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.payment.request.AdminCommissionDebtFilter;
import com.fa26se088.filmlink.dto.payment.request.ReportDebtPaymentRequest;
import com.fa26se088.filmlink.dto.payment.response.AdminCommissionDebtDetailResponse;
import com.fa26se088.filmlink.dto.payment.response.AdminCommissionDebtSummaryResponse;
import com.fa26se088.filmlink.dto.payment.response.CommissionDebtResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

/** Service quản lý kỳ nợ hoa hồng của Film Lab (UC32, UC33, UC34, BR-11, BR-20–22). */
public interface CommissionDebtService {

  /** Tạo kỳ nợ cho một lab trong tháng định kỳ (BR-20, UC32). */
  CommissionDebtResponse generateMonthlyDebt(Long labId, LocalDate period);

  /** Tìm danh sách ID các Film Lab có hoa hồng chưa chốt kỳ ({@code OPEN}, {@code DEFERRED}). */
  List<Long> findLabIdsWithUnbilledCommissions(LocalDate period);

  /** Film Lab báo cáo đã nộp nợ hoa hồng qua JSON blobKey (UC33). */
  CommissionDebtResponse reportDebtPayment(
      Long debtId, ReportDebtPaymentRequest request, AuthenticatedAccount account);

  /** Film Lab hoặc Admin báo cáo đã nộp nợ hoa hồng kèm upload file biên lai (UC33). */
  CommissionDebtResponse reportDebtPaymentMultipart(
      Long debtId, MultipartFile receipt, String note, AuthenticatedAccount account);

  /** Admin đối soát, xác nhận đã nhận đủ tiền nợ và tự gỡ chế tài nếu hết nợ quá hạn (UC33, BR-21). */
  CommissionDebtResponse confirmDebtPayment(Long debtId, AuthenticatedAccount adminAccount);

  /** Danh sách kỳ nợ của một Film Lab. */
  Page<CommissionDebtResponse> getLabDebts(
      Long labId, Pageable pageable, AuthenticatedAccount account);

  /** Chi tiết kỳ nợ theo ID. */
  CommissionDebtResponse getDebtById(Long debtId, AuthenticatedAccount account);

  /** Admin tra cứu hàng đợi công nợ hoa hồng toàn hệ thống có phân trang. */
  PageResponse<AdminCommissionDebtSummaryResponse> searchAdminDebts(
      AdminCommissionDebtFilter filter, Pageable pageable, AuthenticatedAccount adminAccount);

  /** Admin xem hồ sơ chi tiết kỳ nợ (bảng kê hoa hồng, biên lai nộp nợ, nhắc nợ, chế tài). */
  AdminCommissionDebtDetailResponse getAdminDebtDetail(
      Long debtId, AuthenticatedAccount adminAccount);
}
