# FilmLink Reference Price Engine (Waves 1–4) — Master Audit & Production Readiness Sign-Off Summary

**Audit Completion Date:** 2026-12-30 (UTC+7)  
**Repository & Branch:** `FA26SE088-backend` (`feature/reference-price-engine`)  
**Stack Verified:** Java `21`, Spring Boot `4.1.1`, Hibernate `7.4.5.Final` (`ddl-auto: validate` = **PASS** across `90` repositories), PostgreSQL `18.6` (Azure Flexible Server, `filmlink` / `filmlink_staging`, `sslmode=require`), Flyway, VNPay HMAC-SHA512 Gateway.  
**Security & Hygiene:** `.env` and `application.yml` strictly untouched; zero credentials, tokens, or user PII logged or committed; all temporary parameter toggles restored and verified via SQL; all DB trigger/constraint probes executed inside rolled-back `SAVEPOINT`s.

---

## 1. End-to-End Audit Scorecard (All Phases & Staging Batches)

| Phase / Batch | Scope | Target | Report | Verdict |
| :--- | :--- | :--- | :--- | :---: |
| **Phase A** | Live V4 Mathematical & Data Hygiene Audit (Algorithms 1–6) | Deterministic JUnit 5 Suite (`Clock` fixed) | `docs/rpe-audit-phase-a-algorithms-v4.md` | **PASS** |
| **Stage 1** | Read-Only Remote DB Discovery, Schema/FK/Trigger Audit & Gap Matrix | Live Azure `filmlink_staging` (Read-Only) | `docs/rpe-live-db-scan-and-gap-report.md` | **PASS** |
| **Batch 1** | Deep Row-Level Real-Data Audit (`14` items, `10` reports, `7` sales) & Non-Destructive Backfill (`5` `INTERNAL_SALE` rows + `8` v1 agreements) | Live Azure `filmlink_staging` | `docs/rpe-audit-batch-1-existing-data-backfill.md` | **PASS** |
| **Batch 2** | Bulk Import Hygiene & Idempotency, Admin CRUD, Algos 1–6 Live Snapshots, UC47 Soft/Extreme/Legacy Offers, Cross-Lab `404`/Spoof `400`, `PR-08` Admin Governance, `NEAREST_RANK` Toggle, `ACCESSORY` Valuation | Live Azure `filmlink_staging` | `docs/rpe-audit-batch-2-pricing-uc47-admin.md` | **PASS** *(3 bugs fixed)* |
| **Batch 2 Gaps & Deep Re-Scan** | Missing Formula Edge Cases (Gaps 1–4: Sanity #2 `0.7000 MEDIUM` ceiling, lower-fence anti-lowball `PR-01`/`PR-02`, `LENS` `MINOR_ISSUE` + `-400k` + `0 VND` floor, `31d > 30d` window & `IQR = 0`) + Strictly Read-Only Vietnamese 6-Part Business Deep Summary (Parts A–J) | Live Azure `filmlink_staging` | `docs/rpe-audit-batch-2-business-deep-summary.md` | **PASS** *(55/55 + 10/10 Parts)* |
| **Batch 3** | Automatic `SOLD_TRANSACTION` Switch (`HIGH` Cohort), All 3 Wave 3 Snapshot Bindings, Immutable `v1 → v2` Agreements, UC48 Publish, UC62 Online Checkout, `1,000,010 VND` 1-VND Split, Real VNPay IPN Replay, `recordHandover()` `AFTER_COMMIT → REQUIRES_NEW` Flywheel, Listener Fault-Tolerance | Live Azure `filmlink_staging` | `docs/rpe-audit-batch-3-high-cohort-settlement-flywheel.md` | **PASS** |
| **Batch 4** | Financial & `RPE_*` Parameter Boundary Guards, Single-Key Weight Dynamic Normalization, Fractional `333,333 VND` 1-VND Split, Retroactive Rate Immutability, `BR-56` Direct Lab Returns (`ONLINE SETTLED` `sale #9` + `PAY_AT_LAB BILLED` `sale #10`) + Flywheel Invalidation (`#68`, `#93`), `BR-50` Loss/Damage Liability Anchor (`v1 → v2 = 8,800,000` & `NULL`-safe pre-pricing), 9 PostgreSQL Trigger/Constraint Rolled-Back Savepoint Probes | Live Azure `filmlink_staging` | `docs/rpe-audit-batch-4-financial-safety-and-db.md` | **PASS** *(1 bug fixed)* |

---

## 2. All Production Defects Discovered & Fixed Across the Audit (`4/4` Resolved)

| # | Severity | Component / File | Root Cause | Fix & Regression Verification |
| :---: | :---: | :--- | :--- | :--- |
| **1** | **CRITICAL** | `ProductMatcherImpl.java` | Evaluated `SOLD_TRANSACTION` globally across all tiers before `ASKING_LISTING` and compared raw counts across different `MatchLevel`s, allowing unrelated `FALLBACK_CATEGORY` luxury `SOLD` rows (`Leica M6`, `Contax T2`) to hijack `EXACT_MODEL` `ASKING` matches (`Olympus OM-1` valued at `36,000,000` instead of `1,400,000`). | Refactored to **Tier-First (`EXACT_MODEL → COMPARABLE_VARIANT → FALLBACK_CATEGORY`)** with `SOLD_TRANSACTION → ASKING_LISTING` priority inside each tier. Added `TC-RPE-L2-07`; live re-verified Snapshot `#9` (`1,400,000 VND`). |
| **2** | **HIGH** | `ReferencePriceEngineServiceImpl.java` | `evaluateForItem()` passed condition-adjusted `suggestedPriceVnd` as `candidatePriceVnd` into `evaluateSnapshotRules()` against raw Tukey fences, causing bare `GET /reference-price` snapshots to falsely emit `PR-01`/`PR-02` before any offer existed. | Passed `null` for `candidatePriceVnd` inside `evaluateForItem()`; `PR-01`/`PR-02` now evaluate strictly against proposed offer prices. Added `TC-W3-08`; live re-verified Snapshot `#1`. |
| **3** | **MEDIUM** | `NonBlockingPricingRuleEngineImpl.java` | Empty `MatchLevel.NONE` (`uniqueSampleCount = 0`) cohorts falsely emitted `PR-05` and `PR-07`. | Guarded `PR-05` with `matchLevel != MatchLevel.NONE` and `PR-07` with `uniqueSampleCount > 0`. Added `TC-RPE-A6-04`; live re-verified Snapshot `#8` (`rule_tags = ["PR-03"]`). |
| **4** | **CRITICAL** | `CommissionServiceImpl.java` (`waiveSaleCommissionForReturn`) | Set non-null `waiver_reason` on negative `ADJUSTMENT` rows (`amount_vnd = -50,001`), violating PostgreSQL constraint `ck_commissions_waiver` (`CHECK (waiver_reason IS NULL OR amount_vnd = 0)`) on every `BR-56` return of a `SETTLED`/`BILLED` consignment sale. | Removed `adjustment.setWaiverReason(safeReason)` on negative `ADJUSTMENT` rows (matching `waiveOrderCommissionForComplaint`), logged `reason` in `audit_logs`, added assertion in `Wave1FinancialSafetyUnitTest`, and live re-verified `sale #9` return (`commission #76`, `audit_logs #796`). |

---

## 3. Automated Verification & Code Quality Summary

| Check | Command / Scope | Result |
| :--- | :--- | :---: |
| **Checkstyle** | `mvn -B -o checkstyle:check` | **0 errors (PASS)** |
| **Pricing + Wave 1 Unit Suite** | `com.fa26se088.filmlink.service.marketplace.pricing.**`, `Wave1FinancialSafetyUnitTest` | **85/85 PASSED** |
| **Commission + Wave 1 Regression Suite** | `CommissionServiceImplTest`, `Wave1FinancialSafetyUnitTest` (post-Defect #4 fix) | **25/25 PASSED** |
| **Hibernate Schema Validation** | `spring.jpa.hibernate.ddl-auto=validate` vs. live PostgreSQL 18.6 `filmlink_staging` | **90/90 repositories PASS** |
| **PostgreSQL Constraints & Triggers** | 9 live `SAVEPOINT`-rolled-back probes (`P0`, `P1..P7b`) | **9/9 PASS** |

---

## 4. Cumulative `filmlink_staging` Audit State Ledger

- **System Parameters:** All `CONSIGNMENT_*` and `RPE_*` keys verified at exact baseline values (`CONSIGNMENT_COMMISSION_RATE = 5`, `CONSIGNMENT_FEE_RATE = 10`, `RPE_QUANTILE_METHOD = LINEAR_INTERPOLATION`, `RPE_CONF_WEIGHT_* = 0.35 / 0.25 / 0.25 / 0.15`, `RPE_CONF_GAMMA_ASK = 0.50`, `RPE_TUKEY_K_SOFT = 1.50`, `RPE_TUKEY_K_EXTREME = 3.00`).
- **Tagged Reversible Audit Records (if staging cleanup is ever desired):**
  - `market_price_observations`: `external_ref LIKE 'AUDIT_RPE_B2_%'` (`#6..#37`, `#69..#92`) and `external_ref LIKE 'AUDIT_RPE_B3_SOLD_%'` (`#38..#47`); `#68` (`sale #9`) and `#93` (`sale #10`) are already `EXCLUDED`.
  - `consignment_items`: `item_name LIKE '[AUDIT_RPE_B2]%'` (`#15..#21`), `[AUDIT_RPE_B3]%` (`#22`), `[AUDIT_RPE_B2_GAP]%` (`#23..#26`), and `[AUDIT_RPE_B4_EXTRA]%` (`#27..#29`).
  - `price_exception_reviews`: `#1..#4`.
  - `commission_debts`: `#4` (isolated `PAID` historical period `2020-01-01`, `50,000 VND`; `Lab #1` has `0` overdue `UNPAID` audit debts).
- **Irreversible Append-Only Ledger Rows (Protected by PostgreSQL Triggers):**
  - `reference_price_snapshots` (`#1..#15`), `consignment_price_agreements` (`#1..#14`), `price_offers` (`#11..#25`), `payment_gateway_events` (`#35`), `audit_logs` (`#720..#842`).

---

## 5. Final Sign-Off Verdict

**STATUS: 100% VERIFIED & READY FOR PRODUCTION / MERGE** (all 4 production defects fixed, regression-tested, and verified live on `filmlink_staging`, including Batch 2 Gaps 1–4, `PAY_AT_LAB BILLED` `BR-56`, and `BR-50` Loss/Damage).  
All Waves 1–4 features, V4 mathematical algorithms (Algos 1–7), financial conservation invariants (`1-VND` `HALF_UP`), `BR-50`/`BR-54`/`BR-55`/`BR-56` business rules, `AFTER_COMMIT → REQUIRES_NEW` Data Flywheel lifecycle, cross-Lab security boundaries, and PostgreSQL 18.6 immutability triggers have been verified end-to-end against real live staging infrastructure.
