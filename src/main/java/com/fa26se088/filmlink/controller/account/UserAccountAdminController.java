package com.fa26se088.filmlink.controller.account;

import com.fa26se088.filmlink.dto.account.request.CreateAdminRequest;
import com.fa26se088.filmlink.dto.account.request.CreateModeratorRequest;
import com.fa26se088.filmlink.dto.account.request.LockAccountRequest;
import com.fa26se088.filmlink.dto.account.response.AdminAccountDetailResponse;
import com.fa26se088.filmlink.dto.account.response.AdminAccountSummaryResponse;
import com.fa26se088.filmlink.dto.account.response.UserAccountResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.security.CurrentAccount;
import com.fa26se088.filmlink.service.account.UserAccountAdminService;
import com.fa26se088.filmlink.service.account.UserAccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Quản trị tài khoản người dùng dành cho Admin (UC11, BR-36). */
@RestController
@RequestMapping("/api/v1/admin/accounts")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Tag(name = "User Account - Admin", description = "Quản trị tài khoản (Admin)")
public class UserAccountAdminController {

  private final UserAccountService userAccountService;
  private final UserAccountAdminService userAccountAdminService;

  @GetMapping
  @Operation(
      summary = "[Admin] Danh sách tài khoản người dùng (UC11)",
      description =
          "UC11: lọc tài khoản theo từ khoá q (2-100 ký tự, khớp email/họ tên/tên lab), role và"
              + " status; sắp xếp mới nhất trước. Mã lỗi: VALIDATION_ERROR (400).")
  public PageResponse<AdminAccountSummaryResponse> listAccounts(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) UserAccountRole role,
      @RequestParam(required = false) UserAccountStatus status,
      @PageableDefault(size = 20) Pageable pageable) {
    return userAccountAdminService.listAccounts(q, role, status, pageable);
  }

  @GetMapping("/{id}")
  @Operation(
      summary = "[Admin] Chi tiết tài khoản người dùng (UC11)",
      description =
          "UC11: trả thông tin tài khoản, lý do khoá, thông tin Film Lab (nếu là chủ lab), số đơn"
              + " dịch vụ đang mở và tổng công nợ hoa hồng chưa thanh toán. Mã lỗi:"
              + " RESOURCE_NOT_FOUND (404).")
  public AdminAccountDetailResponse getAccountDetail(@PathVariable Long id) {
    return userAccountAdminService.getAccountDetail(id);
  }

  @PostMapping("/{id}/lock")
  @Operation(
      summary = "[Admin] Khoá tài khoản người dùng (UC11, BR-36)",
      description =
          "UC11, BR-36: khoá tài khoản đang ACTIVE, thu hồi mọi refresh token và tạm ngưng các đơn"
              + " dịch vụ đang mở. Nếu là FILM_LAB_OWNER có đơn đang mở và confirmOpenOrders=false"
              + " sẽ trả 409 kèm openOrderCount. Mã lỗi: ACCOUNT_SELF_LOCK_NOT_ALLOWED (409),"
              + " ACCOUNT_STATUS_INVALID (409), ACCOUNT_LOCK_CONFIRMATION_REQUIRED (409),"
              + " RESOURCE_NOT_FOUND (404).")
  public AdminAccountDetailResponse lockAccount(
      @PathVariable Long id, @Valid @RequestBody LockAccountRequest request) {
    return userAccountAdminService.lockAccount(id, request, CurrentAccount.require().id());
  }

  @PostMapping("/{id}/unlock")
  @Operation(
      summary = "[Admin] Mở khoá tài khoản người dùng (UC11, BR-36)",
      description =
          "UC11, BR-36: mở khoá tài khoản đang LOCKED về ACTIVE và khôi phục các đơn dịch vụ đủ"
              + " điều kiện. Mã lỗi: ACCOUNT_STATUS_INVALID (409), RESOURCE_NOT_FOUND (404).")
  public AdminAccountDetailResponse unlockAccount(@PathVariable Long id) {
    return userAccountAdminService.unlockAccount(id, CurrentAccount.require().id());
  }

  @PostMapping("/moderators")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "[Admin] Tạo tài khoản Moderator mới (UC11, BR-01, BR-05)",
      description =
          "UC11, BR-01, BR-05: tạo tài khoản MODERATOR với mật khẩu tạm thời gửi qua email và buộc"
              + " đổi mật khẩu khi đăng nhập lần đầu. Mã lỗi: ACCOUNT_EMAIL_ALREADY_EXISTS (409),"
              + " VALIDATION_ERROR (400).")
  public UserAccountResponse createModerator(@Valid @RequestBody CreateModeratorRequest request) {
    return userAccountAdminService.createModerator(request);
  }

  @DeleteMapping("/{id}/moderator")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "[Admin] Thu hồi quyền Moderator (UC11)",
      description =
          "UC11: chuyển tài khoản MODERATOR sang INACTIVE, đặt deleted_at và thu hồi toàn bộ"
              + " refresh token. Mã lỗi: ACCOUNT_ROLE_CHANGE_NOT_ALLOWED (422),"
              + " ACCOUNT_STATUS_INVALID (409), RESOURCE_NOT_FOUND (404).")
  public void revokeModerator(@PathVariable Long id) {
    userAccountAdminService.revokeModerator(id);
  }

  @PostMapping("/{id}/resend-credentials")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  @Operation(
      summary = "[Admin] Gửi lại mật khẩu tạm thời cho Chủ Film Lab (UC11, UH-04)",
      description =
          "UC11, UH-04: tạo mật khẩu tạm thời mới, thu hồi phiên cũ và gửi lại thông tin đăng nhập"
              + " cho tài khoản FILM_LAB_OWNER đang ACTIVE. Mã lỗi:"
              + " ACCOUNT_ROLE_CHANGE_NOT_ALLOWED (422), ACCOUNT_STATUS_INVALID (409),"
              + " RESOURCE_NOT_FOUND (404).")
  public void resendLabOwnerCredentials(@PathVariable Long id) {
    userAccountAdminService.resendLabOwnerCredentials(id);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "[Admin] Tạo tài khoản Admin mới",
      description = "Yêu cầu quyền ADMIN. Tạo tài khoản Admin mới với trạng thái ACTIVE và ghi nhận audit log.")
  public UserAccountResponse createAdmin(@Valid @RequestBody CreateAdminRequest request) {
    return userAccountService.createAdmin(request);
  }
}
