package com.fa26se088.filmlink.service.archive;

import com.fa26se088.filmlink.dto.archive.request.ConfirmScanCopyDeletionsRequest;
import com.fa26se088.filmlink.dto.archive.request.SearchAdminScanCopyDeletionRequest;
import com.fa26se088.filmlink.dto.archive.request.SearchScanCopyDeletionRequest;
import com.fa26se088.filmlink.dto.archive.response.AdminScanCopyDeletionResponse;
import com.fa26se088.filmlink.dto.archive.response.ScanCopyDeletionResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import java.time.Duration;
import java.util.List;

/** UC75, BR-65: lab xác nhận đã xoá bản sao scan khi hết thời hạn lưu. */
public interface ScanCopyDeletionService {

  /** BR-65: chưa xác nhận sau hạn chừng này thì gắn cờ cho Admin. */
  Duration FLAG_AFTER = Duration.ofDays(7);

  /**
   * Job: tạo nghĩa vụ xoá cho đơn đã giao scan mà chưa có, {@code due_at} = lúc giao scan sớm nhất
   * + {@code LAB_SCAN_RETENTION_DAYS}. Chạy lại không tạo trùng.
   *
   * @return số nghĩa vụ vừa tạo
   */
  int createMissingObligations();

  /**
   * Job: gửi MSG44 cho chủ lab của mọi đơn quá hạn chưa xác nhận, mỗi đơn tối đa một lần mỗi ngày
   * (giờ Việt Nam). Đơn có khiếu nại đang mở thì hoãn.
   *
   * @return số đơn đã nhắc
   */
  int remindDue();

  /** Nghĩa vụ xoá của lab thuộc chủ lab, hạn sớm nhất trước. */
  PageResponse<ScanCopyDeletionResponse> getMyDeletions(
      Long ownerAccountId, SearchScanCopyDeletionRequest request);

  /**
   * Xác nhận đã xoá bản sao; không rút lại được. Một đơn sai thì không xác nhận đơn nào.
   *
   * @return các đơn vừa xác nhận, hạn sớm nhất trước
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code
   *     SCAN_DELETION_NOT_CONFIRMABLE} (409) kèm danh sách đơn sai và lý do
   */
  List<ScanCopyDeletionResponse> confirm(
      Long ownerAccountId, ConfirmScanCopyDeletionsRequest request);

  /** Admin theo dõi nghĩa vụ xoá của mọi lab, hạn sớm nhất trước. */
  PageResponse<AdminScanCopyDeletionResponse> searchForAdmin(
      SearchAdminScanCopyDeletionRequest request);
}
