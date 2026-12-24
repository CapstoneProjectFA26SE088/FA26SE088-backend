package com.fa26se088.filmlink.service.account;

import com.fa26se088.filmlink.dto.account.request.CreateModeratorRequest;
import com.fa26se088.filmlink.dto.account.request.LockAccountRequest;
import com.fa26se088.filmlink.dto.account.response.AdminAccountDetailResponse;
import com.fa26se088.filmlink.dto.account.response.AdminAccountSummaryResponse;
import com.fa26se088.filmlink.dto.account.response.UserAccountResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import org.springframework.data.domain.Pageable;

/** UC11: nghiệp vụ quản trị tài khoản người dùng của Admin (tra cứu, khoá/mở khoá, Moderator). */
public interface UserAccountAdminService {

  /** UC11: danh sách tài khoản theo bộ lọc từ khoá, vai trò, trạng thái (mới nhất trước). */
  PageResponse<AdminAccountSummaryResponse> listAccounts(
      String query, UserAccountRole role, UserAccountStatus status, Pageable pageable);

  /** UC11: chi tiết tài khoản kèm thông tin lab, số đơn đang mở và công nợ hoa hồng. */
  AdminAccountDetailResponse getAccountDetail(Long accountId);

  /**
   * UC11, BR-36: khoá tài khoản đang ACTIVE, thu hồi toàn bộ refresh token, phát {@code
   * AccountLockedEvent} để tạm ngưng các đơn đang mở.
   */
  AdminAccountDetailResponse lockAccount(
      Long accountId, LockAccountRequest request, Long adminAccountId);

  /**
   * UC11, BR-36: mở khoá tài khoản đang LOCKED về ACTIVE và phát {@code AccountUnlockedEvent}.
   */
  AdminAccountDetailResponse unlockAccount(Long accountId, Long adminAccountId);

  /**
   * UC11, BR-01, BR-05: tạo tài khoản Moderator mới với mật khẩu tạm thời gửi qua email và buộc
   * đổi mật khẩu ở lần đăng nhập đầu tiên.
   */
  UserAccountResponse createModerator(CreateModeratorRequest request);

  /**
   * UC11: thu hồi quyền Moderator (chuyển {@code INACTIVE}, đặt {@code deleted_at} và thu hồi
   * toàn bộ refresh token).
   */
  void revokeModerator(Long accountId);

  /**
   * UC11, UH-04: tạo lại mật khẩu tạm thời và gửi lại thông tin đăng nhập cho tài khoản {@code
   * FILM_LAB_OWNER} đang ACTIVE.
   */
  void resendLabOwnerCredentials(Long accountId);
}
