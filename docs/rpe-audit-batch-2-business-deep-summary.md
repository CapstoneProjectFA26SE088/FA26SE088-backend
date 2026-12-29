# Báo Cáo Kiểm Toán Chuyên Sâu Batch 2 (Thuật Toán V4 & Nghiệp Vụ Định Giá Tham Khảo) — `filmlink_staging`

- **Hệ thống:** `FA26SE088-backend` (Java 21, Spring Boot 4.1.1, Hibernate 7.4.5.Final, PostgreSQL 18.6)
- **Máy chủ mục tiêu:** `***.postgres.database.azure.com:5432` | DB: `filmlink` | Schema: `filmlink_staging` | `sslmode=require`
- **Chế độ quét:** **100% READ-ONLY** (`Connection.setReadOnly(true)` + `SET SESSION CHARACTERISTICS AS TRANSACTION READ ONLY`, xác nhận `SHOW transaction_read_only = on`)
- **Thời điểm quét trực tiếp (`SELECT NOW()`):** `2026-12-30 00:50:29+07`
- **Bằng chứng không ghi dữ liệu (`BEFORE == AFTER`):** **0 dòng bị ghi/sửa/xóa** trên toàn bộ 10 bảng được kiểm tra (xem **Mục K**).

---

## Mục 0 — Bảng Từ Điển 21 Tham Số `RPE_*` Đang Chạy Thật trên Server

Truy vấn trực tiếp: `SELECT param_key, param_value, description, updated_at FROM filmlink_staging.system_parameters WHERE param_key LIKE 'RPE_%' ORDER BY param_key ASC;` (`21` dòng).

| # | `param_key` | Giá trị hiện tại | Ký hiệu toán học | Ý nghĩa nghiệp vụ & tác động lên công thức |
|---|---|---|---|---|
| 1 | `RPE_CONF_GAMMA_ASK` | `0.50` | $\gamma_{\text{ASK}}$ | Hệ số phạt nguồn giá rao bán (`ASKING_LISTING`) trong $S_{\text{recency}}$ (Algo 5); giá trị $< 0.833$ đảm bảo nguồn rao bán chưa xác thực không bao giờ đạt ngưỡng `HIGH` ($\ge 0.75$). |
| 2 | `RPE_CONF_HALF_LIFE_DAYS` | `180` | $T_{\text{half}}$ | Chu kỳ bán rã độ mới dữ liệu (ngày) trong công thức suy giảm mũ $e^{-\ln(2)\cdot \Delta d / T_{\text{half}}}$ (Algo 5). |
| 3 | `RPE_CONF_N_TARGET` | `20` | $N_{\text{target}}$ | Số lượng mẫu độc nhất bão hòa cho điểm cỡ mẫu $S_{\text{sample}} = \min(1, n_{\text{unique}} / N_{\text{target}})$ (Algo 5). |
| 4 | `RPE_CONF_TIER_HIGH_MIN` | `0.75` | $\theta_{\text{HIGH}}$ | Ngưỡng tối thiểu của $S_{\text{conf}}$ để đạt hạng `HIGH` (khi $n_{\text{unique}} \ge 3$) (Algo 5/6). |
| 5 | `RPE_CONF_TIER_MEDIUM_MIN` | `0.55` | $\theta_{\text{MEDIUM}}$ | Ngưỡng tối thiểu của $S_{\text{conf}}$ để đạt hạng `MEDIUM`; dưới ngưỡng này hoặc $n_{\text{unique}} < 3$ sẽ xếp `LOW` (Algo 5/6). |
| 6 | `RPE_CONF_WEIGHT_CONDITION` | `0.25` | $w_3$ | Trọng số của điểm chất lượng phân hạng tình trạng $S_{\text{condition}}$ trong $S_{\text{conf}}$ (Algo 5). |
| 7 | `RPE_CONF_WEIGHT_MATCH` | `0.25` | $w_2$ | Trọng số của điểm độ khớp sản phẩm $S_{\text{match}}$ (`1.0 / 0.7 / 0.3 / 0.0`) trong $S_{\text{conf}}$ (Algo 5). |
| 8 | `RPE_CONF_WEIGHT_RECENCY` | `0.15` | $w_4$ | Trọng số của điểm độ mới & độ tin cậy nguồn $S_{\text{recency}}$ trong $S_{\text{conf}}$ (Algo 5). |
| 9 | `RPE_CONF_WEIGHT_SAMPLE` | `0.35` | $w_1$ | Trọng số của điểm cỡ mẫu $S_{\text{sample}}$ trong $S_{\text{conf}}$; chuẩn hóa động $nw_k = w_k / \sum w_i$ (Algo 5). |
| 10 | `RPE_DEDUP_SPAM_RATIO_THRESHOLD` | `0.50` | $\tau_{\text{dup}}$ | Ngưỡng tỷ lệ trùng lặp `duplicate_ratio > 0.50` để bật cờ cảnh báo cụm spam `PR-08` (Algo 2/6). |
| 11 | `RPE_DEDUP_WINDOW_DAYS` | `30` | $W_{\text{dedup}}$ | Cửa sổ trượt (ngày) khử tin đăng trùng cùng `(brand, normalized_model, district, observed_price_vnd)` cho `ASKING_LISTING` (Algo 2). |
| 12 | `RPE_DISPERSION_HIGH_THRESHOLD` | `0.50` | $\tau_D$ | Ngưỡng tỷ lệ phân tán $D = \text{IQR}/Q_2 > 0.50$ kích hoạt cờ biến động mạnh `PR-06` (Algo 3/6). |
| 13 | `RPE_GRADE_FACTOR_A` | `1.00` | $\text{Factor}(A)$ | Hệ số chuẩn hóa ngoại hình hạng `A` (Like new / sưu tầm) trong Algo 4. |
| 14 | `RPE_GRADE_FACTOR_B` | `0.85` | $\text{Factor}(B)$ | Hệ số chuẩn hóa ngoại hình hạng `B` (và là hệ số mặc định khi mẫu thiếu `condition_grade`) trong Algo 4. |
| 15 | `RPE_GRADE_FACTOR_C` | `0.70` | $\text{Factor}(C)$ | Hệ số chuẩn hóa ngoại hình hạng `C` (có dấu hiệu sử dụng rõ) trong Algo 4. |
| 16 | `RPE_GRADE_FACTOR_D` | `0.50` | $\text{Factor}(D)$ | Hệ số chuẩn hóa ngoại hình hạng `D` (xuống cấp nặng / xác máy) trong Algo 4. |
| 17 | `RPE_OPTICAL_CLA_OFFSET_VND` | `400000` | $\Delta_{\text{opt}}$ | Chi phí vệ sinh/lau mốc quang học CLA cố định (`400,000 VND`), **luôn áp dụng SAU bước nhân tỷ lệ** (Algo 4). |
| 18 | `RPE_QUANTILE_METHOD` | `LINEAR_INTERPOLATION` | Phương pháp $Q_p$ | Phương pháp tính tứ phân vị (`LINEAR_INTERPOLATION` hoặc `NEAREST_RANK`) trong Algo 3. |
| 19 | `RPE_STALE_OBSERVATION_DAYS` | `180` | $T_{\text{stale}}$ | Ngưỡng tuổi trung vị (ngày) của tập mẫu; vượt quá ngưỡng này kích hoạt cờ dữ liệu cũ `PR-09` (Algo 6). |
| 20 | `RPE_TUKEY_K_EXTREME` | `3.00` | $k_{\text{ext}}$ | Hệ số hàng rào Tukey cực đoan $[Q_1 - 3\cdot\text{IQR},\; Q_3 + 3\cdot\text{IQR}]$ kích hoạt `PR-02` và tạo hàng đợi duyệt Admin (Algo 3/6). |
| 21 | `RPE_TUKEY_K_SOFT` | `1.50` | $k_{\text{soft}}$ | Hệ số hàng rào Tukey mềm $[Q_1 - 1.5\cdot\text{IQR},\; Q_3 + 1.5\cdot\text{IQR}]$ kích hoạt cảnh báo nhẹ `PR-01` (Algo 3/6). |

---

## Mục 0.5 — Câu SQL Thêm Dữ Liệu Gap 1–4 & Sổ Cái Toàn Bộ ID Batch 2

### 1. Toàn bộ câu SQL `INSERT` nguyên văn đã thực thi cho Gap 1–4

```sql
-- Gap 1 & Gap 2: 20 mẫu Nikon FM2 thiếu grade (ASKING_LISTING / NEEDS_REVIEW) -> id #69..#88
INSERT INTO filmlink_staging.market_price_observations (
    price_space, source_type, external_ref, asset_type, brand, raw_model, normalized_model,
    lens_mount, condition_grade, functional_status, has_optical_defect,
    is_combo_bundle, is_noise, eligibility, observed_price_vnd,
    district, observed_at, created_at, updated_at
)
SELECT
    'ASKING_LISTING',
    (SELECT source_type FROM filmlink_staging.market_price_observations WHERE id = 6),
    'AUDIT_RPE_B2_GAP_FM2_' || LPAD(i::text, 2, '0'),
    'CAMERA_BODY', 'NIKON', 'Nikon FM2', 'FM2',
    NULL, NULL, 'WORKING', FALSE, FALSE, FALSE, 'NEEDS_REVIEW',
    2900000 + (i * 100000), 'Quận ' || ((i - 1) % 12 + 1), NOW(), NOW(), NOW()
FROM generate_series(1, 20) AS s(i)
ON CONFLICT DO NOTHING;

-- Gap 3: 2 mẫu LENS sạch để kiểm thử Algo 4 chiều ngược (MINOR_ISSUE + CLA & sàn 0 VND) -> id #89..#90
INSERT INTO filmlink_staging.market_price_observations (
    price_space, source_type, external_ref, asset_type, brand, raw_model, normalized_model,
    lens_mount, condition_grade, functional_status, has_optical_defect,
    is_combo_bundle, is_noise, eligibility, observed_price_vnd,
    district, observed_at, created_at, updated_at
)
VALUES
    ('ASKING_LISTING', (SELECT source_type FROM filmlink_staging.market_price_observations WHERE id = 6),
     'AUDIT_RPE_B2_GAP_LENS_01', 'LENS', 'PENTAX', 'SMC Takumar 55mm f1.8', 'SMCTAKUMAR55MMF18',
     NULL, 'B', 'WORKING', FALSE, FALSE, FALSE, 'ELIGIBLE', 1000000, 'Quận 1', NOW(), NOW(), NOW()),
    ('ASKING_LISTING', (SELECT source_type FROM filmlink_staging.market_price_observations WHERE id = 6),
     'AUDIT_RPE_B2_GAP_LENS_02', 'LENS', 'HELIOS', 'Helios 44-2 58mm', '44258MM',
     NULL, 'B', 'WORKING', FALSE, FALSE, FALSE, 'ELIGIBLE', 350000, 'Quận 3', NOW(), NOW(), NOW())
ON CONFLICT DO NOTHING;

-- Gap 4: 2 mẫu Yashica FX-3 cách nhau 31 ngày (> W_dedup = 30d) cùng giá 900,000 VND -> id #91..#92
INSERT INTO filmlink_staging.market_price_observations (
    price_space, source_type, external_ref, asset_type, brand, raw_model, normalized_model,
    lens_mount, condition_grade, functional_status, has_optical_defect,
    is_combo_bundle, is_noise, eligibility, observed_price_vnd,
    district, observed_at, created_at, updated_at
)
VALUES
    ('ASKING_LISTING', (SELECT source_type FROM filmlink_staging.market_price_observations WHERE id = 6),
     'AUDIT_RPE_B2_GAP_WIN_01', 'CAMERA_BODY', 'YASHICA', 'Yashica FX-3', 'FX3',
     NULL, NULL, 'WORKING', FALSE, FALSE, FALSE, 'NEEDS_REVIEW', 900000, 'Quận 7', NOW(), NOW(), NOW()),
    ('ASKING_LISTING', (SELECT source_type FROM filmlink_staging.market_price_observations WHERE id = 6),
     'AUDIT_RPE_B2_GAP_WIN_02', 'CAMERA_BODY', 'YASHICA', 'Yashica FX-3', 'FX3',
     NULL, NULL, 'WORKING', FALSE, FALSE, FALSE, 'NEEDS_REVIEW', 900000, 'Quận 7', NOW() - INTERVAL '31 days', NOW(), NOW())
ON CONFLICT DO NOTHING;
```

### 2. Sổ cái toàn bộ ID trên `filmlink_staging` (Phân tách Dòng Xóa Được vs. Append-Only)

> **Giải trình đủ 72 dòng `market_price_observations` đang tồn tại trên server:**
> - **Batch 1 (5 dòng thực tế `INTERNAL_SALE`):** `#1..#5` (`consignment_sale_id = 1, 2, 3, 4, 6`).
> - **Batch 2 chính (32 dòng `AUDIT_RPE_B2_*`):** `#6..#37`.
> - **Batch 3 & Batch 4 (11 dòng `INTERNAL_SALE`):** `#38..#47` (`AUDIT_RPE_B3_SOLD_01..10`) và `#68` (`consignment_sale_id = 9`, đã chuyển `EXCLUDED` theo `BR-56`).
> - **Batch 2 Gaps 1–4 (24 dòng `AUDIT_RPE_B2_GAP_*`):** `#69..#92`.
> - **Tổng cộng:** `5 + 32 + 11 + 24 = 72` dòng (khớp tuyệt đối với `COUNT(*) = 72`).

| Bảng PostgreSQL | Tính chất Trigger | ID thuộc Batch 2 (2A–2G) | ID thuộc Batch 2 Gaps (2H–2K) | Ghi chú |
|---|---|---|---|---|
| `market_price_observations` | **Xóa được (Mutable)** | `#6..#37` (`32` dòng) | `#69..#92` (`24` dòng) | Tổng `56` dòng có `external_ref LIKE 'AUDIT_RPE_B2%'` |
| `consignment_bookings` | **Xóa được (Mutable)** | `#15..#21` (`7` lịch hẹn) | `#23..#26` (`4` lịch hẹn) | Tái sử dụng Seller `#1`, Lab `#1` (owner `#6`) |
| `consignment_items` | **Xóa được (Mutable)** | `#15..#21` (`2A..2G`) | `#23..#26` (`2H..2K`) | Item `#15` đã được chấp nhận offer `#15` (`READY_TO_LIST`) |
| `condition_reports` & `checks` | **Xóa được trước khi publish** | `#11..#17` (`39` check rows) | `#19..#22` (`24` check rows) | Không item nào trong Batch 2 bị publish nên chưa bị khóa bởi `trg_condition_reports_lock_after_publish` |
| `price_exception_reviews` | **Xóa được (Mutable)** | `#1` (`PR-02`), `#2` (`PR-08` `FLAGGED`), `#3` (`PR-08` `PENDING`) | `#4` (`PR-02` `PENDING`) | Tham chiếu `reference_price_snapshots` & `price_offers` |
| `reference_price_snapshots` | **APPEND-ONLY BẤT BIẾN** (`trg_append_only`) | `#1..#9` (`9` snapshots) | `#12..#15` (`4` snapshots) | **KHÔNG thể `DELETE` thông thường** (`#10, #11` thuộc Batch 3) |
| `price_offers` | **BẤT BIẾN** (`trg_price_offers_immutable`) | `#11..#15` (trên Item `#15`) | `#20..#22` (trên Item `#23`) | **KHÔNG thể `DELETE`** (`#16..#19` thuộc Batch 3) |
| `audit_logs` | **READ-ONLY BẤT BIẾN** (`trg_audit_logs_read_only`) | `#720..#751`, `#772` | `#803..#805` (+ booking/report logs) | **KHÔNG thể `UPDATE`/`DELETE`** |

### 3. Block SQL Dọn Dẹp Tham Khảo (`PROPOSED — NOT EXECUTED`)

```sql
-- ============================================================================
-- PROPOSED CLEANUP SCRIPT — NOT EXECUTED
-- Chỉ dọn được các bảng mutable; các dòng append-only ở reference_price_snapshots,
-- price_offers và audit_logs được bảo vệ bởi PostgreSQL trigger nên KHÔNG xóa được.
-- ============================================================================
-- 1. Xóa toàn bộ 56 quan sát ngoại lai gắn thẻ AUDIT_RPE_B2* (không có FK từ snapshot):
-- DELETE FROM filmlink_staging.market_price_observations
-- WHERE external_ref LIKE 'AUDIT_RPE_B2%';
--
-- 2. Các bảng price_exception_reviews (#1..#4) có thể xóa nếu muốn dọn hàng đợi Admin,
--    nhưng consignment_items (#15..#21, #23..#26) ĐANG bị tham chiếu bởi
--    reference_price_snapshots (#1..#9, #12..#15) và price_offers (#11..#15, #20..#22)
--    nên KHÔNG thể xóa booking/item nếu không tắt trigger append-only (bị cấm theo chính sách).
```

---

## Phần A — Bulk Import Hygiene, Idempotency & Admin CRUD (`#6..#11`, `audit_logs #720..#723`)

### 1. Thuộc nghiệp vụ nào
- **Use Cases & Rules:** Quản trị nguồn dữ liệu giá tham khảo ngoại lai (Chợ Tốt), Layer 1 Data Hygiene (Algo 1), chống nhập trùng theo khóa tự nhiên `(source_type, external_ref)` (`uq_mpo_source_external_ref`), và kiểm toán thao tác chuyển trạng thái `eligibility` của Admin (`ADMIN #2`).
- **Bài toán thực tế:** Dữ liệu cào từ sàn rao vặt Việt Nam lẫn nhiều tin combo (`kèm lens`), sai ngàm cho máy compact ống kính cố định (`Konica C35 EF` gắn nhầm `lens_mount = EF`), viết tên model không đồng nhất (`F-601 body` vs `F601`), và tin nhiễu ngoài ngành (`Micro BOYA quay film`). Hệ thống phải tự động làm sạch ngay khi import.

### 2. Chạy thuật toán / luồng code nào
- **Layer 1 (Algo 1):** `MarketObservationServiceImpl.bulkImport(...)` gọi `AssetIdentityNormalizerImpl.normalize(brand, rawModel, lensMount, explicitComboFlag)`:
  - `isNoise(combined)`: khớp từ khóa phủ định (`boya`, `micro`, `máy quay`, ...) → ép `is_noise = true` và `eligibility = EXCLUDED`.
  - `isFixedLensWhitelisted(brand, rawModel)`: khớp `KONICAC35EF` / `C35EF` → ép `sanitizedLensMount = null`, `is_combo_bundle = false`.
  - `isComboBundle(combined, whitelisted)`: phát hiện từ khóa `kèm`, `+ lens`, `&` → đánh dấu `is_combo_bundle = true`.
  - `normalizeModelName(brand, rawModel)`: loại bỏ cụm nhiễu (`body`, `máy ảnh film`, ...), cắt tiền tố hãng ở đầu chuỗi, xóa ký tự không phải chữ-số và viết hoa (`[^A-Z0-9]+`).
- **Admin Override:** `MarketObservationServiceImpl.updateEligibility(id, newEligibility, reason, admin)` cập nhật `eligibility` và ghi `audit_logs` dạng JSON `before_data` / `after_data`.

### 3. Dữ liệu đầu vào thực tế (từ server) & Câu SQL liên quan
```sql
SELECT id, external_ref, brand, raw_model, normalized_model, lens_mount,
       is_combo_bundle, is_noise, eligibility, observed_price_vnd, district, seller_hash
FROM filmlink_staging.market_price_observations
WHERE id BETWEEN 6 AND 11 ORDER BY id ASC;
```

| `id` | `external_ref` | `brand` | `raw_model` | `normalized_model` | `lens_mount` | `is_combo_bundle` | `is_noise` | `eligibility` | Giá (`VND`) |
|---|---|---|---|---|---|---|---|---|---|
| `#6` | `AUDIT_RPE_B2_SRT_01` | `MINOLTA` | `Minolta SRT101` | `SRT101` | `null` | `false` | `false` | `ELIGIBLE` | `1,100,000` |
| `#7` | `AUDIT_RPE_B2_SRT_02` | `MINOLTA` | `Minolta SRT 101 body` | `SRT101` | `null` | `false` | `false` | `NEEDS_REVIEW` | `1,200,000` |
| `#8` | `AUDIT_RPE_B2_SRT_03` | `MINOLTA` | `Minolta SRT 101 kèm lens 50mm f1.4` | `SRT101KMLENS50MMF14` | `null` | **`true`** | `false` | `NEEDS_REVIEW` | `1,600,000` |
| `#9` | `AUDIT_RPE_B2_KON_01` | `KONICA` | `Konica C35 EF` *(raw mount `"EF"`)* | `C35EF` | **`null`** | `false` | `false` | `NEEDS_REVIEW` | `300,000` |
| `#10` | `AUDIT_RPE_B2_NIK_01` | `NIKON` | `Nikon F-601 body` | **`F601`** | `null` | `false` | `false` | `NEEDS_REVIEW` | `550,000` |
| `#11` | `AUDIT_RPE_B2_NOISE_01` | `BOYA` | `Micro BOYA quay film` | `MICROBOYAQUAYFILM` | `null` | `false` | **`true`** | **`EXCLUDED`** | `5,000,000` |

### 4. Ánh xạ dữ liệu vào từng tham số & Ý nghĩa

| Tham số / Cơ chế | Nguồn dữ liệu thực tế | Giá trị được gán | Ý nghĩa nghiệp vụ |
|---|---|---|---|
| `NEGATIVE_KEYWORDS` | `#11` `"Micro BOYA quay film"` | `is_noise = true`, `eligibility = EXCLUDED` | Chặn tuyệt đối phụ kiện âm thanh/video làm nhiễu giá máy ảnh phim |
| `FIXED_LENS_WHITELIST_KEYS` | `#9` `"Konica C35 EF"`, raw `lensMount="EF"` | `lens_mount = null`, `is_combo_bundle = false` | Ngăn máy compact ống kính cố định bị hiểu nhầm ngàm Canon EF hoặc combo |
| `COMBO_KEYWORDS` (`"kèm"`) | `#8` `"Minolta SRT 101 kèm lens 50mm f1.4"` | `is_combo_bundle = true` | Tách tin bán kèm ống kính ra khỏi tập định giá body trần |
| `NOISE_PHRASES` (`"body"`) | `#7`, `#10` (`"Nikon F-601 body"`) | `SRT101`, `F601` | Gom các biến thể chính tả về cùng một khóa so khớp `EXACT_MODEL` |
| `uq_mpo_source_external_ref` | Import lần 2 y hệt 6 dòng `#6..#11` | `importedCount = 0`, `skippedDuplicateCount = 6` | Đảm bảo import lặp lại an toàn tuyệt đối (idempotent) |

### 5. Truy vết thế số từng bước & Đầu ra thực tế trên DB
- **Import lần 1 (`audit_logs #720`):** `after_data = {"importedCount": 6, "totalReceived": 6, "adminAccountId": 2, "comboFlaggedCount": 1, "noiseExcludedCount": 1, "skippedDuplicateCount": 0}`.
- **Import lần 2 (`audit_logs #721`):** `after_data = {"importedCount": 0, "totalReceived": 6, "adminAccountId": 2, "comboFlaggedCount": 0, "noiseExcludedCount": 0, "skippedDuplicateCount": 6}`.
- **Admin Override `#10` (`audit_logs #722` → `#723`):**
  - `#722`: `before_data = {"eligibility": "NEEDS_REVIEW"}` → `after_data = {"eligibility": "ELIGIBLE", "adminAccountId": 2, "reason": "[AUDIT_RPE_B2] Override NEEDS_REVIEW -> ELIGIBLE"}`.
  - `#723`: `before_data = {"eligibility": "ELIGIBLE"}` → `after_data = {"eligibility": "NEEDS_REVIEW", "adminAccountId": 2, "reason": "[AUDIT_RPE_B2] Restore ELIGIBLE -> NEEDS_REVIEW"}`.

### 6. Kết luận con số & Đánh giá đúng/sai nghiệp vụ
- **Kết luận:** **ĐÚNG NGHIỆP VỤ (PASS)**.
- **Ý nghĩa kinh doanh:** Bộ lọc Layer 1 làm sạch chính xác 100% cả 4 lỗi dữ liệu thực tế của Chợ Tốt ngay từ cửa vào, tránh ô nhiễm tập mẫu trước khi tính phân vị; cơ chế idempotent và `audit_logs` trước/sau đảm bảo tính truy vết cho quản trị viên.

---

## Phần B — `Minolta SRT 101` (`Item #15`, `Snap #1`), Bảo Mật Chéo Lab & UC47 Rào Trên

### 1. Thuộc nghiệp vụ nào
- **Use Cases & Rules:** `UC46` → `UC47` (thương lượng giá ký gửi), `BR-51` (biên bản kiểm định `ACCEPTED`), `PR-01` (vượt rào mềm trên), `PR-02` (vượt rào cực đoan trên → tạo hàng đợi Admin), `PR-03`, `PR-07`, `PR-10`, bảo mật đa Lab (Lab `#2` không được đọc/dò item/snapshot của Lab `#1` → `404`), chống giả mạo snapshot chéo thiết bị (`400`), và tương thích ngược offer 2-arg cũ (`referenceSnapshotId = null`).
- **Bài toán thực tế:** Định giá body trần `Minolta SRT 101` hạng `A` từ 2 tin rao Chợ Tốt (`1,100k` và `1,200k`) trong khi loại bỏ tin combo `1,600k` (`#8`) để ngăn IQR phình gấp 5 lần (`50k` vs `250k`), sau đó kiểm chứng hành vi không chặn (`block = false`) khi Lab ra giá vượt rào trên.

### 2. Chạy thuật toán / luồng code nào
- **Lớp điều phối:** `ReferencePriceEngineServiceImpl.evaluateForLabItem(15, LAB1_OWNER)` → `ProductMatcherImpl` → `PreIqrDeduplicatorImpl` → `StatisticalValuationCalculatorImpl` → `ConfidenceScoreCalculatorImpl` → `NonBlockingPricingRuleEngineImpl`.
- **Lớp thương lượng:** `ConsignmentListingServiceImpl.createInitialOffer(...)` / `counterOfferByLab(...)` gọi `evaluateOfferAgainstSnapshot(...)`.
- **Công thức chính:**
  - Tuyến tính (Algo 3): $h_p = p(n-1)+1$; $\text{IQR} = Q_3 - Q_1$; $D = \text{IQR}/Q_2$; $U_{\text{soft}} = Q_3 + 1.5\cdot\text{IQR}$; $U_{\text{ext}} = Q_3 + 3.0\cdot\text{IQR}$.
  - Điều chỉnh tình trạng (Algo 4): $P_{\text{adj},i} = \max\!\left(0,\; P_i \cdot \frac{\text{Factor}(c^*)}{\text{Factor}(c_i)} \cdot \frac{I_{\text{func}}(c^*)}{I_{\text{func}}(c_i)} - (\Delta_{\text{opt}}^* - \Delta_{\text{opt},i})\right)$.
  - Độ tin cậy (Algo 5): $S_{\text{conf}} = 0.35 S_{\text{sample}} + 0.25 S_{\text{match}} + 0.25 S_{\text{cond}} + 0.15 S_{\text{recency}}$.

### 3. Dữ liệu đầu vào thực tế (từ server) & Câu SQL liên quan
- **Thiết bị mục tiêu (`consignment_items #15`, `condition_reports #11`):** `CAMERA_BODY`, `brand = Minolta`, `model_name = SRT 101`, `normalized_model = SRT101`, hạng `A`, `6/6` kiểm tra `PASS` (`WORKING`, `has_optical_defect = false`).
- **Tập quan sát liên quan tại thời điểm tính `Snap #1` (`2026-12-29 18:03:49+07`):**

| `obs.id` | `external_ref` | Giá (`VND`) | Grade | `eligibility` | `is_combo_bundle` | Kết quả lọc |
|---|---|---|---|---|---|---|
| `#6` | `AUDIT_RPE_B2_SRT_01` | `1,100,000` | `C` (`0.70`) | `ELIGIBLE` | `false` | **ĐƯỢC CHỌN** (`EXACT_MODEL`, `ASKING_LISTING`) |
| `#7` | `AUDIT_RPE_B2_SRT_02` | `1,200,000` | `null` (mặc định `B = 0.85`) | `NEEDS_REVIEW` | `false` | **ĐƯỢC CHỌN** (cold-start fallback → `PR-10`) |
| `#8` | `AUDIT_RPE_B2_SRT_03` | `1,600,000` | `null` | `NEEDS_REVIEW` | **`true`** | **BỊ LOẠI** (tin combo kèm lens 50mm f1.4) |

### 4. Ánh xạ dữ liệu vào từng tham số & Ý nghĩa

| Tham số / Biến công thức | Nguồn dữ liệu thực tế | Giá trị gán | Ý nghĩa nghiệp vụ |
|---|---|---|---|
| $P_{\text{sorted}}$ | `#6, #7` | `[1,100,000; 1,200,000]` | Tập giá body trần sạch, đã loại combo `#8` |
| $n_{\text{unique}}, N_{\text{target}}$ | Algo 2 & `RPE_CONF_N_TARGET` | `2`, `20` | Cỡ mẫu nhỏ (`< 3`) → bắt buộc gắn `PR-03` và hạng `LOW` |
| $\text{Factor}(c^*), \text{Factor}(c_6), \text{Factor}(c_7)$ | `Report #11` (`A`), `#6` (`C`), `#7` (`null→B`) | `1.00`, `0.70`, `0.85` | Quy đổi giá mẫu hạng thấp lên máy hạng `A` |
| $q_{\text{cond}}(\#6), q_{\text{cond}}(\#7)$ | `ELIGIBLE+Grade`, `Grade=null` | `1.00`, `0.10` | Phản ánh độ tin cậy tình trạng khác nhau giữa 2 mẫu |
| $\gamma_{\text{ASK}}, \Delta d$ | `ASKING_LISTING`, `observed_at = NOW()` | `0.50`, `0` ngày | Áp dụng hệ số phạt nguồn rao bán |

### 5. Truy vết thế số từng bước & Đầu ra thực tế trên DB
- **Algo 3 (`n = 2`, `LINEAR_INTERPOLATION`):**
  - $h_{0.25} = 1.25 \Rightarrow Q_1 = 1{,}100{,}000 + 0.25(100{,}000) = \mathbf{1{,}125{,}000}$
  - $h_{0.50} = 1.50 \Rightarrow Q_2 = \mathbf{1{,}150{,}000}$
  - $h_{0.75} = 1.75 \Rightarrow Q_3 = \mathbf{1{,}175{,}000}$
  - $\text{IQR} = 1{,}175{,}000 - 1{,}125{,}000 = \mathbf{50{,}000}$; $D = 50{,}000 / 1{,}150{,}000 = \mathbf{0.0435}$
  - $L_{\text{soft}} = 1{,}125{,}000 - 75{,}000 = \mathbf{1{,}050{,}000}$; $U_{\text{soft}} = 1{,}175{,}000 + 75{,}000 = \mathbf{1{,}250{,}000}$
  - $L_{\text{ext}} = 1{,}125{,}000 - 150{,}000 = \mathbf{975{,}000}$; $U_{\text{ext}} = 1{,}175{,}000 + 150{,}000 = \mathbf{1{,}325{,}000}$
- **Algo 4:**
  - `#6`: $1{,}100{,}000 \times (1.00 / 0.70) = 1{,}571{,}428.57 \to \mathbf{1{,}571{,}429}$
  - `#7`: $1{,}200{,}000 \times (1.00 / 0.85) = 1{,}411{,}764.71 \to \mathbf{1{,}411{,}765}$
  - Trung vị $P_{\text{adj}}$: $(1{,}411{,}765 + 1{,}571{,}429) / 2 = \mathbf{1{,}491{,}597\text{ VND}}$
- **Algo 5:**
  - $S_{\text{sample}} = 2/20 = 0.1000$; $S_{\text{match}} = 1.0000$; $S_{\text{cond}} = (1.00 + 0.10)/2 = 0.5500$; $S_{\text{recency}} = 1.0 \times 0.50 = 0.5000$
  - $S_{\text{conf}} = 0.35(0.10) + 0.25(1.00) + 0.25(0.55) + 0.15(0.50) = 0.035 + 0.250 + 0.1375 + 0.075 = \mathbf{0.4975}$ → **`LOW`**
- **Đầu ra thực tế lưu trên PostgreSQL:**
  - `reference_price_snapshots #1`: `q1=1125000, q2=1150000, q3=1175000, iqr=50000, dispersion_ratio=0.0435, lower_soft=1050000, upper_soft=1250000, lower_ext=975000, upper_ext=1325000, suggested_price_vnd=1491597, confidence_score=0.4975, confidence_tier=LOW, rule_tags=["PR-03","PR-07","PR-10"]` *(đã sửa Defect #2: không gắn giả `PR-01/PR-02` trên snapshot trần)*.
  - `price_offers #11` (R1 Lab `1,300,000 VND`, nằm trong `(1,250k, 1,325k]`): `reference_snapshot_id=1`, `evaluated_rule_tags=["PR-01","PR-03","PR-07","PR-10"]`, `exception_reason=null` → **0** dòng trong `price_exception_reviews`.
  - `price_offers #13` (R2 Lab `1,500,000 VND > 1,325k`): `reference_snapshot_id=1`, `evaluated_rule_tags=["PR-01","PR-02","PR-03","PR-07","PR-10"]`, `exception_reason="[AUDIT_RPE_B2] Full box collector unit"` → tạo **`price_exception_reviews #1`** (`trigger_rule_code=PR-02`, `status=PENDING`, `price_offer_id=13`).
  - `price_offers #15` (R3 Lab `1,150,000 VND`, legacy 2-arg `reference_snapshot_id=null`): lưu thành công (`evaluated_rule_tags=null`), được Seller `#1` chấp nhận (`status=ACCEPTED`, `agreed_price_vnd=1150000`, `audit_logs #772`).
  - **Bảo mật (từ log thực thi Batch 2):** Lab `#2` (owner `#8`) gọi Item `#15` hoặc `Snap #1` bị từ chối **`404 NOT_FOUND`** (không lộ ID); nộp `Snap #1` cho Item `#17` bị từ chối **`400 VALIDATION_ERROR`**.

### 6. Kết luận con số & Đánh giá đúng/sai nghiệp vụ
- **Kết luận:** **ĐÃ VÁ & ĐẠT CHUẨN** *(phát hiện và vá Defect #2: `evaluateForItem()` không còn truyền `suggested_price_vnd` làm `candidatePriceVnd` nên snapshot trần không gắn nhầm `PR-01`/`PR-02`)*.
- **Ý nghĩa kinh doanh:** Khớp tuyệt đối từng đồng với chuẩn V4; bảo vệ quyền riêng tư giữa các Lab và chống lách cảnh báo `PR-02` bằng snapshot của thiết bị khác trong khi vẫn giữ tương thích ngược cho luồng offer cũ.

---

## Phần C — `Olympus OM-1` (`Item #16`) & Thứ Tự CLA `400k`: Trước Vá (`Snap #2`) vs. Sau Vá (`Snap #9`)

### 1. Thuộc nghiệp vụ nào
- **Use Cases & Rules:** Algo 4 (thứ tự đại số bắt buộc: **Scale tỷ lệ hạng TRƯỚC, cộng/trừ chi phí CLA quang học `400,000 VND` SAU**) và Layer 2 Product Matching (ưu tiên theo tầng `EXACT_MODEL → COMPARABLE_VARIANT → FALLBACK_CATEGORY` trước khi xét không gian giá `SOLD → ASKING`).
- **Bài toán thực tế:** Định giá `Olympus OM-1` hạng `A`, quang học sạch (`Item #16`, `Report #12`) dựa trên 1 tin rao `Olympus OM-1` hạng `C`, có lỗi quang học (`#12`, `700,000 VND`). Nếu cộng CLA trước rồi mới nhân tỷ lệ hạng sẽ thổi phồng giá sai lên `1,571,429 VND` thay vì `1,400,000 VND`.

### 2. Chạy thuật toán / luồng code nào
- **Lớp Matching:** `ProductMatcherImpl.match(...)` (đã tái cấu trúc **Tier-First** khi vá Defect #1).
- **Lớp Algo 4:** `StatisticalValuationCalculatorImpl.calculate(...)`:
  $$P_{\text{scaled}} = P_i \times \frac{\text{Factor}(c^*)}{\text{Factor}(c_i)} \times \frac{I_{\text{func}}(c^*)}{I_{\text{func}}(c_i)}, \qquad P_{\text{adj}} = \max\!\big(0,\; P_{\text{scaled}} - (\Delta_{\text{opt}}^* - \Delta_{\text{opt},i})\big)$$

### 3. Dữ liệu đầu vào thực tế (từ server) & Câu SQL liên quan
```sql
SELECT id, external_ref, price_space, brand, normalized_model, condition_grade,
       functional_status, has_optical_defect, is_combo_bundle, eligibility, observed_price_vnd
FROM filmlink_staging.market_price_observations
WHERE id IN (1, 2, 3, 4, 5, 12) ORDER BY id ASC;
```

| `obs.id` | Không gian giá | Model | Giá (`VND`) | Grade / Quang học | Trạng thái ở `Snap #2` (Trước vá) | Trạng thái ở `Snap #9` (Sau vá) |
|---|---|---|---|---|---|---|
| `#1` | `SOLD_TRANSACTION` | `LEICA / M6CLASSIC072CHROME` | `48,000,000` | `A` / sạch | **Bị chọn nhầm** (`FALLBACK_CATEGORY`) | Bỏ qua (vì đã có `EXACT_MODEL`) |
| `#3` | `SOLD_TRANSACTION` | `CONTAX / T2TITANIUMSILVER` | `24,000,000` | `A` / sạch | **Bị chọn nhầm** (`FALLBACK_CATEGORY`) | Bỏ qua (vì đã có `EXACT_MODEL`) |
| `#2, #4` | `SOLD_TRANSACTION` | Combo Canon AE-1 / Nikon FM2n | `4.5M / 6.8M` | Combo (`true`) | Bị loại (combo) | Bị loại (combo) |
| `#12` | `ASKING_LISTING` | `OLYMPUS / OM1` | **`700,000`** | **`C` / `has_optical_defect=true`** | Bị bỏ qua do lỗi ưu tiên `SOLD` toàn cục | **ĐƯỢC CHỌN** (`EXACT_MODEL`) |

### 4. Ánh xạ dữ liệu vào từng tham số & Ý nghĩa (Sau vá — `Snap #9`)

| Tham số / Biến công thức | Nguồn dữ liệu thực tế | Giá trị gán | Ý nghĩa nghiệp vụ |
|---|---|---|---|
| $P_{12}$ | `#12` (`AUDIT_RPE_B2_OM1_01`) | `700,000 VND` | Giá mẫu hạng `C` đang bị lỗi quang học |
| $\text{Factor}(A) / \text{Factor}(C)$ | `Report #12` (`A`) / `#12` (`C`) | `1.00 / 0.70` | Hệ số quy đổi ngoại hình hạng `C` lên hạng `A` |
| $\Delta_{\text{opt}}^* - \Delta_{\text{opt},12}$ | Mục tiêu sạch (`0`) - Mẫu lỗi (`400,000`) | `-400,000 VND` | Trừ số âm = cộng bù đúng `400,000 VND` tiền CLA cho máy sạch |
| $n_{\text{unique}}$ | `1` mẫu `#12` | `1` | Cohort đơn điểm → `Q1/Q3/IQR/fences = NULL`, `LOW`, `PR-03` |

### 5. Truy vết thế số từng bước & Đầu ra thực tế trên DB
- **Trước vá (`reference_price_snapshots #2`, `2026-12-29 18:03:53+07`):**
  - Do lỗi Defect #1, thuật toán lấy `[24,000,000; 48,000,000]` của Leica M6 & Contax T2 → `price_space_used = SOLD_TRANSACTION`, `match_level = FALLBACK_CATEGORY`, `Q1 = 30,000,000`, `Q2 = 36,000,000`, `Q3 = 42,000,000`, `suggested_price_vnd = 36,000,000 VND` (sai lệch gấp **25.7 lần** giá trị thực của Olympus OM-1!).
- **Sau vá (`reference_price_snapshots #9`, `2026-12-29 18:08:46+07`):**
  - **Bước 1 (Scale TRƯỚC):** $P_{\text{scaled}} = 700{,}000 \times \frac{1.00}{0.70} \times \frac{1.00}{1.00} = \mathbf{1{,}000{,}000\text{ VND}}$
  - **Bước 2 (CLA SAU):** $P_{\text{adj}} = 1{,}000{,}000 - (0 - 400{,}000) = \mathbf{1{,}400{,}000\text{ VND}}$ *(khác hoàn toàn cách làm sai $(700{,}000 + 400{,}000)/0.70 = 1{,}571{,}429$)*
  - **Algo 5:** $S_{\text{sample}} = 1/20 = 0.05$, $S_{\text{match}} = 1.00$, $S_{\text{cond}} = 1.00$ (`ELIGIBLE` + có Grade), $S_{\text{recency}} = 0.50$ $\Rightarrow S_{\text{conf}} = 0.0175 + 0.25 + 0.25 + 0.075 = \mathbf{0.5925}$; nhưng $n_{\text{unique}} = 1 < 3 \Rightarrow$ **`LOW`**.
  - **Dòng PostgreSQL (`#9`):** `price_space_used=ASKING_LISTING, match_level=EXACT_MODEL, unique_sample_count=1, q1=null, q2_median_vnd=700000, q3=null, iqr=null, suggested_price_vnd=1400000, confidence_score=0.5925, confidence_tier=LOW, rule_tags=["PR-03","PR-07"]`.

### 6. Kết luận con số & Đánh giá đúng/sai nghiệp vụ
- **Kết luận:** **ĐÃ VÁ & ĐẠT CHUẨN** *(phát hiện và vá triệt để Defect #1 ở `ProductMatcherImpl`)*.
- **Ý nghĩa kinh doanh:** Tránh thảm họa định giá máy phổ thông `1.4 triệu` thành `36 triệu` chỉ vì tồn tại 2 đơn Leica/Contax đã bán trong danh mục `CAMERA_BODY`, đồng thời chứng minh thứ tự đại số CLA chuẩn V4 trên DB thật.

---

## Phần D — Cụm Spam `PR-08` (`Canon Rebel G`, `Snap #3`) vs. Đăng Lại Thường (`Pentax K1000`, `Snap #4`)

### 1. Thuộc nghiệp vụ nào
- **Use Cases & Rules:** Algo 2 (khử trùng lặp trong cửa sổ trượt $W_{\text{dedup}} = 30$ ngày & tách ngưỡng cảnh báo spam `PR-08`), quản trị hàng đợi ngoại lệ Admin (`PENDING → FLAGGED`, cấm quay ngược `FLAGGED → PENDING`).
- **Bài toán thực tế:** Người bán trên Chợ Tốt thường spam cùng một máy 4 lần trong 10 ngày ở cùng quận/giá (`Canon EOS Rebel G`, `150k`, `Gò Vấp`) làm lệch trọng số cỡ mẫu, trong khi việc đăng lại bình thường (`2/10` tin trên `Pentax K1000`) chỉ cần gộp nhẹ mà **không** được gây báo động giả cho Admin.

### 2. Chạy thuật toán / luồng code nào
- **Lớp Khử trùng:** `PreIqrDeduplicatorImpl.deduplicate(...)`:
  - Khóa gộp: `(UPPER(brand), UPPER(normalized_model), LOWER(district), observed_price_vnd)` trong vòng $\le 30$ ngày; giữ bản ghi `observed_at` mới nhất.
  - $\text{duplicate\_ratio} = 1 - \frac{n_{\text{unique}}}{n_{\text{raw}}}$; bật `PR-08` khi $\text{duplicate\_ratio} > 0.50$ **HOẶC** $\text{maxSameSellerDuplicates} \ge 3$.
- **Quản trị Admin:** `PriceExceptionReviewServiceImpl.reviewException(...)`.

### 3. Dữ liệu đầu vào thực tế (từ server) & Câu SQL liên quan
- **Cụm 1 — `Canon EOS Rebel G` (`Item #17`, `Report #13` Grade `B`):** 4 dòng `#13..#16` cùng `Gò Vấp`, `150,000 VND`, cùng `seller_hash = b2_rebel_spam`, ngày `19/12, 24/12, 27/12, 29/12` (khoảng cách tối đa `10 ngày <= 30d`).
- **Cụm 2 — `Pentax K1000` (`Item #18`, `Report #14` Grade `B`):** 10 dòng `#17..#26` gồm 8 quận/giá khác nhau (`1,500k..2,200k`, `b2_px_s1..s8`, `29/12`) + 2 tin đăng lại (`#25` `1,500k` Quận 1 ngày `26/12` `b2_px_s1`; `#26` `1,600k` Quận 3 ngày `24/12` `b2_px_s2`).

### 4. Ánh xạ dữ liệu vào từng tham số & Ý nghĩa

| Tham số / Biến công thức | Cụm Spam `Canon Rebel G` (`Snap #3`) | Cụm Thường `Pentax K1000` (`Snap #4`) | Ý nghĩa nghiệp vụ |
|---|---|---|---|
| $n_{\text{raw}} \to n_{\text{unique}}$ | `4 -> 1` (chỉ giữ `#16` ngày `29/12`) | `10 -> 8` (loại `#25, #26`) | Không để tin lặp thổi phồng cỡ mẫu $S_{\text{sample}}$ |
| `duplicate_ratio` vs $\tau_{\text{dup}} = 0.50$ | `1 - 1/4 = 0.7500` (`> 0.50`) | `1 - 8/10 = 0.2000` (`<= 0.50`) | Tách bạch spam nặng với repost thông thường |
| `maxSameSellerDuplicates` vs `3` | `3` (`b2_rebel_spam` trùng 3 lần) | `1` (`b2_px_s1` và `b2_px_s2` mỗi người 1) | Ngăn một seller spam lách tỷ lệ trên tập lớn |
| `flagPr08Spam` / Review tạo mới | **`true`** → tạo `Review #2 (PR-08)` | **`false`** → **0** review | Giảm nhiễu hàng đợi kiểm duyệt cho Admin |

### 5. Truy vết thế số từng bước & Đầu ra thực tế trên DB
- **`Snap #3` (`Canon Rebel G`, `n = 1`):**
  - `Q2 = 150,000`, `Q1/Q3/IQR/fences/D = NULL`, `suggested_price_vnd = 150,000` (Grade mục tiêu `B = 0.85` / mẫu `null→B = 0.85`).
  - $S_{\text{conf}} = 0.35(1/20) + 0.25(1.0) + 0.25(0.10) + 0.15(0.50) = 0.0175 + 0.2500 + 0.0250 + 0.0750 = \mathbf{0.3675}$ (**`LOW`**).
  - **PostgreSQL (`Snap #3`):** `raw=4, unique=1, duplicate_ratio=0.7500, q2=150000, suggested=150000, confidence_score=0.3675, rule_tags=["PR-03","PR-07","PR-08","PR-10"]`.
  - **Admin Governance (`price_exception_reviews #2` & `audit_logs #751`):** `status = FLAGGED`, `reviewed_by_account_id = 2`, `reviewed_at = 2026-12-29 18:03:55.53+07`, `admin_notes = "[AUDIT_RPE_B2] Confirmed 4-row Go Vap spam cluster (dup=0.7500)"`. Thử chuyển ngược `FLAGGED → PENDING` bị từ chối `4xx`.
- **`Snap #4` (`Pentax K1000`, `n = 8`, `[1,500k; 1,600k; 1,700k; 1,800k; 1,900k; 2,000k; 2,100k; 2,200k]`):**
  - $h_{0.25} = 2.75 \Rightarrow Q_1 = \mathbf{1{,}675{,}000}$; $h_{0.50} = 4.50 \Rightarrow Q_2 = \mathbf{1{,}850{,}000}$; $h_{0.75} = 6.25 \Rightarrow Q_3 = \mathbf{2{,}025{,}000}$.
  - $\text{IQR} = \mathbf{350{,}000}$; $D = 350{,}000 / 1{,}850{,}000 = \mathbf{0.1892}$; $L_{\text{soft}} = 1{,}150{,}000$, $U_{\text{soft}} = 2{,}550{,}000$, $L_{\text{ext}} = 625{,}000$, $U_{\text{ext}} = 3{,}075{,}000$.
  - $S_{\text{conf}} = 0.35(8/20) + 0.25(1.0) + 0.25(0.10) + 0.15(0.50) = 0.1400 + 0.2500 + 0.0250 + 0.0750 = \mathbf{0.4900}$ (**`LOW`** `< 0.55`).
  - **PostgreSQL (`Snap #4`):** `raw=10, unique=8, duplicate_ratio=0.2000, q1=1675000, q2=1850000, q3=2025000, iqr=350000, dispersion_ratio=0.1892, confidence_score=0.4900, rule_tags=["PR-03","PR-07","PR-10"]` (**không `PR-08`**, **0** review).

### 6. Kết luận con số & Đánh giá đúng/sai nghiệp vụ
- **Kết luận:** **ĐÚNG NGHIỆP VỤ (PASS)**.
- **Ý nghĩa kinh doanh:** Cơ chế khử trùng và ngưỡng cảnh báo tách rời hoạt động chính xác: gom đúng tin spam, đẩy đúng vụ nghiêm trọng vào hàng đợi Admin, và không làm phiền Admin với các tin đăng lại bình thường.

---

## Phần E — `Rolleiflex 2.8F` `FALLBACK_CATEGORY` (`Snap #5`) — Tương Tác Batch 1 `SOLD`, `PR-04`, `PR-06`, `PR-08`

### 1. Thuộc nghiệp vụ nào
- **Use Cases & Rules:** Layer 2 fallback xuống toàn danh mục `CAMERA_BODY` (`FALLBACK_CATEGORY`, `PR-05`) khi model hoàn toàn chưa có dữ liệu (`Rolleiflex 2.8F`), rào chắn `PR-04` (không ngoại suy ngược mẫu `PARTS_OR_REPAIR` lên máy `WORKING`), cờ phân tán cao `PR-06` ($D > 0.50$), hiệu ứng lan truyền `PR-08` từ `same-seller >= 3`, và cách tính `medianAge` (`PR-09`).
- **Bài toán thực tế:** Khi định giá một model hiếm chưa từng xuất hiện trên hệ thống, engine phải gom toàn bộ `CAMERA_BODY` cùng loại, bỏ qua các máy hỏng xác khi tính giá gợi ý cho máy hoạt động tốt, và cảnh báo đầy đủ mọi rủi ro độ lệch.

### 2. Chạy thuật toán / luồng code nào
- `ProductMatcherImpl.match(...)` kiểm tra `EXACT_MODEL` (0 mẫu) → `COMPARABLE_VARIANT` hãng `ROLLEIFLEX` (0 mẫu) → `FALLBACK_CATEGORY` (`CAMERA_BODY`):
  - `SOLD_TRANSACTION` không combo có `2` dòng Batch 1 (`#1` Leica M6, `#3` Contax T2) `< 3` mẫu tối thiểu cho `SOLD` fallback, nên engine chuyển sang `ASKING_LISTING` (`30` dòng `CAMERA_BODY` hợp lệ tại thời điểm Batch 2).
- `PreIqrDeduplicatorImpl` → `StatisticalValuationCalculatorImpl` (loại 11 dòng `PARTS_OR_REPAIR` ở Algo 4, bật `PR-04`) → `ConfidenceScoreCalculatorImpl` → `NonBlockingPricingRuleEngineImpl`.

### 3. Dữ liệu đầu vào thực tế (từ server) & Câu SQL liên quan
- **Thiết bị mục tiêu (`Item #19`, `Report #15`):** `CAMERA_BODY`, `Rolleiflex 2.8F`, `normalized_model = 28F`, hạng `B`, `6/6 PASS` (`WORKING`, sạch).
- **30 dòng `ASKING_LISTING` `CAMERA_BODY` tại thời điểm `Snap #5` (`2026-12-29 18:03:56+07`):**
  - Được chọn (`30` raw → `25` unique): `#6, #7` (Minolta `2`), `#9` (Konica `1`), `#10` (Nikon `1`), `#12` (Olympus `1`), `#13..#16` (Canon Rebel G `4 → 1`, loại 3 dòng cùng `seller_hash = b2_rebel_spam`), `#17..#26` (Pentax `10 → 8`, loại `#25, #26`), `#27..#37` (Exakta `PARTS_OR_REPAIR` `11`, tuổi `210 ngày`).
  - Bị loại trước Algo 2: `#8` (combo), `#11` (noise `EXCLUDED`), `#1, #3` (`SOLD` `< 3` mẫu), `#2, #4` (`SOLD` combo), `#5` (`LENS`).

### 4. Ánh xạ dữ liệu vào từng tham số & Ý nghĩa

| Tham số / Biến công thức | Nguồn dữ liệu thực tế | Giá trị gán | Ý nghĩa nghiệp vụ |
|---|---|---|---|
| $n_{\text{raw}} \to n_{\text{unique}}$ | `30` mẫu → khử `3` Rebel G + `2` Pentax | `30 -> 25`, `dup = 0.1667` | Dù `dup = 0.1667 <= 0.50`, `b2_rebel_spam` có `3` bản trùng (`>= 3`) vẫn kích `PR-08`! |
| Mẫu `PARTS_OR_REPAIR` (`#27..#37`) | 11 dòng Exakta `200k..1,800k` | Tham gia Algo 3; **BỊ LOẠI khỏi Algo 4** | Rào chắn `PR-04`: tuyệt đối không nhân ngược giá xác máy lên máy `WORKING` |
| `medianAgeDays` | 14 mẫu `0d` + 11 mẫu `210d` (`n = 25`) | Phần tử thứ 13/25 = **`0` ngày** (`<= 180d`) | Không kích `PR-09` vì quá bán tập mẫu là dữ liệu mới |
| $S_{\text{match}}$ | `FALLBACK_CATEGORY` | `0.30` | Phạt nặng độ tin cậy vì đang so sánh khác hãng/khác dòng |

### 5. Truy vết thế số từng bước & Đầu ra thực tế trên DB
- **Algo 3 (`n = 25`):**
  - Mảng 25 giá tăng dần gồm `150k, 200k(×6), 300k, 400k, 500k, 550k, 600k, 700k, 750k, 1,100k, 1,200k, 1,500k, 1,600k, 1,700k, 1,800k(×2), 1,900k, 2,000k, 2,100k, 2,200k`.
  - $h_{0.25} = 0.25(24)+1 = 7 \Rightarrow Q_1 = \mathbf{200{,}000}$; $h_{0.50} = 13 \Rightarrow Q_2 = \mathbf{700{,}000}$; $h_{0.75} = 19 \Rightarrow Q_3 = \mathbf{1{,}700{,}000}$.
  - $\text{IQR} = \mathbf{1{,}500{,}000}$; $D = 1{,}500{,}000 / 700{,}000 = \mathbf{2.1429} > 0.50 \Rightarrow$ **`PR-06`**.
  - $L_{\text{soft}} = \max(0, 200\text{k} - 2{,}250\text{k}) = \mathbf{0}$; $U_{\text{soft}} = 1{,}700\text{k} + 2{,}250\text{k} = \mathbf{3{,}950{,}000}$; $L_{\text{ext}} = \mathbf{0}$; $U_{\text{ext}} = 1{,}700\text{k} + 4{,}500\text{k} = \mathbf{6{,}200{,}000}$.
- **Algo 4 (`14` mẫu `WORKING`, loại `11` mẫu `PARTS_OR_REPAIR`):**
  - 14 giá sau điều chỉnh lên Grade `B` sạch gồm: `150k, 300k, 550k, 1,100k×(0.85/0.70)=1,335,714, 1,200k, 700k×(0.85/0.70)+400k=1,250,000, 1,500k, 1,600k, 1,700k, 1,800k, 1,900k, 2,000k, 2,100k, 2,200k`.
  - Sắp xếp tăng dần, trung vị (`h = 7.5`) là trung bình phần tử thứ 7 (`1,500,000`) và thứ 8 (`1,600,000`) = **`1,550,000 VND`**!
- **Algo 5 & PostgreSQL (`Snap #5`):** `confidence_score = 0.5687` (`MEDIUM`), `rule_tags = ["PR-04","PR-05","PR-06","PR-07","PR-08","PR-10"]`, tự động tạo `price_exception_reviews #3` (`PR-08`, `PENDING`).

### 6. Kết luận con số & Đánh giá đúng/sai nghiệp vụ
- **Kết luận:** **ĐÚNG CÔNG THỨC — LƯU Ý VẬN HÀNH**.
- **Ý nghĩa kinh doanh:** Mọi con số (`Q1/Q2/Q3`, `suggested = 1,550k`, `PR-04/05/06/07/08/10`) đều đúng 100% công thức V4. **Lưu ý vận hành:** Ở tầng `FALLBACK_CATEGORY`, sự hiện diện của 1 cụm spam `same-seller >= 3` từ một model khác (`Canon Rebel G`) có thể lan sang tạo review `PR-08` cho `Rolleiflex 2.8F` — đây là hành vi đúng thiết kế bảo vệ tập mẫu chung, nhưng Admin cần lọc/loại cụm spam gốc sớm để tránh lan truyền.

---

## Phần F — `Exakta Varex` `PARTS_OR_REPAIR` `210d`: `Snap #6 LINEAR` vs. `Snap #7 NEAREST_RANK` & Tích Lũy Đủ 9 Cờ

### 1. Thuộc nghiệp vụ nào
- **Use Cases & Rules:** Algo 3 (so sánh động `LINEAR_INTERPOLATION` vs. `NEAREST_RANK` qua `RPE_QUANTILE_METHOD` và lưu vết `config_snapshot` JSONB), `PR-04` (thiết bị mục tiêu `PARTS_OR_REPAIR`), `PR-09` (dữ liệu cũ `210d > 180d`), và Algo 6 (**tích lũy toàn bộ 9 cờ `PR-01..PR-10` không thoát sớm khi `LOW`, luôn trả `block = false`**).
- **Bài toán thực tế:** Xác máy `Exakta Varex` kẹt màn trập (`Grade D`, `SHUTTER = DEFECTIVE`) chỉ có 11 tin rao cũ cách đây 210 ngày của cùng hãng `EXAKTA` với 1 tin outlier cực đoan `1,800,000 VND`. Khi Lab đề xuất giá `1,800,000 VND`, hệ thống phải báo đủ tất cả cờ rủi ro chứ không được dừng ở `PR-03`.

### 2. Chạy thuật toán / luồng code nào
- `ConditionReportValuationProfileExtractor.extract(...)`: `overallGrade == D` + `SHUTTER == DEFECTIVE` (thuộc `CRITICAL_FUNCTIONAL_CODES`) $\Rightarrow$ `FunctionalStatus.PARTS_OR_REPAIR`.
- `StatisticalValuationCalculatorImpl.computeQuantile(...)`:
  - `LINEAR_INTERPOLATION`: $h = p(n-1)+1$, nội suy tuyến tính.
  - `NEAREST_RANK`: $\text{rank} = \lceil p \cdot n \rceil$, lấy phần tử tại vị trí `rank`.
- `NonBlockingPricingRuleEngineImpl.evaluateOfferRules(...)`: giữ nguyên 7 cờ snapshot (`PR-03, PR-04, PR-05, PR-06, PR-07, PR-09, PR-10`) và nạp thêm `PR-01, PR-02` khi `1,800,000 > U_ext = 1,600,000`.

### 3. Dữ liệu đầu vào thực tế (từ server) & Câu SQL liên quan
- **Thiết bị mục tiêu (`Item #20`, `Report #16`):** `CAMERA_BODY`, `Exakta Varex`, `normalized_model = VAREX`, `Grade D`, `SHUTTER = DEFECTIVE` (`[AUDIT_RPE_B2] Curtain jammed`), 5 hạng mục còn lại `PASS`.
- **11 quan sát `COMPARABLE_VARIANT` (cùng hãng `EXAKTA`, `#27..#37`, `observed_at = 2026-06-02` → `210 ngày`):**
  `[200,000; 200,000; 200,000; 200,000; 200,000; 200,000; 400,000; 500,000; 600,000; 750,000; 1,800,000]` (đều `Grade D`, `PARTS_OR_REPAIR`, `NEEDS_REVIEW`, 11 quận & 11 `seller_hash` khác nhau).

### 4. Ánh xạ dữ liệu vào từng tham số & Ý nghĩa

| Tham số / Biến công thức | `Snap #6` (`LINEAR_INTERPOLATION`) | `Snap #7` (`NEAREST_RANK`) | Ý nghĩa nghiệp vụ |
|---|---|---|---|
| `RPE_QUANTILE_METHOD` | `LINEAR_INTERPOLATION` | `NEAREST_RANK` *(sau đó đã khôi phục)* | Kiểm chứng chuyển đổi thuật toán phân vị động không cần restart |
| $Q_3$ (`n = 11`) | `h = 8.5` → `(500k+600k)/2 = 550,000` | `ceil(8.25) = 9` → `600,000` | `NEAREST_RANK` nới rộng IQR (`400k` vs `350k`) |
| `medianAgeDays` | `210` ngày (`> 180d`) | `210` ngày (`> 180d`) | Kích hoạt cờ dữ liệu cũ `PR-09` và suy giảm mạnh $S_{\text{recency}}$ |
| `S_match` | `0.70` (`COMPARABLE_VARIANT`) | `0.70` (`COMPARABLE_VARIANT`) | Cùng hãng `EXAKTA` khác model → kích `PR-05` |

### 5. Truy vết thế số từng bước & Đầu ra thực tế trên DB
- **So sánh trực tiếp `Snap #6` vs. `Snap #7` trên PostgreSQL:**

| Chỉ số | `Snap #6` (`LINEAR_INTERPOLATION`) | `Snap #7` (`NEAREST_RANK`) |
|---|---|---|
| `Q1 / Q2 / Q3` | `200,000 / 200,000 / 550,000` | `200,000 / 200,000 / 600,000` |
| `IQR / D` | `350,000 / 1.7500` | `400,000 / 2.0000` |
| `L_soft / U_soft` | `0 / 1,075,000` | `0 / 1,200,000` |
| `L_ext / U_ext` | `0 / 1,600,000` | `0 / 1,800,000` |
| `suggested_price_vnd` | `200,000` | `200,000` |
| `confidence_score / tier` | `0.5259 / LOW` | `0.5259 / LOW` |
| `rule_tags` (trên snapshot) | `["PR-03","PR-04","PR-05","PR-06","PR-07","PR-09","PR-10"]` | `["PR-03","PR-04","PR-05","PR-06","PR-07","PR-09","PR-10"]` |

- **Truy vết Algo 5 (`0.5259`):** $S_{\text{sample}} = 11/20 = 0.55$, $S_{\text{match}} = 0.70$, $S_{\text{cond}} = 0.50$ (`NEEDS_REVIEW` có Grade `D`), $S_{\text{recency}} = 2^{-210/180} \times 0.50 = 0.44545 \times 0.50 = 0.22273$ $\Rightarrow S_{\text{conf}} = 0.35(0.55) + 0.25(0.70) + 0.25(0.50) + 0.15(0.22273) = 0.1925 + 0.1750 + 0.1250 + 0.0334 = \mathbf{0.5259}$ (`LOW` `< 0.55`).
- **Tích lũy 9 cờ trên offer `1,800,000 VND` (đối chiếu `Snap #6`):** `1,800,000 > U_ext = 1,600,000` bổ sung `PR-01, PR-02` → tổng **`9` cờ** `["PR-01","PR-02","PR-03","PR-04","PR-05","PR-06","PR-07","PR-09","PR-10"]`, `block = false`, `requiresJustification = true`.
- **Xác nhận khôi phục tham số:** `Q1` hiện tại ghi nhận `RPE_QUANTILE_METHOD = LINEAR_INTERPOLATION` (cập nhật lúc `2026-12-29 18:04:00+07`).

### 6. Kết luận con số & Đánh giá đúng/sai nghiệp vụ
- **Kết luận:** **ĐÚNG NGHIỆP VỤ (PASS)**.
- **Ý nghĩa kinh doanh:** Chứng minh engine không bao giờ nuốt cảnh báo khi `LOW` confidence, phản ánh chính xác cấu hình `NEAREST_RANK` trong `config_snapshot` để truy vết kiểm toán lịch sử, và tự động khôi phục cấu hình gốc.

---

## Phần G — `ACCESSORY` Flash (`Item #21`, `Snap #8`) — Không Phạt Kép Ngoại Hình & `MatchLevel.NONE`

### 1. Thuộc nghiệp vụ nào
- **Use Cases & Rules:** Wave 2 checklist riêng cho `ACCESSORY` (`COSMETIC_CONDITION`, `FUNCTIONALITY`, `COMPATIBILITY_MOUNT`), quy tắc **không phạt kép ngoại hình** (xước vỏ đã tính vào `Factor(Grade)` nên `COSMETIC_CONDITION = DEFECTIVE` không được kéo `FunctionalStatus` xuống `MINOR_ISSUE`), và xử lý gọn tập rỗng `MatchLevel.NONE` (không phát sinh `PR-05`/`PR-07` rác).
- **Bài toán thực tế:** Đèn flash `Sunpak Auto 383` vỏ trầy nhưng hoạt động hoàn hảo, đồng thời bảng `market_price_observations` chưa có bất kỳ quan sát `ACCESSORY` nào. Hệ thống phải trả về snapshot rỗng an toàn, `block = false` để Lab vẫn thương lượng thủ công bình thường.

### 2. Chạy thuật toán / luồng code nào
- `ConditionReportValuationProfileExtractor.deriveFunctionalStatus(...)`: tập `NON_COSMETIC_FUNCTIONAL_CODES` cố ý **loại trừ** `COSMETIC_CONDITION` → kết quả vẫn là `FunctionalStatus.WORKING`.
- `NonBlockingPricingRuleEngineImpl.evaluateSnapshotRules(...)` *(đã vá Defect #3)*:
  - `PR-05` chỉ gắn khi `matchLevel != EXACT_MODEL && matchLevel != NONE`.
  - `PR-07` chỉ gắn khi `askingPriceOnly && uniqueSampleCount > 0`.

### 3. Dữ liệu đầu vào thực tế (từ server) & Câu SQL liên quan
- **Thiết bị mục tiêu (`Item #21`, `Report #17`):** `ACCESSORY`, `Sunpak Auto 383`, `normalized_model = AUTO383`, `Grade B`.
- **Chi tiết kiểm tra (`condition_report_checks` cho `report #17`):**
  - `COSMETIC_CONDITION = DEFECTIVE` (`note = "[AUDIT_RPE_B2] Scuffed casing only"`)
  - `FUNCTIONALITY = PASS`
  - `COMPATIBILITY_MOUNT = PASS`
- **Quan sát `ACCESSORY` trên DB:** `0` dòng (`COUNT(*) WHERE asset_type = 'ACCESSORY' = 0`).

### 4. Ánh xạ dữ liệu vào từng tham số & Ý nghĩa

| Tham số / Biến công thức | Nguồn dữ liệu thực tế | Giá trị gán | Ý nghĩa nghiệp vụ |
|---|---|---|---|
| `overallGrade` / `functionalStatus` | `Report #17` (`B`, chỉ `COSMETIC_CONDITION` lỗi) | `B` / **`WORKING`** | Tránh phạt kép (vừa giảm `0.85` hạng B vừa giảm `0.85` chức năng) |
| `matchLevel` / `uniqueSampleCount` | `0` quan sát `ACCESSORY` | `NONE` / `0` | Phản ánh trung thực trạng thái cold-start hoàn toàn |
| `rule_tags` | `n = 0`, `S_conf = 0.0000` | `["PR-03"]` | Chỉ báo thiếu dữ liệu, không báo sai `PR-05`/`PR-07` |

### 5. Truy vết thế số từng bước & Đầu ra thực tế trên DB
- **PostgreSQL (`reference_price_snapshots #8`):**
  `consignment_item_id=21, condition_report_id=17, price_space_used=ASKING_LISTING, match_level=NONE, raw_sample_count=0, unique_sample_count=0, duplicate_ratio=0.0000, q1=null, q2=null, q3=null, iqr=null, lower_soft=null, upper_soft=null, lower_ext=null, upper_ext=null, dispersion_ratio=null, suggested_price_vnd=null, confidence_score=0.0000, confidence_tier=LOW, rule_tags=["PR-03"]`.

### 6. Kết luận con số & Đánh giá đúng/sai nghiệp vụ
- **Kết luận:** **ĐÃ VÁ & ĐẠT CHUẨN** *(phát hiện và vá Defect #3: chặn gắn `PR-05`/`PR-07` giả khi `MatchLevel.NONE` / `n = 0`)*.
- **Ý nghĩa kinh doanh:** Trải nghiệm Lab sạch sẽ, minh bạch khi gặp phụ kiện chưa có lịch sử giá, không bao giờ gây lỗi `500` hay chặn quy trình ký gửi.

---

## Phần H — Gap 1 & Gap 2: `Nikon FM2` (`Item #23`, `Snap #12`) — Trần `0.7000 MEDIUM` & Chống Ép Giá Rào Dưới

### 1. Thuộc nghiệp vụ nào
- **Use Cases & Rules:** Algo 5 Sanity Test #2 (bảo chứng toán học: **20 mẫu rao bán thiếu phân hạng không bao giờ đạt `HIGH`**, bị chặn trần cứng tại `0.7000 MEDIUM < 0.75 HIGH`), và UC47 bảo vệ người bán chống ép giá (anti-lowball) ở **rào dưới Tukey** (`PR-01` khi $L_{\text{ext}} \le P < L_{\text{soft}}$, `PR-02` + hàng đợi Admin khi $P < L_{\text{ext}}$).
- **Bài toán thực tế:** Ngăn hệ thống tin tưởng thái quá (`HIGH`) vào nguồn rao bán Chợ Tốt dù số lượng tin rất lớn (`n = 20`), đồng thời giám sát trường hợp Lab cố tình đề xuất giá quá thấp gây thiệt hại cho người bán.

### 2. Chạy thuật toán / luồng code nào
- `ReferencePriceEngineServiceImpl.evaluateForLabItem(23, LAB1_OWNER)` → `ConfidenceScoreCalculatorImpl` → `NonBlockingPricingRuleEngineImpl.evaluateFenceTags(...)`:
  - `priceVnd < lowerSoft` $\Rightarrow$ `PR-01`; `priceVnd < lowerExtreme` $\Rightarrow$ `PR-02` + tạo `price_exception_reviews (PENDING)`.
- `ConsignmentListingServiceImpl.createInitialOffer(...)` (R1) → `counterOfferBySeller(...)` → `counterOfferByLab(...)` (R2).

### 3. Dữ liệu đầu vào thực tế (từ server) & Câu SQL liên quan
- **Thiết bị mục tiêu (`Item #23`, `Report #19`):** `CAMERA_BODY`, `[AUDIT_RPE_B2_GAP] Nikon FM2`, `brand = NIKON`, `model_name = Nikon FM2`, `normalized_model = FM2`, hạng `B`, `6/6 PASS`.
- **20 quan sát (`#69..#88`, `AUDIT_RPE_B2_GAP_FM2_01..20`):** `ASKING_LISTING`, `NEEDS_REVIEW`, `condition_grade = null`, `WORKING`, `observed_at = 2026-12-30 00:26:25+07`, giá tuyến tính từ `3,000,000` đến `4,900,000 VND` (bước `100,000 VND`), rải đều `Quận 1..12`.
- **Mẫu bị loại:** `#4` (`FM2NBLACKNIKKOR50MMF18`, `SOLD`, `is_combo_bundle = true`) bị loại sạch bởi tầng `EXACT_MODEL` & cờ combo.

### 4. Ánh xạ dữ liệu vào từng tham số & Ý nghĩa

| Tham số / Biến công thức | Nguồn dữ liệu thực tế | Giá trị gán | Ý nghĩa nghiệp vụ |
|---|---|---|---|
| $n_{\text{unique}}, N_{\text{target}}$ | `#69..#88` (20 giá khác nhau) | `20`, `20` | Bão hòa tối đa cỡ mẫu $S_{\text{sample}} = 1.0000$ |
| $S_{\text{match}}, S_{\text{cond}}, S_{\text{recency}}$ | `EXACT_MODEL`, `grade=null`, `ASKING` `0d` | `1.0000`, `0.1000`, `0.5000` | Hai yếu tố thiếu grade & nguồn rao bán khóa trần $S_{\text{conf}}$ |
| Giá đề xuất R1 (`#20`) | Lab `#1` vòng 1 | `1,500,000 VND` | Nằm trong $[L_{\text{ext}} = 625\text{k},\; L_{\text{soft}} = 2{,}050\text{k})$ → cảnh báo nhẹ |
| Giá đề xuất R2 (`#22`) | Lab `#1` vòng 2 | `500,000 VND` | Dưới $L_{\text{ext}} = 625\text{k}$ → ép giá cực đoan, kích `PR-02` |

### 5. Truy vết thế số từng bước & Đầu ra thực tế trên DB
- **Algo 3 (`n = 20`, `[3,000k; 3,100k; ...; 4,900k]`):**
  - $h_{0.25} = 0.25(19)+1 = 5.75 \Rightarrow Q_1 = 3{,}400\text{k} + 0.75(100\text{k}) = \mathbf{3{,}475{,}000}$
  - $h_{0.50} = 0.50(19)+1 = 10.50 \Rightarrow Q_2 = (3{,}900\text{k} + 4{,}000\text{k})/2 = \mathbf{3{,}950{,}000}$
  - $h_{0.75} = 0.75(19)+1 = 15.25 \Rightarrow Q_3 = 4{,}400\text{k} + 0.25(100\text{k}) = \mathbf{4{,}425{,}000}$
  - $\text{IQR} = \mathbf{950{,}000}$; $D = 950{,}000 / 3{,}950{,}000 = \mathbf{0.2405}$
  - $L_{\text{soft}} = 3{,}475\text{k} - 1{,}425\text{k} = \mathbf{2{,}050{,}000}$; $U_{\text{soft}} = 4{,}425\text{k} + 1{,}425\text{k} = \mathbf{5{,}850{,}000}$
  - $L_{\text{ext}} = 3{,}475\text{k} - 2{,}850\text{k} = \mathbf{625{,}000}$; $U_{\text{ext}} = 4{,}425\text{k} + 2{,}850\text{k} = \mathbf{7{,}275{,}000}$
- **Algo 5:**
  $$S_{\text{conf}} = 0.35(1.00) + 0.25(1.00) + 0.25(0.10) + 0.15(0.50) = 0.3500 + 0.2500 + 0.0250 + 0.0750 = \mathbf{0.7000} \;\text{(\textbf{MEDIUM} < 0.75 HIGH)}$$
- **Đầu ra thực tế lưu trên PostgreSQL:**
  - `reference_price_snapshots #12`: `unique=20, q1=3475000, q2=3950000, q3=4425000, iqr=950000, dispersion_ratio=0.2405, lower_soft=2050000, upper_soft=5850000, lower_ext=625000, upper_ext=7275000, suggested=3950000, confidence_score=0.7000, confidence_tier=MEDIUM, rule_tags=["PR-07","PR-10"]` (**không `PR-03`**).
  - `price_offers #20` (R1 `1,500,000`, `audit_logs #803`): `reference_snapshot_id=12`, `evaluated_rule_tags=["PR-01","PR-07","PR-10"]`, `exception_reason=null` → **0** review.
  - `price_offers #21` (Seller counter `2,500,000`, `audit_logs #804`): `status=COUNTERED`.
  - `price_offers #22` (R2 `500,000`, `audit_logs #805`): `reference_snapshot_id=12`, `evaluated_rule_tags=["PR-01","PR-02","PR-07","PR-10"]`, `exception_reason="[AUDIT_RPE_B2_GAP] Anti-lowball lower fence probe"` → tạo **`price_exception_reviews #4`** (`trigger_rule_code=PR-02`, `status=PENDING`, `price_offer_id=22`).

### 6. Kết luận con số & Đánh giá đúng/sai nghiệp vụ
- **Kết luận:** **ĐÚNG NGHIỆP VỤ (PASS)**.
- **Ý nghĩa kinh doanh:** Khẳng định đối xứng bảo vệ 2 chiều (chống thổi giá rào trên ở Phần B và chống ép giá rào dưới ở Phần H), đồng thời chứng minh thiết kế toán học Algo 5 chặn tuyệt đối việc nguồn rao bán chưa kiểm định đạt hạng `HIGH`.

---

## Phần I — Gap 3: `LENS` Algo 4 Chiều Ngược (`Item #24` `450,000 VND` & `Item #25` Sàn `0 VND`)

### 1. Thuộc nghiệp vụ nào
- **Use Cases & Rules:** Wave 2 checklist `LENS` (`FUNGUS`, `SCRATCHES`, `HAZE`, `APERTURE`, `FOCUS_RING`, `MOUNT`), suy luận `MINOR_ISSUE` (`0.85`) và `hasOpticalDefect = true` từ `ConditionReportValuationProfileExtractor`, Algo 4 chiều giảm giá (trừ hệ số `MINOR_ISSUE` TRƯỚC, trừ chi phí CLA `400,000 VND` SAU), và bảo vệ **sàn `0 VND`** ($\max(0, \dots)$) không bị lỗi `CHECK` ở PostgreSQL.
- **Bài toán thực tế:** Ống kính cũ thường gặp kẹt lá khẩu (`APERTURE`) kèm rễ tre (`FUNGUS`) hoặc bị mù kính (`HAZE`) trên các ống kính giá rẻ (`350,000 VND` như Helios 44-2). Giá gợi ý phải trừ đúng thứ tự và chặn ở `0 VND` thay vì trả về số âm `-50,000 VND`.

### 2. Chạy thuật toán / luồng code nào
- `ConditionReportValuationProfileExtractor.extract(...)`:
  - `Item #24` (`Grade B`, `APERTURE=DEFECTIVE`, `FUNGUS=DEFECTIVE`): `APERTURE` $\in$ `NON_COSMETIC_FUNCTIONAL_CODES` (và `Grade B != D`) $\Rightarrow$ `MINOR_ISSUE` (`0.85`); `FUNGUS` $\in$ `OPTICAL_DEFECT_CODES` $\Rightarrow$ `hasOpticalDefect = true`.
  - `Item #25` (`Grade B`, chỉ `HAZE=DEFECTIVE`): `HAZE` $\in$ `OPTICAL_DEFECT_CODES` và $\notin$ `NON_COSMETIC_FUNCTIONAL_CODES` $\Rightarrow$ `WORKING` (`1.00`), `hasOpticalDefect = true`.
- `StatisticalValuationCalculatorImpl.calculate(...)`:
  $$P_{\text{adj}} = \max\!\left(0,\; P_i \cdot \frac{\text{Factor}(c^*)}{\text{Factor}(c_i)} \cdot \frac{I_{\text{func}}(c^*)}{I_{\text{func}}(c_i)} - (\Delta_{\text{opt}}^* - \Delta_{\text{opt},i})\right)$$

### 3. Dữ liệu đầu vào thực tế (từ server) & Câu SQL liên quan
- **`Item #24` (`Report #20`):** `LENS`, `PENTAX / SMCTAKUMAR55MMF18`, `Grade B`, `APERTURE=DEFECTIVE`, `FUNGUS=DEFECTIVE`, 4 check còn lại `PASS`. Khớp mẫu `#89` (`1,000,000 VND`, `Grade B`, `WORKING`, sạch, `ELIGIBLE`).
- **`Item #25` (`Report #21`):** `LENS`, `HELIOS / 44258MM`, `Grade B`, `HAZE=DEFECTIVE`, 5 check còn lại `PASS`. Khớp mẫu `#90` (`350,000 VND`, `Grade B`, `WORKING`, sạch, `ELIGIBLE`).

### 4. Ánh xạ dữ liệu vào từng tham số & Ý nghĩa

| Tham số / Biến công thức | `Item #24` (`SMC Takumar 55mm f1.8`) | `Item #25` (`Helios 44-2 58mm`) | Ý nghĩa nghiệp vụ |
|---|---|---|---|
| $P_{\text{obs}}$ | `#89`: `1,000,000 VND` | `#90`: `350,000 VND` | Giá mẫu `LENS` hạng `B`, `WORKING`, kính sạch |
| $\text{Factor}(c^*)/\text{Factor}(c_i)$ | `0.85 / 0.85 = 1.00` | `0.85 / 0.85 = 1.00` | Cùng hạng ngoại hình `B` |
| $I_{\text{func}}(c^*)/I_{\text{func}}(c_i)$ | `0.85 / 1.00 = 0.85` (`MINOR_ISSUE`) | `1.00 / 1.00 = 1.00` (`WORKING`) | Chỉ trừ hệ số chức năng khi hỏng cơ khí (`APERTURE`), không phạt kép lỗi kính (`HAZE`) |
| $\Delta_{\text{opt}}^* - \Delta_{\text{opt},i}$ | `400,000 - 0 = +400,000 VND` | `400,000 - 0 = +400,000 VND` | Trừ chi phí lau mốc/mù sau bước nhân tỷ lệ |

### 5. Truy vết thế số từng bước & Đầu ra thực tế trên DB
- **`Snap #13` (`Item #24`):**
  - Bước 1 (Scale): $1{,}000{,}000 \times 1.00 \times 0.85 = \mathbf{850{,}000\text{ VND}}$
  - Bước 2 (Trừ CLA): $\max(0,\; 850{,}000 - 400{,}000) = \mathbf{450{,}000\text{ VND}}$
  - **PostgreSQL (`Snap #13`):** `match_level=EXACT_MODEL, unique=1, q2_median_vnd=1000000, suggested_price_vnd=450000, confidence_score=0.5925, confidence_tier=LOW, rule_tags=["PR-03","PR-07"]`.
- **`Snap #14` (`Item #25`):**
  - Bước 1 (Scale): $350{,}000 \times 1.00 \times 1.00 = \mathbf{350{,}000\text{ VND}}$
  - Bước 2 (Trừ CLA & Chặn sàn): $\max(0,\; 350{,}000 - 400{,}000) = \max(0,\; -50{,}000) = \mathbf{0\text{ VND}}$
  - **PostgreSQL (`Snap #14`):** `match_level=EXACT_MODEL, unique=1, q2_median_vnd=350000, suggested_price_vnd=0, confidence_score=0.5925, confidence_tier=LOW, rule_tags=["PR-03","PR-07"]` (lưu thành công vào DB, không vi phạm ràng buộc `CHECK`).

### 6. Kết luận con số & Đánh giá đúng/sai nghiệp vụ
- **Kết luận:** **ĐÚNG NGHIỆP VỤ (PASS)**.
- **Ý nghĩa kinh doanh:** Khẳng định bộ trích xuất kiểm định `LENS` tách bạch chính xác lỗi cơ khí (`APERTURE → MINOR_ISSUE`) với lỗi quang học (`FUNGUS`/`HAZE → CLA`), và sàn `0 VND` ngăn giá trị âm vô nghĩa đối với ống kính giá rẻ có chi phí lau mốc cao hơn giá trị máy.

---

## Phần J — Gap 4: `Yashica FX-3` (`Item #26`, `Snap #15`) — Biên Cửa Sổ `31d > 30d` & Phân Tích `IQR = 0`

### 1. Thuộc nghiệp vụ nào
- **Use Cases & Rules:** Algo 2 biên cửa sổ trượt $W_{\text{dedup}} = 30$ ngày (2 tin cùng model, cùng quận, cùng giá cách nhau `31 ngày > 30d` **không** được gộp trùng), và Algo 3 trường hợp suy biến **`IQR = 0`** khi toàn bộ mẫu độc nhất có cùng một mức giá.
- **Bài toán thực tế:** Một mẫu máy được đăng bán lại sau hơn 1 tháng (`31 ngày`) được xem là quan sát thị trường độc lập mới chứ không phải spam. Tuy nhiên khi cả 2 quan sát đều có giá đúng `900,000 VND`, độ trải giữa $\text{IQR} = 0$ làm co toàn bộ 4 hàng rào Tukey về đúng một điểm `[900,000; 900,000]`.

### 2. Chạy thuật toán / luồng code nào
- `PreIqrDeduplicatorImpl.isDuplicateWithinWindow(...)`: `Duration.between(obs, kept).abs().compareTo(Duration.ofDays(30)) <= 0`. Với $\Delta t = 31$ ngày $> 30$ ngày $\Rightarrow$ `false` (giữ cả 2 mẫu).
- `StatisticalValuationCalculatorImpl.calculate(...)`: $Q_1 = Q_2 = Q_3 = 900{,}000 \Rightarrow \text{IQR} = 0 \Rightarrow D = 0 / 900{,}000 = 0.0000 \Rightarrow L_{\text{soft}} = U_{\text{soft}} = L_{\text{ext}} = U_{\text{ext}} = 900{,}000$.
- `ConfidenceScoreCalculatorImpl.calculate(...)`: tính suy giảm mũ theo từng mẫu ($0$ ngày và $31$ ngày).

### 3. Dữ liệu đầu vào thực tế (từ server) & Câu SQL liên quan
- **Thiết bị mục tiêu (`Item #26`, `Report #22`):** `CAMERA_BODY`, `[AUDIT_RPE_B2_GAP] Yashica FX-3`, `YASHICA / FX3`, `Grade B`, `6/6 PASS`.
- **2 quan sát (`#91, #92`):**
  - `#91` (`AUDIT_RPE_B2_GAP_WIN_01`): `900,000 VND`, `Quận 7`, `observed_at = 2026-12-30 00:26:25+07` ($\Delta d = 0$).
  - `#92` (`AUDIT_RPE_B2_GAP_WIN_02`): `900,000 VND`, `Quận 7`, `observed_at = 2026-11-29 00:26:25+07` ($\Delta d = 31$ ngày).

### 4. Ánh xạ dữ liệu vào từng tham số & Ý nghĩa

| Tham số / Biến công thức | Nguồn dữ liệu thực tế | Giá trị gán | Ý nghĩa nghiệp vụ |
|---|---|---|---|
| $\Delta t$ vs $W_{\text{dedup}}$ | `#91` (`30/12`) - `#92` (`29/11`) | `31 ngày > 30 ngày` | Vượt biên cửa sổ → 2 mẫu độc lập (`raw=2, unique=2, dup=0.0000`) |
| `IQR` / `D` | `900,000 - 900,000` | `0 VND` / `0.0000` | Không có phương sai giữa các mẫu → không kích `PR-06` |
| $L_{\text{soft}}, U_{\text{soft}}, L_{\text{ext}}, U_{\text{ext}}$ | $900{,}000 \pm k \cdot 0$ | Đều bằng `900,000 VND` | Mọi rào Tukey hội tụ về 1 điểm duy nhất |
| $e^{-\ln(2)\cdot 31/180}$ | Tuổi mẫu `#92` (`31` ngày) | `0.88747` | Phản ánh suy giảm độ mới chính xác đến từng ngày |

### 5. Truy vết thế số từng bước & Đầu ra thực tế trên DB
- **Algo 2:** `raw = 2`, `unique = 2`, `duplicate_ratio = 0.0000`, `flagPr08Spam = false` (**không `PR-08`**, **0** review).
- **Algo 3 & 4:** `Q1 = Q2 = Q3 = 900,000`, `IQR = 0`, `D = 0.0000`, `L_soft = U_soft = L_ext = U_ext = 900,000`, `suggested_price_vnd = 900,000`.
- **Algo 5:**
  - $S_{\text{sample}} = 2/20 = 0.1000$; $S_{\text{match}} = 1.0000$; $S_{\text{cond}} = 0.1000$ (cả 2 thiếu grade).
  - $S_{\text{recency}} = \frac{1.0000 + 2^{-31/180}}{2} \times 0.50 = \frac{1.0000 + 0.88747}{2} \times 0.50 = 0.47187$.
  - $S_{\text{conf}} = 0.35(0.10) + 0.25(1.00) + 0.25(0.10) + 0.15(0.47187) = 0.0350 + 0.2500 + 0.0250 + 0.0708 = \mathbf{0.3808}$ (**`LOW`**).
- **PostgreSQL (`reference_price_snapshots #15`):**
  `raw=2, unique=2, duplicate_ratio=0.0000, q1=900000, q2=900000, q3=900000, iqr=0, dispersion_ratio=0.0000, lower_soft=900000, upper_soft=900000, lower_ext=900000, upper_ext=900000, suggested=900000, confidence_score=0.3808, confidence_tier=LOW, rule_tags=["PR-03","PR-07","PR-10"]`.

### 6. Kết luận con số & Đánh giá đúng/sai nghiệp vụ
- **Kết luận:** **ĐÚNG CÔNG THỨC — LƯU Ý VẬN HÀNH**.
- **Ý nghĩa kinh doanh:** Biên `31d > 30d` và công thức suy giảm mũ chính xác tuyệt đối. **Lưu ý vận hành khi `IQR = 0`:** Vì 4 hàng rào Tukey cùng bằng `900,000 VND`, bất kỳ đề xuất nào lệch dù chỉ `1 VND` (`899,999` hay `900,001`) đều kích đồng thời `PR-01` và `PR-02` (tạo 1 bản ghi chờ duyệt Admin, không chặn giao dịch `block = false`). Đây là hệ quả toán học đúng của Tukey thuần khi mẫu đồng nhất; ở các phiên bản tương lai (V4.1+), có thể cân nhắc bổ sung biên độ sàn tối thiểu (ví dụ $\pm 5\%$ quanh $Q_2$) khi `IQR == 0` để giảm cảnh báo nhạy quá mức cho Admin.

---

## Mục K — Bảng Tổng Kết 10/10 Phần & Xác Nhận `0` Dòng Bị Ghi

### 1. Tổng kết đánh giá 10/10 Phần (Phần A → Phần J)

| Phần | Kịch bản kiểm toán | ID trọng tâm trên `filmlink_staging` | Kết luận nghiệp vụ |
|---|---|---|---|
| **Phần A** | Bulk Import Hygiene, Idempotency & Admin CRUD | `obs #6..#11`, `audit #720..#723` | **ĐÚNG NGHIỆP VỤ (PASS)** |
| **Phần B** | `Minolta SRT 101`, Bảo mật `404`/`400`, UC47 rào trên & legacy 2-arg | `item #15`, `snap #1`, `offers #11..#15`, `review #1` | **ĐÃ VÁ & ĐẠT CHUẨN** *(Defect #2)* |
| **Phần C** | `Olympus OM-1` & thứ tự CLA `400k` (`36M` trước vá → `1.4M` sau vá) | `item #16`, `snap #2` vs. `snap #9` | **ĐÃ VÁ & ĐẠT CHUẨN** *(Defect #1)* |
| **Phần D** | Cụm spam `PR-08` (`Canon Rebel G`) vs. đăng lại thường (`Pentax K1000`) | `item #17/#18`, `snap #3/#4`, `review #2 (FLAGGED)` | **ĐÚNG NGHIỆP VỤ (PASS)** |
| **Phần E** | `Rolleiflex 2.8F` `FALLBACK_CATEGORY`, `PR-04`, `PR-06`, hiệu ứng `PR-08` | `item #19`, `snap #5`, `review #3` | **ĐÚNG CÔNG THỨC — LƯU Ý VẬN HÀNH** |
| **Phần F** | `Exakta Varex` `210d` `LINEAR` vs. `NEAREST_RANK`, tích lũy đủ 9 cờ | `item #20`, `snap #6/#7` | **ĐÚNG NGHIỆP VỤ (PASS)** |
| **Phần G** | `ACCESSORY` Flash — không phạt kép ngoại hình & `MatchLevel.NONE` | `item #21`, `report #17`, `snap #8` | **ĐÃ VÁ & ĐẠT CHUẨN** *(Defect #3)* |
| **Phần H** | Gap 1 & 2 (`Nikon FM2`): trần `0.7000 MEDIUM` & chống ép giá rào dưới | `obs #69..#88`, `item #23`, `snap #12`, `offers #20..#22`, `review #4` | **ĐÚNG NGHIỆP VỤ (PASS)** |
| **Phần I** | Gap 3 (`LENS`): `MINOR_ISSUE` + CLA (`450k`) & sàn `0 VND` | `obs #89..#90`, `item #24/#25`, `snap #13/#14` | **ĐÚNG NGHIỆP VỤ (PASS)** |
| **Phần J** | Gap 4 (`Yashica FX-3`): biên `31d > 30d` & phân tích `IQR = 0` | `obs #91..#92`, `item #26`, `snap #15` | **ĐÚNG CÔNG THỨC — LƯU Ý VẬN HÀNH** |

### 2. Bằng chứng tuyệt đối `0` dòng bị ghi trong quá trình quét (`SHOW transaction_read_only = on`)

| Bảng (`filmlink_staging`) | `BEFORE` Count | `AFTER` Count | Chênh lệch (`Delta`) |
|---|---:|---:|---:|
| `system_parameters` | `66` | `66` | **`0`** |
| `market_price_observations` *(5 B1 + 32 B2 + 11 B3/B4 + 24 Gaps)* | `72` | `72` | **`0`** |
| `consignment_bookings` | `26` | `26` | **`0`** |
| `consignment_items` | `26` | `26` | **`0`** |
| `condition_reports` | `22` | `22` | **`0`** |
| `condition_report_checks` | `129` | `129` | **`0`** |
| `reference_price_snapshots` | `15` | `15` | **`0`** |
| `price_offers` | `22` | `22` | **`0`** |
| `price_exception_reviews` | `4` | `4` | **`0`** |
| `audit_logs` | `813` | `813` | **`0`** |

**Kết quả kiểm tra toàn vẹn:** `ZERO_WRITE_PROOF (BEFORE == AFTER) = true`.
