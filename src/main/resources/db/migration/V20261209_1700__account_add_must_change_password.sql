-- TC009: Đánh dấu tài khoản (ví dụ FILM_LAB_OWNER được cấp mật khẩu tạm khi Admin duyệt đơn Lab)
-- bắt buộc phải đổi mật khẩu ở lần đăng nhập đầu tiên.
ALTER TABLE user_accounts
    ADD COLUMN must_change_password boolean NOT NULL DEFAULT false;
