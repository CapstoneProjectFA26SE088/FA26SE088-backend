-- N-08, BE2-09: ảnh bìa (cover image) trên trang cá nhân người dùng.
ALTER TABLE user_accounts
    ADD COLUMN cover_blob_key varchar(500);
