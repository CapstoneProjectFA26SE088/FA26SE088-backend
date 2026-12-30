# FilmLink Reference Price Engine (V4.0) — Phase A Live Mathematical & Data Hygiene Audit (Algorithms 1–6)

- **Repository:** `FA26SE088-backend` (Java 21, Spring Boot 4.1.1, PostgreSQL 18, Flyway, Hibernate `ddl-auto: validate`)
- **Branch:** `feature/reference-price-engine`
- **Audit Scope:** Layers 1–4, Algorithms 1–6 (`AssetIdentityNormalizer`, `ProductMatcher`, `PreIqrDeduplicator`, `StatisticalValuationCalculator`, `ConditionReportValuationProfileExtractor`, `ConfidenceScoreCalculator`, `NonBlockingPricingRuleEngine`)
- **Audit Date:** 2026-12-29
- **Evidence Guarantee:** Every single numeric output, boolean flag, and rule tag reported below was emitted directly to `stdout` (`[AUDIT-A1]` .. `[AUDIT-A6]`, `[AUDIT-L2]`) by deterministic JUnit 5 tests using fixed `Instant` (`2026-12-29T00:00:00Z`) and `BigDecimal` + `RoundingMode.HALF_UP`. Zero numbers were hand-estimated.

---

## 1. Executive Verdict

| Algorithm / Layer | Implementation Class | V4 Fidelity | Post-Fix Verdict | Key Finding |
|---|---|---:|---|---|
| **Algo 1 (Layer 1 — Hygiene & Normalization)** | `AssetIdentityNormalizerImpl` | 100% | **PASS** | All 13 Chợ Tốt records classified accurately (clean bodies, combos, fixed-lens whitelist, noise). Added `"sạc pin"` / `"sac pin"` to `NEGATIVE_KEYWORDS` for Vietnamese word-order parity. |
| **Algo 1 (Layer 2 — 3-Tier Matching & Price-Space Isolation)** | `ProductMatcherImpl` | 100% | **PASS** | Strict `SOLD_TRANSACTION` vs. `ASKING_LISTING` separation and cold-start `NEEDS_REVIEW` (`PR-10`) fallback verified. |
| **Algo 2 (Layer 3A — Pre-IQR Deduplication & `PR-08` Guard)** | `PreIqrDeduplicatorImpl` | 100% | **PASS** | Rebel G 4-row spam cluster collapsed to `1` (`0.7500`, `PR-08=true`); normal reposts (`0.2000`) kept `PR-08=false`; `31d` gap and distinct `SOLD_TRANSACTION` sales protected. |
| **Algo 3 (Layer 3A — Quantiles, IQR, Tukey Fences & Dispersion)** | `StatisticalValuationCalculatorImpl` | 100% *(after fix)* | **PASS (Fixed 1 Defect)** | **Defect found & fixed:** single-point (`n = 1`) previously set `Q1=Q3=150,000`, `IQR=0`, fences `[150k, 150k]`, `D=0.0000`. Fixed so `Q2=150,000` and `Q1/Q3/IQR/fences/D=null`. All 5 benchmark cohorts now match V4 to the single VND. |
| **Algo 4 (Layer 3B — Condition Adjustment, CLA Order & `PR-04`)** | `StatisticalValuationCalculatorImpl` + `ConditionReportValuationProfileExtractor` | 100% | **PASS** | Exact algebraic order (**Scale FIRST, CLA `400,000 VND` SECOND**) verified (`1,400,000 VND`, not `1,571,429 VND`), zero cosmetic double-penalty, `0 VND` floor, and `PR-04` upward extrapolation block verified. |
| **Algo 5 (Layer 4A — Composite Confidence Score & Weight Normalization)** | `ConfidenceScoreCalculatorImpl` | 100% | **PASS** | All 3 mandatory V4 sanity tests (`0.4025 LOW`, `0.7000 MEDIUM`, `0.7941 HIGH`), Rebel G `n = 1` (`0.3675 LOW`), and unnormalized `(2,1,1,1)` -> `(0.40,0.20,0.20,0.20)` normalization match V4 exactly. |
| **Algo 6 (Layer 4B — Non-Blocking Rule Engine)** | `NonBlockingPricingRuleEngineImpl` | 100% | **PASS** | Worst-case `PARTS_OR_REPAIR` accumulates all required tags (`PR-02..PR-10`, plus `PR-01` because `1,800k > U_soft = 1,075k`) with zero early return, `requiresJustification = true`, and `block = false`. |

### Exact Maven Verification Command & Results

```bash
MAVEN_OPTS="-Xms128m -Xmx512m" mvn -B -o -Daether.syncContext.named.factory=noop \
  checkstyle:check test -Djacoco.skip=true -DforkCount=0 \
  "-Dtest=com.fa26se088.filmlink.service.marketplace.pricing.**"
```

*(Windows PowerShell equivalent: `$env:MAVEN_OPTS="-Xms128m -Xmx512m"; .\mvnw.cmd -B checkstyle:check test "-Djacoco.skip=true" "-DforkCount=0" "-Dtest=com.fa26se088.filmlink.service.marketplace.pricing.**"`)*

| Test Class | Tests Run | Failures | Errors | Skipped | Status |
|---|---:|---:|---:|---:|---|
| `AssetIdentityNormalizerImplTest` | 25 | 0 | 0 | 0 | PASS |
| `ProductMatcherImplTest` | 7 | 0 | 0 | 0 | PASS |
| `PreIqrDeduplicatorImplTest` | 6 | 0 | 0 | 0 | PASS |
| `StatisticalValuationCalculatorImplTest` | 8 | 0 | 0 | 0 | PASS |
| `ConfidenceScoreCalculatorImplTest` | 6 | 0 | 0 | 0 | PASS |
| `NonBlockingPricingRuleEngineImplTest` | 4 | 0 | 0 | 0 | PASS |
| `ReferencePriceWave3And4ServicesUnitTest` | 6 | 0 | 0 | 0 | PASS |
| **Total (`pricing.**`)** | **62** | **0** | **0** | **0** | **BUILD SUCCESS** |

- **Checkstyle (`google_checks.xml`) on pricing package & modified files:** `0` violations.
- **Static Architecture & Code Smell Rules (`R1–R10`, `S01–S10`, `Clock` injection):** `0` violations.
- **Zero-Touch `.env` Check:** `.env` untouched.

---

## 2. Item-by-Item Mathematical & Data Hygiene Audit

### 2.1 Algorithm 1 — Data Hygiene, Identity Normalization & Layer 2 Matching

**Implementations:**
- `src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/AssetIdentityNormalizerImpl.java`
- `src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/ProductMatcherImpl.java`

#### Formula / Pipeline Trace (Layer 1)
1. **Combined Text:** `combined = trim(brand) + " " + trim(rawModel)`.
2. **Noise Filter (`isNoise`):** Case-insensitive scan over `NEGATIVE_KEYWORDS` (camcorder, handycam, máy quay, boya, rode, microphone, sxs, lexar, sd card, thẻ nhớ, tripod, chân máy, projector, charger, r2cr5, bộ sạc, cục sạc, sạc pin, pin sạc) plus word-boundary regex `(?i)(^|\W)mic(\W|$)` (protects `Micro-Nikkor`).
3. **Fixed-Lens Whitelist (`isFixedLensWhitelisted`):** Strip non-alphanumeric from uppercase `combined` and match against `FIXED_LENS_WHITELIST_KEYS` (`KONICAC35EF`, `C35EF`, `CANONETQL17`, `CANONETQL17GIII`, `QL17GIII`, `NIKONONETOUCH200`, `ONETOUCH200`, `OLYMPUSMJU`, `OLYMPUSXA`, `ROLLEI35`, `YASHICAELECTRO35`).
   - When whitelisted: `sanitizedLensMount = null` AND `isComboBundle = false` (overrides combo keywords and explicit combo flags).
4. **Combo Detection (`isComboBundle`):** If not whitelisted, flagged `true` when `explicitComboFlag == true`, text contains `&`, matches `COMBO_KEYWORDS` (`đi kèm`, `kèm`, `+ len`, `+ lens`, `with lens`, `combo`), or contains `>= 2` distinct `KNOWN_BRANDS`.
5. **Canonical Model (`normalizeModelName`):** Lowercase -> remove Vietnamese listing `NOISE_PHRASES` (`body`, `máy ảnh film`, `đẹp`, `likenew`, etc.) -> strip -> strip leading `brand` only when followed by a non-alphanumeric separator (preserves `Canonet` under brand `Canon`) -> uppercase -> strip `[^A-Z0-9]+`.

#### Comparison Table (Executed `TC-RPE-PA-A1-01` & `TC-RPE-PA-L2-01`)

| # | Real Input `(brand, rawModel, rawMount)` | Expected V4 Spec | Actual Code Output (`[AUDIT-A1]`) | Business Verdict |
|---:|---|---|---|---|
| 1 | `("Minolta", "Minolta SRT 101", null)` | `model="SRT101"`, `combo=false`, `noise=false` | `model=SRT101`, `mount=null`, `whitelisted=false`, `combo=false`, `noise=false` | **PASS** — Clean single-body canonical key. |
| 2 | `("Minolta", "Minolta SRT 101 kèm lens 50mm f1.4", null)` | `isComboBundle=true`, `isNoise=false` | `combo=true`, `noise=false`, `whitelisted=false` | **PASS** — Isolates kit combo from body-only cohort (prevents 5x IQR explosion). |
| 3 | `("Pentax", "Pentax Spotmatic SP + len 55mm", null)` | `isComboBundle=true`, `isNoise=false` | `combo=true`, `noise=false`, `whitelisted=false` | **PASS** — Vietnamese `+ len` typo detected as combo. |
| 4 | `(null, "Mamiya 6 & Yashica Flex", null)` | `isComboBundle=true`, `isNoise=false` | `combo=true`, `noise=false`, `whitelisted=false` | **PASS** — Both `&` separator and dual-brand (`mamiya`, `yashica`) trigger combo isolation. |
| 5 | `("Nikon", "Nikon F-601 body", null)` | `model="F601"`, `combo=false`, `noise=false` | `model=F601`, `combo=false`, `noise=false` | **PASS** — `"body"` and hyphen stripped cleanly. |
| 6 | `("Konica", "Konica C35 EF", "EF")` | Fixed-lens whitelist: `mount=null`, `combo=false` | `model=C35EF`, `mount=null`, `whitelisted=true`, `combo=false`, `noise=false` | **PASS** — Prevents false Canon EF mount pollution. |
| 7 | `("Canon", "Canonet QL17", "FD")` | Fixed-lens whitelist: `mount=null`, `combo=false` | `model=CANONETQL17`, `mount=null`, `whitelisted=true`, `combo=false`, `noise=false` | **PASS** — Preserves `"CANONET"` (does not strip `"Canon"` before `'e'`) and nulls mount. |
| 8 | `("Nikon", "Nikon One Touch 200", "F")` | Fixed-lens whitelist: `mount=null`, `combo=false` | `model=ONETOUCH200`, `mount=null`, `whitelisted=true`, `combo=false`, `noise=false` | **PASS** — Point-and-shoot fixed lens whitelisted cleanly. |
| 9 | `(null, "Sony Handycam máy quay film", null)` | `isNoise=true` | `noise=true` | **PASS** — Camcorder excluded from film camera cohort. |
| 10 | `(null, "Micro BOYA BY-M1", null)` | `isNoise=true` | `noise=true` | **PASS** — Audio mic excluded (`Micro-Nikkor` remains unaffected in `TC-RPE-L1-02`). |
| 11 | `(null, "Thẻ nhớ Sony SxS 64GB", null)` | `isNoise=true` | `noise=true` | **PASS** — Storage media excluded. |
| 12 | `(null, "Chân máy Tripod", null)` | `isNoise=true` | `noise=true` | **PASS** — Tripod excluded. |
| 13 | `(null, "Sạc pin R2CR5", null)` | `isNoise=true` | `noise=true` | **PASS** — Battery charger excluded (hardened with `"sạc pin"`/`"sac pin"`). |
| L2 | `Minolta SRT 101` cold-start (`0 SOLD`, `2 ASKING NEEDS_REVIEW`) | `priceSpace=ASKING_LISTING`, `matchLevel=EXACT_MODEL`, `askingOnly=true`, `needsReviewFallback=true` | `priceSpace=ASKING_LISTING`, `matchLevel=EXACT_MODEL`, `count=2`, `askingOnly=true`, `needsReviewFallback=true` | **PASS** — Cold-start fallback triggers `PR-07` & `PR-10` without mixing `SOLD` and `ASKING`. |

---

### 2.2 Algorithm 2 — Pre-IQR Deduplication & Decoupled `PR-08` Spam Guard

**Implementation:** `src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/PreIqrDeduplicatorImpl.java`

#### Formula Trace
- **Price-Space Gate:** If `priceSpace == SOLD_TRANSACTION`, return all rows untouched (`uniqueCount = rawCount`, `duplicateRatio = 0.0000`, `flagPr08Spam = false`).
- **Sorting:** Sort `ASKING_LISTING` descending by `observedAt DESC, id DESC` so the **latest observation** is always kept first.
- **Dedup Key & Rolling Window:** Key = `(UPPER(brand), UPPER(normalizedModel), LOWER(district), observedPriceVnd)`. An observation is collapsed iff `|observedAt - keptTimestamp| <= W_dedup` (`30 days`).
- **Duplicate Ratio:**
  $$\text{duplicateRatio} = \text{round\_half\_up}_4\!\left(1 - \frac{n_{\text{unique}}}{n_{\text{raw}}}\right)$$
- **Decoupled `PR-08` Spam Alert:**
  $$\text{flagPr08Spam} = (\text{duplicateRatio} > \tau_{\text{dup}}) \;\lor\; (\max_{s} \text{dupCount}(s) \ge 3), \quad \tau_{\text{dup}} = 0.50$$

#### Comparison Table (Executed `TC-RPE-PA-A2-01`)

| Scenario | Real Input Dataset | Expected V4 Spec | Actual Code Output (`[AUDIT-A2]`) | Business Verdict |
|---|---|---|---|---|
| **Canon EOS Rebel G Spam Cluster** | 4 `ASKING_LISTING` rows (`Canon`, `EOSREBELG`, `Gò Vấp`, `150,000 VND`, timestamps `T0-25d`, `T0-12d`, `T0-4d`, `T0`, IDs `101..104`) | `uniqueCount=1` (latest `104 @ T0`), `duplicateRatio=0.7500`, `flagPr08Spam=true` | `raw=4, unique=1, keptIds=[104], dupRatio=0.7500, maxSellerDup=3, flagPr08=true` | **PASS** — Spam cluster neutralized prior to IQR; Admin alerted via `PR-08`. |
| **Normal Reposts (Decoupled Alerting)** | 10 `ASKING_LISTING` rows (`Minolta SRT101`, 8 distinct districts/prices + 2 reposts within 7d) | `uniqueCount=8`, `duplicateRatio=0.2000`, `flagPr08Spam=false` | `raw=10, unique=8, dupRatio=0.2000, maxSellerDup=1, flagPr08=false` | **PASS** — Reposts removed cleanly without creating Admin alert fatigue. |
| **31-Day Window Boundary** | 2 identical `ASKING_LISTING` rows (`Canon EOSREBELG`, `Gò Vấp`, `150,000 VND`) at `T0` and `T0 - 31d` | Not deduplicated (`uniqueCount=2`, `duplicateRatio=0.0000`, `flagPr08Spam=false`) | `raw=2, unique=2, dupRatio=0.0000, flagPr08=false` | **PASS** — Strictly respects `W_dedup = 30d` rolling cutoff. |
| **Internal `SOLD_TRANSACTION` Protection** | 3 `SOLD_TRANSACTION` rows with distinct `consignmentSaleId` (`9001, 9002, 9003`), identical price (`3,500,000 VND`) & district (`Gò Vấp`) | Never deduplicated (`uniqueCount=3`, `duplicateRatio=0.0000`, `flagPr08Spam=false`) | `raw=3, unique=3, dupRatio=0.0000, flagPr08=false` | **PASS** — Distinct real internal sales are never collapsed. |

---

### 2.3 Algorithm 3 — Quantiles, IQR, Dispersion & Tukey Fences

**Implementation:** `src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/StatisticalValuationCalculatorImpl.java`

#### Formula Trace
For sorted ascending prices $x_1 \le x_2 \le \dots \le x_n$:
- **Single-point (`n = 1`):** $Q_2 = x_1$, while $Q_1 = Q_3 = \text{IQR} = L_{\text{soft}} = U_{\text{soft}} = L_{\text{ext}} = U_{\text{ext}} = D = \text{null}$ *(fixed in this audit)*.
- **Linear Interpolation (`n >= 2`):** $h = p(n - 1) + 1$, $Q(p) = \text{round\_half\_up}_0\!\left(x_{\lfloor h \rfloor} + (h - \lfloor h \rfloor)(x_{\lceil h \rceil} - x_{\lfloor h \rfloor})\right)$.
- **Nearest-Rank (`n >= 2`):** $r = \lceil p \cdot n \rceil$, $Q(p) = x_{\text{clamp}(r, 1, n)}$.
- **IQR, Tukey Fences (`k_soft = 1.50`, `k_ext = 3.00`) & Dispersion:**
  $$\text{IQR} = Q_3 - Q_1, \quad L_{\text{soft}} = \max(0, Q_1 - 1.5 \cdot \text{IQR}), \quad U_{\text{soft}} = Q_3 + 1.5 \cdot \text{IQR}$$
  $$L_{\text{ext}} = \max(0, Q_1 - 3.0 \cdot \text{IQR}), \quad U_{\text{ext}} = Q_3 + 3.0 \cdot \text{IQR}, \quad D = \text{round\_half\_up}_4\!\left(\frac{\text{IQR}}{Q_2}\right)$$

#### Step-by-Step Traces & Comparison Table (Executed `TC-RPE-PA-A3-01`)

1. **Minolta SRT 101 clean body (`n = 2`: `1,100,000; 1,200,000`, `LINEAR`):**
   - `h(0.25)=1.25 -> 1,125,000`; `h(0.50)=1.50 -> 1,150,000`; `h(0.75)=1.75 -> 1,175,000`; `IQR = 50,000`.
   - `L_soft = 1,125k - 75k = 1,050,000`; `U_soft = 1,175k + 75k = 1,250,000`; `L_ext = 1,125k - 150k = 975,000`; `U_ext = 1,175k + 150k = 1,325,000`.
   - `D = 50,000 / 1,150,000 = 0.043478... -> 0.0435`.
   - **Unfiltered combo contrast (`n = 3`: `1,100k; 1,200k; 1,600k`):** `Q1 = 1,150,000`, `Q2 = 1,200,000`, `Q3 = 1,400,000`, **`IQR = 250,000` (exact 5.0x explosion!)**, `U_soft = 1,775,000`, `D = 0.2083`.
2. **Pentax Spotmatic SP (`n = 2`: `749,000; 800,000`, `LINEAR`):**
   - `Q1 = 749k + 0.25*51k = 761,750`; `Q2 = 774,500`; `Q3 = 787,250`; `IQR = 25,500`; `D = 25,500 / 774,500 = 0.0329`.
3. **Konica C35 family (`n = 6`: `100k, 200k, 300k, 450k, 550k, 550k`, `LINEAR`):**
   - `h(0.25)=2.25 -> 225,000`; `h(0.50)=3.50 -> 375,000`; `h(0.75)=4.75 -> 525,000`; `IQR = 300,000`.
   - `L_soft = max(0, 225k - 450k) = 0`; `U_soft = 525k + 450k = 975,000`; `D = 300k / 375k = 0.8000` (`> 0.50` -> `PR-06`).
4. **`PARTS_OR_REPAIR` (`n = 11`: `200k(x6), 400k, 500k, 600k, 750k, 1,800k`):**
   - **Linear:** `h(0.25)=3.5 -> 200,000`; `h(0.50)=6.0 -> 200,000`; `h(0.75)=8.5 -> avg(500k, 600k) = 550,000`; `IQR = 350,000`; `L_soft = 0`; `U_soft = 1,075,000`; `L_ext = 0`; `U_ext = 1,600,000`; `D = 350k / 200k = 1.7500`. Outlier `1,800,000` breaches both `U_soft` and `U_ext`.
   - **Nearest-Rank:** `ceil(2.75)=3 -> 200,000`; `ceil(5.5)=6 -> 200,000`; `ceil(8.25)=9 -> 600,000`; `IQR = 400,000`; `U_soft = 600k + 600k = 1,200,000`; `U_ext = 1,800,000`; `D = 2.0000`.
5. **Single-Point (`n = 1`, Canon Rebel G `150,000 VND`):**
   - `Q2 = 150,000`, `Q1/Q3/IQR/L_soft/U_soft/L_ext/U_ext/D = null`.

| Dataset & Method | Expected V4 Spec | Actual Code Output (`[AUDIT-A3]`) | Business Verdict |
|---|---|---|---|
| **Minolta SRT 101 clean** (`n=2`, `LINEAR`) | `Q1=1,125,000`, `Q2=1,150,000`, `Q3=1,175,000`, `IQR=50,000`, `L_soft=1,050,000`, `U_soft=1,250,000`, `L_ext=975,000`, `U_ext=1,325,000`, `D≈0.0435` | `Q1=1125000, Q2=1150000, Q3=1175000, IQR=50000, L_soft=1050000, U_soft=1250000, L_ext=975000, U_ext=1325000, D=0.0435` | **PASS** — Exact to 1 VND & 4 decimals. |
| **Minolta SRT 101 + 1,600k combo** (`n=3`, `LINEAR`) | `IQR=250,000` (5x explosion vs. clean) | `Q1=1150000, Q2=1200000, Q3=1400000, IQR=250000, L_soft=775000, U_soft=1775000, D=0.2083` | **PASS** — Quantitatively proves Algo 1 combo isolation prevents 5x IQR distortion. |
| **Pentax Spotmatic SP** (`n=2`, `LINEAR`) | `Q1=761,750`, `Q2=774,500`, `Q3=787,250`, `IQR=25,500` | `Q1=761750, Q2=774500, Q3=787250, IQR=25500, L_soft=723500, U_soft=825500, D=0.0329` | **PASS** — Exact half-up VND rounding. |
| **Konica C35 family** (`n=6`, `LINEAR`) | `Q1=225,000`, `Q2=375,000`, `Q3=525,000`, `IQR=300,000`, `U_soft=975,000`, `D=0.8000` | `Q1=225000, Q2=375000, Q3=525000, IQR=300000, L_soft=0, U_soft=975000, L_ext=0, U_ext=1425000, D=0.8000` | **PASS** — Correctly surfaces high dispersion (`PR-06`). |
| **`PARTS_OR_REPAIR`** (`n=11`, `LINEAR`) | `Q1=200k`, `Q2=200k`, `Q3=550k`, `IQR=350k`, `L_soft=0`, `U_soft=1,075k`, `U_ext=1,600k`, `D=1.7500` (`1,800k` breaches both) | `Q1=200000, Q2=200000, Q3=550000, IQR=350000, L_soft=0, U_soft=1075000, L_ext=0, U_ext=1600000, D=1.7500` | **PASS** — Outlier `1,800k` cleanly breaches both soft (`1,075k`) & extreme (`1,600k`) fences. |
| **`PARTS_OR_REPAIR`** (`n=11`, `NEAREST_RANK`) | `Q1=200k`, `Q2=200k`, `Q3=600k`, `U_soft=1,200k` | `Q1=200000, Q2=200000, Q3=600000, IQR=400000, L_soft=0, U_soft=1200000, U_ext=1800000, D=2.0000` | **PASS** — Alternative quantile method matches V4 exactly. |
| **Canon Rebel G single-point** (`n=1`, `LINEAR`) | `Q2=150,000`, `Q1/Q3/IQR/fences/D=null` | `Q1=null, Q2=150000, Q3=null, IQR=null, L_soft=null, U_soft=null, L_ext=null, U_ext=null, D=null, suggested=150000` | **PASS (Fixed Defect #1)** — Eliminates false `PR-01`/`PR-02` on single-point cohorts. |

---

### 2.4 Algorithm 4 — Condition Adjustment, CLA Algebraic Order & `PR-04` Guardrail

**Implementations:**
- `src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/StatisticalValuationCalculatorImpl.java`
- `src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/ConditionReportValuationProfileExtractor.java`

#### Formula Trace
For each observation $i$ and target $*$:
1. **Hard Guardrail (`PR-04`):** If $\text{func}(i) = \text{PARTS\_OR\_REPAIR}$ and $\text{func}(*) \neq \text{PARTS\_OR\_REPAIR}$, set `partsOrRepairGuardrailTriggered = true` and **skip** observation $i$ (never extrapolate broken gear upward).
2. **Step 1 — Scale FIRST (multiplicative ratios):**
   $$P_{\text{scaled},i} = P_i \cdot \frac{\text{Factor}(c^*)}{\text{Factor}(c_i)} \cdot \frac{I_{\text{func}}(c^*)}{I_{\text{func}}(c_i)}$$
3. **Step 2 — Optical CLA Offset SECOND (additive fixed cost, floored at 0 VND):**
   $$P_{\text{adj},i} = \max\!\left(0,\; \text{round\_half\_up}_0\!\left(P_{\text{scaled},i} - \bigl(\Delta_{\text{opt}}(c^*) - \Delta_{\text{opt}}(c_i)\bigr)\right)\right)$$
4. **Check on Benchmark #1:** Sample $P_i = 700,000$, Grade C ($0.70$), `WORKING` ($1.00$), `hasOpticalDefect = true` ($\Delta_{\text{opt}} = 400,000$) $\to$ Target Grade A ($1.00$), `WORKING` ($1.00$), clean optics ($\Delta_{\text{opt}} = 0$):
   - **Correct V4 order (Scale FIRST, CLA SECOND):**
     $$700,000 \times \frac{1.00}{0.70} - (0 - 400,000) = 1,000,000 + 400,000 = \mathbf{1,400,000\text{ VND}}$$
   - **Incorrect order (CLA first, scale second):** $(700,000 + 400,000) \times (1.00 / 0.70) = 1,571,429\text{ VND}$ (rejected).

#### Comparison Table (Executed `TC-RPE-PA-A4-01`)

| Check | Real Input | Expected V4 Spec | Actual Code Output (`[AUDIT-A4]`) | Business Verdict |
|---|---|---|---|---|
| **CLA Algebraic Order (Scale FIRST, CLA SECOND)** | Sample: `700,000 VND`, Grade `C` (`0.70`), `WORKING`, `opticalDefect=true` -> Target: Grade `A` (`1.00`), `WORKING`, clean optics (`Delta_opt=400,000`) | **`1,400,000 VND`** (NOT `1,571,429 VND`), `pr04=false` | `suggested=1400000, pr04=false` | **PASS** — Exact V4 algebraic order enforced. |
| **No Cosmetic Double-Penalty** | `ConditionReport(Grade=B)` with `COSMETIC_CONDITION=DEFECTIVE` and `SHUTTER=PASS`, `LIGHT_METERING=PASS`, `APERTURE=PASS` | `FunctionalStatus=WORKING`, `hasOpticalDefect=false` | `grade=B, func=WORKING, opt=false` | **PASS** — Cosmetic wear reflected solely in `Factor(B)=0.85`, not double-penalized via `MINOR_ISSUE`. |
| **Zero Floor (`max(0, ...)`)** | Sample `375,000 VND` clean -> Target optical defect with `Delta_opt=600,000` (and default `400,000`) | **`0 VND`** (never negative) | `(375k - 600k) -> suggested=0; (375k - 400k) -> suggested=0` | **PASS** — Negative valuations floored cleanly at `0 VND`. |
| **`PR-04` Hard Guardrail** | Sample: `200,000 VND`, Grade `D`, `PARTS_OR_REPAIR` -> Target: Grade `B`, `WORKING` | `suggestedPriceVnd=null`, `partsOrRepairGuardrailTriggered=true` | `suggested=null, pr04=true` | **PASS** — Broken gear is never scaled upward into working-camera pricing. |

---

### 2.5 Algorithm 5 — Composite Confidence Score & 3 Mandatory Sanity Tests

**Implementation:** `src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/ConfidenceScoreCalculatorImpl.java`

#### Formula Trace
Defaults: $w = (0.35, 0.25, 0.25, 0.15)$, $N_{\text{target}} = 20$, $T_{\text{half}} = 180\text{d}$, $\gamma_{\text{ASK}} = 0.50$, `mediumMin = 0.55`, `highMin = 0.75`.

$$S_{\text{sample}} = \min\!\left(1, \frac{n_{\text{unique}}}{N_{\text{target}}}\right), \quad S_{\text{match}} \in \{1.0, 0.7, 0.3, 0.0\}, \quad S_{\text{cond}} = \frac{1}{n}\sum q_i \;(q_i \in \{1.0, 0.5, 0.10\})$$
$$S_{\text{recency}} = \frac{1}{n}\sum \exp\!\left(-\frac{\ln 2 \cdot \Delta t_i}{T_{\text{half}}}\right) \cdot \gamma_{\text{source}}, \quad nw_k = \frac{w_k}{\sum_{j=1}^4 w_j}, \quad S_{\text{conf}} = \sum_{k=1}^4 nw_k S_k$$

1. **3 unverified `ASKING_LISTING` (`0d`, missing grade, `EXACT_MODEL`):**
   - $S_{\text{sample}} = 3/20 = 0.15$, $S_{\text{match}} = 1.00$, $S_{\text{cond}} = 0.10$, $S_{\text{rec}} = 1.0 \times 0.50 = 0.50$.
   - $S_{\text{conf}} = 0.35(0.15) + 0.25(1.0) + 0.25(0.10) + 0.15(0.50) = 0.0525 + 0.25 + 0.025 + 0.075 = \mathbf{0.4025}$ (`LOW`).
2. **20 noisy `ASKING_LISTING` (`0d`, missing grade, `EXACT_MODEL`):**
   - $S_{\text{sample}} = 1.00$, $S_{\text{match}} = 1.00$, $S_{\text{cond}} = 0.10$, $S_{\text{rec}} = 0.50$.
   - $S_{\text{conf}} = 0.35 + 0.25 + 0.025 + 0.075 = \mathbf{0.7000}$ (`MEDIUM`, strictly `< 0.75 HIGH`).
3. **10 clean 60-day internal `SOLD_TRANSACTION` (`ELIGIBLE`, Grade `B`, `EXACT_MODEL`):**
   - $S_{\text{sample}} = 0.50$, $S_{\text{match}} = 1.00$, $S_{\text{cond}} = 1.00$, $S_{\text{rec}} = 2^{-60/180} = 2^{-1/3} = 0.79370053$.
   - $S_{\text{conf}} = 0.175 + 0.25 + 0.25 + 0.15(0.79370053) = 0.79405508 \to \mathbf{0.7941}$ (`HIGH >= 0.75`).
4. **Canon Rebel G post-dedup (`n = 1` asking, `0d`, missing grade, `EXACT_MODEL`):**
   - $S_{\text{sample}} = 0.05$, $S_{\text{conf}} = 0.0175 + 0.25 + 0.025 + 0.075 = \mathbf{0.3675}$ (`LOW`).
5. **Unnormalized weights `(2, 1, 1, 1)` vs `(0.40, 0.20, 0.20, 0.20)`** on the 10-sample 60d `SOLD` cohort with `COMPARABLE_VARIANT` (`S_match = 0.70`):
   - $nw = (2/5, 1/5, 1/5, 1/5) = (0.40, 0.20, 0.20, 0.20)$.
   - $S_{\text{conf}} = 0.40(0.50) + 0.20(0.70) + 0.20(1.00) + 0.20(0.79370053) = \mathbf{0.6987}$ (`MEDIUM`, identical to 4 decimals).

#### Comparison Table (Executed `TC-RPE-PA-A5-01`)

| Sanity Case | Expected V4 Spec | Actual Code Output (`[AUDIT-A5]`) | Business Verdict |
|---|---|---|---|
| **Sanity #1:** 3 unverified `ASKING` (`0d`, null grade) | `0.4025` (`LOW`) | `S_sample=0.1500, S_match=1.0000, S_cond=0.1000, S_rec=0.5000, S_conf=0.4025, tier=LOW` | **PASS** — Sparse ungraded listings correctly marked `LOW`. |
| **Sanity #2:** 20 noisy `ASKING` (`0d`, null grade) | `0.7000` (`MEDIUM`, `< HIGH`) | `S_sample=1.0000, S_match=1.0000, S_cond=0.1000, S_rec=0.5000, S_conf=0.7000, tier=MEDIUM` | **PASS** — Proves V4 Theorem: ungraded Chợ Tốt asking data can NEVER reach `HIGH`. |
| **Sanity #3:** 10 clean `60d` internal `SOLD` (`ELIGIBLE`, Grade B) | `~0.7941` (`HIGH >= 0.75`) | `S_sample=0.5000, S_match=1.0000, S_cond=1.0000, S_rec=0.7937, S_conf=0.7941, tier=HIGH` | **PASS** — Internal verified flywheel sales earn `HIGH` confidence. |
| **Canon Rebel G post-dedup (`n = 1` `ASKING`)** | `0.3675` (`LOW`) | `S_sample=0.0500, S_match=1.0000, S_cond=0.1000, S_rec=0.5000, S_conf=0.3675, tier=LOW` | **PASS** — Post-dedup spam collapse properly drops confidence to `LOW`. |
| **Unnormalized weights `(2, 1, 1, 1)`** | Identical to `(0.40, 0.20, 0.20, 0.20)`, within `[0, 1]` | `(2,1,1,1) -> S_conf=0.6987 (MEDIUM)`; `(0.40,0.20,0.20,0.20) -> S_conf=0.6987 (MEDIUM)` | **PASS** — Dynamic weight normalization protects against Admin weight misconfiguration. |

---

### 2.6 Algorithm 6 — Non-Blocking Rule Engine Full Tag Accumulation

**Implementation:** `src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/NonBlockingPricingRuleEngineImpl.java`

#### Rule Trace (`TC-RPE-PA-A6-01`)
Input: Worst-case `PARTS_OR_REPAIR` cohort (`n_unique = 2`, `confidenceTier = LOW`, `matchLevel = COMPARABLE_VARIANT`, `D = 1.7500 > 0.50`, `askingPriceOnly = true`, `flagPr08Spam = true`, `partsOrRepairGuardrailTriggered = true`, `needsReviewFallbackUsed = true`, `medianObservationAgeDays = 210 > 180`, candidate offer `1,800,000 VND`, soft fences `[0, 1,075,000]`, extreme fences `[0, 1,600,000]`).

Every predicate is evaluated independently into `EnumSet<PricingRuleCode>` with **no early return**:
- `1,800,000 > U_soft (1,075,000)` -> `PR-01`
- `1,800,000 > U_ext (1,600,000)` -> `PR-02` (`requiresJustification = true`)
- `n_unique (2) < 3 || LOW` -> `PR-03`
- `partsOrRepairGuardrailTriggered == true` -> `PR-04`
- `COMPARABLE_VARIANT (S_match 0.70 < 1.0)` -> `PR-05`
- `D (1.7500) > 0.50` -> `PR-06`
- `askingPriceOnly == true` -> `PR-07`
- `flagPr08Spam == true` -> `PR-08`
- `medianAge (210d) > 180d` -> `PR-09`
- `needsReviewFallbackUsed == true` -> `PR-10`
- Always returns `block = false`.

#### Comparison Table (Executed `TC-RPE-PA-A6-01`)

| Metric | Expected V4 Spec | Actual Code Output (`[AUDIT-A6]`) | Business Verdict |
|---|---|---|---|
| **Accumulated Rule Tags** | Must contain ALL of `[PR-02, PR-03, PR-04, PR-05, PR-06, PR-07, PR-08, PR-09, PR-10]` (zero early return) | `[PR-01, PR-02, PR-03, PR-04, PR-05, PR-06, PR-07, PR-08, PR-09, PR-10]` *(note: `PR-01` is also emitted alongside `PR-02` because `1,800k` breaches both `U_soft=1,075k` and `U_ext=1,600k`)* | **PASS** — Full 10-tag audit trail preserved even under `LOW` confidence & `n_unique < 3`. |
| **Blocking Behavior** | `block = false` | `block=false` | **PASS** — Strictly non-blocking; Lab/Consignor negotiation is never stalled. |
| **Justification Gate** | `requiresJustification = true` (`PR-02` present) | `requiresJustification=true` | **PASS** — Extreme outlier routes cleanly to Admin review queue with Lab justification. |

---

## 3. Production Bugs Discovered & Fixed

### 3.1 Phase A Audit Fixes (This Audit)

1. **Defect #1 (Critical — Algo 3 Single-Point `n = 1` Quantile & Tukey Fence Collapse)**
   - **File:** `src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/StatisticalValuationCalculatorImpl.java`
   - **Root Cause:** `calculate(...)` unconditionally evaluated `computeQuantile` for `P25`, `P50`, and `P75`, computed `iqr = q3 - q1`, derived Tukey fences, and divided `iqr / q2` even when `sortedPrices.size() == 1`.
   - **Before Fix (`n = 1`, Canon Rebel G `150,000 VND`):** Returned `Q1 = 150,000`, `Q2 = 150,000`, `Q3 = 150,000`, `IQR = 0`, `L_soft = 150,000`, `U_soft = 150,000`, `L_ext = 150,000`, `U_ext = 150,000`, `dispersionRatio = 0.0000`. As a result, **any** proposed offer `!= 150,000 VND` (even `150,001 VND`) falsely breached both Tukey fences and triggered `PR-01` + `PR-02` (forcing Admin Justification on a single-sample cold-start snapshot).
   - **After Fix:** Added an explicit `sortedPrices.size() == 1` branch that sets `Q2 = sortedPrices.get(0)` (`150,000`) and leaves `Q1`, `Q3`, `IQR`, `lowerSoftFence`, `upperSoftFence`, `lowerExtremeFence`, `upperExtremeFence`, and `dispersionRatio` as `null`, while still executing Algo 4 to compute `suggestedPriceVnd`. Verified that `ReferencePriceSnapshot`, all DTOs, and `NonBlockingPricingRuleEngineImpl` handle `null` fences safely without emitting false `PR-01`/`PR-02`.

2. **Hygiene Hardening #2 (Algo 1 Vietnamese Charger Keyword Parity)**
   - **File:** `src/main/java/com/fa26se088/filmlink/service/marketplace/pricing/impl/AssetIdentityNormalizerImpl.java`
   - **Root Cause:** `NEGATIVE_KEYWORDS` contained `"bộ sạc"`, `"cục sạc"`, `"pin sạc"`, and `"r2cr5"`, so `"Sạc pin R2CR5"` matched only via `"r2cr5"`, whereas a generic listing such as `"Sạc pin máy ảnh"` (Vietnamese word order `"sạc pin"`) would bypass the noise filter.
   - **Fix:** Added `"sạc pin"` and `"sac pin"` to `NEGATIVE_KEYWORDS`.

### 3.2 Prior Feature-Branch Defects Resolved Earlier on `feature/reference-price-engine`
*(Recorded for full traceability across the branch):*
- `AssetIdentityNormalizerImpl`: Added `"đẹp"` to `NOISE_PHRASES`, added `cleaned.strip()` before brand-prefix removal, and checked non-alphanumeric separator after brand prefix (`Canon ` / `Nikon-` stripped while preserving `Canonet`).
- `ConfidenceScoreCalculatorImpl`: Fixed even-cohort `medianObservationAgeDays` using `BigDecimal` + `RoundingMode.HALF_UP` average of the two middle elements (preventing upward bias and false `PR-09`).
- `MarketObservationServiceImpl`: Prioritized `item.modelName -> report.correctedItemName -> item.itemName` and used `normalized.comboBundle()` in the Wave 4 Flywheel so fixed-lens whitelisting applies consistently.

---

## 4. Full Corpus Hygiene Summary (`market_price_observations.json`)

- **Workspace Scan (`find . -name "*.json"` excluding `.git/` and `target/`):** `market_price_observations.json` was **not found** in the `FA26SE088-backend` workspace.
- **Benchmark Corpus Hygiene Breakdown (13 Executed Real Chợ Tốt Records in `TC-RPE-PA-A1-01`):**
  - Total evaluated: `13` records
  - Clean single-body film cameras (`noise = false`, `combo = false`, `whitelisted = false`): `2` (`15.4%`) — `Minolta SRT 101 -> SRT101`, `Nikon F-601 body -> F601`
  - Fixed-lens whitelisted cameras (`whitelisted = true`, `mount = null`, `combo = false`): `3` (`23.1%`) — `Konica C35 EF`, `Canonet QL17`, `Nikon One Touch 200`
  - Isolated combo/kit bundles (`combo = true`, `noise = false`): `3` (`23.1%`) — `Minolta SRT 101 kèm lens 50mm f1.4`, `Pentax Spotmatic SP + len 55mm`, `Mamiya 6 & Yashica Flex`
  - Rejected non-film-gear noise (`noise = true`): `5` (`38.5%`) — `Sony Handycam máy quay film`, `Micro BOYA BY-M1`, `Thẻ nhớ Sony SxS 64GB`, `Chân máy Tripod`, `Sạc pin R2CR5`
  - False positives / false negatives: `0 / 13` (`0.0%`).
