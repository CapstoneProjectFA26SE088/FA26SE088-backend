# FilmLink Reference Price Engine — Batch 2 Live Staging Audit Report (`filmlink_staging`)

**Audit Date:** 2026-12-29 (18:03–18:08 ICT / `2026-12-29T11:03:31Z`)  
**Target Server:** `***.postgres.database.azure.com:5432` | Database: `filmlink` | Schema: `filmlink_staging` (`sslmode=require`)  
**Database Engine:** PostgreSQL `18.6` | **ORM Validation:** Hibernate `7.4.5.Final` (`spring.jpa.hibernate.ddl-auto=validate` = **PASS** across all `90` JPA repositories)  
**Scope:** Batch 2 ONLY — Layer 1–4 live pricing engine, bulk import hygiene & idempotency, Admin observation search/eligibility override, UC47 offers (`PR-01`/`PR-02`/legacy 2-arg), cross-Lab `404` & cross-item `400` security, Admin `PR-08` governance, `RPE_QUANTILE_METHOD` runtime toggle (`LINEAR_INTERPOLATION` ↔ `NEAREST_RANK`), and `ACCESSORY` valuation.  
**Boundary Strictly Enforced:** Zero checkout, settlement, handover flywheel, or 7-day return operations executed (deferred to Batches 3 & 4). Zero new users or labs created. Zero modifications to `.env` or `application.yml`.

---

## 1. Executive Verdict & Verification Summary

| Audit Dimension | Result | Evidence |
|---|---|---|
| **Hibernate Schema Validation (`ddl-auto: validate`)** | **PASS** | `90/90` JPA repositories validated live against PostgreSQL 18.6 `filmlink_staging` |
| **Step 1.1–1.3 Data Hygiene, Idempotency & Admin CRUD** | **PASS** | 6 hygiene + 26 benchmark rows imported (`#6..#37`); re-import `0/6` duplicates skipped; `#10` override + restore audited (`audit_logs #722, #723`) |
| **Step 1.4 Pre-Publish Audit Items (`2A..2G`)** | **PASS** | 7 bookings (`#15..#21`), 7 items (`#15..#21`), 7 `ACCEPTED` reports (`#11..#17`), 28 photos, 39 checks created via `ConsignmentInspectionService` |
| **Flow 2A (`Minolta SRT 101`, Security & UC47 Offers)** | **PASS** *(after Bug #2 fix)* | Snapshot `#1` exact (`Q1=1,125k, Q2=1,150k, Q3=1,175k, IQR=50k, U_soft=1,250k, U_ext=1,325k, D=0.0435`, `[PR-03, PR-07, PR-10]`); Lab `#2` `404`; spoof `400`; R1 soft (`PR-01`, 0 reviews), R2 extreme (`PR-02`, 1 `PENDING` review `#1`), R3 legacy 2-arg (`NULL` snapshot) |
| **Flow 2B (`Olympus OM-1`, CLA `400k` Scale-First)** | **BUG FOUND → FIXED & RE-VERIFIED** | Initial live run exposed **Bug #1** in `ProductMatcherImpl` (Snapshot `#2` fell into `SOLD FALLBACK_CATEGORY` `36,000,000`). Fixed Tier-First matching → live Snapshot `#9`: **`Q2 = 700,000`, `Q1/Q3/IQR/fences = null`, `suggested_price_vnd = 1,400,000`** |
| **Flow 2C (`Canon Rebel G` `PR-08` + Admin + `Pentax K1000`)** | **PASS** | Snapshot `#3`: `raw=4, unique=1, dup=0.7500, Q2=150k, S_conf=0.3675 (LOW)`, `PR-08` review `#2` → `FLAGGED` (`reviewed_by=2`, `audit_logs #751`), revert to `PENDING` rejected `400`. Snapshot `#4` (`Pentax K1000`): `raw=10, unique=8, dup=0.2000`, no `PR-08`, `0` reviews |
| **Flow 2D (`Rolleiflex 2.8F` & `Exakta Varex` + `NEAREST_RANK`)** | **PASS** | Snapshot `#5` (`FALLBACK_CATEGORY`, `n=25`, `PR-04/05/06/07/08/10`); Snapshot `#6` (`Exakta`, `COMPARABLE_VARIANT`, `n=11`, `LINEAR_INTERPOLATION`: `Q3=550k, U_soft=1,075k, U_ext=1,600k, D=1.7500`, `210d` → `PR-09`; offer `1,800k` accumulates 9 tags `PR-01..07,09,10`, `block=false`); Snapshot `#7` (`NEAREST_RANK`: `Q3=600k, U_soft=1,200k, U_ext=1,800k, D=2.0000`); `RPE_QUANTILE_METHOD` restored to `LINEAR_INTERPOLATION` (`version=2`) |
| **Flow 2E (`ACCESSORY` Flash — Item 2G)** | **PASS** *(after Bug #3 fix)* | Cosmetic-only defect kept `FunctionalStatus.WORKING`; Snapshot `#8`: `match_level=NONE, unique=0, Q1..suggested=null, S_conf=0.0000 (LOW), rule_tags=["PR-03"], block=false` |
| **Checkstyle & Pricing Unit Test Suite** | **PASS (70/70)** | `mvn -B -o checkstyle:check test -Djacoco.skip=true -DforkCount=0 "-Dtest=com.fa26se088.filmlink.service.marketplace.pricing.**"` → **0 Checkstyle violations, 70/70 tests passed** |

### Reused Real Staging IDs (Zero New Accounts or Labs Created)
- **Admin:** Account `#2` (`ADMIN`, active)
- **Primary Lab:** `Lab #1` (owner Account `#6`, `Quận 3`, `consignment_fee_rate = 10.00%`, `slot_minutes = 30`)
- **Secondary Lab (Cross-Lab `404` Isolation):** `Lab #2` (owner Account `#8`, `Phú Nhuận`)
- **Seller (`PHOTOGRAPHER`):** Account `#1`

---

## 2. Production Defects Discovered & Fixed

Three real production defects were exposed during Batch 2 inspection and live execution on `filmlink_staging`:

### Defect #1 (CRITICAL — Live Execution Bug): `ProductMatcherImpl` Let Unrelated `FALLBACK_CATEGORY` `SOLD` Rows Hijack `EXACT_MODEL` `ASKING` Matches
- **File:** [ProductMatcherImpl.java](file:///run/media/tfat/CEAC9850AC983545/Capstone%20Project/FA26SE088-backend/src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/ProductMatcherImpl.java)
- **Root Cause:** `match()` previously evaluated `matchInPriceSpace(..., SOLD_TRANSACTION)` globally across all 3 tiers (`EXACT_MODEL` → `COMPARABLE_VARIANT` → `FALLBACK_CATEGORY`) BEFORE checking `ASKING_LISTING`, and then compared raw observation counts (`askWithReview.size() >= soldWithReview.size()`) **across different `MatchLevel` tiers**.
- **Observed Live Failure (`filmlink_staging`, Snapshot `#2` on Item `#16` `Olympus OM-1`):**
  - `soldWithReview` found `0` `EXACT_MODEL` and `0` `COMPARABLE_VARIANT` rows, so it degraded to `FALLBACK_CATEGORY` returning the `2` Batch 1 luxury camera sales (`SALE#1` `LEICA M6` at `48,000,000` and `SALE#3` `CONTAX T2` at `24,000,000`).
  - `askWithReview` found `1` exact-model observation (`AUDIT_RPE_B2_OM1_01`, `OLYMPUS OM1`, `700,000`, `ELIGIBLE`, Grade `C`, `hasOpticalDefect = true`).
  - Because `1 >= 2` was `false`, the engine **discarded the exact-model `Olympus OM-1` match** and valued the OM-1 at **`36,000,000 VND`** (`SOLD_TRANSACTION / FALLBACK_CATEGORY`)! Worse, once `>= 3` unrelated `SOLD_TRANSACTION` bodies exist in production, `soldEligible.size() >= 3` at `FALLBACK_CATEGORY` would have hijacked **every single camera model** with `< 3` exact sold rows.
- **Fix Applied:** Refactored `ProductMatcherImpl.match()` to iterate **Tier-First (`EXACT_MODEL` → `COMPARABLE_VARIANT` → `FALLBACK_CATEGORY`)** and enforce **strict `SOLD_TRANSACTION` → `ASKING_LISTING` priority within each tier** (with lazy per-call `CandidateCache` so repository queries never duplicate).
- **Regression Test:** `TC-RPE-L2-07` in [ProductMatcherImplTest.java](file:///run/media/tfat/CEAC9850AC983545/Capstone%20Project/FA26SE088-backend/src/test/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/ProductMatcherImplTest.java).
- **Live Re-Verification:** Re-evaluated Item `#16` (`Olympus OM-1`) on `filmlink_staging` → Snapshot `#9`: `price_space_used = ASKING_LISTING`, `match_level = EXACT_MODEL`, `unique = 1`, `Q2 = 700,000`, `Q1/Q3/IQR/fences = null`, **`suggested_price_vnd = 1,400,000`**, `S_conf = 0.5925` (`LOW`), `rule_tags = ["PR-03", "PR-07"]`.

### Defect #2 (HIGH — Pre-Execution Audit): Bare `evaluateForItem()` Emitted False `PR-01`/`PR-02` on Condition-Adjusted `suggestedPriceVnd`
- **File:** [ReferencePriceEngineServiceImpl.java](file:///run/media/tfat/CEAC9850AC983545/Capstone%20Project/FA26SE088-backend/src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/ReferencePriceEngineServiceImpl.java)
- **Root Cause:** `evaluateForItem()` passed condition-adjusted `valuation.suggestedPriceVnd()` as `candidatePriceVnd` into `pricingRuleEngine.evaluateSnapshotRules(...)` against raw unadjusted Tukey fences. For Flow 2A (`Minolta SRT 101`, Grade `A` target over Grade `C` `1,100k` + ungraded `1,200k` samples), raw `U_ext = 1,325,000` while Grade-A adjusted `suggestedPriceVnd = 1,491,597`, causing bare `GET /reference-price` snapshots to falsely emit `PR-01` and `PR-02` before any offer existed.
- **Fix Applied:** Pass `null` for `candidatePriceVnd` inside `evaluateForItem()`; `PR-01`/`PR-02` are evaluated strictly against a proposed offer price in `evaluateOfferAgainstSnapshot()` / `evaluateOfferRules()`.
- **Regression Test:** `TC-W3-08` in [ReferencePriceWave3And4ServicesUnitTest.java](file:///run/media/tfat/CEAC9850AC983545/Capstone%20Project/FA26SE088-backend/src/test/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/ReferencePriceWave3And4ServicesUnitTest.java).

### Defect #3 (MEDIUM — Pre-Execution Audit): Empty `MatchLevel.NONE` Cohort Falsely Emitted `PR-05` and `PR-07`
- **File:** [NonBlockingPricingRuleEngineImpl.java](file:///run/media/tfat/CEAC9850AC983545/Capstone%20Project/FA26SE088-backend/src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/NonBlockingPricingRuleEngineImpl.java)
- **Root Cause:** When `uniqueSampleCount == 0` and `matchLevel == MatchLevel.NONE` (e.g., Flow 2E `ACCESSORY` Flash), `PR-05` fired because `NONE.getMatchScore() == 0 < 1.0`, and `PR-07` fired because `ProductMatcher` returns `askingPriceOnly = true` on empty cohorts.
- **Fix Applied:** Guarded `PR-05` with `input.matchLevel() != MatchLevel.NONE` and `PR-07` with `input.uniqueSampleCount() > 0`.
- **Regression Test:** `TC-RPE-A6-04` in [NonBlockingPricingRuleEngineImplTest.java](file:///run/media/tfat/CEAC9850AC983545/Capstone%20Project/FA26SE088-backend/src/test/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/NonBlockingPricingRuleEngineImplTest.java).

---

## 3. Exact Created IDs Inventory (Reversible vs. Irreversible Append-Only)

### Live Table Row Count Delta (`filmlink_staging`)

| Table | Pre-Batch-2 | Post-Batch-2 | Delta | Mutability / Trigger | Exact Batch 2 IDs Created |
|---|---:|---:|---:|---|---|
| `market_price_observations` | 5 | **37** | `+32` | **Reversible** (mutable) | `#6..#37` (`external_ref LIKE 'AUDIT_RPE_B2_%'`) |
| `consignment_bookings` | 14 | **21** | `+7` | **Reversible** (mutable) | `#15..#21` (`CBK4XWA1N2VKR`..`CBKPPKV4QRRDJ`) |
| `consignment_items` | 14 | **21** | `+7` | **Reversible** (mutable) | `#15..#21` (`item_name LIKE '[AUDIT_RPE_B2]%'`) |
| `consignment_item_photos` | 48 | **76** | `+28` | **Reversible** (mutable) | 4 inspection photos × 7 items (`item_id IN (15..21)`) |
| `condition_reports` | 10 | **17** | `+7` | **Reversible** *(pre-publish; not locked by listing)* | `#11..#17` (`consignment_item_id IN (15..21)`) |
| `condition_report_checks` | 60 | **99** | `+39` | **Reversible** *(pre-publish)* | 6×6 `CAMERA_BODY` + 3×1 `ACCESSORY` (`report_id IN (11..17)`) |
| `price_exception_reviews` | 0 | **3** | `+3` | **Reversible** (mutable) | `#1` (`PR-02` `PENDING`), `#2` (`PR-08` `FLAGGED`), `#3` (`PR-08` `PENDING`) |
| `consignment_price_agreements` | 8 | **8** | `0` | **Irreversible Append-Only** (`trg_append_only`) | None (no offers accepted in Batch 2) |
| `reference_price_snapshots` | 0 | **9** | **`+9`** | **IRREVERSIBLE APPEND-ONLY** (`trg_append_only`) | `#1..#8` (initial run) + `#9` (Flow 2B post-fix re-verify) |
| `price_offers` | 10 | **15** | **`+5`** | **IRREVERSIBLE** (`trg_price_offers_immutable` blocks `DELETE`) | `#11..#15` on Item `#15` (`3` Lab offers + `2` Seller counters) |
| `audit_logs` | 719 | **753** | **`+34`** | **IRREVERSIBLE APPEND-ONLY** (`trg_append_only`, 12-mo retention) | `#720..#753` (imports, overrides, bookings, check-ins, reports, offers, review, param toggles) |

### System Parameter Restoration Verification (`RPE_QUANTILE_METHOD`)
```sql
SELECT id, param_key, param_value, version, updated_by_account_id, updated_at
FROM system_parameters WHERE param_key = 'RPE_QUANTILE_METHOD';
```
Actual row after Flow 2D `finally` block:
`{id=60, param_key=RPE_QUANTILE_METHOD, param_value=LINEAR_INTERPOLATION, version=2, updated_by_account_id=2, updated_at=2026-12-29 18:04:00.204173}` — **VERIFIED RESTORED**.

---

## 4. Step 1 Audit Results — Import Hygiene, Admin CRUD & Pre-Publish Items

### 4.1 Bulk Import #1 (6 Hygiene Rows) & Idempotency Re-Import (`MarketObservationService`)
- **Import #1:** `totalReceived = 6`, `importedCount = 6`, `skippedDuplicateCount = 0`, `noiseExcludedCount = 1`, `comboFlaggedCount = 1`.
- **Import #2 (exact duplicate batch):** `totalReceived = 6`, **`importedCount = 0`**, **`skippedDuplicateCount = 6`** (`uq_mpo_source_external_ref` idempotency verified).

| `id` | `external_ref` | `brand` | `raw_model` | `normalized_model` | `lens_mount` | `grade` | `is_combo_bundle` | `is_noise` | `eligibility` | `price_vnd` | Verdict |
|---:|---|---|---|---|---|---|---|---|---|---:|---|
| 6 | `AUDIT_RPE_B2_SRT_01` | `MINOLTA` | `Minolta SRT101` | `SRT101` | `null` | `C` | `false` | `false` | `ELIGIBLE` | `1,100,000` | **PASS** |
| 7 | `AUDIT_RPE_B2_SRT_02` | `MINOLTA` | `Minolta SRT 101 body` | `SRT101` | `null` | `null` | `false` | `false` | `NEEDS_REVIEW` | `1,200,000` | **PASS** |
| 8 | `AUDIT_RPE_B2_SRT_03` | `MINOLTA` | `Minolta SRT 101 kèm lens 50mm f1.4` | `SRT101KMLENS50MMF14` | `null` | `null` | **`true`** | `false` | `NEEDS_REVIEW` | `1,600,000` | **PASS** |
| 9 | `AUDIT_RPE_B2_KON_01` | `KONICA` | `Konica C35 EF` *(raw mount=`EF`)* | `C35EF` | **`null`** | `null` | **`false`** | `false` | `NEEDS_REVIEW` | `300,000` | **PASS** (fixed-lens whitelist) |
| 10 | `AUDIT_RPE_B2_NIK_01` | `NIKON` | `Nikon F-601 body` | **`F601`** | `null` | `null` | `false` | `false` | `NEEDS_REVIEW` | `550,000` | **PASS** |
| 11 | `AUDIT_RPE_B2_NOISE_01` | `BOYA` | `Micro BOYA quay film` | `MICROBOYAQUAYFILM` | `null` | `null` | `false` | **`true`** | **`EXCLUDED`** | `5,000,000` | **PASS** (noise auto-excluded) |

### 4.2 Admin Observation Search & Eligibility Override (`#10`)
- `searchObservations(brand="Minolta", page=0, size=10)`: `totalElements = 3` (`#6 AUDIT_RPE_B2_SRT_01`, `#7 AUDIT_RPE_B2_SRT_02`, `#8 AUDIT_RPE_B2_SRT_03`).
- `searchObservations(brand="Minolta", eligibility=ELIGIBLE)`: `totalElements = 1` (`#6 AUDIT_RPE_B2_SRT_01`).
- `updateEligibility(#10, ELIGIBLE)` → SQL `eligibility = 'ELIGIBLE'`; `audit_logs #722`: `actor_account_id = 2 (ADMIN)`, `before_data = {"eligibility": "NEEDS_REVIEW"}`, `after_data = {"eligibility": "ELIGIBLE", "adminAccountId": 2, "reason": "[AUDIT_RPE_B2] Override NEEDS_REVIEW -> ELIGIBLE"}`.
- `updateEligibility(#10, NEEDS_REVIEW)` → SQL `eligibility = 'NEEDS_REVIEW'`; `audit_logs #723`: `before_data = {"eligibility": "ELIGIBLE"}`, `after_data = {"eligibility": "NEEDS_REVIEW", "adminAccountId": 2, "reason": "[AUDIT_RPE_B2] Restore ELIGIBLE -> NEEDS_REVIEW"}`.

### 4.3 Benchmark Observations Imported (`#12..#37`, `26` Rows)
`BulkImportObservationsResponse[totalReceived=26, importedCount=26, skippedDuplicateCount=0, noiseExcludedCount=0, comboFlaggedCount=0]`:
- **CLA 400k (`#12`):** `AUDIT_RPE_B2_OM1_01` (`OLYMPUS / OM1`, `ELIGIBLE`, Grade `C`, `WORKING`, `has_optical_defect = true`, `700,000`, `Quận 1`, age `0d`).
- **PR-08 Spam Cluster (`#13..#16`):** `AUDIT_RPE_B2_REBEL_01..04` (`CANON / EOSREBELG`, `NEEDS_REVIEW`, `null` grade, `150,000`, `Gò Vấp`, `sellerHash = b2_rebel_spam`, ages `10d, 5d, 2d, 0d`).
- **Normal Reposts (`#17..#26`):** `AUDIT_RPE_B2_PENTAX_01..08` (`PENTAX / K1000`, `NEEDS_REVIEW`, 8 districts, `1,500k..2,200k` step `100k`, age `0d`) + `PENTAX_09` (`Quận 1 / 1,500k`, `3d`) & `PENTAX_10` (`Quận 3 / 1,600k`, `5d`).
- **Stale High-Dispersion `PARTS_OR_REPAIR` (`#27..#37`):** `AUDIT_RPE_B2_POR_01..11` (`EXAKTA`, 11 distinct models `VX, IIA, IIB, VX1000, RTL1000, REAL, EXA1A, EXA1B, EXAII, EXA500, KINE`, 11 districts, Grade `D`, `PARTS_OR_REPAIR`, `NEEDS_REVIEW`, age **`210d`** (`2026-06-02`), prices `[200k×6, 400k, 500k, 600k, 750k, 1,800k]`).

### 4.4 Pre-Publish Audit Items Created at Lab `#1` (`#15..#21`)

| Code | `booking_id` (`code`) | `item_id` | `item_type` | `brand` / `model_name` → `normalized_model` | `report_id` | Grade | Checks Summary | Extracted `ConditionValuationProfile` |
|---|---|---:|---|---|---:|---|---|---|
| **2A** | `15` (`CBK4XWA1N2VKR`) | `15` | `CAMERA_BODY` | `Minolta` / `SRT 101` → `SRT101` | `11` | `A` | 6/6 `PASS` | `Grade=A, WORKING, opt=false` |
| **2B** | `16` (`CBKKG0ABVF3MX`) | `16` | `CAMERA_BODY` | `Olympus` / `OM-1` → `OM1` | `12` | `A` | 6/6 `PASS` | `Grade=A, WORKING, opt=false` |
| **2C** | `17` (`CBKDG3PSJ4KZZ`) | `17` | `CAMERA_BODY` | `Canon` / `EOS Rebel G` → `EOSREBELG` | `13` | `B` | 6/6 `PASS` | `Grade=B, WORKING, opt=false` |
| **2D** | `18` (`CBK3GCKMHTMSY`) | `18` | `CAMERA_BODY` | `Pentax` / `K1000` → `K1000` | `14` | `B` | 6/6 `PASS` | `Grade=B, WORKING, opt=false` |
| **2E** | `19` (`CBK9PM8V24PA7`) | `19` | `CAMERA_BODY` | `Rolleiflex` / `2.8F` → `28F` | `15` | `B` | 6/6 `PASS` | `Grade=B, WORKING, opt=false` |
| **2F** | `20` (`CBKF0HTA01JGF`) | `20` | `CAMERA_BODY` | `Exakta` / `Varex` → `VAREX` | `16` | `D` | `SHUTTER=DEFECTIVE`, 5 `PASS` | `Grade=D, PARTS_OR_REPAIR, opt=false` |
| **2G** | `21` (`CBKPPKV4QRRDJ`) | `21` | `ACCESSORY` | `Sunpak` / `Auto 383` → `AUTO383` | `17` | `B` | `COSMETIC_CONDITION=DEFECTIVE`, `FUNCTIONALITY=PASS`, `COMPATIBILITY_MOUNT=PASS` | **`Grade=B, WORKING, opt=false`** *(no cosmetic double-penalty)* |

---

## 5. Step 2 Live Workflows & Mandatory Intermediate Formula Trace Tables

> **Batch 1 `SOLD_TRANSACTION` Context (5 Real Staging Rows `#1..#5`):** Every valuation call below evaluated against the full `37`-row live `market_price_observations` table, including Batch 1's `5` real `INTERNAL_SALE` rows: `#1` (`SALE#1`, `LEICA M6CLASSIC072CHROME`, `48M`, `CAMERA_BODY`, non-combo, age `44d`), `#2` (`SALE#2`, `CANON AE1PROGRAMFD50MMF14`, `4.5M`, combo, `37d`), `#3` (`SALE#3`, `CONTAX T2TITANIUMSILVER`, `24M`, `CAMERA_BODY`, non-combo, `28d`), `#4` (`SALE#4`, `NIKON FM2NBLACKNIKKOR50MMF18`, `6.8M`, combo, `21d`), `#5` (`SALE#6`, `CANON 6E`, `3.5M`, `LENS`, `18d`).

---

### 5.1 Flow 2A — `Minolta SRT 101` (Item `#15`, Snapshot `#1`) + Cross-Lab Security + UC47 Offers

#### 1) Included vs. Excluded Observations (Live DB `37` Rows)
| `obs.id` | `external_ref` / Sale | `price_space` | `eligibility` | `price_vnd` | `grade` | `func` | `opt` | Age | Inclusion / Exclusion Reason |
|---:|---|---|---|---:|---|---|---|---:|---|
| 6 | `AUDIT_RPE_B2_SRT_01` | `ASKING_LISTING` | `ELIGIBLE` | `1,100,000` | `C` | `WORKING` | `false` | `0d` | **INCLUDED** (`EXACT_MODEL`: `MINOLTA / SRT101`) |
| 7 | `AUDIT_RPE_B2_SRT_02` | `ASKING_LISTING` | `NEEDS_REVIEW` | `1,200,000` | `null` | `WORKING` | `false` | `0d` | **INCLUDED** (`EXACT_MODEL`, cold-start `PR-10`) |
| 8 | `AUDIT_RPE_B2_SRT_03` | `ASKING_LISTING` | `NEEDS_REVIEW` | `1,600,000` | `null` | `WORKING` | `false` | `0d` | EXCLUDED: `is_combo_bundle = true` (prevented 5× IQR explosion) |
| 11 | `AUDIT_RPE_B2_NOISE_01` | `ASKING_LISTING` | `EXCLUDED` | `5,000,000` | `null` | `WORKING` | `false` | `0d` | EXCLUDED: `is_noise = true`, `eligibility = EXCLUDED` |
| 1, 3 | `SALE#1`, `SALE#3` | `SOLD_TRANSACTION` | `ELIGIBLE` | `48M`, `24M` | `A` | `WORKING` | `false` | `44d, 28d` | EXCLUDED: non-matching model (`LEICA M6`, `CONTAX T2`) & `SOLD` pool `< 3` |
| 2, 4 | `SALE#2`, `SALE#4` | `SOLD_TRANSACTION` | `ELIGIBLE` | `4.5M`, `6.8M` | `B`, `A` | `WORKING` | `false` | `37d, 21d` | EXCLUDED: `is_combo_bundle = true` |
| 5 | `SALE#6` | `SOLD_TRANSACTION` | `ELIGIBLE` | `3,500,000` | `B` | `WORKING` | `false` | `18d` | EXCLUDED: `asset_type = LENS != CAMERA_BODY` |
| 9, 10, 12..37 | Other `CAMERA_BODY` asking (`28` rows) | `ASKING_LISTING` | mixed | various | mixed | mixed | mixed | `0–210d` | EXCLUDED: `EXACT_MODEL` matched `MINOLTA/SRT101` |

#### 2) Algo 3–6 Trace (Snapshot `#1` SQL Row Verified)
- **Algo 3 (`LINEAR_INTERPOLATION`):** `raw = 2`, `unique = 2`, `dup = 0.0000`, `sorted = [1,100,000, 1,200,000]` → `Q1 = 1,125,000`, `Q2 = 1,150,000`, `Q3 = 1,175,000`, `IQR = 50,000`, `D = 0.0435`, `L_soft = 1,050,000`, `U_soft = 1,250,000`, `L_ext = 975,000`, `U_ext = 1,325,000`.
- **Algo 4 (Target: Grade `A` `1.00`, `WORKING` `1.00`, clean optics `0`):**
  - `#7` (`1,200,000`, `null` → default Grade `B` `0.85`): $P_{\text{scaled}} = 1{,}200{,}000 \times (1.00 / 0.85) = 1{,}411{,}764.71$, $\Delta_{\text{opt}} = 0$ → $P_{\text{adj}} = 1{,}411{,}765$.
  - `#6` (`1,100,000`, Grade `C` `0.70`): $P_{\text{scaled}} = 1{,}100{,}000 \times (1.00 / 0.70) = 1{,}571{,}428.57$, $\Delta_{\text{opt}} = 0$ → $P_{\text{adj}} = 1{,}571{,}429$.
  - `sortedAdjusted = [1,411,765, 1,571,429]` → `suggested_price_vnd = 1,491,597`.
- **Algo 5 (`w = (0.35, 0.25, 0.25, 0.15)` from `config_snapshot`):**
  - `S_sample = 2/20 = 0.1000`, `S_match = 1.0000`, `S_cond = (1.00 + 0.10)/2 = 0.5500`, `S_recency = 1.0 × 0.50 = 0.5000`, `medianAge = 0d`.
  - `S_conf = 0.35(0.10) + 0.25(1.00) + 0.25(0.55) + 0.15(0.50) = 0.4975` → **`LOW`** (`n = 2 < 3`).
- **Algo 6:** `rule_tags = ["PR-03", "PR-07", "PR-10"]`, `block = false`, `requiresJustification = false`, `snapshot_id = 1`, `price_exception_reviews = 0` rows on bare snapshot.

#### 3) Security & UC47 Offer Verification (`price_offers #11..#15`, `price_exception_reviews #1`)

| Check | Call / Input | Expected | Actual Output / SQL Row | Verdict |
|---|---|---|---|---|
| Lab `#1` reads own snapshot | `getSnapshotForLab(1, Lab#1)` | `200 OK` | Returned Snapshot `#1` | **PASS** |
| Cross-Lab `404` (evaluate) | `evaluateForLabItem(15, Lab#2)` | `404` non-leaking | `HTTP 404 CONSIGNMENT_ITEM_NOT_FOUND` | **PASS** |
| Cross-Lab `404` (snapshot) | `getSnapshotForLab(1, Lab#2)` | `404` non-leaking | `HTTP 404 REFERENCE_PRICE_SNAPSHOT_NOT_FOUND` | **PASS** |
| Cross-item snapshot spoof | `createInitialOffer(Item#17, snap=#1)` | `400 VALIDATION_ERROR` | `HTTP 400 VALIDATION_ERROR` ("Bản chụp giá tham khảo #1 không thuộc thiết bị ký gửi #17.") | **PASS** |
| Soft-fence offer (`1,300k`) | Round 1 Lab offer `#11` (`1,300,000`, `snap=#1`) | `block=false`, `PR-01` (not `PR-02`), `0` reviews | `offer #11`: `ref_snap=1`, `tags=["PR-01","PR-03","PR-07","PR-10"]`, `reviews=0` | **PASS** |
| Extreme-fence offer (`1,500k`) | Round 2 Lab offer `#13` (`1,500,000`, `snap=#1`, reason=`"[AUDIT_RPE_B2] Full box collector unit"`) | `block=false`, frozen columns, `1` `PENDING` `PR-02` review | `offer #13`: `ref_snap=1`, `reason="[AUDIT_RPE_B2] Full box collector unit"`, `tags=["PR-01","PR-02","PR-03","PR-07","PR-10"]`; **`price_exception_reviews #1`**: `snap=1, offer=13, code=PR-02, status=PENDING, lab_justification="[AUDIT_RPE_B2] Full box collector unit"` | **PASS** |
| Legacy 2-arg offer (`1,150k`) | Round 3 Lab offer `#15` (`new CreatePriceOfferRequest(1_150_000L, "...")`) | Succeeds with `NULL` snapshot/tags/reason | `offer #15`: `price=1,150,000`, `ref_snap=null`, `exception_reason=null`, `evaluated_rule_tags=null`, `status=PENDING` | **PASS** |

---

### 5.2 Flow 2B — `Olympus OM-1` (Item `#16`, CLA `400k` Scale-First Order)

#### Before Fix (Snapshot `#2` — Exposed Defect #1)
- **What happened:** `ProductMatcherImpl` matched `SOLD_TRANSACTION / FALLBACK_CATEGORY` (`SALE#1` Leica M6 `48M` + `SALE#3` Contax T2 `24M`, `n = 2`) over `EXACT_MODEL` `ASKING_LISTING` (`#12` `OM1`, `n = 1`), producing `Q2 = 36,000,000`, `suggested_price_vnd = 36,000,000`, `rule_tags = ["PR-03", "PR-05"]`. **Verdict: BUG FOUND → FIXED.**

#### After Fix — Re-Verified Live on `filmlink_staging` (Snapshot `#9`)
1. **Included vs. Excluded Observations (`37` rows):**
   - **INCLUDED:** `#12` (`AUDIT_RPE_B2_OM1_01`, `ASKING_LISTING`, `ELIGIBLE`, `OLYMPUS / OM1`, `700,000`, Grade `C`, `WORKING`, `has_optical_defect = true`, age `0d`).
   - **EXCLUDED:** Batch 1 `SALE#1` (`48M`) & `SALE#3` (`24M`) excluded because `EXACT_MODEL` tier (`OLYMPUS/OM1`) strictly beats `FALLBACK_CATEGORY`; `SALE#2`/`SALE#4`/`#8` excluded (`combo=true`); `SALE#6` excluded (`LENS`); `#11` excluded (`noise=true`); remaining `29` asking rows excluded (non-matching models at `EXACT_MODEL`).
2. **Algo 3 (`LINEAR_INTERPOLATION`, single-point `n = 1`):**
   - `sorted = [700,000]` → `Q2 = 700,000`, `Q1 = null`, `Q3 = null`, `IQR = null`, `D = null`, `L_soft = U_soft = L_ext = U_ext = null`.
3. **Algo 4 (Scale FIRST, CLA `400,000 VND` SECOND — Target: Grade `A` `1.00`, `WORKING` `1.00`, clean optics `0`):**
   - Step 1 (Scale FIRST): $P_{\text{scaled}} = 700{,}000 \times (1.00 / 0.70) = 700{,}000 \times 1.42857143 = 1{,}000{,}000.00$.
   - Step 2 (CLA `400,000` SECOND): $\Delta_{\text{opt}} = 0 - 400{,}000 = -400{,}000$ → $P_{\text{adj}} = 1{,}000{,}000 - (-400{,}000) = \mathbf{1{,}400{,}000\text{ VND}}$ *(NOT `1,571,429`)*.
   - `suggested_price_vnd = 1,400,000`.
4. **Algo 5 (`w = (0.35, 0.25, 0.25, 0.15)`):**
   - `S_sample = 1/20 = 0.0500`, `S_match = 1.0000`, `S_cond = 1.0000` (`ELIGIBLE` + Grade `C`), `S_recency = 0.5000`, `medianAge = 0d`.
   - `S_conf = 0.35(0.05) + 0.25(1.00) + 0.25(1.00) + 0.15(0.50) = 0.5925` → **`LOW`** (`n = 1 < 3`).
5. **Algo 6:** `rule_tags = ["PR-03", "PR-07"]` *(no `PR-10` because `#12` is `ELIGIBLE`)*, `block = false`, `snapshot_id = 9`, `reviews = 0`. **Verdict: PASS.**

---

### 5.3 Flow 2C — `Canon EOS Rebel G` (`PR-08` Spam + Admin) vs. `Pentax K1000` (Normal Reposts)

#### Part A: `Canon EOS Rebel G` (Item `#17`, Snapshot `#3`)
1. **Included vs. Excluded Observations (`37` rows):**
   - **INCLUDED (after Algo 2 dedup):** `#16` (`AUDIT_RPE_B2_REBEL_04`, `150,000`, `Gò Vấp`, `NEEDS_REVIEW`, `null` grade, age `0d` — latest kept).
   - **DEDUP COLLAPSED (`W_dedup = 30d`):** `#13` (`10d`), `#14` (`5d`), `#15` (`2d`) — same `(CANON, EOSREBELG, gò vấp, 150000)` within 30d, `sellerHash = b2_rebel_spam` (`maxSameSellerDuplicates = 3`).
   - **OTHER 33 ROWS EXCLUDED:** Batch 1 `SOLD` (`#1..#5`), combo (`#8`), noise (`#11`), and other models excluded at `EXACT_MODEL`.
2. **Algo 3:** `raw = 4`, `unique = 1`, **`dup = 0.7500`**, `flagPr08Spam = true`, `sorted = [150,000]` → `Q2 = 150,000`, `Q1/Q3/IQR/D/fences = null`.
3. **Algo 4:** `#16` (`150,000`, `null` → `0.85` → target Grade `B` `0.85`): $P_{\text{scaled}} = 150{,}000$, $\Delta_{\text{opt}} = 0$ → `suggested_price_vnd = 150,000`.
4. **Algo 5:** `S_sample = 0.0500`, `S_match = 1.0000`, `S_cond = 0.1000`, `S_recency = 0.5000` → **`S_conf = 0.3675` (`LOW`)**, `medianAge = 0d`.
5. **Algo 6:** `rule_tags = ["PR-03", "PR-07", "PR-08", "PR-10"]`, `block = false`, `snapshot_id = 3`; auto-created **`price_exception_reviews #2`** (`snap=3, offer=null, code=PR-08, status=PENDING`).
6. **Admin (`#2`) Governance Verification:**
   - `listReviews(PENDING, "PR-08")` → returned `total = 1` (`review #2`).
   - `reviewException(#2, FLAGGED, "[AUDIT_RPE_B2] Confirmed 4-row Go Vap spam cluster (dup=0.7500)")` → SQL `status = FLAGGED`, `reviewed_by_account_id = 2`, `reviewed_at = 2026-12-29 18:03:55.53`; **`audit_logs #751`** captured exact before (`{"status": "PENDING"}`) and after (`{"status": "FLAGGED", "reviewedByAccountId": 2, "triggerRuleCode": "PR-08", ...}`).
   - Revert attempt `FLAGGED -> PENDING` → rejected with **`HTTP 400 VALIDATION_ERROR`** ("Trạng thái kết luận rà soát phải là ACKNOWLEDGED hoặc FLAGGED."). **Verdict: PASS.**

#### Part B: `Pentax K1000` (Item `#18`, Snapshot `#4`)
1. **Included vs. Excluded Observations (`37` rows):**
   - **INCLUDED (after Algo 2 dedup):** `#17..#24` (`AUDIT_RPE_B2_PENTAX_01..08`, `1,500k..2,200k` across 8 distinct districts, `NEEDS_REVIEW`, `null` grade, age `0d`).
   - **DEDUP COLLAPSED:** `#25` (`PENTAX_09`, `Quận 1 / 1,500k`, `3d`) and `#26` (`PENTAX_10`, `Quận 3 / 1,600k`, `5d`).
   - **OTHER 27 ROWS EXCLUDED:** Batch 1 `SOLD` (`#1..#5`), combo (`#8`), noise (`#11`), other models at `EXACT_MODEL`.
2. **Algo 3 (`LINEAR_INTERPOLATION`):** `raw = 10`, `unique = 8`, **`dup = 0.2000 <= 0.50`**, `flagPr08Spam = false`, `sorted = [1,500k, 1,600k, 1,700k, 1,800k, 1,900k, 2,000k, 2,100k, 2,200k]` → `Q1 = 1,675,000`, `Q2 = 1,850,000`, `Q3 = 2,025,000`, `IQR = 350,000`, `D = 0.1892`, `L_soft = 1,150,000`, `U_soft = 2,550,000`, `L_ext = 625,000`, `U_ext = 3,075,000`.
3. **Algo 4:** All 8 rows `null (0.85) -> Grade B (0.85)` (`ratio = 1.00`, `deltaOpt = 0`) → `suggested_price_vnd = 1,850,000`.
4. **Algo 5:** `S_sample = 8/20 = 0.4000`, `S_match = 1.0000`, `S_cond = 0.1000`, `S_recency = 0.5000` → `S_conf = 0.4900` (`LOW`, `< 0.55`).
5. **Algo 6:** `rule_tags = ["PR-03", "PR-07", "PR-10"]` (**NO `PR-08`**), `block = false`, `snapshot_id = 4`, **`price_exception_reviews = 0` rows**. **Verdict: PASS.**

---

### 5.4 Flow 2D — `Rolleiflex 2.8F` (Item `#19`) & `Exakta Varex` (Item `#20`) + `NEAREST_RANK` Toggle

#### Part A: `Rolleiflex 2.8F` (Item `#19`, Snapshot `#5` — `FALLBACK_CATEGORY` & Batch 1 `SOLD` Interaction)
1. **Included vs. Excluded Observations (`37` rows) & Explicit Batch 1 `SOLD` Interaction:**
   - **Batch 1 `SOLD_TRANSACTION` Interaction:** `Rolleiflex 2.8F` has `0` `EXACT_MODEL` and `0` `COMPARABLE_VARIANT` matches in either space, so it enters `FALLBACK_CATEGORY`. In `SOLD_TRANSACTION`, only **`2`** non-combo `CAMERA_BODY` rows exist (`#1 SALE#1 LEICA M6` `48M` + `#3 SALE#3 CONTAX T2` `24M`; `#2/#4` excluded as combos, `#5` excluded as `LENS`). Because `2 < 3` (`MIN_PREFERRED_SAMPLES`) while `ASKING_LISTING` has `30` raw rows (`30 >= 2`), the engine strictly falls back to `ASKING_LISTING` without mixing `SOLD` and `ASKING`.
   - **EXCLUDED:** `#1..#5` (price-space/combo/type), `#8` (`combo=true`), `#11` (`noise=true`), `#13..#15` (`REBEL` dedup collapsed), `#25..#26` (`PENTAX` dedup collapsed).
   - **INCLUDED IN ALGO 3 & 4 (`14` `WORKING` rows):** `#6` (`SRT_01`), `#7` (`SRT_02`), `#9` (`KON_01`), `#10` (`NIK_01`), `#12` (`OM1_01`), `#16` (`REBEL_04`), `#17..#24` (`PENTAX_01..08`).
   - **INCLUDED IN ALGO 3 ONLY / SKIPPED IN ALGO 4 (`11` `PARTS_OR_REPAIR` rows — `PR-04`):** `#27..#37` (`POR_01..11`, `210d` old) — **never extrapolated upward** into `WORKING` target (`PR-04` triggered).
2. **Algo 3 (`LINEAR_INTERPOLATION`):** `raw = 30`, `unique = 25`, `dup = 0.1667`, `flagPr08Spam = true` *(see note below!)*, `sorted(25) = [150k, 200k×6, 300k, 400k, 500k, 550k, 600k, 700k, 750k, 1,100k, 1,200k, 1,500k, 1,600k, 1,700k, 1,800k, 1,800k, 1,900k, 2,000k, 2,100k, 2,200k]` → `Q1 = 200,000`, `Q2 = 700,000`, `Q3 = 1,700,000`, `IQR = 1,500,000`, **`D = 2.1429 > 0.50` (`PR-06`)**, `L_soft = 0`, `U_soft = 3,950,000`, `L_ext = 0`, `U_ext = 6,200,000`.
3. **Algo 4 (Target: Grade `B` `0.85`, `WORKING` `1.00`, clean optics `0`):**
   - 11 `POR` rows (`#27..#37`) skipped by **`PR-04`** guardrail.
   - 14 `WORKING` rows adjusted: `#12 OM1_01` (`700k × 0.85/0.70 = 850,000`, minus `-400,000` CLA = `1,250,000`); `#6 SRT_01` (`1,100k × 0.85/0.70 = 1,335,714`); remaining 12 ungraded rows unchanged (`ratio = 1.00`).
   - `sortedAdjusted(14) = [150k, 300k, 550k, 1,200k, 1,250k, 1,335,714, 1,500k, 1,600k, 1,700k, 1,800k, 1,900k, 2,000k, 2,100k, 2,200k]` → `suggested_price_vnd = 1,550,000`.
4. **Algo 5:** `S_sample = 1.0000` (`min(1, 25/20)`), `S_match = 0.3000`, `S_cond = 0.3480`, `S_recency = 0.3780`, **`medianAge = 0d`** → `S_conf = 0.5687` (`MEDIUM`).
5. **Algo 6:** `rule_tags = ["PR-04", "PR-05", "PR-06", "PR-07", "PR-08", "PR-10"]`, `block = false`, `snapshot_id = 5`, auto-created `price_exception_reviews #3` (`PR-08`, `PENDING`).
   - **Important Real-Data Observations (Expected & V4-Compliant):**
     1. **`PR-08` fired despite `dup = 0.1667 <= 0.50`:** Because `REBEL_01..04` (`#13..#16`) are inside the `FALLBACK_CATEGORY` pool and share `sellerHash = b2_rebel_spam` (`maxSameSellerDuplicates = 3 >= 3`), Algo 2's second spam clause triggered `PR-08`.
     2. **`PR-09` did NOT fire on Item 2E (`medianAge = 0d`):** Across the 25 unique `FALLBACK_CATEGORY` rows, 14 are fresh (`0d`) and 11 (`POR_01..11`) are stale (`210d`), so the 13th sorted age is `0d <= 180d`. `PR-09` fires cleanly on Item 2F below where all 11 matched rows are `210d` old.

#### Part B: `Exakta Varex` (Item `#20`, `PARTS_OR_REPAIR`) — `LINEAR_INTERPOLATION` (Snapshot `#6`) vs. `NEAREST_RANK` (Snapshot `#7`)
1. **Included vs. Excluded Observations (`37` rows):**
   - **INCLUDED (`11` rows, `COMPARABLE_VARIANT` on `brand = EXAKTA`):** `#27..#37` (`AUDIT_RPE_B2_POR_01..11`, `ASKING_LISTING`, `NEEDS_REVIEW`, Grade `D`, `PARTS_OR_REPAIR`, age **`210d`**, prices `[200k×6, 400k, 500k, 600k, 750k, 1,800k]`).
   - **EXCLUDED (`26` rows):** Batch 1 `SOLD` (`#1..#5`), combo (`#8`), noise (`#11`), and `19` non-Exakta asking rows excluded because `COMPARABLE_VARIANT` matched `EXAKTA`.
2. **Algo 3 Comparison (`LINEAR_INTERPOLATION` vs. `NEAREST_RANK` Live Toggle via `SystemParameterAdminService`):**

| Metric | Snapshot `#6` (`LINEAR_INTERPOLATION`) | Snapshot `#7` (`NEAREST_RANK`) | Expected V4 Spec | Verdict |
|---|---:|---:|---|---|
| `config_snapshot.quantileMethod` | `LINEAR_INTERPOLATION` | **`NEAREST_RANK`** | Exact live config frozen in JSONB | **PASS** |
| `Q1` | `200,000` | `200,000` | `200,000` / `200,000` | **PASS** |
| `Q2` (Median) | `200,000` | `200,000` | `200,000` / `200,000` | **PASS** |
| **`Q3`** | **`550,000`** | **`600,000`** | `550,000` (Linear) / `600,000` (Nearest-Rank) | **PASS** |
| `IQR` | `350,000` | `400,000` | `350,000` / `400,000` | **PASS** |
| `L_soft` / **`U_soft`** | `0` / **`1,075,000`** | `0` / **`1,200,000`** | `1,075,000` (Linear) / `1,200,000` (Nearest-Rank) | **PASS** |
| `L_ext` / `U_ext` | `0` / `1,600,000` | `0` / `1,800,000` | `1,600,000` / `1,800,000` | **PASS** |
| Dispersion `D` | `1.7500` | `2.0000` | `1.7500` / `2.0000` (`> 0.50` → `PR-06`) | **PASS** |

3. **Algo 4:** Target is Grade `D` (`0.50`), `PARTS_OR_REPAIR` (`0.45`), clean optics → same-condition ratio `1.00 × 1.00`, `deltaOpt = 0` → `suggested_price_vnd = 200,000` (both snapshots), `partsOrRepairGuardrailTriggered = true` (`PR-04`).
4. **Algo 5:** `S_sample = 11/20 = 0.5500`, `S_match = 0.7000` (`COMPARABLE_VARIANT`), `S_cond = 0.5000` (Grade `D` `NEEDS_REVIEW`), `S_recency = 2^(-210/180) × 0.50 = 0.2227`, **`medianAge = 210d > 180d` (`PR-09`)** → `S_conf = 0.5259` (**`LOW` `< 0.55`** → **`PR-03`**).
5. **Algo 6 (Full Multi-Tag Accumulation, Zero Early Return):**
   - Bare Snapshots `#6` & `#7`: `rule_tags = ["PR-03", "PR-04", "PR-05", "PR-06", "PR-07", "PR-09", "PR-10"]`, `block = false`.
   - Offer Evaluation (`evaluateOfferAgainstSnapshot(snap=#6, 1,800,000)`): `1,800,000 > U_soft (1,075,000)` AND `> U_ext (1,600,000)` → **`rule_tags = ["PR-01", "PR-02", "PR-03", "PR-04", "PR-05", "PR-06", "PR-07", "PR-09", "PR-10"]`**, **`block = false`**, `requiresExceptionReason = true`. **Verdict: PASS.**

---

### 5.5 Flow 2E — `ACCESSORY` Flash (Item `#21`, Snapshot `#8`)

1. **Valuation Profile Check (`ConditionReportValuationProfileExtractor`):**
   - Report `#17`: `Grade = B`, `COSMETIC_CONDITION = DEFECTIVE`, `FUNCTIONALITY = PASS`, `COMPATIBILITY_MOUNT = PASS`.
   - Extracted profile: **`overallGrade = B, functionalStatus = WORKING, hasOpticalDefect = false`** (cosmetic defect does NOT double-penalize into `MINOR_ISSUE`).
2. **Included vs. Excluded Observations (`37` rows):**
   - **INCLUDED:** `0` rows.
   - **EXCLUDED:** All `37` rows (`36` `CAMERA_BODY` + `1` `LENS`) excluded due to `ASSET_TYPE_MISMATCH (!= ACCESSORY)`.
3. **Algo 3–6 Trace (Snapshot `#8` SQL Row Verified):**
   - **Algo 3:** `raw = 0`, `unique = 0`, `dup = 0.0000`, `Q1 = Q2 = Q3 = IQR = D = L_soft = U_soft = L_ext = U_ext = null`.
   - **Algo 4:** `suggested_price_vnd = null`.
   - **Algo 5:** `S_sample = 0.0000`, `S_match = 0.0000`, `S_cond = 0.0000`, `S_recency = 0.0000`, **`S_conf = 0.0000` (`LOW`)**, `medianAge = null`.
   - **Algo 6:** `match_level = NONE`, **`rule_tags = ["PR-03"]`**, **`block = false`**, `requiresJustification = false`, `snapshot_id = 8`, `reviews = 0`. **Verdict: PASS.**

---

## 6. Post-Batch-2 Readiness & STOP GATE

- `filmlink_staging` is verified consistent, `RPE_QUANTILE_METHOD` is restored to `LINEAR_INTERPOLATION`, and all 3 discovered production defects are fixed and covered by passing Checkstyle + `70/70` pricing unit tests.
- **STOP GATE:** Execution halted before any checkout, settlement, handover flywheel, or 7-day return operations. Ready to proceed with **Batch 3** upon explicit user approval.
