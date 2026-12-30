# FilmLink Reference Price Engine — Batch 3 Live Audit Report (`HIGH` Cohort, Versioned Agreements, 1-VND Settlement & Data Flywheel)

**Audit Date:** 2026-12-29 (UTC+7)  
**Target Environment:** Remote Azure PostgreSQL 18.6 (`***.postgres.database.azure.com:5432`, DB `filmlink`, schema `filmlink_staging`, `sslmode=require`)  
**Runtime Stack:** Spring Boot `4.1.1`, Java `21`, Hibernate `7.4.5.Final` (`ddl-auto: validate` = **PASS**), Active Payment Gateway = **`vnpay`** (real HMAC-SHA512 verification), Local Temp Storage (`/tmp/filmlink-audit-b3-storage`), No-Op Email Stub  
**Branch:** `feature/reference-price-engine`  
**Audit Scope:** Batch 3 ONLY (Zero 7-day returns, `BR-50` loss/damage, parameter boundary attacks, or DB trigger probes — deferred to Batch 4)

---

## 1. Executive Verdict

| Audit Area | V4 / Business Spec | Live Execution Result | Verdict |
| :--- | :--- | :--- | :--- |
| **Step 1.1: 10 Clean 60d `SOLD_TRANSACTION` Seed** | Idempotent `AUDIT_RPE_B3_SOLD_01..10`, `1,000k..1,450k` step `50k`, `ELIGIBLE`, Grade `B` | Rows `#38..#47` inserted & verified idempotent via `uq_mpo_source_external_ref` | **COMPLIANT** |
| **Step 1.2: End-to-End Item (`[AUDIT_RPE_B3]`)** | `Minolta SRT 101`, `CAMERA_BODY`, Grade `B`, `6/6 PASS`, `4` photos | `bookingId=22`, `itemId=22`, `reportId=18`, `normalized_model='SRT101'` | **COMPLIANT** |
| **Step 2.1: Automatic Space Switch & `HIGH` Tier** | Tier-First `EXACT_MODEL` → `SOLD_TRANSACTION`, `Q2=1,225k`, `S_conf=0.7941`, `HIGH`, `[]` | Snapshot `#10` exact match across Algos 1–6; ignored Batch 2 `ASKING` (`#6,#7`) & combo (`#8`) | **COMPLIANT** |
| **Step 2.2: All 3 Wave 3 Snapshot Bindings + `v1 → v2`** | `createInitialOffer`, `counterOfferByLab`, `proposePriceReduction` freeze snapshot; immutable `[v1, v2]` | Offers `#16` (`snap #10`), `#18` (`snap #10`), `#19` (`snap #11`); Agreements `#9 (v1: 1,200,000)` & `#10 (v2: 1,000,010)` | **COMPLIANT** |
| **Step 2.3: Online Purchase (`1,000,010`), 1-VND Split & IPN Replay** | `100,001 + 50,001 + 850,008 == 1,000,010`; IPN #1 `00`, IPN #2 `02` idempotent | Sale `#9`, Payment `#128` (`vnpay` HMAC-SHA512 valid); Replay returned `RspCode=02`, `0` duplicates | **COMPLIANT** |
| **Step 2.4: `recordHandover()` + `AFTER_COMMIT` Flywheel** | `Sale=COMPLETED`, `Listing=SOLD`, `Item=SOLD`, `Commission=SETTLED (50,001)`, Flywheel `#11` | Commission `#74` (`DEDUCTED/SETTLED/50,001`), Flywheel Obs `#68` (`1,000,010`, `ELIGIBLE`), live pool = **`11` rows** | **COMPLIANT** |
| **Step 2.4b: `MarketObservationEventListenerTest`** | Outer `try-catch` isolates `REQUIRES_NEW` DB/runtime failures | Maven Checkstyle (`0` errors) + **`5/5` tests PASSED** (`TC-W4-L01..L05`) | **COMPLIANT** |

**Production Defects Discovered in Batch 3:** **0** (all Waves 1–4 flows executed cleanly on the first full live run after Batch 2's `ProductMatcherImpl` Tier-First fix).  
**Test Suite Enhancement Added:** Created standalone `src/test/java/com/fa26se088/filmlink/service/marketplace/pricing/listener/MarketObservationEventListenerTest.java` (`TC-W4-L01..L05`) to allow targeted execution via `-Dtest=MarketObservationEventListenerTest`.

---

## 2. Batch 4 Handoff Summary & Created Record Inventory

### 2.1 Primary IDs Handed Off to Batch 4 (7-Day `BR-56` Direct Lab Return & Flywheel Invalidation)

| Logical Handle | Table | Live Staging ID | Key Live Values |
| :--- | :--- | :---: | :--- |
| `bookingB3.id` | `consignment_bookings` | **`22`** | `booking_code = CBKCYZTQ3MJA4`, `film_lab_id = 1`, `seller_account_id = 1` |
| `itemB3.id` | `consignment_items` | **`22`** | `[AUDIT_RPE_B3] Minolta SRT 101`, `CAMERA_BODY`, `normalized_model = SRT101`, `status = SOLD`, `agreed_price_vnd = 1,000,010` |
| `reportB3.id` | `condition_reports` | **`18`** | `conclusion = ACCEPTED`, `overall_grade = B`, `6/6 PASS` checks (locked after publish) |
| `listingB3.id` | `consignment_listings` | **`9`** | `status = SOLD`, `price_vnd = 1,000,010`, `published_at = 2026-12-29T11:27:51Z` |
| `snapHighId` | `reference_price_snapshots` | **`10`** | `SOLD_TRANSACTION`, `EXACT_MODEL`, `n=10`, `Q2 = 1,225,000`, `S_conf = 0.7941 (HIGH)`, `rule_tags = []` |
| `snapHighId2` | `reference_price_snapshots` | **`11`** | `SOLD_TRANSACTION`, `EXACT_MODEL`, `n=10`, `Q2 = 1,225,000`, `S_conf = 0.7941 (HIGH)`, `rule_tags = []` |
| `offerInit.id` | `price_offers` | **`16`** | `INITIAL`, Round `1`, `LAB`, `1,250,000`, `COUNTERED`, `reference_snapshot_id = 10` |
| `offerSeller.id` | `price_offers` | **`17`** | `INITIAL`, Round `1`, `SELLER`, `1,220,000`, `COUNTERED`, `reference_snapshot_id = NULL` |
| `offerLabCounter.id` | `price_offers` | **`18`** | `INITIAL`, Round `2`, `LAB`, `1,200,000`, `ACCEPTED`, `reference_snapshot_id = 10` |
| `offerReduction.id` | `price_offers` | **`19`** | `PRICE_REDUCTION`, Round `1`, `LAB`, `1,000,010`, `ACCEPTED`, `reference_snapshot_id = 11` |
| `agreementV1.id` | `consignment_price_agreements` | **`9`** | `version_number = 1`, `agreed_price_vnd = 1,200,000`, `price_offer_id = 18`, `reference_snapshot_id = 10` |
| `agreementV2.id` | `consignment_price_agreements` | **`10`** | `version_number = 2`, `agreed_price_vnd = 1,000,010`, `price_offer_id = 19`, `reference_snapshot_id = 11` |
| `paymentB3.id` | `payments` | **`128`** | `transaction_code = P7CBK1MCCZVU`, `SALE_PAYMENT / IN / VNPAY / SUCCEEDED`, `amount_vnd = 1,000,010` |
| `saleB3.id` | `consignment_sales` | **`9`** | `sale_code = CSL5WB4AX7LME`, `buyer = 5`, `status = COMPLETED`, `handed_over_at = 2026-12-29T11:27:56Z`, `return_window_ends_at = 2027-01-05T11:27:56Z` |
| `commissionB3.id` | `commissions` | **`74`** | `kind = SALE`, `collection_mode = DEDUCTED`, `status = SETTLED`, `base = 1,000,010`, `rate = 5.00%`, `amount_vnd = 50,001` |
| `flywheelObsB3.id` | `market_price_observations` | **`68`** | `SOLD_TRANSACTION / INTERNAL_SALE / ELIGIBLE`, `consignment_sale_id = 9`, `MINOLTA / SRT101`, `observed_price_vnd = 1,000,010` |

> **PostgreSQL Sequence Note:** `flywheelObsB3.id = 68` jumped past `#47` because `ON CONFLICT DO NOTHING` in PostgreSQL `GENERATED BY DEFAULT AS IDENTITY` consumes sequence values on conflict-skipped retries (`#48..#67`), which is expected PostgreSQL behavior and left zero duplicate rows in `market_price_observations`.

### 2.2 Reversible vs. Irreversible Append-Only Row Delta (`filmlink_staging`)

| Table | Post-Batch-2 | Post-Batch-3 | Delta | Mutability / Trigger Status |
| :--- | :---: | :---: | :---: | :--- |
| `market_price_observations` | 37 | **48** | **+11** | **Reversible** (`#38..#47` tagged `AUDIT_RPE_B3_SOLD_*`; `#68` linked to `sale #9`) |
| `consignment_bookings` | 21 | **22** | **+1** | Mutable (`#22`, FK-parent of item `#22`) |
| `consignment_items` | 21 | **22** | **+1** | Mutable (`#22`, `[AUDIT_RPE_B3]`, FK-referenced by append-only snapshots/offers/agreements) |
| `consignment_item_photos` | 76 | **80** | **+4** | Reversible (`4` local temp JPEG keys for item `#22`) |
| `condition_reports` | 17 | **18** | **+1** | **Locked post-publish** (`#18`, protected by `trg_condition_reports_lock_after_publish`) |
| `condition_report_checks` | 99 | **105** | **+6** | **Locked post-publish** (`6` checks for report `#18`) |
| `reference_price_snapshots` | 9 | **11** | **+2** | **IRREVERSIBLE APPEND-ONLY** (`#10, #11` — `trg_append_only`) |
| `price_offers` | 15 | **19** | **+4** | **IRREVERSIBLE** (`#16..#19` — `trg_price_offers_immutable`) |
| `price_exception_reviews` | 3 | **3** | **0** | Reversible (zero exception reviews triggered in Batch 3) |
| `consignment_price_agreements` | 8 | **10** | **+2** | **IRREVERSIBLE APPEND-ONLY** (`#9, #10` — `trg_append_only`) |
| `consignment_listings` | 8 | **9** | **+1** | Mutable (`#9`, `SOLD`, FK-parent of sale `#9`) |
| `consignment_sales` | 7 | **8** | **+1** | Mutable (`#9`, `COMPLETED`, Batch 4 target) |
| `consignment_handovers` | 5 | **6** | **+1** | Mutable (handover proof for sale `#9`) |
| `consignment_handover_photos` | 10 | **11** | **+1** | Mutable (`1` handover photo) |
| `payments` | 121 | **122** | **+1** | Financial ledger (`#128`, `SUCCEEDED`) |
| `payment_gateway_events` | 34 | **35** | **+1** | **IRREVERSIBLE APPEND-ONLY** (`#35`, `trg_append_only`, `vnp_SecureHash` redacted in `raw_payload`) |
| `commissions` | 73 | **74** | **+1** | Financial ledger (`#74`, `SALE / DEDUCTED / SETTLED`, Batch 4 `BR-56` adjustment target) |
| `audit_logs` | 753 | **769** | **+16** | **IRREVERSIBLE APPEND-ONLY** (`trg_append_only`, `+3` item creation + `+13` Batch 3 flow events) |

---

## 3. Step 1 Verification — Seeded `SOLD_TRANSACTION` Cohort & Item Setup

### 3.1 Actual PostgreSQL Rows — `AUDIT_RPE_B3_SOLD_01..10`

```sql
SELECT id, external_ref, price_space, source_type, eligibility, asset_type,
       brand, raw_model, normalized_model, condition_grade, functional_status,
       has_optical_defect, is_combo_bundle, is_noise, observed_price_vnd, district, observed_at
FROM market_price_observations
WHERE external_ref LIKE 'AUDIT_RPE_B3_SOLD_%'
ORDER BY id;
```

| `id` | `external_ref` | `price_space` | `source_type` | `eligibility` | `brand` / `normalized_model` | `grade` / `func` / `opt` | `observed_price_vnd` | `district` | `observed_at` (UTC+7) |
| :---: | :--- | :--- | :--- | :--- | :--- | :--- | :---: | :--- | :--- |
| `38` | `AUDIT_RPE_B3_SOLD_01` | `SOLD_TRANSACTION` | `INTERNAL_SALE` | `ELIGIBLE` | `MINOLTA` / `SRT101` | `B` / `WORKING` / `false` | `1,000,000` | `Quận 3` | `2026-10-30 18:24:22` |
| `39` | `AUDIT_RPE_B3_SOLD_02` | `SOLD_TRANSACTION` | `INTERNAL_SALE` | `ELIGIBLE` | `MINOLTA` / `SRT101` | `B` / `WORKING` / `false` | `1,050,000` | `Quận 3` | `2026-10-30 18:24:22` |
| `40` | `AUDIT_RPE_B3_SOLD_03` | `SOLD_TRANSACTION` | `INTERNAL_SALE` | `ELIGIBLE` | `MINOLTA` / `SRT101` | `B` / `WORKING` / `false` | `1,100,000` | `Quận 3` | `2026-10-30 18:24:22` |
| `41` | `AUDIT_RPE_B3_SOLD_04` | `SOLD_TRANSACTION` | `INTERNAL_SALE` | `ELIGIBLE` | `MINOLTA` / `SRT101` | `B` / `WORKING` / `false` | `1,150,000` | `Quận 3` | `2026-10-30 18:24:22` |
| `42` | `AUDIT_RPE_B3_SOLD_05` | `SOLD_TRANSACTION` | `INTERNAL_SALE` | `ELIGIBLE` | `MINOLTA` / `SRT101` | `B` / `WORKING` / `false` | `1,200,000` | `Quận 3` | `2026-10-30 18:24:22` |
| `43` | `AUDIT_RPE_B3_SOLD_06` | `SOLD_TRANSACTION` | `INTERNAL_SALE` | `ELIGIBLE` | `MINOLTA` / `SRT101` | `B` / `WORKING` / `false` | `1,250,000` | `Quận 3` | `2026-10-30 18:24:22` |
| `44` | `AUDIT_RPE_B3_SOLD_07` | `SOLD_TRANSACTION` | `INTERNAL_SALE` | `ELIGIBLE` | `MINOLTA` / `SRT101` | `B` / `WORKING` / `false` | `1,300,000` | `Quận 3` | `2026-10-30 18:24:22` |
| `45` | `AUDIT_RPE_B3_SOLD_08` | `SOLD_TRANSACTION` | `INTERNAL_SALE` | `ELIGIBLE` | `MINOLTA` / `SRT101` | `B` / `WORKING` / `false` | `1,350,000` | `Quận 3` | `2026-10-30 18:24:22` |
| `46` | `AUDIT_RPE_B3_SOLD_09` | `SOLD_TRANSACTION` | `INTERNAL_SALE` | `ELIGIBLE` | `MINOLTA` / `SRT101` | `B` / `WORKING` / `false` | `1,400,000` | `Quận 3` | `2026-10-30 18:24:22` |
| `47` | `AUDIT_RPE_B3_SOLD_10` | `SOLD_TRANSACTION` | `INTERNAL_SALE` | `ELIGIBLE` | `MINOLTA` / `SRT101` | `B` / `WORKING` / `false` | `1,450,000` | `Quận 3` | `2026-10-30 18:24:22` |

Idempotency re-run check: `ON CONFLICT (source_type, external_ref) WHERE external_ref IS NOT NULL DO NOTHING` inserted **`0`** rows on replay (`newlyInserted = 0`).

---

## 4. Step 2.1 — Intermediate Formula Trace (`snapHighId = 10` & `snapHighId2 = 11`)

Both `snapHighId = 10` (pre-offer, `itemB3.status = AWAITING_INSPECTION`) and `snapHighId2 = 11` (pre-price-reduction, `itemB3.status = LISTED`) evaluated the identical live 47-row `market_price_observations` pool for Target Item `#22` (`CAMERA_BODY`, `brand = Minolta`, `model = SRT 101`, `normalized_model = SRT101`, `combo = false`, Grade `B`, `WORKING`, `hasOpticalDefect = false`) and produced bit-for-bit identical statistical outputs.

### 4.1 Layer 2 — Observation Inclusion / Exclusion Trace (All 47 Live DB Rows)

`ProductMatcherImpl` result: `priceSpaceUsed = SOLD_TRANSACTION`, `matchLevel = EXACT_MODEL`, `askingPriceOnly = false`, `needsReviewFallbackUsed = false`, `matchedCount = 10`.

| Observation ID(s) | Reference / Sale | Asset / Brand / Model | Price Space | Eligibility | Price (VND) | Grade / Func / Opt | Age | Verdict & Exact Reason |
| :---: | :--- | :--- | :--- | :--- | :---: | :--- | :---: | :--- |
| `#38..#47` (`10` rows) | `AUDIT_RPE_B3_SOLD_01..10` | `CAMERA_BODY` / `MINOLTA` / `SRT101` | `SOLD_TRANSACTION` | `ELIGIBLE` | `1,000,000`..`1,450,000` | `B` / `WORKING` / `false` | `60d` | **INCLUDED** (`EXACT_MODEL` `SOLD_TRANSACTION` `ELIGIBLE >= 3`) |
| `#1` | `SALE#1` | `CAMERA_BODY` / `LEICA` / `M6CLASSIC072CHROME` | `SOLD_TRANSACTION` | `ELIGIBLE` | `48,000,000` | `A` / `WORKING` / `false` | `44d` | **EXCLUDED**: `HIGHER_TIER_MATCH` (`EXACT_MODEL` matched `MINOLTA/SRT101`) |
| `#2` | `SALE#2` | `CAMERA_BODY` / `CANON` / `AE1PROGRAMFD50MMF14` | `SOLD_TRANSACTION` | `ELIGIBLE` | `4,500,000` | `B` / `WORKING` / `false` | `37d` | **EXCLUDED**: `COMBO_MISMATCH` (`is_combo_bundle = true`) |
| `#3` | `SALE#3` | `CAMERA_BODY` / `CONTAX` / `T2TITANIUMSILVER` | `SOLD_TRANSACTION` | `ELIGIBLE` | `24,000,000` | `A` / `WORKING` / `false` | `28d` | **EXCLUDED**: `HIGHER_TIER_MATCH` (`EXACT_MODEL` matched `MINOLTA/SRT101`) |
| `#4` | `SALE#4` | `CAMERA_BODY` / `NIKON` / `FM2NBLACKNIKKOR50MMF18` | `SOLD_TRANSACTION` | `ELIGIBLE` | `6,800,000` | `A` / `WORKING` / `false` | `21d` | **EXCLUDED**: `COMBO_MISMATCH` (`is_combo_bundle = true`) |
| `#5` | `SALE#6` | `LENS` / `CANON` / `6E` | `SOLD_TRANSACTION` | `ELIGIBLE` | `3,500,000` | `B` / `WORKING` / `false` | `18d` | **EXCLUDED**: `ASSET_TYPE_MISMATCH` (`LENS != CAMERA_BODY`) |
| `#6` | `AUDIT_RPE_B2_SRT_01` | `CAMERA_BODY` / `MINOLTA` / `SRT101` | `ASKING_LISTING` | `ELIGIBLE` | `1,100,000` | `C` / `WORKING` / `false` | `0d` | **EXCLUDED**: `PRICE_SPACE_SEPARATED` (`ASKING_LISTING` ignored; `SOLD_TRANSACTION` matched at `EXACT_MODEL`) |
| `#7` | `AUDIT_RPE_B2_SRT_02` | `CAMERA_BODY` / `MINOLTA` / `SRT101` | `ASKING_LISTING` | `NEEDS_REVIEW` | `1,200,000` | `null` / `WORKING` / `false` | `0d` | **EXCLUDED**: `PRICE_SPACE_SEPARATED` (`ASKING_LISTING` ignored; `SOLD_TRANSACTION` matched at `EXACT_MODEL`) |
| `#8` | `AUDIT_RPE_B2_SRT_03` | `CAMERA_BODY` / `MINOLTA` / `SRT101KMLENS50MMF14` | `ASKING_LISTING` | `NEEDS_REVIEW` | `1,600,000` | `null` / `WORKING` / `false` | `0d` | **EXCLUDED**: `COMBO_MISMATCH` (`is_combo_bundle = true`) |
| `#11` | `AUDIT_RPE_B2_NOISE_01` | `CAMERA_BODY` / `BOYA` / `MICROBOYAQUAYFILM` | `ASKING_LISTING` | `EXCLUDED` | `5,000,000` | `null` / `WORKING` / `false` | `0d` | **EXCLUDED**: `NOISE_FLAGGED` (`is_noise = true`, `eligibility = EXCLUDED`) |
| `#9,#10,#12..#37` (`28` rows) | Batch 2 `KON/NIK/OM1/REBEL/PENTAX/POR` | Other `CAMERA_BODY` models | `ASKING_LISTING` | `ELIGIBLE`/`NEEDS_REVIEW` | `150k..2,200k` | Various | `0..210d` | **EXCLUDED**: `PRICE_SPACE_SEPARATED` (`ASKING_LISTING` ignored; `SOLD_TRANSACTION` matched at `EXACT_MODEL`) |

### 4.2 Algo 2 & Algo 3 Trace (Pre-IQR Dedup, Quantiles, Dispersion & Tukey Fences)

- **Algo 2 (`PreIqrDeduplicator`):** `rawCount = 10`, `uniqueCount = 10`, `duplicateRatio = 0.0000`, `flagPr08Spam = false` (all `SOLD_TRANSACTION` rows are exempt from asking-listing spam deduplication).
- **Sorted Price Array ($n = 10$):** `[1000000, 1050000, 1100000, 1150000, 1200000, 1250000, 1300000, 1350000, 1400000, 1450000]`
- **Method:** `LINEAR_INTERPOLATION` (Type 7, $h = p(n - 1)$):
  - $Q_1$ ($p=0.25$, $h=2.25$): $1,100,000 + 0.25 \times (1,150,000 - 1,100,000) = \mathbf{1,112,500}$
  - $Q_2$ ($p=0.50$, $h=4.50$): $1,200,000 + 0.50 \times (1,250,000 - 1,200,000) = \mathbf{1,225,000}$
  - $Q_3$ ($p=0.75$, $h=6.75$): $1,300,000 + 0.75 \times (1,350,000 - 1,300,000) = \mathbf{1,337,500}$
  - $\text{IQR} = Q_3 - Q_1 = \mathbf{225,000}$
  - $D = \text{IQR} / Q_2 = 225,000 / 1,225,000 = \mathbf{0.1837}$ ($\le 0.50$, no `PR-06`)
  - $L_{\text{soft}} = \max(0, 1,112,500 - 1.5 \times 225,000) = \mathbf{775,000}$; $U_{\text{soft}} = 1,337,500 + 1.5 \times 225,000 = \mathbf{1,675,000}$
  - $L_{\text{ext}} = \max(0, 1,112,500 - 3.0 \times 225,000) = \mathbf{437,500}$; $U_{\text{ext}} = 1,337,500 + 3.0 \times 225,000 = \mathbf{2,012,500}$

### 4.3 Algo 4 Trace (Per-Observation Condition Adjustment — Scale First, CLA Second)

Target profile: `Grade = B (0.85)`, `FunctionalStatus = WORKING (1.00)`, `hasOpticalDefect = false` (`targetOptOffset = 0`).

| `obsId` | `external_ref` | $P_{\text{obs}}$ | Grade Scale ($0.85/0.85$) | Func Scale ($1.00/1.00$) | $P_{\text{scaled}}$ | $\Delta_{\text{opt}}$ | $P_{\text{adj}}$ |
| :---: | :--- | :---: | :---: | :---: | :---: | :---: | :---: |
| `38` | `AUDIT_RPE_B3_SOLD_01` | `1,000,000` | `1.00000000` | `1.00000000` | `1,000,000.00` | `0` | `1,000,000` |
| `39` | `AUDIT_RPE_B3_SOLD_02` | `1,050,000` | `1.00000000` | `1.00000000` | `1,050,000.00` | `0` | `1,050,000` |
| `40` | `AUDIT_RPE_B3_SOLD_03` | `1,100,000` | `1.00000000` | `1.00000000` | `1,100,000.00` | `0` | `1,100,000` |
| `41` | `AUDIT_RPE_B3_SOLD_04` | `1,150,000` | `1.00000000` | `1.00000000` | `1,150,000.00` | `0` | `1,150,000` |
| `42` | `AUDIT_RPE_B3_SOLD_05` | `1,200,000` | `1.00000000` | `1.00000000` | `1,200,000.00` | `0` | `1,200,000` |
| `43` | `AUDIT_RPE_B3_SOLD_06` | `1,250,000` | `1.00000000` | `1.00000000` | `1,250,000.00` | `0` | `1,250,000` |
| `44` | `AUDIT_RPE_B3_SOLD_07` | `1,300,000` | `1.00000000` | `1.00000000` | `1,300,000.00` | `0` | `1,300,000` |
| `45` | `AUDIT_RPE_B3_SOLD_08` | `1,350,000` | `1.00000000` | `1.00000000` | `1,350,000.00` | `0` | `1,350,000` |
| `46` | `AUDIT_RPE_B3_SOLD_09` | `1,400,000` | `1.00000000` | `1.00000000` | `1,400,000.00` | `0` | `1,400,000` |
| `47` | `AUDIT_RPE_B3_SOLD_10` | `1,450,000` | `1.00000000` | `1.00000000` | `1,450,000.00` | `0` | `1,450,000` |

**Result:** `suggested_price_vnd = median(sortedAdjusted) = 1,225,000 VND`.

### 4.4 Algo 5 & Algo 6 Trace (Confidence Score, Rule Tags & SQL Snapshots `#10`, `#11`)

- **Weights (`config_snapshot` JSONB):** `w = (0.35, 0.25, 0.25, 0.15)`, `N_target = 20`, `T_half = 180d`, `gamma_SOLD = 1.00`, `confTierHighMin = 0.75`.
- $S_{\text{sample}} = \min(1, 10/20) = \mathbf{0.5000}$
- $S_{\text{match}} = \mathbf{1.0000}$ (`EXACT_MODEL`)
- $S_{\text{cond}} = \mathbf{1.0000}$ (10/10 `ELIGIBLE` with Grade `B`)
- $S_{\text{recency}} = \exp(-\ln(2) \times 60 / 180) \times 1.00 = \mathbf{0.7937}$ (`medianAgeDays = 60`)
- $S_{\text{conf}} = 0.35(0.5000) + 0.25(1.0000) + 0.25(1.0000) + 0.15(0.7937005) = \mathbf{0.7941} \ge 0.75 \implies \mathbf{HIGH}$
- **Algo 6:** `rule_tags = []`, `block = false`, `requiresJustification = false`, `0` rows created in `price_exception_reviews`.

| Metric | Expected V4 Spec | Actual SQL (`Snapshot #10`) | Actual SQL (`Snapshot #11`) | Verdict |
| :--- | :--- | :--- | :--- | :---: |
| `price_space_used` | `SOLD_TRANSACTION` | `SOLD_TRANSACTION` | `SOLD_TRANSACTION` | **COMPLIANT** |
| `match_level` | `EXACT_MODEL` | `EXACT_MODEL` | `EXACT_MODEL` | **COMPLIANT** |
| `raw / unique / dup` | `10 / 10 / 0.0000` | `10 / 10 / 0.0000` | `10 / 10 / 0.0000` | **COMPLIANT** |
| `Q1 / Q2 / Q3 / IQR` | `1,112,500 / 1,225,000 / 1,337,500 / 225,000` | `1112500 / 1225000 / 1337500 / 225000` | `1112500 / 1225000 / 1337500 / 225000` | **COMPLIANT** |
| `L_soft / U_soft` | `775,000 / 1,675,000` | `775000 / 1675000` | `775000 / 1675000` | **COMPLIANT** |
| `L_ext / U_ext` | `437,500 / 2,012,500` | `437500 / 2012500` | `437500 / 2012500` | **COMPLIANT** |
| `dispersion_ratio` | `0.1837` | `0.1837` | `0.1837` | **COMPLIANT** |
| `suggested_price_vnd` | `1,225,000` | `1225000` | `1225000` | **COMPLIANT** |
| `confidence_score / tier` | `0.7941 / HIGH` | `0.7941 / HIGH` | `0.7941 / HIGH` | **COMPLIANT** |
| `rule_tags` | `[]` | `[]` | `[]` | **COMPLIANT** |
| `config_snapshot` JSONB | All 25 V4 keys frozen | Populated (`engineVersion: "V4.0"`, `quantileMethod: "LINEAR_INTERPOLATION"`, etc.) | Populated identically | **COMPLIANT** |

---

## 5. Step 2.2 — All 3 Wave 3 Snapshot Bindings & Immutable Versioned Agreements (`v1 → v2`)

### 5.1 Actual PostgreSQL Rows — `price_offers` (Item `#22`)

```sql
SELECT id, consignment_item_id, purpose, round_number, offered_by_party,
       price_vnd, status, reference_snapshot_id, evaluated_rule_tags::text, exception_reason
FROM price_offers
WHERE consignment_item_id = 22
ORDER BY id;
```

| `id` | Wave 3 Binding Point | `purpose` | `round` | `party` | `price_vnd` | `status` | `reference_snapshot_id` | `evaluated_rule_tags` | `exception_reason` | Verdict |
| :---: | :--- | :--- | :---: | :--- | :---: | :--- | :---: | :--- | :--- | :---: |
| `16` | **Binding #1: `createInitialOffer`** | `INITIAL` | `1` | `LAB` | `1,250,000` | `COUNTERED` | **`10`** | `[]` | `null` | **COMPLIANT** |
| `17` | Seller counter (`counterOfferBySeller`) | `INITIAL` | `1` | `SELLER` | `1,220,000` | `COUNTERED` | `null` | `null` | `null` | **COMPLIANT** |
| `18` | **Binding #2: `counterOfferByLab`** | `INITIAL` | `2` | `LAB` | `1,200,000` | `ACCEPTED` | **`10`** | `[]` | `null` | **COMPLIANT** |
| `19` | **Binding #3: `proposePriceReduction`** | `PRICE_REDUCTION` | `1` | `LAB` | `1,000,010` | `ACCEPTED` | **`11`** | `[]` | `null` | **COMPLIANT** |

### 5.2 Actual PostgreSQL Rows — `consignment_price_agreements` & Service Query (`GET /price-agreements`)

```sql
SELECT id, consignment_item_id, version_number, agreed_price_vnd, price_offer_id,
       reference_snapshot_id, agreed_by_lab_account_id, agreed_by_seller_account_id, agreed_at
FROM consignment_price_agreements
WHERE consignment_item_id = 22
ORDER BY version_number;
```

| `id` | `version_number` | `agreed_price_vnd` | `price_offer_id` | `reference_snapshot_id` | `agreed_by_lab` | `agreed_by_seller` | `agreed_at` (UTC+7) |
| :---: | :---: | :---: | :---: | :---: | :---: | :---: | :--- |
| **`9`** | **`1`** | **`1,200,000`** | `18` | **`10`** (`snapHighId`) | `6` | `1` | `2026-12-29 18:27:51.117648` |
| **`10`** | **`2`** | **`1,000,010`** | `19` | **`11`** (`snapHighId2`) | `6` | `1` | `2026-12-29 18:27:53.569324` |

- `ConsignmentQueryService.listLabItemPriceAgreements(LAB1_OWNER, 22L)` returned the exact 2-element ordered list `[v1: 1,200,000 (snap #10), v2: 1,000,010 (snap #11)]`, proving `v2` appended cleanly without mutating `v1`.
- `consignment_listings` row `#9` updated to `status = ON_SALE`, `price_vnd = 1,000,010`, `expires_at = 2027-02-27 18:27:51` (`+60 days`).

---

## 6. Step 2.3 — Online Purchase (`UC62`), 1-VND Split Conservation & Real VNPay IPN Idempotency

### 6.1 Exact 1-VND Conservation Audit (`1,000,010 VND` at `10%` Lab / `5%` Platform)

| Financial Field | Formula (Strictly from `sold_price = 1,000,010`, NEVER `suggested_price = 1,225,000`) | Expected | Actual SQL (`consignment_sales #9`) | Verdict |
| :--- | :--- | :---: | :---: | :---: |
| `item_price_vnd` | Agreed v2 listing price | `1,000,010` | `1,000,010` | **COMPLIANT** |
| `consignment_fee_rate` | `consignment_lab_settings` Lab `#1` snapshot | `10.00%` | `10.00` | **COMPLIANT** |
| `consignment_fee_vnd` | `ROUND_HALF_UP(1,000,010 × 10.00 / 100) = 100,001.0` | `100,001` | `100,001` | **COMPLIANT** |
| `commission_rate` | `CONSIGNMENT_COMMISSION_RATE` snapshot | `5.00%` | `5.00` | **COMPLIANT** |
| `commission_vnd` | `ROUND_HALF_UP(1,000,010 × 5.00 / 100) = ROUND_HALF_UP(50,000.5)` | **`50,001`** | **`50,001`** | **COMPLIANT** |
| `seller_payout_vnd` | Residual `1,000,010 - 100,001 - 50,001` | **`850,008`** | **`850,008`** | **COMPLIANT** |
| `conservation_sum` | `100,001 + 50,001 + 850,008` | **`1,000,010`** | **`1,000,010`** | **COMPLIANT** |

### 6.2 Real VNPay HMAC-SHA512 IPN Execution & Idempotency Replay

- **Call #1 (`PaymentService.processVnPayIpn`):** `RspCode = "00"`, `Message = "Confirm Success"`
  - Real `VnPayGatewayClient` verified HMAC-SHA512 signature (`is_signature_valid = true`).
  - `payments #128` (`P7CBK1MCCZVU`) transitioned `PENDING → SUCCEEDED`, `gateway_transaction_no = B3TXN9`, `gateway_response_code = 00`.
  - Synchronous `PaymentSucceededEvent` transitioned `consignment_sales #9` `AWAITING_PAYMENT → AWAITING_HANDOVER`.
- **Call #2 (Exact Duplicate Replay):** `RspCode = "02"`, `Message = "Order already confirmed"`
  - Short-circuited cleanly because `payment.status != PENDING`; zero duplicate `payments`, zero duplicate `payment_gateway_events` (`saveGatewayEventIfAbsent` kept exactly `1` event row `#35`), zero duplicate `commissions`, and `consignment_sales #9` remained cleanly in `AWAITING_HANDOVER`.

```sql
-- Actual SQL results captured after IPN Replay:
-- payments:                {id=128, transaction_code=P7CBK1MCCZVU, purpose=SALE_PAYMENT, direction=IN, method=VNPAY, status=SUCCEEDED, amount_vnd=1000010, consignment_sale_id=9, gateway_transaction_no=B3TXN9, gateway_response_code=00}
-- payment_gateway_events:  {id=35, payment_id=128, provider=vnpay, event_type=IPN, transaction_code=P7CBK1MCCZVU, gateway_transaction_no=B3TXN9, response_code=00, amount_vnd=1000010, is_signature_valid=true}
-- consignment_sales:       {id=9, sale_code=CSL5WB4AX7LME, status=AWAITING_HANDOVER, payment_method=ONLINE, item_price_vnd=1000010, consignment_fee_rate=10.00, consignment_fee_vnd=100001, commission_rate=5.00, commission_vnd=50001, seller_payout_vnd=850008, conservation_sum=1000010}
```

---

## 7. Step 2.4 — `recordHandover()`, Commission Ledger, `AFTER_COMMIT` Data Flywheel & Fault-Tolerance

### 7.1 Post-Handover State & Commission Ledger (`TX 1`)

Lab `#1` executed `ConsignmentSaleService.recordHandover(saleId=9, saleCode="CSL5WB4AX7LME", photo=1 JPEG)`:

| Table | Actual SQL Row Captured Post-Handover | Expected | Verdict |
| :--- | :--- | :--- | :---: |
| `consignment_sales #9` | `status = COMPLETED`, `handed_over_at = 2026-12-29 18:27:56`, `return_window_ends_at = 2027-01-05 18:27:56` (`+7d`) | `COMPLETED`, `+7d` window | **COMPLIANT** |
| `consignment_listings #9` | `status = SOLD`, `price_vnd = 1,000,010` | `SOLD` | **COMPLIANT** |
| `consignment_items #22` | `status = SOLD`, `agreed_price_vnd = 1,000,010` | `SOLD` | **COMPLIANT** |
| `commissions #74` | `kind = SALE`, `film_lab_id = 1`, `consignment_sale_id = 9`, `base_amount_vnd = 1,000,010`, `rate_percent = 5.00`, `amount_vnd = 50,001`, `collection_mode = DEDUCTED`, `status = SETTLED`, `eligible_at = 2027-01-05 18:27:56` | `SALE / DEDUCTED / SETTLED / 50,001` | **COMPLIANT** |

### 7.2 Automatic Internal Data Flywheel (`TX 2`: `AFTER_COMMIT` → `REQUIRES_NEW`)

Immediately after `recordHandover()` committed, `MarketObservationEventListener.onConsignmentSaleCompleted` invoked `MarketObservationService.recordCompletedSaleObservation` in a `REQUIRES_NEW` transaction and automatically inserted row **#11** (`id = 68`):

```sql
SELECT id, price_space, source_type, external_ref, consignment_sale_id,
       asset_type, brand, raw_model, normalized_model, condition_grade,
       functional_status, has_optical_defect, is_combo_bundle, is_noise,
       eligibility, observed_price_vnd, district, observed_at
FROM market_price_observations
WHERE consignment_sale_id = 9;
```

| Field | Expected | Actual SQL (`id = 68`) | Verdict |
| :--- | :--- | :--- | :---: |
| `price_space` / `source_type` | `SOLD_TRANSACTION` / `INTERNAL_SALE` | `SOLD_TRANSACTION` / `INTERNAL_SALE` | **COMPLIANT** |
| `consignment_sale_id` / `external_ref` | `9` / `null` | `9` / `null` | **COMPLIANT** |
| `asset_type` / `brand` / `normalized_model` | `CAMERA_BODY` / `MINOLTA` / `SRT101` | `CAMERA_BODY` / `MINOLTA` / `SRT101` | **COMPLIANT** |
| `condition_grade` / `functional_status` / `has_optical_defect` | `B` / `WORKING` / `false` | `B` / `WORKING` / `false` | **COMPLIANT** |
| `is_combo_bundle` / `is_noise` / `eligibility` | `false` / `false` / `ELIGIBLE` | `false` / `false` / `ELIGIBLE` | **COMPLIANT** |
| `observed_price_vnd` / `district` | `1,000,010` / `Quận 3` | `1,000,010` / `Quận 3` | **COMPLIANT** |

### 7.3 Post-Flywheel Live `MINOLTA / SRT101` Pool Verification (`n = 11`)

- **Live SQL Count (`ELIGIBLE`, non-combo, `SOLD_TRANSACTION` for `MINOLTA / SRT101`):** **`11` rows** (`#38..#47` + `#68`).
- **Dry-Run Re-Evaluation (without creating an extra append-only snapshot):**
  - Sorted prices ($n = 11$): `[1000000, 1000010, 1050000, 1100000, 1150000, 1200000, 1250000, 1300000, 1350000, 1400000, 1450000]`
  - `priceSpace = SOLD_TRANSACTION`, `matchLevel = EXACT_MODEL`
  - `Q1 = 1,075,000`, `Q2 = 1,200,000`, `Q3 = 1,325,000`, `IQR = 250,000`, `D = 0.2083`, `suggested_price_vnd = 1,200,000`
  - `S_sample = 0.5500` (`11/20`), `S_recency = 0.8124` (10 rows at `60d` + 1 fresh row at `0d`), **`S_conf = 0.8144` (`HIGH`)** — confidence cleanly increased from `0.7941 → 0.8144` as the Flywheel ingested a fresh `0`-day sale!

### 7.4 Proxy Fault-Tolerance Unit Test (`MarketObservationEventListenerTest`)

Executed command:
```bash
MAVEN_OPTS="-Xms128m -Xmx512m" mvn -B -o -Daether.syncContext.named.factory=noop checkstyle:check test -Djacoco.skip=true -DforkCount=0 -Dtest=MarketObservationEventListenerTest
```

| Test Case | Verification Target | Result |
| :--- | :--- | :---: |
| `TC-W4-L01` | `onConsignmentSaleCompleted` delegates completed sale observation cleanly | **PASS** |
| `TC-W4-L02` | `onConsignmentSaleCompleted` swallows `DataAccessResourceFailureException` from `REQUIRES_NEW` proxy | **PASS** |
| `TC-W4-L03` | `onConsignmentSaleCompleted` swallows unexpected `IllegalStateException` without rethrowing | **PASS** |
| `TC-W4-L04` | `onConsignmentSaleReturned` delegates return invalidation cleanly | **PASS** |
| `TC-W4-L05` | `onConsignmentSaleReturned` swallows `DataIntegrityViolationException` without failing return flow | **PASS** |

**Maven Summary:** `Tests run: 5, Failures: 0, Errors: 0, Skipped: 0`, Checkstyle `0` errors (`0` warnings on test class), **BUILD SUCCESS**.

---

## 8. Batch 3 STOP GATE

Batch 3 is **100% verified and complete** on `filmlink_staging`. Execution is halted here per protocol awaiting explicit user authorization to proceed with **Batch 4** (7-day `BR-56` direct Lab return & Flywheel invalidation on `saleB3.id = 9` / `commissionB3.id = 74` / `flywheelObsB3.id = 68`, `BR-50` `LOST_OR_DAMAGED` compensation anchor, parameter boundary validation, and PostgreSQL immutability trigger probes).
