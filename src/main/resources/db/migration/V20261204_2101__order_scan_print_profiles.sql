-- M-10 (phần F-26, B1-09): hồ sơ scan và in (UC77, BR-71).
-- Photographer xác nhận profile trước khi tạo đơn; profile được CHÉP vào từng cuộn (scan)
-- và từng dòng in (print), nên lab đổi profile mặc định sau đó không đổi đơn đang mở.
-- Profile không đổi giá (BR-63); AI chỉ là gợi ý (BR-67).
-- Phần negative_conversions của M-10 thuộc F-27, không nằm ở đây.

ALTER TABLE film_rolls ADD COLUMN scan_profile jsonb;
ALTER TABLE film_rolls ADD COLUMN scan_profile_source varchar(20);
ALTER TABLE film_rolls ADD CONSTRAINT ck_film_rolls_scan_profile_source
    CHECK (scan_profile_source IN ('AI', 'LAB_DEFAULT', 'NEUTRAL', 'MANUAL'));
ALTER TABLE film_rolls ADD CONSTRAINT ck_film_rolls_scan_profile_pair
    CHECK ((scan_profile IS NULL) = (scan_profile_source IS NULL));

ALTER TABLE order_print_lines ADD COLUMN print_profile jsonb;
ALTER TABLE order_print_lines ADD COLUMN print_profile_source varchar(20);
ALTER TABLE order_print_lines ADD CONSTRAINT ck_order_print_lines_print_profile_source
    CHECK (print_profile_source IN ('AI', 'LAB_DEFAULT', 'NEUTRAL', 'MANUAL'));
ALTER TABLE order_print_lines ADD CONSTRAINT ck_order_print_lines_print_profile_pair
    CHECK ((print_profile IS NULL) = (print_profile_source IS NULL));

ALTER TABLE film_labs ADD COLUMN default_scan_print_profile jsonb;

COMMENT ON COLUMN film_rolls.scan_profile IS
    'BR-71: giá trị scan Photographer đã xác nhận, chép lúc tạo đơn: {temperature, tint, saturation, contrast (-100..100), density (-2.0..2.0 EV, bước 0.1)}. NULL = không dùng profile.';
COMMENT ON COLUMN film_rolls.scan_profile_source IS
    'BR-71: nguồn profile: AI (đề xuất AI, kể cả khi đã chỉnh slider), LAB_DEFAULT, NEUTRAL, MANUAL. NULL khi và chỉ khi scan_profile NULL.';
COMMENT ON COLUMN order_print_lines.print_profile IS
    'BR-71: giá trị in Photographer đã xác nhận, chép lúc tạo đơn: {brightness (-100..100), cyan, magenta, yellow (-50..50), paperSurface (GLOSS|LUSTRE|MATTE)}. NULL = không dùng profile.';
COMMENT ON COLUMN order_print_lines.print_profile_source IS
    'BR-71: nguồn profile in, cùng tập giá trị với film_rolls.scan_profile_source. NULL khi và chỉ khi print_profile NULL.';
COMMENT ON COLUMN film_labs.default_scan_print_profile IS
    'BR-71: profile scan + in mặc định của lab ({scan, print}), dùng khi AI không khả dụng (MSG42). NULL = lab chưa đặt, dùng profile trung tính.';
