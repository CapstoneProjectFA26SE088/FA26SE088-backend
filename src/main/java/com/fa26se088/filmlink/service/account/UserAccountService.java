package com.fa26se088.filmlink.service.account;

import com.fa26se088.filmlink.dto.account.request.ChangePasswordRequest;
import com.fa26se088.filmlink.dto.account.request.CreateAdminRequest;
import com.fa26se088.filmlink.dto.account.request.ForgotPasswordRequest;
import com.fa26se088.filmlink.dto.account.request.RegisterRequest;
import com.fa26se088.filmlink.dto.account.request.ResendOtpRequest;
import com.fa26se088.filmlink.dto.account.request.ResetPasswordRequest;
import com.fa26se088.filmlink.dto.account.request.UpdateAccountRequest;
import com.fa26se088.filmlink.dto.account.request.VerifyEmailRequest;
import com.fa26se088.filmlink.dto.account.request.VerifyPasswordResetOtpRequest;
import com.fa26se088.filmlink.dto.account.response.AccountBriefResponse;
import com.fa26se088.filmlink.dto.account.response.AccountNotificationPreferenceResponse;
import com.fa26se088.filmlink.dto.account.response.PasswordResetTokenResponse;
import com.fa26se088.filmlink.dto.account.response.TokenResponse;
import com.fa26se088.filmlink.dto.account.response.UserAccountResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import org.springframework.web.multipart.MultipartFile;

/** Vòng đời tài khoản: đăng ký Photographer, xác thực email, hồ sơ của chính mình (UC06), đổi mật khẩu (UC02), quên mật khẩu (SCR-03), tạo tài khoản Admin. */
public interface UserAccountService {

  /**
   * UC06 bước 1–2: tạo tài khoản PENDING_VERIFICATION và gửi OTP email (MSG05).
   *
   * <p>BR-01: role luôn là PHOTOGRAPHER. Email đã tồn tại trả lỗi chung chung {@code
   * ACCOUNT_REGISTRATION_REJECTED}.
   */
  UserAccountResponse register(RegisterRequest request);

  /**
   * UC06 bước 3: OTP đúng thì kích hoạt tài khoản và tự đăng nhập. OTP sai, hết hạn hoặc đã sai 5
   * lần trả {@code ACCOUNT_OTP_INVALID} (MSG11).
   */
  TokenResponse verifyEmail(VerifyEmailRequest request);

  /**
   * UC06 / UH-36: gửi lại mã OTP qua email.
   *
   * <ul>
   *   <li>Khoảng cách giữa hai lần gửi liên tiếp phải ≥ 60 giây (nếu không: ném {@code
   *       ACCOUNT_OTP_RESEND_TOO_FAST}, MSG12).
   *   <li>Tối đa 3 lần gửi OTP trong cửa sổ 15 phút (nếu không: ném {@code
   *       ACCOUNT_OTP_RESEND_LIMIT_EXCEEDED}, MSG12).
   *   <li>Vô hiệu hoá toàn bộ mã OTP cũ chưa sử dụng của tài khoản.
   * </ul>
   *
   * @param request thông tin email và mục đích OTP cần gửi lại
   */
  void resendOtp(ResendOtpRequest request);

  /** Thông tin tài khoản đang đăng nhập. */
  UserAccountResponse getCurrentAccount(Long accountId);

  /** P-04: lấy họ tên và số điện thoại của nhiều tài khoản trong một truy vấn. */
  Map<Long, AccountBriefResponse> getAccountBriefs(Collection<Long> accountIds);

  /**
   * Lấy cấu hình nhận thông báo và thông tin người nhận của tài khoản (UC04).
   *
   * <p>Được {@code NotificationService} (domain notification) sử dụng để kiểm tra cờ {@code
   * is_email_notification_enabled} và lấy địa chỉ email gửi thông báo theo quy tắc R4.
   *
   * @param accountId ID tài khoản
   * @return cấu hình thông báo của tài khoản, hoặc {@link Optional#empty()} nếu không tìm thấy
   */
  Optional<AccountNotificationPreferenceResponse> getNotificationPreference(Long accountId);

  /**
   * UC02: đổi mật khẩu tài khoản.
   *
   * <p>Kiểm tra mật khẩu cũ, mật khẩu mới khác cũ và tuân thủ quy tắc. Khi đổi thành công, thu
   * hồi toàn bộ refresh token của tài khoản, gửi email cảnh báo bảo mật và ghi audit log.
   *
   * @param accountId ID tài khoản đang đăng nhập
   * @param request thông tin mật khẩu cũ và mật khẩu mới
   */
  void changePassword(Long accountId, ChangePasswordRequest request);

  /**
   * SCR-03 bước 1: yêu cầu gửi mã OTP đặt lại mật khẩu qua email.
   *
   * <p>Quy tắc bảo mật: phương thức không bao giờ tiết lộ email có tồn tại hay không. Dù email
   * có tồn tại hay không trong hệ thống, client đều nhận cùng một phản hồi thành công. Nếu tài
   * khoản tồn tại và đang hoạt động (ACTIVE), hệ thống sinh mã OTP lưu vào bảng {@code otp_codes}
   * với mục đích {@code PASSWORD_RESET} và gửi email cho người dùng.
   *
   * @param request thông tin email cần đặt lại mật khẩu
   */
  void forgotPassword(ForgotPasswordRequest request);

  /**
   * SCR-03 bước 2: xác thực mã OTP đặt lại mật khẩu.
   *
   * <p>Kiểm tra mã OTP 6 số theo mục đích {@code PASSWORD_RESET}. Nếu hợp lệ, đánh dấu mã OTP đã
   * sử dụng (consumed) và cấp token đặt lại mật khẩu (reset token) ngắn hạn (15 phút) cho bước 3.
   *
   * @param request thông tin email và mã OTP
   * @return token đặt lại mật khẩu
   */
  PasswordResetTokenResponse verifyPasswordResetOtp(VerifyPasswordResetOtpRequest request);

  /**
   * SCR-03 bước 3: đặt mật khẩu mới bằng token xác thực nhận được từ bước 2.
   *
   * <p>Xác thực reset token, kiểm tra mật khẩu mới khác mật khẩu cũ, lưu mật khẩu mới đã băm
   * BCrypt, thu hồi toàn bộ refresh token cũ của tài khoản, phát sự kiện gửi email cảnh báo bảo
   * mật và ghi audit log.
   *
   * @param request thông tin token xác thực và mật khẩu mới
   */
  void resetPassword(ResetPasswordRequest request);

  /**
   * UC06 / FND-03: xoá hàng loạt tài khoản {@code PENDING_VERIFICATION} được tạo trước {@code
   * deadline} (mặc định = {@code now() − 24h}).
   *
   * <ul>
   *   <li>Idempotent: chạy lại không lỗi.
   *   <li>Log số bản ghi đã xử lý.
   *   <li>Ghi audit actor System ({@code ACCOUNT_UNVERIFIED_PURGED}).
   * </ul>
   *
   * <p>Được gọi từ {@code AccountPurgeUnverifiedJob}; không dùng ở API.
   */
  void purgeUnverifiedAccounts();

  /**
   * Wave OTP-1 (AUD-09): dọn dẹp các bản ghi {@code otp_codes} và {@code password_reset_tokens}
   * cũ đã hết hạn, đã tiêu thụ hoặc đã vô hiệu hoá. Idempotent.
   */
  int cleanupExpiredOtpsAndResetTokens();

  /**
   * Tạo tài khoản Admin mới (yêu cầu quyền ADMIN, BR-32 ghi audit log).
   *
   * <p>Tài khoản có role ADMIN, trạng thái ACTIVE ngay lập tức.
   */
  UserAccountResponse createAdmin(CreateAdminRequest request);

  /**
   * ACC-09: Tra cứu thông tin chi tiết tài khoản theo ID (Read).
   *
   * @param id ID tài khoản cần tra cứu
   * @param currentAccount tài khoản đang thực hiện request (Admin hoặc chính chủ)
   * @return thông tin chi tiết tài khoản
   */
  UserAccountResponse getAccountById(Long id, AuthenticatedAccount currentAccount);

  /**
   * ACC-09: Tra cứu thông tin chi tiết tài khoản theo Email (Read).
   *
   * @param email Email tài khoản cần tra cứu
   * @param currentAccount tài khoản đang thực hiện request (Admin hoặc chính chủ)
   * @return thông tin chi tiết tài khoản
   */
  UserAccountResponse getAccountByEmail(String email, AuthenticatedAccount currentAccount);

  /**
   * ACC-09: Chỉnh sửa thông tin cá nhân tài khoản (Update).
   * Không cho phép sửa trực tiếp Email, Role, Password.
   *
   * @param id ID tài khoản cần cập nhật
   * @param request thông tin cập nhật hợp lệ
   * @param currentAccount tài khoản đang thực hiện request (Admin hoặc chính chủ)
   * @return thông tin tài khoản sau khi cập nhật
   */
  UserAccountResponse updateAccount(
      Long id, UpdateAccountRequest request, AuthenticatedAccount currentAccount);

  /**
   * ACC-09, SCR-05: tải lên hoặc thay ảnh đại diện của chính mình (JPG/PNG, tối đa 5 MB).
   *
   * @param accountId tài khoản đang đăng nhập
   * @param file ảnh đại diện
   * @return thông tin tài khoản kèm link ảnh mới
   */
  UserAccountResponse updateAvatar(Long accountId, MultipartFile file);

  /** ACC-09: gỡ ảnh đại diện của chính mình. Không lỗi nếu chưa có ảnh. */
  void deleteAvatar(Long accountId);

  /** N-08, BE2-09: tải lên hoặc thay ảnh bìa hồ sơ của chính mình (JPEG/PNG <= 10 MB, xoá EXIF). */
  UserAccountResponse updateCover(Long accountId, MultipartFile file);

  /** N-08, BE2-09: gỡ ảnh bìa hồ sơ của chính mình (idempotent). */
  void deleteCover(Long accountId);

  /**
   * ACC-09: Vô hiệu hoá tài khoản / xóa mềm (Soft Delete).
   * Chuyển trạng thái sang INACTIVE, đặt thời điểm deletedAt, đăng xuất và thu hồi mọi session/token.
   *
   * @param id ID tài khoản cần vô hiệu hoá
   * @param currentAccount tài khoản đang thực hiện request (chỉ Admin)
   */
  void deactivateAccount(Long id, AuthenticatedAccount currentAccount);
}

