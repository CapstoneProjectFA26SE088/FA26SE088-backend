# FilmLink Reference Price Engine — Batch 1: Deep Row-Level Scan, Real-Data Business Audit & Non-Destructive Backfill (`filmlink_staging`)

**Execution Date:** 2026-12-29  
**Target Environment (Masked):** `***.postgres.database.azure.com:5432` | Database `filmlink` | Schema `filmlink_staging` | `PostgreSQL 18.6` | `sslmode=require`  
**Strict Batch 1 Guardrails Enforced:**
- Connected **exclusively** to the remote Azure staging database (`filmlink_staging`); resolved `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`, `DB_SSL` at runtime inside temporary scratch runners without modifying `.env` or `application.yml` and without printing/logging any credentials or PII.
- Created **zero** synthetic consignment items, **zero** synthetic price offers, and **zero** synthetic `ASKING_LISTING` rows (`CHECK_synthetic_asking_rows_created = 0`, `CHECK_reference_price_snapshots_count = 0`, `CHECK_price_exception_reviews_count = 0`).
- Touched **zero** unrelated tables (`service_orders`, unrelated `payments`, `user_accounts` credentials) and altered **zero** prices, statuses, or `condition_reports` (`IMMUTABLE_GUARD_CHECK = PASS`).

---

## Executive Summary

| Audit / Backfill Area | Result | Verified Counts / Key Outcome |
|---|---|---|
| **Step 1A — Row-Level Scan (Read-Only, `transaction_read_only = on`)** | **PASS** | 14 `consignment_items`, 10 `condition_reports`, 60 `condition_report_checks`, 10 `price_offers`, 8 `consignment_listings`, 7 `consignment_sales`, 5 `consignment_handovers`, 5 `SALE` `commissions`, 0 `consignment_return_requests`. |
| **Step 1B — Dry-Run `AssetIdentityNormalizerImpl`** | **BUG FOUND & FIXED** | Real staging dry-run caught a real combo-detection bug: all 5 real `"Body + Lens"` staging items (`#4, #6, #7, #8, #9`) returned `isComboBundle = false` because they use `" + "` without the literal word `"lens"`. Fixed via `PLUS_COMBO_PATTERN` + regression test `TC-RPE-L1-06` (`67/67` pricing unit tests & Checkstyle pass). |
| **Step 1C — Dry-Run `ConditionReportValuationProfileExtractor`** | **PASS** | `10/10` reports extracted cleanly (`5` Grade A, `5` Grade B; all `WORKING`, `hasOpticalDefect = false`), `10/10` exact `6/6` check-code compatibility with `item_type` (`0` incompatible codes). |
| **Step 1D — 1-VND Conservation & `GUARD-51/52/62`** | **PASS** | `7/7` sales pass exact `BigDecimal` `HALF_UP` 1-VND split conservation & `r_lab + r_platform = 15% < 100%`; `8/8` listings match `agreed_price_vnd`; `5/5` completed sales link to `consignment_handovers` + `SETTLED` `SALE` commissions. |
| **Step 2.1 — Normalize `consignment_items` (Mutable)** | **EXECUTED & VERIFIED** | `14/14` existing items updated (`brand`, `model_name`, `normalized_model`, `lens_mount`, `is_combo_bundle`); `unnormalized_items = 0`. |
| **Step 2.2 — Backfill 5 `COMPLETED` Sales into `market_price_observations` (Mutable)** | **EXECUTED & VERIFIED** | `5/5` real sales (`#1, #2, #3, #4, #6`) inserted as `SOLD_TRANSACTION / INTERNAL_SALE / ELIGIBLE`; `completed_sales_missing_mpo = 0`. |
| **Step 2.3 — Backfill v1 `consignment_price_agreements` (Append-Only)** | **EXECUTED & VERIFIED** | `8/8` historical `ACCEPTED` offers (`#1–#6, #8, #9`) inserted as immutable `version_number = 1` (`0` skipped; `accepted_offers_missing_cpa_v1 = 0`). |

---

## 1. Step 1: Deep Row-Level Inventory (Read-Only, Zero PII)

### 1.1 All 14 `consignment_items` (Pre-Backfill Snapshot)

All 14 real items reside at **Lab `#1`** (`owner_account_id = 6`, `Quận 3, TP. Hồ Chí Minh`). Pre-backfill, `brand`, `model_name`, `normalized_model`, `variant`, `lens_mount`, and `compensation_amount_vnd` were `NULL` on `14/14` rows, and `is_combo_bundle` was `false` on `14/14` rows.

| Item ID | Booking ID (`code`) | Lab ID | Seller ID | `item_type` | `item_name` | `status` | `desired_price_vnd` | `agreed_price_vnd` | `closing_reason` | Photos (`total = insp + seller`) |
|---:|---|---:|---:|---|---|---|---:|---:|---|---|
| 1 | `1` (`CBK8GD751JD7F`) | 1 | 5 | `CAMERA_BODY` | `Nikon FM2 Silver` | `AWAITING_INSPECTION` | `3,200,000` | `NULL` | `NULL` | `0 (0 + 0)` |
| 2 | `2` (`CBKFB44J27W63`) | 1 | 5 | `LENS` | `Nikkor 50mm f/1.4 AI-S` | `CANCELLED` | `1,800,000` | `NULL` | `BOOKING_MISSED` | `0 (0 + 0)` |
| 3 | `3` (`CBDM01`) | 1 | 5 | `CAMERA_BODY` | `Leica M6 Classic 0.72 Chrome` | `SOLD` | `48,000,000` | `48,000,000` | `NULL` | `5 (4 + 1)` |
| 4 | `4` (`CBDM02`) | 1 | 5 | `CAMERA_BODY` | `Canon AE-1 Program + FD 50mm f/1.4` | `SOLD` | `4,500,000` | `4,500,000` | `NULL` | `5 (4 + 1)` |
| 5 | `5` (`CBDM03`) | 1 | 5 | `CAMERA_BODY` | `Contax T2 Titanium Silver` | `SOLD` | `24,000,000` | `24,000,000` | `NULL` | `5 (4 + 1)` |
| 6 | `6` (`CBDM04`) | 1 | 5 | `CAMERA_BODY` | `Nikon FM2n Black + Nikkor 50mm f/1.8` | `SOLD` | `6,800,000` | `6,800,000` | `NULL` | `5 (4 + 1)` |
| 7 | `7` (`CBDM05`) | 1 | 5 | `CAMERA_BODY` | `Olympus OM-1n + Zuiko 50mm f/1.8` | `LISTED` | `4,200,000` | `4,200,000` | `NULL` | `5 (4 + 1)` |
| 8 | `8` (`CBDM06`) | 1 | 5 | `CAMERA_BODY` | `Minolta X-700 + MD 50mm f/1.7` | `LISTED` | `3,400,000` | `3,400,000` | `NULL` | `5 (4 + 1)` |
| 9 | `9` (`CBDM07`) | 1 | 5 | `CAMERA_BODY` | `Pentax K1000 SE + SMC 50mm f/2` | `AWAITING_COLLECTION` | `3,200,000` | `NULL` | `EXPIRED_NO_RESPONSE` | `5 (4 + 1)` |
| 10 | `10` (`CBDM08`) | 1 | 5 | `CAMERA_BODY` | `Rolleiflex 3.5F Planar 75mm` | `AWAITING_INSPECTION` | `28,000,000` | `NULL` | `NULL` | `1 (0 + 1)` |
| 11 | `11` (`CBKCUBXC9QTPP`) | 1 | 29 | `LENS` | `Canon E50 90%` | `SOLD` | `2,500,000` | `3,500,000` | `NULL` | `4 (4 + 0)` |
| 12 | `12` (`CBKXY556HP9QJ`) | 1 | 34 | `LENS` | `Canon Lens` | `LISTED` | `NULL` | `1,000,000` | `NULL` | `4 (4 + 0)` |
| 13 | `13` (`CBKMJSKX32STV`) | 1 | 1 | `CAMERA_BODY` | `Sony Body` | `AWAITING_INSPECTION` | `3,000,000` | `NULL` | `NULL` | `0 (0 + 0)` |
| 14 | `14` (`CBKTS8U1XQHU0`) | 1 | 1 | `LENS` | `OEM lens` | `AWAITING_COLLECTION` | `200,000` | `NULL` | `EXPIRED_NO_RESPONSE` | `4 (4 + 0)` |

### 1.2 All 10 `condition_reports` & 60 `condition_report_checks` + Extractor Dry-Run

Ran actual production [`ConditionReportValuationProfileExtractor.java`](file:///run/media/tfat/CEAC9850AC983545/Capstone%20Project/FA26SE088-backend/src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/ConditionReportValuationProfileExtractor.java) over all 10 live reports and verified strict `ConditionCheckCode` compatibility against each parent `item_type`:

| Report ID | Item ID (`item_type`) | `conclusion` | `overall_grade` | `corrected_item_name` | Exact `(check_code, result)` Set (`6/6`) | Extracted Profile `(Grade, FunctionalStatus, OpticalDefect)` | `item_type` Compatibility |
|---:|---|---|---|---|---|---|---|
| 1 | `3` (`CAMERA_BODY`) | `ACCEPTED` | `A` | `NULL` | `BATTERY_COMPARTMENT=PASS, FRAME_COUNTER=PASS, LIGHT_METERING=PASS, LIGHT_SEALS=PASS, MIRROR=PASS, SHUTTER=PASS` | `(A, WORKING, false)` | **PASS (`6/6`)** |
| 2 | `4` (`CAMERA_BODY`) | `ACCEPTED` | `B` | `NULL` | Same 6 `CAMERA_BODY` codes, all `PASS` | `(B, WORKING, false)` | **PASS (`6/6`)** |
| 3 | `5` (`CAMERA_BODY`) | `ACCEPTED` | `A` | `NULL` | Same 6 `CAMERA_BODY` codes, all `PASS` | `(A, WORKING, false)` | **PASS (`6/6`)** |
| 4 | `6` (`CAMERA_BODY`) | `ACCEPTED` | `A` | `NULL` | Same 6 `CAMERA_BODY` codes, all `PASS` | `(A, WORKING, false)` | **PASS (`6/6`)** |
| 5 | `7` (`CAMERA_BODY`) | `ACCEPTED` | `A` | `NULL` | Same 6 `CAMERA_BODY` codes, all `PASS` | `(A, WORKING, false)` | **PASS (`6/6`)** |
| 6 | `8` (`CAMERA_BODY`) | `ACCEPTED` | `B` | `NULL` | Same 6 `CAMERA_BODY` codes, all `PASS` | `(B, WORKING, false)` | **PASS (`6/6`)** |
| 7 | `9` (`CAMERA_BODY`) | `ACCEPTED` | `B` | `NULL` | Same 6 `CAMERA_BODY` codes, all `PASS` | `(B, WORKING, false)` | **PASS (`6/6`)** |
| 8 | `12` (`LENS`) | `ACCEPTED` | `B` | `NULL` | `APERTURE=PASS, FOCUS_RING=PASS, FUNGUS=PASS, HAZE=PASS, MOUNT=PASS, SCRATCHES=PASS` | `(B, WORKING, false)` | **PASS (`6/6`)** |
| 9 | `11` (`LENS`) | `ACCEPTED` | `B` | `canon 6e` | Same 6 `LENS` codes, all `PASS` | `(B, WORKING, false)` | **PASS (`6/6`)** |
| 10 | `14` (`LENS`) | `ACCEPTED` | `A` | `NULL` | Same 6 `LENS` codes, all `PASS` | `(A, WORKING, false)` | **PASS (`6/6`)** |

### 1.3 Full Linkage Chain: `price_offers` (10), `consignment_listings` (8), `consignment_sales` (7), Handovers (5), `SALE` Commissions (5)

#### `price_offers` (10 rows — all `purpose = INITIAL`, `round = 1`, `offered_by_party = LAB`, `offered_by_account_id = 6`, `reference_snapshot_id = NULL`)

| Offer ID | Item ID (`status`) | Seller ID | `price_vnd` | `status` | `responded_at` (UTC) | Matches `item.agreed_price_vnd` & `price_agreed_at` | Backfill v1 Eligible? |
|---:|---|---:|---:|---|---|---|---|
| 1 | `3` (`SOLD`) | 5 | `48,000,000` | `ACCEPTED` | `2026-11-07 04:06:06.552492` | Exact match | **YES (`v1`)** |
| 2 | `4` (`SOLD`) | 5 | `4,500,000` | `ACCEPTED` | `2026-11-14 04:06:06.552492` | Exact match | **YES (`v1`)** |
| 3 | `5` (`SOLD`) | 5 | `24,000,000` | `ACCEPTED` | `2026-11-23 04:06:06.552492` | Exact match | **YES (`v1`)** |
| 4 | `6` (`SOLD`) | 5 | `6,800,000` | `ACCEPTED` | `2026-11-30 04:06:06.552492` | Exact match | **YES (`v1`)** |
| 5 | `7` (`LISTED`) | 5 | `4,200,000` | `ACCEPTED` | `2026-11-27 04:06:18.779775` | Exact match | **YES (`v1`)** |
| 6 | `8` (`LISTED`) | 5 | `3,400,000` | `ACCEPTED` | `2026-11-29 04:06:18.779775` | Exact match | **YES (`v1`)** |
| 7 | `9` (`AWAITING_COLLECTION`) | 5 | `3,200,000` | `EXPIRED` | `2026-12-20 14:20:03.867813` | `agreed = NULL` | No (`EXPIRED`) |
| 8 | `12` (`LISTED`) | 34 | `1,000,000` | `ACCEPTED` | `2026-12-11 00:48:33.206410` | Exact match | **YES (`v1`)** |
| 9 | `11` (`SOLD`) | 29 | `3,500,000` | `ACCEPTED` | `2026-12-11 03:19:54.015311` | Exact match | **YES (`v1`)** |
| 10 | `14` (`AWAITING_COLLECTION`) | 1 | `150,000` | `EXPIRED` | `2026-12-20 14:20:03.867813` | `agreed = NULL` | No (`EXPIRED`) |

#### `consignment_listings` (8 rows — `GUARD-52` Check)

| Listing ID | Item ID (`item_status`) | `status` | `price_vnd` | Matches `agreed_price_vnd` | `consignment_started_at` -> `expires_at` (60d Window) |
|---:|---|---|---:|---|---|
| 1 | `3` (`SOLD`) | `SOLD` | `48,000,000` | `true` | `2026-11-07` -> `2027-01-06` |
| 2 | `4` (`SOLD`) | `SOLD` | `4,500,000` | `true` | `2026-11-14` -> `2027-01-13` |
| 3 | `5` (`SOLD`) | `SOLD` | `24,000,000` | `true` | `2026-11-23` -> `2027-01-22` |
| 4 | `6` (`SOLD`) | `SOLD` | `6,800,000` | `true` | `2026-11-30` -> `2027-01-29` |
| 5 | `7` (`LISTED`) | `ON_SALE` | `4,200,000` | `true` | `2026-11-27` -> `2027-01-26` |
| 6 | `8` (`LISTED`) | `ON_SALE` | `3,400,000` | `true` | `2026-11-29` -> `2027-01-28` |
| 7 | `12` (`LISTED`) | `ON_SALE` | `1,000,000` | `true` | `2026-12-11` -> `2027-02-09` |
| 8 | `11` (`SOLD`) | `SOLD` | `3,500,000` | `true` | `2026-12-11` -> `2027-02-09` |

#### `consignment_sales` (7 rows — 1-VND Conservation & `GUARD-51` / `GUARD-62` Check)

All 7 sales are `ONLINE` at Lab `#1` (`Quận 3`), with `consignment_fee_rate = 10.00%`, `commission_rate = 5.00%` (`sum = 15.00% < 100%`). `consignment_return_requests = 0`.

| Sale ID (`code`) | Listing / Item | Buyer ID | `status` | `item_price_vnd` | `consignment_fee_vnd` (10%) | `commission_vnd` (5%) | `seller_payout_vnd` (85%) | 1-VND Exact (`HALF_UP`) | Handover (`occurred_at`, photos) | Commission (`id / status / amt`) |
|---:|---|---:|---|---:|---:|---:|---:|---|---|---|
| `1` (`CSDM01`) | `L#1 / I#3` | 12 | `COMPLETED` | `48,000,000` | `4,800,000` | `2,400,000` | `40,800,000` | **PASS** | `CH#1` (`2026-11-15 04:06:06`, 2 photos) | `#61 / SETTLED / 2,400,000` |
| `2` (`CSDM02`) | `L#2 / I#4` | 12 | `COMPLETED` | `4,500,000` | `450,000` | `225,000` | `3,825,000` | **PASS** | `CH#2` (`2026-11-22 04:06:06`, 2 photos) | `#62 / SETTLED / 225,000` |
| `3` (`CSDM03`) | `L#3 / I#5` | 12 | `COMPLETED` | `24,000,000` | `2,400,000` | `1,200,000` | `20,400,000` | **PASS** | `CH#3` (`2026-12-01 04:06:06`, 2 photos) | `#63 / SETTLED / 1,200,000` |
| `4` (`CSDM04`) | `L#4 / I#6` | 12 | `COMPLETED` | `6,800,000` | `680,000` | `340,000` | `5,780,000` | **PASS** | `CH#4` (`2026-12-08 04:06:06`, 2 photos) | `#64 / SETTLED / 340,000` |
| `6` (`CSL423MGBS688`) | `L#8 / I#11` | 5 | `COMPLETED` | `3,500,000` | `350,000` | `175,000` | `2,975,000` | **PASS** | `CH#5` (`2026-12-11 03:29:58`, 2 photos) | `#71 / SETTLED / 175,000` |
| `7` (`CSLY9T46ZNKJ5`) | `L#7 / I#12` | 7 | `CANCELLED` | `1,000,000` | `100,000` | `50,000` | `850,000` | **PASS** | None (`0` photos) | None |
| `8` (`CSLLXD2TC8CAJ`) | `L#7 / I#12` | 1 | `CANCELLED` | `1,000,000` | `100,000` | `50,000` | `850,000` | **PASS** | None (`0` photos) | None |

---

## 2. Step 1 Dry-Run: `AssetIdentityNormalizerImpl` Audit & Real-Data Edge Cases

### 2.1 Production Defect Discovered & Fixed Before Backfill

During the read-only dry-run of [`AssetIdentityNormalizerImpl.java`](file:///run/media/tfat/CEAC9850AC983545/Capstone%20Project/FA26SE088-backend/src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/AssetIdentityNormalizerImpl.java) against the 14 real staging items, **all 5 real body+lens combo items** (`#4, #6, #7, #8, #9`) were misclassified as **`isComboBundle = false`**:
- `#4`: `"Canon AE-1 Program + FD 50mm f/1.4"` -> **Before fix:** `combo = false`
- `#6`: `"Nikon FM2n Black + Nikkor 50mm f/1.8"` -> **Before fix:** `combo = false`
- `#7`: `"Olympus OM-1n + Zuiko 50mm f/1.8"` -> **Before fix:** `combo = false`
- `#8`: `"Minolta X-700 + MD 50mm f/1.7"` -> **Before fix:** `combo = false`
- `#9`: `"Pentax K1000 SE + SMC 50mm f/2"` -> **Before fix:** `combo = false`

**Root Cause:** `AssetIdentityNormalizerImpl.isComboBundle()` checked `&`, literal phrases (`"+ len"`, `"+ lens"`, `"kèm"`, `"đi kèm"`, `"with lens"`, `"combo"`), and 2+ `KNOWN_BRANDS`, missing real marketplace `"Body + <Lens Spec>"` titles that omit the literal word `"lens"` (`+ FD 50mm`, `+ Nikkor 50mm`, `+ Zuiko 50mm`, `+ MD 50mm`, `+ SMC 50mm`).

**Fix Applied & Verified:**
- Added `PLUS_COMBO_PATTERN = Pattern.compile("\\s\\+\\s")` to [`AssetIdentityNormalizerImpl.java`](file:///run/media/tfat/CEAC9850AC983545/Capstone%20Project/FA26SE088-backend/src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/AssetIdentityNormalizerImpl.java) (`isComboBundle` returns `true` for `" + "` when not fixed-lens whitelisted, matching `"&"` semantics without false-matching single-model names like `"Nikon FM2n"` or `"Contax T2"`).
- Added parameterized regression test `TC-RPE-L1-06` in [`AssetIdentityNormalizerImplTest.java`](file:///run/media/tfat/CEAC9850AC983545/Capstone%20Project/FA26SE088-backend/src/test/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/AssetIdentityNormalizerImplTest.java).
- Re-ran Maven verification (`checkstyle:check test -Djacoco.skip=true -DforkCount=0 "-Dtest=com.fa26se088.filmlink.service.marketplace.pricing.**"`): **0 Checkstyle violations, 67/67 tests passed**.

### 2.2 Staging Naming Edge Cases Identified (Documented for Future Hygiene)

1. **Inspector-Corrected Item Name (`#11`):** Seller entered `"Canon E50 90%"` (note percentage condition marker `90%`), while Lab inspector set `condition_reports.corrected_item_name = "canon 6e"`. Matching `ConsignmentInspectionServiceImpl` and `MarketObservationServiceImpl.resolveFlywheelRawModel()`, normalization used `"canon 6e"` -> `brand = CANON`, `model_name = "6e"`, `normalized_model = "6E"`.
2. **Fixed-Lens Models Outside Current V4 Whitelist (`#5`, `#10`):** `"Contax T2 Titanium Silver"` (fixed 38mm compact) and `"Rolleiflex 3.5F Planar 75mm"` (fixed 75mm TLR) are fixed-lens cameras not yet listed in `FIXED_LENS_WHITELIST_KEYS` (`fixedLensWhitelisted = false`). Because neither has a lens mount or combo keyword, both normalized cleanly with `lens_mount = NULL` and `is_combo_bundle = false`.
3. **Generic Placeholder Titles Without Model Identifiers (`#12`, `#13`, `#14`):**
   - `#12` (`"Canon Lens"`) -> `brand = CANON`, `model_name = NULL`, `normalized_model = "LENS"`.
   - `#13` (`"Sony Body"`) -> `NOISE_PHRASES` strips `"body"` leaving `"sony"`, which equals `brandLower` (`length == brandLower.length()`), so `AssetIdentityNormalizer` outputs `brand = SONY`, `normalized_model = "SONY"` (`model_name` kept `NULL` rather than fabricating a model).
   - `#14` (`"OEM lens"`) -> `brand = NULL`, `model_name = NULL`, `normalized_model = "OEMLENS"`.
4. **Combo `normalized_model` Includes Kit Lens Spec (`#4, #6, #7, #8, #9`):** Because `AssetIdentityNormalizer.normalize()` compacts the full raw string (`AE1PROGRAMFD50MMF14`, etc.), combo observations stay cleanly isolated (`is_combo_bundle = true`) from single-body cohorts (`is_combo_bundle = false`) in `ProductMatcherImpl`.

---

## 3. Step 2: Controlled Backfill Summary & Before -> After Traceability

All 3 backfill operations executed inside a single atomic transaction on `filmlink_staging` after verifying every FK, `CHECK`, `UNIQUE`, and `IMMUTABLE_GUARD_CHECK` invariant.

### 3.1 Reversibility Classification (Mutable vs. Append-Only)

| Backfill Step | Target Table | Rows Affected | Reversibility | Trigger / Protection |
|---|---|---:|---|---|
| **2.1 Normalize legacy items** | `consignment_items` | **14 updated** | **REVERSIBLE (Mutable)** | Standard mutable table; `WHERE normalized_model IS NULL`; prices/statuses/reports verified unchanged |
| **2.2 Historical completed sales flywheel** | `market_price_observations` | **5 inserted** | **REVERSIBLE (Mutable)** | No append-only trigger; idempotent via `ON CONFLICT (consignment_sale_id) WHERE consignment_sale_id IS NOT NULL DO NOTHING` |
| **2.3 Historical v1 price agreements** | `consignment_price_agreements` | **8 inserted** (`0` skipped) | **IRREVERSIBLE (Append-Only)** | Protected by `consignment_price_agreements_append_only` (`trg_append_only()` blocks `UPDATE`/`DELETE`); legitimate historical data recovery for the 8 real `ACCEPTED` offers |

### 3.2 Step 2.1 Before -> After: `consignment_items` (14 Rows Updated)

Pre-backfill, all 14 rows had `(brand = NULL, model_name = NULL, normalized_model = NULL, lens_mount = NULL, is_combo_bundle = false)`.

| Item ID | `item_name` (`corrected_item_name`) | After: `brand` | After: `model_name` | After: `normalized_model` | After: `lens_mount` | After: `is_combo_bundle` |
|---:|---|---|---|---|---|---|
| 1 | `Nikon FM2 Silver` | `NIKON` | `FM2 Silver` | `FM2SILVER` | `F` | `false` |
| 2 | `Nikkor 50mm f/1.4 AI-S` | `NIKON` | `Nikkor 50mm f/1.4 AI-S` | `NIKKOR50MMF14AIS` | `F` | `false` |
| 3 | `Leica M6 Classic 0.72 Chrome` | `LEICA` | `M6 Classic 0.72 Chrome` | `M6CLASSIC072CHROME` | `M` | `false` |
| 4 | `Canon AE-1 Program + FD 50mm f/1.4` | `CANON` | `AE-1 Program + FD 50mm f/1.4` | `AE1PROGRAMFD50MMF14` | `FD` | **`true`** |
| 5 | `Contax T2 Titanium Silver` | `CONTAX` | `T2 Titanium Silver` | `T2TITANIUMSILVER` | `NULL` | `false` |
| 6 | `Nikon FM2n Black + Nikkor 50mm f/1.8` | `NIKON` | `FM2n Black + Nikkor 50mm f/1.8` | `FM2NBLACKNIKKOR50MMF18` | `F` | **`true`** |
| 7 | `Olympus OM-1n + Zuiko 50mm f/1.8` | `OLYMPUS` | `OM-1n + Zuiko 50mm f/1.8` | `OM1NZUIKO50MMF18` | `OM` | **`true`** |
| 8 | `Minolta X-700 + MD 50mm f/1.7` | `MINOLTA` | `X-700 + MD 50mm f/1.7` | `X700MD50MMF17` | `MD` | **`true`** |
| 9 | `Pentax K1000 SE + SMC 50mm f/2` | `PENTAX` | `K1000 SE + SMC 50mm f/2` | `K1000SESMC50MMF2` | `K` | **`true`** |
| 10 | `Rolleiflex 3.5F Planar 75mm` | `ROLLEI` | `Rolleiflex 3.5F Planar 75mm` | `ROLLEIFLEX35FPLANAR75MM` | `NULL` | `false` |
| 11 | `Canon E50 90%` (`canon 6e`) | `CANON` | `6e` | `6E` | `NULL` | `false` |
| 12 | `Canon Lens` | `CANON` | `NULL` | `LENS` | `NULL` | `false` |
| 13 | `Sony Body` | `SONY` | `NULL` | `SONY` | `NULL` | `false` |
| 14 | `OEM lens` | `NULL` | `NULL` | `OEMLENS` | `NULL` | `false` |

### 3.3 Step 2.2 Inserted Rows: `market_price_observations` (5 Real `INTERNAL_SALE` Rows — Mutable)

Before backfill: `0` rows. After backfill: `5` rows (all `SOLD_TRANSACTION / INTERNAL_SALE / ELIGIBLE / WORKING / has_optical_defect = false / is_noise = false / district = Quận 3`).

| Obs ID | Sale ID | Item ID | `asset_type` | `brand` | `raw_model` | `normalized_model` | `lens_mount` | `grade` | `is_combo_bundle` | `observed_price_vnd` | `observed_at` (UTC) |
|---:|---:|---:|---|---|---|---|---|---|---|---:|---|
| 1 | 1 | 3 | `CAMERA_BODY` | `LEICA` | `M6 Classic 0.72 Chrome` | `M6CLASSIC072CHROME` | `M` | `A` | `false` | `48,000,000` | `2026-11-15 04:06:06.552492` |
| 2 | 2 | 4 | `CAMERA_BODY` | `CANON` | `AE-1 Program + FD 50mm f/1.4` | `AE1PROGRAMFD50MMF14` | `FD` | `B` | `true` | `4,500,000` | `2026-11-22 04:06:06.552492` |
| 3 | 3 | 5 | `CAMERA_BODY` | `CONTAX` | `T2 Titanium Silver` | `T2TITANIUMSILVER` | `NULL` | `A` | `false` | `24,000,000` | `2026-12-01 04:06:06.552492` |
| 4 | 4 | 6 | `CAMERA_BODY` | `NIKON` | `FM2n Black + Nikkor 50mm f/1.8` | `FM2NBLACKNIKKOR50MMF18` | `F` | `A` | `true` | `6,800,000` | `2026-12-08 04:06:06.552492` |
| 5 | 6 | 11 | `LENS` | `CANON` | `6e` | `6E` | `NULL` | `B` | `false` | `3,500,000` | `2026-12-11 03:29:58.750245` |

### 3.4 Step 2.3 Inserted Rows: `consignment_price_agreements` (8 Real `v1` Rows — Append-Only / Irreversible)

Before backfill: `0` rows. After backfill: `8` rows (`0` skipped; `OFFER#7` and `OFFER#10` are `EXPIRED` and properly excluded).

| Agreement ID | `consignment_item_id` | `price_offer_id` | `version_number` | `agreed_price_vnd` | `agreed_by_lab_account_id` | `agreed_by_seller_account_id` | `agreed_at` (UTC) | `reference_snapshot_id` |
|---:|---:|---:|---:|---:|---:|---:|---|---|
| 1 | 3 | 1 | `1` | `48,000,000` | `6` | `5` | `2026-11-07 04:06:06.552492` | `NULL` |
| 2 | 4 | 2 | `1` | `4,500,000` | `6` | `5` | `2026-11-14 04:06:06.552492` | `NULL` |
| 3 | 5 | 3 | `1` | `24,000,000` | `6` | `5` | `2026-11-23 04:06:06.552492` | `NULL` |
| 4 | 6 | 4 | `1` | `6,800,000` | `6` | `5` | `2026-11-30 04:06:06.552492` | `NULL` |
| 5 | 7 | 5 | `1` | `4,200,000` | `6` | `5` | `2026-11-27 04:06:18.779775` | `NULL` |
| 6 | 8 | 6 | `1` | `3,400,000` | `6` | `5` | `2026-11-29 04:06:18.779775` | `NULL` |
| 7 | 12 | 8 | `1` | `1,000,000` | `6` | `34` | `2026-12-11 00:48:33.206410` | `NULL` |
| 8 | 11 | 9 | `1` | `3,500,000` | `6` | `29` | `2026-12-11 03:19:54.015311` | `NULL` |

### 3.5 Step 2.4 Post-Commit SQL Verification Counters

| Verification Check | Expected | Actual SQL Result | Status |
|---|---:|---:|---|
| `unnormalized_items` (`normalized_model IS NULL`) | `0` | **`0`** | **PASS** |
| `completed_sales_missing_mpo` | `0` | **`0`** | **PASS** |
| `accepted_offers_missing_cpa_v1` | `0` | **`0`** | **PASS** |
| `synthetic_asking_rows_created` | `0` | **`0`** | **PASS** |
| `reference_price_snapshots_count` | `0` | **`0`** | **PASS** |
| `price_exception_reviews_count` | `0` | **`0`** | **PASS** |
| `total_consignment_items` / `total_condition_reports` | `14` / `10` | **`14` / `10`** | **PASS** |
| `total_market_price_observations` | `5` | **`5`** | **PASS** |
| `total_consignment_price_agreements` | `8` | **`8`** | **PASS** |
| `IMMUTABLE_GUARD_CHECK` (prices, statuses, `condition_reports`) | Unchanged | **PASS** | **PASS** |

---

## 4. Batch 2 Readiness: Live Real Observations & Reusable Existing IDs

### 4.1 Real `(brand, normalized_model)` Observations Currently Live in `filmlink_staging`

| `brand` | `normalized_model` | `asset_type` | `is_combo_bundle` | `price_space` | `eligibility` | Count | Price (VND) |
|---|---|---|---|---|---|---:|---:|
| `LEICA` | `M6CLASSIC072CHROME` | `CAMERA_BODY` | `false` | `SOLD_TRANSACTION` | `ELIGIBLE` | 1 | `48,000,000` |
| `CONTAX` | `T2TITANIUMSILVER` | `CAMERA_BODY` | `false` | `SOLD_TRANSACTION` | `ELIGIBLE` | 1 | `24,000,000` |
| `NIKON` | `FM2NBLACKNIKKOR50MMF18` | `CAMERA_BODY` | `true` | `SOLD_TRANSACTION` | `ELIGIBLE` | 1 | `6,800,000` |
| `CANON` | `AE1PROGRAMFD50MMF14` | `CAMERA_BODY` | `true` | `SOLD_TRANSACTION` | `ELIGIBLE` | 1 | `4,500,000` |
| `CANON` | `6E` | `LENS` | `false` | `SOLD_TRANSACTION` | `ELIGIBLE` | 1 | `3,500,000` |

### 4.2 Reusable Existing Accounts & Labs for Batch 2 (Zero PII)

- **`ADMIN` (`ACTIVE`):** Account `id = 2`
- **Primary Consignment Lab (`Lab #1`):** `film_lab_id = 1`, `owner_account_id = 6`, `Quận 3, TP. Hồ Chí Minh`, `is_accepting_orders = true`, `consignment_lab_settings`: `is_accepting_consignments = true`, `consignment_fee_rate = 10.00%`, `slot_minutes = 30`, `appointments_per_slot = 1`.
- **Secondary Active Labs for Cross-Lab `404` Checks:**
  - **`Lab #2`:** `film_lab_id = 2`, `owner_account_id = 8`, `Phú Nhuận, TP. Hồ Chí Minh`, `is_accepting_orders = true` (`consignment_lab_settings` currently `NULL` — can be queried directly as another `FILM_LAB_OWNER` for cross-Lab `404` checks without even creating settings, or optionally enabled in Batch 2).
  - **`Lab #3`:** `film_lab_id = 3`, `owner_account_id = 9`, `Quận 1, TP. Hồ Chí Minh`, `is_accepting_orders = true`.
- **Active `PHOTOGRAPHER` (Seller / Buyer) Accounts:** `id = 1, 5, 7, 12, 14, 16, 17, 19, 20, 24` (note `#5` is seller on items `#1–#10`, `#12` is buyer on sales `#1–#4`, `#1` & `#7` are available for fresh Batch 2 flows).

---

## 5. Batch 1 STOP GATE

Batch 1 is complete and verified. **No Batch 2 synthetic data, snapshots, offers, or API tests have been executed.** Awaiting your explicit approval and scope instructions before starting Batch 2.
