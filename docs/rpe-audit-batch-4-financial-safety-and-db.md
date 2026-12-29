# FilmLink Reference Price Engine — Batch 4 Live Audit Report (Financial Safety, `BR-56` Direct Lab Return & PostgreSQL Trigger/Constraint Proofs)

**Audit Date:** 2026-12-29 (23:28–23:50 ICT / UTC+7)  
**Target Environment:** Remote Azure PostgreSQL 18.6 (`***.postgres.database.azure.com:5432`, DB `filmlink`, schema `filmlink_staging`, `sslmode=require`)  
**Runtime Stack:** Spring Boot `4.1.1`, Java `21`, Hibernate `7.4.5.Final` (`spring.jpa.hibernate.ddl-auto=validate` = **PASS** across all `90` JPA repositories), Active Payment Gateway = **`vnpay`**, Local Temp Storage (`/tmp/filmlink-audit-b4-storage`), No-Op Email Stub  
**Branch:** `feature/reference-price-engine`  
**Config Safety:** `.env` and `application.yml` strictly untouched; zero secrets or PII exposed.  
**Reused Real Staging IDs:** `ADMIN = #2` | `Lab #1` (`owner = #6`, `10%` Lab fee, `5%` Platform commission) | `Seller = #1` | `Buyer = #5` | Batch 3 Handoff: `saleB3.id = 9` (`CSL5WB4AX7LME`), `commissionB3.id = 74`, `flywheelObsB3.id = 68`, `snapHighId = 10`, `agreementV1.id = 9`, `price_offers.id = 13`, `condition_reports.id = 18`, `payment_gateway_events.id = 35`.

---

## 1. Executive Verdict

| Audit Part | Verification Scope | Live Execution Result | Verdict |
| :--- | :--- | :--- | :---: |
| **Part 4A.1 — Illegal Config Rejections** | Lab fee `50.01%`/`96.00%`, Admin `CONSIGNMENT_COMMISSION_RATE=50%`, `CONSIGNMENT_FEE_RATE=55%`, `RPE_CONF_GAMMA_ASK=0.85`, `RPE_QUANTILE_METHOD=INVALID_METHOD`, `RPE_TUKEY_K_EXTREME=1.20`, all-zero confidence weights | All 8 illegal updates rejected cleanly with `4xx` `BusinessException` (`400 BAD_REQUEST` / `422 UNPROCESSABLE_CONTENT`), zero `500` DB crashes; all baseline parameters restored & verified via SQL | **PASS** |
| **Part 4A.2 — Single-Key Weight Edit & Dynamic Normalization** | Set `RPE_CONF_WEIGHT_SAMPLE = 0.70` (raw sum `1.35`) without deadlock; verify normalized weights & `S_conf ∈ [0, 1]`; restore `0.35` | Update succeeded; normalized weights `0.518519 / 0.185185 / 0.185185 / 0.111111` yielded `S_conf = 0.7458 (MEDIUM)` (exact match to manual formula); restored to `0.35` → `0.8143 (HIGH)` | **PASS** |
| **Part 4A.3 — Fractional 1-VND Split & Retroactive Rate Immutability** | `333,333 VND` at `12.5%/5.5%` (`HALF_UP`); temporarily set `CONSIGNMENT_COMMISSION_RATE = 6.00%` and verify `sale #9` & `commission #74` untouched | `41,667 + 18,333 + 273,333 == 333,333` exact; `sale #9` and `commission #74` retained `5.00%` / `50,001 VND` while live rate was `6.00%`; restored to `5` via SQL | **PASS** |
| **Part 4B — `BR-56` Direct Lab Return & Flywheel Invalidation (`sale #9`)** | Buyer `#5` 7-day return → Lab `#1` direct accept (`complaintId == null`) → immutable `-50,001` `ADJUSTMENT`, idempotency, VNPay refund, `obs #68` → `EXCLUDED`, pool `11 → 10` | **Real production defect found on Run 1 (`ck_commissions_waiver` violation) → fixed in `CommissionServiceImpl` → re-verified live:** `commission #74` untouched, `commission #76` (`-50,001`), replay `0` dupes, `payment #130` (`SALE_REFUND 1,000,010`), `obs #68` `EXCLUDED`, pool `11 → 10` (`Q2 = 1,225,000`, `S_conf = 0.7940 HIGH`) | **BUG FOUND → FIXED & PASS** |
| **Part 4C — PostgreSQL Trigger & Constraint Torture Probes (`P0..P7b`)** | 9 live DB guards inside rolled-back `SAVEPOINT`s (`uq_commissions_return_adjustment`, `ck_consignment_lab_settings_fee`, `ck_consignment_sales_rate_sum`, `reference_price_snapshots_append_only`, `consignment_price_agreements_append_only`, `price_offers_immutable`, `condition_reports_lock_after_publish`, `payment_gateway_events_append_only`, `audit_logs_read_only`) | **9/9** rejected by PostgreSQL with exact expected `SQLState` (`23505`, `23514`, `P0001`) and guard message; before/after DB fingerprint identical (zero mutation) | **PASS** |

---

## 2. Production Defect Discovered & Fixed Live in Batch 4

### Defect #4 (CRITICAL — Live PostgreSQL `CHECK` Violation): `CommissionServiceImpl.waiveSaleCommissionForReturn()` Violated `ck_commissions_waiver` on Negative `ADJUSTMENT` Rows
- **File:** `src/main/java/com/fa26se088/filmlink/service/payment/impl/CommissionServiceImpl.java` (`waiveSaleCommissionForReturn`, line 344)
- **Migration Constraint (`V20261021_2048__payment_create_commissions.sql:85`):**
  ```sql
  CONSTRAINT ck_commissions_waiver CHECK (waiver_reason IS NULL OR amount_vnd = 0)
  ```
- **Observed Live Failure on `filmlink_staging` (Batch 4 Run 1, 23:29:29 ICT):**
  When Lab `#1` called `ConsignmentReturnService.acceptReturnRequest(1, LAB1_OWNER)` on `sale #9` (whose `SALE` commission `#74` was `SETTLED` at `50,001 VND`), `waiveSaleCommissionForReturn` attempted to insert a negative `ADJUSTMENT` row (`amount_vnd = -50001`) with a non-null `waiver_reason = 'Film Lab chấp nhận yêu cầu trả hàng ký gửi (BR-56)'`. PostgreSQL immediately aborted the transaction with:
  ```text
  SQLState: 23514
  ERROR: new row for relation "commissions" violates check constraint "ck_commissions_waiver"
    Detail: Failing row contains (75, ADJUSTMENT, 1, null, 9, null, 1000010, 5.00, -50001, DEBT, OPEN, null, ..., Film Lab chấp nhận yêu cầu trả hàng ký gửi (BR-56), ..., 1).
  ```
- **Why Unit Tests Missed It:** Existing Mockito tests (`CommissionServiceImplTest`, `Wave1FinancialSafetyUnitTest`) mocked `commissionRepository.saveAndFlush(...)` without asserting `adj.getWaiverReason() == null`. In contrast, the sibling method `waiveOrderCommissionForComplaint` (lines 242–255) already omitted `setWaiverReason` on negative `ADJUSTMENT` rows and logged the reason in `audit_logs`.
- **Root-Cause Fix Applied:**
  1. Removed `adjustment.setWaiverReason(safeReason)` from the `ADJUSTMENT` branch of `CommissionServiceImpl.waiveSaleCommissionForReturn(...)` so `waiver_reason` remains `NULL` for negative adjustment rows (`amount_vnd < 0`) while continuing to populate `waiver_reason` on zeroed-out `OPEN`/`DEFERRED` commissions (`amount_vnd = 0`).
  2. Preserved `"reason": safeReason` in the `audit_logs` `after_data` JSON payload (`audit_logs.id = 796`).
  3. Added regression assertion `assertThat(adj.getWaiverReason()).isNull()` in `Wave1FinancialSafetyUnitTest.tcW104_directLabAcceptedReturn_settledCommission_createsNegativeAdjustmentIdempotently`.
- **Verification After Fix:**
  - `MAVEN_OPTS="-Xms128m -Xmx512m" mvn -B -o -Daether.syncContext.named.factory=noop checkstyle:check test -Djacoco.skip=true -DforkCount=0 "-Dtest=CommissionServiceImplTest,Wave1FinancialSafetyUnitTest"` → **0 Checkstyle errors, 25/25 tests PASSED**.
  - Re-ran `Batch4LiveAuditor` against `filmlink_staging` → `acceptReturnRequest(1)` committed cleanly (`commission #76`, `payment #130`, `observation #68 -> EXCLUDED`, `audit_logs #796..#798`).

---

## 3. Pre- vs. Post-Batch-4 Table Row Delta (`filmlink_staging`)

| Table | Pre-Batch-4 (End of Batch 3) | Post-Batch-4 | Delta | Mutability / Trigger Status | Exact Batch 4 Records |
| :--- | :---: | :---: | :---: | :--- | :--- |
| `market_price_observations` | 48 | **48** | `0` | Mutable (`#68` updated `ELIGIBLE -> EXCLUDED`) | `#68` invalidated via `ConsignmentSaleReturnedEvent` |
| `reference_price_snapshots` | 11 | **11** | `0` | Irreversible Append-Only | None created (dry-run calculator used) |
| `price_offers` | 19 | **19** | `0` | Irreversible (`trg_price_offers_immutable`) | None created |
| `price_exception_reviews` | 3 | **3** | `0` | Mutable | None created |
| `consignment_price_agreements` | 11 | **11** | `0` | Irreversible Append-Only | None created |
| `consignment_listings` | 9 | **9** | `0` | Mutable | None created |
| `consignment_sales` | 8 | **8** | `0` | Mutable (`#9` updated `COMPLETED -> RETURNED`) | `sale #9` returned |
| `consignment_return_requests` | 0 | **1** | **`+1`** | Mutable | `#1` (`sale_id=9`, `status=ACCEPTED`) |
| `consignment_return_request_photos` | 0 | **2** | **`+2`** | Mutable | `#1, #2` (`display_order = 1, 2`) |
| `payments` | 122 | **123** | **`+1`** | Financial Ledger | `#130` (`RFEAP0FCM3USXM`, `SALE_REFUND / OUT / VNPAY / 1,000,010`) |
| `payment_gateway_events` | 35 | **35** | `0` | Irreversible Append-Only | None created |
| `commissions` | 74 | **75** | **`+1`** | Financial Ledger | `#76` (`ADJUSTMENT / DEBT / OPEN / -50,001 / return_request_id=1`) |
| `payout_items` / `payouts` | 51 / 27 | **51 / 27** | `0 / 0` | Financial Ledger | Unchanged |
| `system_parameters` | 66 | **66** | `0` | Mutable (all values restored to exact baseline) | Versions incremented on tested keys; all values restored |
| `audit_logs` | 772 | **797** | **`+25`** | **IRREVERSIBLE APPEND-ONLY** (`trg_append_only`) | Parameter edits/restores + return `#783, #796, #797, #798` |

---

## 4. Part 4A — Financial & RPE Parameter Boundary Guards (`BR-54`, `BR-55`, Algo 7)

### 4.1 Illegal Configuration Rejection Matrix (All `4xx` `BusinessException`, Zero `500` DB Crashes)

| # | Actor & Operation | Input Value | Outcome | `ErrorCode` | HTTP Status | Exact Business Exception Message |
| :---: | :--- | :--- | :---: | :--- | :--- | :--- |
| 1 | Lab `#1` `updateMySettings` | `consignmentFeeRate = 50.01%` | **REJECTED** | `VALIDATION_ERROR` | `400 BAD_REQUEST` | `Tỷ lệ phí ký gửi của Lab phải nằm trong khoảng từ 0% đến 50% (BR-54).` |
| 2 | Lab `#1` `updateMySettings` | `consignmentFeeRate = 96.00%` | **REJECTED** | `VALIDATION_ERROR` | `400 BAD_REQUEST` | `Tỷ lệ phí ký gửi của Lab phải nằm trong khoảng từ 0% đến 50% (BR-54).` |
| 3 | Admin `#2` `updateParameter` | `CONSIGNMENT_COMMISSION_RATE = 50.00` | **REJECTED** | `SYSTEM_PARAMETER_INVALID_VALUE` | `422 UNPROCESSABLE_CONTENT` | `Tỉ lệ hoa hồng nền tảng ký gửi phải nằm trong khoảng [0%, 50%) để đảm bảo tổng phí và hoa hồng nhỏ hơn 100% (BR-54, BR-55).` |
| 4 | Admin `#2` `updateParameter` | `CONSIGNMENT_FEE_RATE = 55.00` | **REJECTED** | `SYSTEM_PARAMETER_INVALID_VALUE` | `422 UNPROCESSABLE_CONTENT` | `Tỉ lệ phí ký gửi mặc định của Lab phải nằm trong khoảng từ 0% đến 50% (BR-54).` |
| 5 | Admin `#2` `updateParameter` | `RPE_CONF_GAMMA_ASK = 0.85` | **REJECTED** | `SYSTEM_PARAMETER_INVALID_VALUE` | `422 UNPROCESSABLE_CONTENT` | `Hệ số phạt giá rao bán RPE_CONF_GAMMA_ASK phải nằm trong khoảng [0, 0.833) (Algo 5).` |
| 6 | Admin `#2` `updateParameter` | `RPE_QUANTILE_METHOD = INVALID_METHOD` | **REJECTED** | `SYSTEM_PARAMETER_INVALID_VALUE` | `422 UNPROCESSABLE_CONTENT` | `RPE_QUANTILE_METHOD chỉ chấp nhận LINEAR_INTERPOLATION hoặc NEAREST_RANK.` |
| 7 | Admin `#2` `updateParameter` | `RPE_TUKEY_K_EXTREME = 1.20` (`<= 1.50`) | **REJECTED** | `SYSTEM_PARAMETER_INVALID_VALUE` | `422 UNPROCESSABLE_CONTENT` | `Hệ số Tukey phải thỏa 0 < RPE_TUKEY_K_SOFT < RPE_TUKEY_K_EXTREME.` |
| 8a | Admin `#2` sequential zero (1/4) | `RPE_CONF_WEIGHT_SAMPLE = 0` | ACCEPTED | — | `200 OK` | Raw sum `0.65 > 0` (partial zero allowed) |
| 8b | Admin `#2` sequential zero (2/4) | `RPE_CONF_WEIGHT_MATCH = 0` | ACCEPTED | — | `200 OK` | Raw sum `0.40 > 0` (partial zero allowed) |
| 8c | Admin `#2` sequential zero (3/4) | `RPE_CONF_WEIGHT_CONDITION = 0` | ACCEPTED | — | `200 OK` | Raw sum `0.15 > 0` (partial zero allowed) |
| 8d | Admin `#2` sequential zero (4/4) | `RPE_CONF_WEIGHT_RECENCY = 0` | **REJECTED** | `SYSTEM_PARAMETER_INVALID_VALUE` | `422 UNPROCESSABLE_CONTENT` | `Tổng 4 trọng số tin cậy RPE_CONF_WEIGHT_* phải lớn hơn 0 (Algo 5).` |

> **HTTP Status Note:** `ConsignmentInspectionServiceImpl` throws `ErrorCode.VALIDATION_ERROR` (`400 BAD_REQUEST`), while `SystemParameterAdminServiceImpl` throws `ErrorCode.SYSTEM_PARAMETER_INVALID_VALUE` (`422 UNPROCESSABLE_CONTENT`). Both are clean `4xx` `BusinessException` responses with zero DB mutation.

**Verbatim SQL Verification — Lab `#1` Settings Unchanged:**
```sql
SELECT film_lab_id, consignment_fee_rate, updated_at FROM consignment_lab_settings WHERE film_lab_id = 1;
-- Result: {film_lab_id=1, consignment_fee_rate=10.00, updated_at=2026-12-08 23:49:36.187446}
```

### 4.2 Single-Key Weight Edit Without Deadlock & Dynamic Normalization (`RPE_CONF_WEIGHT_SAMPLE = 0.70`)

- **Baseline Pool (Pre-Return `MINOLTA/SRT101`, `n = 11` `SOLD_TRANSACTION`):**
  - Raw weights `(0.35, 0.25, 0.25, 0.15)`, sum `= 1.00`
  - Component scores: `S_sample = 0.5500`, `S_match = 1.0000`, `S_cond = 1.0000`, `S_recency = 0.8118`
  - `S_conf = 0.35*0.5500 + 0.25*1.0000 + 0.25*1.0000 + 0.15*0.8118 = 0.8143` (**`HIGH`**)
- **Single-Key Edit (`RPE_CONF_WEIGHT_SAMPLE = 0.70`):** Accepted immediately without deadlock (`version = 7`).
  - Raw weights `(0.70, 0.25, 0.25, 0.15)`, raw sum `= 1.35`
  - Dynamically normalized weights: `w_sample = 0.70/1.35 = 0.518519`, `w_match = 0.25/1.35 = 0.185185`, `w_cond = 0.25/1.35 = 0.185185`, `w_recency = 0.15/1.35 = 0.111111` (sum `= 1.000000`)
  - Manual cross-check: `0.518519*0.5500 + 0.185185*1.0000 + 0.185185*1.0000 + 0.111111*0.8118 = 0.7458`
  - Engine output: **`S_conf = 0.7458` (`MEDIUM`)** — strictly within `[0.0000, 1.0000]` and exact to 4 decimal places.
- **`finally` Restoration:** Restored `RPE_CONF_WEIGHT_SAMPLE = 0.35` (`version = 8`) → engine immediately returned `S_conf = 0.8143 (HIGH)`.

### 4.3 Fractional 1-VND Conservation & Retroactive Rate Immutability

| Sale Price (VND) | Lab Fee Rate | Raw Lab Fee | `HALF_UP` Lab Fee | Platform Rate | Raw Platform Comm | `HALF_UP` Comm | Seller Payout | Sum Check |
| ---: | :---: | ---: | ---: | :---: | ---: | ---: | ---: | :---: |
| `333,333` | `12.50%` | `41,666.625` | **`41,667`** | `5.50%` | `18,333.315` | **`18,333`** | **`273,333`** | `41,667 + 18,333 + 273,333 = 333,333` (**EXACT**) |
| `1,000,010` | `10.00%` | `100,001.00` | **`100,001`** | `5.00%` | `50,000.50` | **`50,001`** | **`850,008`** | `100,001 + 50,001 + 850,008 = 1,000,010` (**EXACT**) |

**Retroactive Rate Immutability SQL Proof (While `CONSIGNMENT_COMMISSION_RATE` Temporarily Set to `6.00%`):**
```sql
SELECT id, item_price_vnd, consignment_fee_rate, consignment_fee_vnd, commission_rate, commission_vnd, seller_payout_vnd
FROM consignment_sales WHERE id = 9;
-- Result: {id=9, item_price_vnd=1000010, consignment_fee_rate=10.00, consignment_fee_vnd=100001, commission_rate=5.00, commission_vnd=50001, seller_payout_vnd=850008}

SELECT id, kind, status, base_amount_vnd, rate_percent, amount_vnd FROM commissions WHERE id = 74;
-- Result: {id=74, kind=SALE, status=SETTLED, base_amount_vnd=1000010, rate_percent=5.00, amount_vnd=50001}
```

### 4.4 Post-4A Baseline Restoration SQL Verification

```sql
SELECT param_key, param_value, value_type, version, updated_by_account_id
FROM system_parameters
WHERE param_key IN (
  'CONSIGNMENT_COMMISSION_RATE','CONSIGNMENT_FEE_RATE','RPE_CONF_GAMMA_ASK',
  'RPE_QUANTILE_METHOD','RPE_TUKEY_K_SOFT','RPE_TUKEY_K_EXTREME',
  'RPE_CONF_WEIGHT_SAMPLE','RPE_CONF_WEIGHT_MATCH','RPE_CONF_WEIGHT_CONDITION','RPE_CONF_WEIGHT_RECENCY'
) ORDER BY param_key;
```

| `param_key` | Baseline | Post-4A Value | `value_type` | `version` | Restored? |
| :--- | :---: | :---: | :---: | :---: | :---: |
| `CONSIGNMENT_COMMISSION_RATE` | `5` | **`5`** | `PERCENT` | `4` | **PASS** |
| `CONSIGNMENT_FEE_RATE` | `10` | **`10`** | `PERCENT` | `0` | **PASS** |
| `RPE_CONF_GAMMA_ASK` | `0.50` | **`0.50`** | `DECIMAL` | `0` | **PASS** |
| `RPE_CONF_WEIGHT_CONDITION` | `0.25` | **`0.25`** | `DECIMAL` | `4` | **PASS** |
| `RPE_CONF_WEIGHT_MATCH` | `0.25` | **`0.25`** | `DECIMAL` | `4` | **PASS** |
| `RPE_CONF_WEIGHT_RECENCY` | `0.15` | **`0.15`** | `DECIMAL` | `0` | **PASS** |
| `RPE_CONF_WEIGHT_SAMPLE` | `0.35` | **`0.35`** | `DECIMAL` | `8` | **PASS** |
| `RPE_QUANTILE_METHOD` | `LINEAR_INTERPOLATION` | **`LINEAR_INTERPOLATION`** | `STRING` | `2` | **PASS** |
| `RPE_TUKEY_K_EXTREME` | `3.00` | **`3.00`** | `DECIMAL` | `0` | **PASS** |
| `RPE_TUKEY_K_SOFT` | `1.50` | **`1.50`** | `DECIMAL` | `0` | **PASS** |

---

## 5. Part 4B — Direct Lab-Accepted 7-Day Return (`BR-56`) & Flywheel Invalidation on `sale #9`

### 5.1 Execution Trace & Verbatim SQL Evidence

1. **Buyer `#5` files 7-day return request** (`return_window_ends_at = 2027-01-05 18:27:56+07`) with `2` photos → `consignment_return_requests.id = 1` (`PENDING`), `consignment_return_request_photos.id IN (1, 2)`.
2. **Lab `#1` (owner `#6`) accepts directly (`complaintId == null`)** via `ConsignmentReturnService.acceptReturnRequest(1, LAB1_OWNER)` → `status = ACCEPTED`, `responded_at = 2026-12-29 23:48:03.006877+07`, `sale #9` transitions `COMPLETED → RETURNED`.

```sql
SELECT id, consignment_sale_id, status, responded_at, created_at FROM consignment_return_requests WHERE id = 1;
-- {id=1, consignment_sale_id=9, status=ACCEPTED, responded_at=2026-12-29 23:48:03.006877, created_at=2026-12-29 23:29:28.490196}

SELECT id, status, item_price_vnd, total_vnd FROM consignment_sales WHERE id = 9;
-- {id=9, status=RETURNED, item_price_vnd=1000010, total_vnd=1000010}

SELECT id, kind, collection_mode, status, base_amount_vnd, rate_percent, amount_vnd,
       consignment_return_request_id, complaint_id, waiver_reason
FROM commissions WHERE consignment_sale_id = 9 ORDER BY id;
-- {id=74, kind=SALE,       collection_mode=DEDUCTED, status=SETTLED, base_amount_vnd=1000010, rate_percent=5.00, amount_vnd= 50001, consignment_return_request_id=null, complaint_id=null, waiver_reason=null}
-- {id=76, kind=ADJUSTMENT, collection_mode=DEBT,     status=OPEN,    base_amount_vnd=1000010, rate_percent=5.00, amount_vnd=-50001, consignment_return_request_id=1,    complaint_id=null, waiver_reason=null}
```

3. **Commission Idempotency (Service + DB Unique Index):**
   - Re-invoked `commissionService.waiveSaleCommissionForReturn(9L, 1L, null, "[AUDIT_RPE_B4] idempotency replay")` → `SELECT COUNT(*) FROM commissions WHERE kind = 'ADJUSTMENT' AND consignment_return_request_id = 1` remained **`1`** (`0` duplicates).
   - DB-level rolled-back savepoint probe `P0_uq_commissions_return_adjustment` attempting duplicate `INSERT` (`waiver_reason = NULL`) was rejected by PostgreSQL with **`SQLState=23505`**: `ERROR: duplicate key value violates unique constraint "uq_commissions_return_adjustment"`.

4. **VNPay Refund Payment Ledger:**
```sql
SELECT id, transaction_code, purpose, direction, method, status, amount_vnd, refunded_payment_id
FROM payments WHERE consignment_sale_id = 9 ORDER BY id;
-- {id=128, transaction_code=P7CBK1MCCZVU,   purpose=SALE_PAYMENT, direction=IN,  method=VNPAY, status=SUCCEEDED, amount_vnd=1000010, refunded_payment_id=null}
-- {id=130, transaction_code=RFEAP0FCM3USXM, purpose=SALE_REFUND,  direction=OUT, method=VNPAY, status=SUCCEEDED, amount_vnd=1000010, refunded_payment_id=128}
```

5. **Data Flywheel Invalidation (`AFTER_COMMIT` → `REQUIRES_NEW`) & `audit_logs`:**
```sql
SELECT id, consignment_sale_id, price_space, source_type, eligibility, observed_price_vnd, updated_at
FROM market_price_observations WHERE id = 68;
-- {id=68, consignment_sale_id=9, price_space=SOLD_TRANSACTION, source_type=INTERNAL_SALE, eligibility=EXCLUDED, observed_price_vnd=1000010, updated_at=2026-12-29 23:48:03.759659}

SELECT id, actor_account_id, action, target_type, target_id, outcome, before_data, after_data, occurred_at
FROM audit_logs
WHERE (target_type = 'MARKET_PRICE_OBSERVATION' AND target_id = 68)
   OR (target_type = 'CONSIGNMENT_RETURN_REQUEST' AND target_id = 1)
   OR (target_type = 'COMMISSION' AND target_id = 76)
ORDER BY id;
```

| `audit_logs.id` | Actor | `action` | `target_type` / `target_id` | `before_data` | `after_data` |
| :---: | :---: | :--- | :--- | :--- | :--- |
| `783` | `#5` | `CONSIGNMENT_RETURN_REQUESTED` | `CONSIGNMENT_RETURN_REQUEST` / `1` | `null` | `{"status": "PENDING", "photoCount": 2, "consignmentSaleId": 9}` |
| `796` | `#6` | `COMMISSION_RECORDED` | `COMMISSION` / `76` | `null` | `{"kind": "ADJUSTMENT", "reason": "Film Lab chấp nhận yêu cầu trả hàng ký gửi (BR-56)", "amountVnd": -50001, "consignmentReturnRequestId": 1}` |
| `797` | `#6` | `CONSIGNMENT_RETURN_ACCEPTED` | `CONSIGNMENT_RETURN_REQUEST` / `1` | `{"status": "PENDING"}` | `{"status": "ACCEPTED", "saleStatus": "RETURNED", "refundAmountVnd": 1000010}` |
| `798` | `#6` | `MARKET_OBSERVATION_ELIGIBILITY_UPDATED` | `MARKET_PRICE_OBSERVATION` / `68` | `{"eligibility": "ELIGIBLE"}` | `{"reason": "BR-56_RETURN_ACCEPTED", "saleId": 9, "returnedAt": "2026-12-29T16:48:03.006876744Z", "eligibility": "EXCLUDED", "returnRequestId": 1}` |

6. **Live `MINOLTA / SRT101` `SOLD_TRANSACTION` Valuation Pool Before vs. After Return:**

| Metric | Pre-Return (`n = 11`, incl. `#68`) | Post-Return (`n = 10`, `#68` `EXCLUDED`) | Expected Spec | Verdict |
| :--- | :---: | :---: | :---: | :---: |
| Eligible `SOLD_TRANSACTION` rows | `11` (`#38..#47` + `#68`) | **`10`** (`#38..#47`) | `10` | **PASS** |
| `Q1 / Q2 / Q3` (VND) | `1,075,000 / 1,200,000 / 1,325,000` | **`1,112,500 / 1,225,000 / 1,337,500`** | `1,112,500 / 1,225,000 / 1,337,500` | **PASS** |
| `IQR / D` | `250,000 / 0.2083` | **`225,000 / 0.1837`** | `225,000 / 0.1837` | **PASS** |
| `suggested_price_vnd` | `1,200,000` | **`1,225,000`** | `1,225,000` | **PASS** |
| `S_sample / S_recency` | `0.5500 / 0.8118` | **`0.5000 / 0.7930`** *(age +5.4h since Batch 3)* | `0.5000 / ~0.793x` | **PASS** |
| `S_conf` / Tier | `0.8143 (HIGH)` | **`0.7940 (HIGH)`** | `>= 0.75 (HIGH)` | **PASS** |

---

## 6. Part 4C — PostgreSQL Trigger & Constraint Probes (All Inside Rolled-Back `SAVEPOINT`s)

**Before & After Fingerprint Query (Identical Before and After — Zero Staging Mutation):**
```sql
SELECT (SELECT consignment_fee_rate FROM consignment_lab_settings WHERE film_lab_id = 1) AS lab1_fee,
       (SELECT commission_rate FROM consignment_sales WHERE id = 9) AS sale9_comm_rate,
       (SELECT suggested_price_vnd FROM reference_price_snapshots WHERE id = 10) AS snap10_suggested,
       (SELECT agreed_price_vnd FROM consignment_price_agreements WHERE id = 9) AS agr9_price,
       (SELECT price_vnd FROM price_offers WHERE id = 13) AS offer13_price,
       (SELECT overall_grade FROM condition_reports WHERE id = 18) AS report18_grade,
       (SELECT COUNT(*) FROM payment_gateway_events WHERE id = 35) AS pge35_exists,
       (SELECT MAX(id) FROM audit_logs) AS audit_max_id;
-- BEFORE: {lab1_fee=10.00, sale9_comm_rate=5.00, snap10_suggested=1225000, agr9_price=1200000, offer13_price=1500000, report18_grade=B, pge35_exists=1, audit_max_id=798}
-- AFTER:  {lab1_fee=10.00, sale9_comm_rate=5.00, snap10_suggested=1225000, agr9_price=1200000, offer13_price=1500000, report18_grade=B, pge35_exists=1, audit_max_id=798}
```

| Probe | Guard / Trigger | Verbatim SQL Executed Inside `SAVEPOINT ...; ROLLBACK TO SAVEPOINT ...` | `SQLState` | Exact PostgreSQL Error Message | Verdict |
| :---: | :--- | :--- | :---: | :--- | :---: |
| `P0` | `uq_commissions_return_adjustment` | `INSERT INTO commissions (kind, film_lab_id, consignment_sale_id, consignment_return_request_id, base_amount_vnd, rate_percent, amount_vnd, collection_mode, status, eligible_at, waiver_reason) SELECT kind, film_lab_id, consignment_sale_id, consignment_return_request_id, base_amount_vnd, rate_percent, amount_vnd, collection_mode, status, eligible_at, NULL FROM commissions WHERE id = 76;` | `23505` | `ERROR: duplicate key value violates unique constraint "uq_commissions_return_adjustment"` | **PASS** |
| `P1` | `ck_consignment_lab_settings_fee` | `UPDATE consignment_lab_settings SET consignment_fee_rate = 50.01 WHERE film_lab_id = 1;` | `23514` | `ERROR: new row for relation "consignment_lab_settings" violates check constraint "ck_consignment_lab_settings_fee"` | **PASS** |
| `P2` | `ck_consignment_sales_rate_sum` | `UPDATE consignment_sales SET commission_rate = 90.00 WHERE id = 9;` | `23514` | `ERROR: new row for relation "consignment_sales" violates check constraint "ck_consignment_sales_rate_sum"` | **PASS** |
| `P3` | `reference_price_snapshots_append_only` | `UPDATE reference_price_snapshots SET suggested_price_vnd = suggested_price_vnd + 1 WHERE id = 10;` | `P0001` | `ERROR: reference_price_snapshots is append-only: UPDATE is not allowed` | **PASS** |
| `P4` | `consignment_price_agreements_append_only` | `DELETE FROM consignment_price_agreements WHERE id = 9;` | `P0001` | `ERROR: consignment_price_agreements is append-only: DELETE is not allowed` | **PASS** |
| `P5` | `price_offers_immutable` | `UPDATE price_offers SET price_vnd = price_vnd + 1 WHERE id = 13;` | `P0001` | `ERROR: price_offers content cannot be edited (UC47)` | **PASS** |
| `P6` | `condition_reports_lock_after_publish` | `UPDATE condition_reports SET overall_grade = 'A' WHERE id = 18;` | `P0001` | `ERROR: condition_reports is immutable after listing publication (BR-51, BR-56)` | **PASS** |
| `P7a` | `payment_gateway_events_append_only` | `DELETE FROM payment_gateway_events WHERE id = 35;` | `P0001` | `ERROR: payment_gateway_events is append-only: DELETE is not allowed` | **PASS** |
| `P7b` | `audit_logs_read_only` | `UPDATE audit_logs SET reason = reason WHERE id = 798;` | `P0001` | `ERROR: audit_logs is append-only` | **PASS** |

---

## 7. Phần 4B-2 (Bổ sung Live trên `filmlink_staging`) — Trả hàng Trực tiếp tại Lab cho Đơn `PAY_AT_LAB` Đã Chốt Kỳ (`BILLED`, `BR-56`)

### 7.1. Thuộc nghiệp vụ nào
- **Use Cases & Business Rules:** `UC62` (đặt mua `PAY_AT_LAB`), `UC63` (bàn giao & thu tiền tại quầy), `UC64` (ghi nhận hoa hồng nền tảng `DEBT`), `UC66` & **`BR-56`** (trả hàng trong 7 ngày được Film Lab chấp nhận trực tiếp với `complaintId = null`), và cơ chế **Data Flywheel Invalidation** (`Wave 4`).
- **Bài toán thực tế:** Khi giao dịch `PAY_AT_LAB` đã bàn giao, hoa hồng nền tảng `5%` (`collection_mode = 'DEBT'`) đã được chốt vào kỳ công nợ (`status = 'BILLED'`, gắn `commission_debt_id`), sau đó người mua gửi yêu cầu trả hàng trong hạn 7 ngày và chủ Lab chấp nhận trực tiếp (không cần khiếu nại lên Admin). Hệ thống **không được sửa ngược** kỳ công nợ đã đóng, mà phải: (1) giữ nguyên dòng `SALE` `BILLED` gốc, (2) sinh đúng **1** dòng `ADJUSTMENT` âm (`-50,000 VND`, `status = 'OPEN'`, `waiver_reason IS NULL`, `complaint_id IS NULL`) để khấu trừ vào kỳ công nợ kế tiếp (idempotent), và (3) tự động loại trừ quan sát `INTERNAL_SALE` khỏi kho dữ liệu giá tham khảo (`ELIGIBLE -> EXCLUDED`).

### 7.2. Chạy thuật toán / luồng code nào
- **Chuỗi dịch vụ Spring:** `ConsignmentSaleServiceImpl.createPurchase(...)` (`PAY_AT_LAB` + `PICKUP_AT_LAB`) -> `ConsignmentSaleServiceImpl.recordHandover(...)` (`CommissionServiceImpl.recordForCompletedSale(...)` + `ConsignmentSaleCompletedEvent` `AFTER_COMMIT -> REQUIRES_NEW`) -> `ConsignmentReturnServiceImpl.createReturnRequest(...)` -> `ConsignmentReturnServiceImpl.acceptReturnRequest(...)` -> `CommissionServiceImpl.waiveSaleCommissionForReturn(saleId, returnRequestId, null, reason)` + `ConsignmentSaleReturnedEvent` (`AFTER_COMMIT -> REQUIRES_NEW` -> `MarketObservationServiceImpl.excludeObservationForReturnedSale(...)`).
- **Công thức chia tiền & hoàn hoa hồng (`Algo 7`, `RoundingMode.HALF_UP`):**
  - `consignment_fee_vnd = round_HALF_UP(1,000,000 × 10.00 / 100) = 100,000 VND`
  - `commission_vnd = round_HALF_UP(1,000,000 × 5.00 / 100) = 50,000 VND`
  - `seller_payout_vnd = 1,000,000 - 100,000 - 50,000 = 850,000 VND`
  - Khi `existing.status == BILLED`: `adjustment.amount_vnd = -existing.amount_vnd = -50,000 VND`, `collection_mode = DEBT`, `status = OPEN`, `commission_debt_id = NULL`, `waiver_reason = NULL` (tuân thủ `ck_commissions_waiver`).

### 7.3. Dữ liệu đầu vào thực tế (quét từ server `filmlink_staging`) & Câu lệnh SQL liên quan
- **Tài khoản & thiết bị:** `Lab #1` (chủ `#6`, phí Lab `10%`, hoa hồng sàn `5%`), `Seller #1`, `Buyer #5`, `Admin #2`. Thiết bị mới gắn nhãn `[AUDIT_RPE_B4_EXTRA] Pentax MX` (`booking #27`, `item #27`, `normalized_model = 'MX'`, `report #23` hạng `B` đạt `6/6` `PASS`, `offer #23`, `listing #10`, `sale #10` mã `CSL4JT07NYUK1`) — tách biệt hoàn toàn với tập `MINOLTA / SRT101` (`10` dòng `SOLD`).
- **Câu lệnh SQL nguyên văn tạo kỳ công nợ cô lập `PAID` (`2020-01-01`) & chuyển duy nhất dòng hoa hồng `#79` sang `BILLED` (không chạm kỳ công nợ thật của `Lab #1` và không tạo nợ quá hạn `UNPAID`):**
```sql
INSERT INTO filmlink_staging.commission_debts
  (film_lab_id, billing_period, due_date, total_amount_vnd, paid_amount_vnd, status, settled_at, settled_by_account_id, created_at, updated_at)
VALUES (1, DATE '2020-01-01', DATE '2020-02-10', 50000, 50000, 'PAID', NOW(), 2, NOW(), NOW())
RETURNING id;
-- => id = 4

UPDATE filmlink_staging.commissions
SET status = 'BILLED', commission_debt_id = 4, updated_at = NOW()
WHERE id = 79;
-- => 1 row updated
```

### 7.4. Ánh xạ dữ liệu vào từng tham số & Ý nghĩa
| Tham số / Cột | Nguồn dữ liệu thực tế | Giá trị được gán | Ý nghĩa nghiệp vụ |
| :--- | :--- | :--- | :--- |
| `consignment_sales.id` / `payment_method` | `sale #10` (`CSL4JT07NYUK1`) | `10` / `PAY_AT_LAB` | Giao dịch thu tiền trực tiếp tại quầy Lab #1 |
| `item_price_vnd` / `commission_rate` | `sale #10` | `1,000,000` / `5.00%` | Cơ sở tính hoa hồng nền tảng `DEBT` |
| `commission_debts.id` / `status` | Kỳ cô lập `2020-01-01` | `#4` / `PAID` | Đáp ứng `ck_commissions_billing` và tránh khóa nợ quá hạn cho Lab #1 |
| `commissions.id = 79` | Hoa hồng gốc `SALE` | `status = 'BILLED'`, `amount_vnd = 50,000` | Hoa hồng đã chốt kỳ công nợ, bất biến khi trả hàng |
| `consignment_return_requests.id` | Yêu cầu trả hàng 7 ngày của `Buyer #5` | `#2` (`status = 'ACCEPTED'`, `complaint_id = NULL`) | Lab #1 chấp nhận trực tiếp không qua khiếu nại Admin |
| `market_price_observations.id` | Flywheel `INTERNAL_SALE` | `#93` (`PENTAX / MX`, `1,000,000`) | Quan sát giá bán nội bộ cần bị loại trừ sau khi hoàn trả |

### 7.5. Truy vết thế số từng bước & Đầu ra thực tế trên DB
1. **Bàn giao (`recordHandover`):** `1,000,000 = 100,000 (Lab) + 50,000 (Platform DEBT/OPEN) + 850,000 (Seller)`. Flywheel tự động nạp `market_price_observations #93` (`SOLD_TRANSACTION`, `INTERNAL_SALE`, `PENTAX / MX`, `1,000,000`, `ELIGIBLE`).
2. **Chốt kỳ cô lập (`BILLED`):** `commission #79` chuyển `OPEN -> BILLED` gắn `commission_debt_id = 4` (`PAID`).
3. **Lab #1 chấp nhận trả hàng `#2` (`complaintId = null`) & phát lại idempotency (`waiveSaleCommissionForReturn` lần 2):**
   - `commissions` (`SELECT ... WHERE consignment_sale_id = 10 ORDER BY id ASC`):
     - `#79`: `{kind=SALE, collection_mode=DEBT, status=BILLED, base_amount_vnd=1000000, rate_percent=5.00, amount_vnd=50000, commission_debt_id=4, consignment_return_request_id=null, complaint_id=null, waiver_reason=null}`
     - `#80`: `{kind=ADJUSTMENT, collection_mode=DEBT, status=OPEN, base_amount_vnd=1000000, rate_percent=5.00, amount_vnd=-50000, commission_debt_id=null, consignment_return_request_id=2, complaint_id=null, waiver_reason=null}`
   - `market_price_observations #93`: `{id=93, consignment_sale_id=10, brand=PENTAX, normalized_model=MX, observed_price_vnd=1000000, eligibility=EXCLUDED, updated_at=2026-12-30 01:56:51.282837}`
   - `audit_logs #827` (`COMMISSION_RECORDED`, `target_id=80`): `after_data = {"kind": "ADJUSTMENT", "reason": "Film Lab chấp nhận yêu cầu trả hàng ký gửi (BR-56)", "amountVnd": -50000, "consignmentReturnRequestId": 2}`
   - `audit_logs #829` (`MARKET_OBSERVATION_ELIGIBILITY_UPDATED`, `target_id=93`): `before_data = {"eligibility": "ELIGIBLE"}`, `after_data = {"reason": "BR-56_RETURN_ACCEPTED", "saleId": 10, "eligibility": "EXCLUDED", "returnRequestId": 2}`
   - Kiểm tra hậu kiểm: `Lab #1` có **`0`** nợ kiểm thử quá hạn `UNPAID` (`2020-01-01`), và tập chuẩn `MINOLTA / SRT101` (`SOLD_TRANSACTION`, `ELIGIBLE`) giữ nguyên đúng **`10`** dòng.

### 7.6. Kết luận con số & Đánh giá đúng/sai nghiệp vụ
- **Kết luận:** **ĐÚNG NGHIỆP VỤ (PASS)** — Luồng trả hàng trực tiếp tại Lab cho đơn `PAY_AT_LAB` đã `BILLED` bảo toàn tuyệt đối kỳ công nợ đã đóng (`#79` bất biến), sinh đúng 1 dòng bù trừ âm `-50,000 VND` (`#80`, `waiver_reason IS NULL`, idempotent khi gọi lại), và kích hoạt Flywheel hạ quan sát `#93` sang `EXCLUDED` đầy đủ dấu vết `audit_logs`.

---

## 8. Phần 4C (Bổ sung Live trên `filmlink_staging`) — Neo Trách nhiệm Bồi thường Mất/Hư hỏng tại Lab (`BR-50`)

### 8.1. Thuộc nghiệp vụ nào
- **Use Cases & Business Rules:** **`BR-50`** & `P-13` (Film Lab báo mất hoặc hư hỏng thiết bị ký gửi trong quá trình lưu giữ tại Lab).
- **Bài toán thực tế:** Khi thiết bị bị mất/hư hỏng tại Lab, mức bồi thường (`compensation_amount_vnd`) phải neo chính xác vào **phiên bản thỏa thuận giá mới nhất** (`consignment_price_agreements` `v2` sau giảm giá, không lấy giá cũ `v1`), đồng thời tự động gỡ tin đăng đang mở bán (`REMOVED`). Ngược lại, nếu thiết bị gặp sự cố ngay sau khi check-in trước lúc chốt giá (`agreed_price_vnd IS NULL`, chưa có thỏa thuận nào), nghiệp vụ phải đóng trạng thái `LOST_OR_DAMAGED` an toàn (không `NullPointerException`) và giữ `compensation_amount_vnd = NULL`.

### 8.2. Chạy thuật toán / luồng code nào
- **Method:** `ConsignmentSaleServiceImpl.markItemLostOrDamaged(itemId, request, ownerAccount)` -> `resolveCompensationAnchor(item)`:
  ```text
  compensation_amount_vnd =
    latest(consignment_price_agreements.agreed_price_vnd ORDER BY version_number DESC)
      ?? consignment_items.agreed_price_vnd
      ?? NULL
  ```
- Cập nhật `consignment_items.status = LOST_OR_DAMAGED`, `closing_reason = LOST_OR_DAMAGED_AT_LAB`, `compensation_amount_vnd`, gỡ tin đăng liên kết sang `REMOVED` (nếu có), và ghi `audit_logs` (`CONSIGNMENT_ITEM_LOST_OR_DAMAGED`).

### 8.3. Dữ liệu đầu vào thực tế (quét từ server `filmlink_staging`) & Câu lệnh SQL liên quan
- **Item 4C-1 (`#28` — đã chốt giá `v1 -> v2` & mở bán):** `[AUDIT_RPE_B4_EXTRA] Canon F-1` (`booking #28`, `report #24` hạng `A`, `offer #24` chốt `v1 = 9,500,000 VND` -> `agreement #13`, xuất bản `listing #11`, đề xuất & chấp nhận giảm giá `offer #25` `v2 = 8,800,000 VND` -> `agreement #14`).
- **Item 4C-2 (`#29` — mới check-in, chưa chốt giá):** `[AUDIT_RPE_B4_EXTRA] Minolta X-700` (`booking #29`, trạng thái `AWAITING_INSPECTION`, `agreed_price_vnd = NULL`, `0` dòng `consignment_price_agreements`).
- **Câu lệnh SQL kiểm chứng thực thi live:**
```sql
SELECT * FROM filmlink_staging.consignment_price_agreements
WHERE consignment_item_id = 28 ORDER BY version_number ASC;

SELECT ci.id, ci.item_name, ci.status, ci.closing_reason, ci.agreed_price_vnd, ci.compensation_amount_vnd,
       cl.id AS listing_id, cl.status AS listing_status
FROM filmlink_staging.consignment_items ci
LEFT JOIN filmlink_staging.consignment_listings cl ON cl.consignment_item_id = ci.id
WHERE ci.id IN (28, 29) ORDER BY ci.id ASC;

SELECT id, actor_account_id, action, target_type, target_id, reason, before_data, after_data, occurred_at
FROM filmlink_staging.audit_logs
WHERE action = 'CONSIGNMENT_ITEM_LOST_OR_DAMAGED' AND target_id IN (28, 29) ORDER BY id ASC;
```

### 8.4. Ánh xạ dữ liệu vào từng tham số & Ý nghĩa
| Tham số / Cột | Nguồn dữ liệu thực tế | Giá trị được gán | Ý nghĩa nghiệp vụ |
| :--- | :--- | :--- | :--- |
| `agreement #13` (`v1`) | `Item #28` (`offer #24`) | `9,500,000 VND` | Mức giá thỏa thuận ban đầu trước khi giảm giá |
| `agreement #14` (`v2`) | `Item #28` (`offer #25`) | `8,800,000 VND` | Phiên bản giá thỏa thuận mới nhất dùng làm neo bồi thường |
| `Item #28` `compensation_amount_vnd` | `resolveCompensationAnchor(item #28)` | `8,800,000 VND` | Neo đúng theo `v2` (`8,800,000`), không lấy `v1` (`9,500,000`) |
| `listing #11` `status` | Tin đăng đang `ON_SALE` của `Item #28` | `REMOVED` | Tự động gỡ khỏi sàn để ngăn người mua đặt mua thiết bị đã mất/hỏng |
| `Item #29` `agreed_price_vnd` | Thiết bị mới check-in (`AWAITING_INSPECTION`) | `NULL` | Chưa phát sinh thỏa thuận giá song phương |
| `Item #29` `compensation_amount_vnd` | `resolveCompensationAnchor(item #29)` | `NULL` | Xử lý an toàn không NPE, chuyển Admin/hai bên thương lượng theo `BR-50` |

### 8.5. Truy vết thế số từng bước & Đầu ra thực tế trên DB
1. **Item 4C-1 (`#28`):**
   - Trước sự cố: `consignment_price_agreements` có `[#13: v1 = 9,500,000, #14: v2 = 8,800,000]`.
   - Sau `markItemLostOrDamaged(28)`:
     - `consignment_items #28`: `{id=28, item_name=[AUDIT_RPE_B4_EXTRA] Canon F-1, status=LOST_OR_DAMAGED, closing_reason=LOST_OR_DAMAGED_AT_LAB, agreed_price_vnd=8800000, compensation_amount_vnd=8800000, listing_id=11, listing_status=REMOVED}`
     - `audit_logs #839`: `before_data = {"itemStatus": "LISTED"}`, `after_data = {"itemStatus": "LOST_OR_DAMAGED", "closingReason": "LOST_OR_DAMAGED_AT_LAB", "compensationAmountVnd": 8800000}`
2. **Item 4C-2 (`#29`):**
   - Sau `markItemLostOrDamaged(29)`:
     - `consignment_items #29`: `{id=29, item_name=[AUDIT_RPE_B4_EXTRA] Minolta X-700, status=LOST_OR_DAMAGED, closing_reason=LOST_OR_DAMAGED_AT_LAB, agreed_price_vnd=null, compensation_amount_vnd=null}`
     - `audit_logs #842`: `before_data = {"itemStatus": "AWAITING_INSPECTION"}`, `after_data = {"itemStatus": "LOST_OR_DAMAGED", "closingReason": "LOST_OR_DAMAGED_AT_LAB"}`

### 8.6. Kết luận con số & Đánh giá đúng/sai nghiệp vụ
- **Kết luận:** **ĐÚNG NGHIỆP VỤ (PASS)** — `BR-50` neo bồi thường chính xác tuyệt đối vào phiên bản thỏa thuận giá mới nhất (`v2 = 8,800,000 VND`), tự động gỡ tin đăng `REMOVED`, xử lý an toàn `NULL` khi thiết bị hư hỏng trước khi chốt giá (`Item #29`, không NPE), và ghi nhận đầy đủ `audit_logs` (`#839`, `#842`).

---

## 9. Sign-Off
All Batch 4 checks (**Part 4A**, **Part 4B-1 Online `SETTLED`**, **Part 4B-2 `PAY_AT_LAB BILLED`**, **Part 4C `BR-50` Loss/Damage**, and **9/9 PostgreSQL Trigger/Constraint Rolled-Back Savepoint Probes**) passed with **`TOTAL FAILED CHECKS = 0`** on live PostgreSQL 18.6 (`filmlink_staging`), all temporarily modified `system_parameters` are verified back at their exact baseline values, `Lab #1` has `0` overdue `UNPAID` audit debts, the `MINOLTA / SRT101` `10`-row `SOLD_TRANSACTION` benchmark pool remains untouched, and the critical `ck_commissions_waiver` defect in `CommissionServiceImpl` has been permanently fixed and covered by unit + live PostgreSQL regression verification.
