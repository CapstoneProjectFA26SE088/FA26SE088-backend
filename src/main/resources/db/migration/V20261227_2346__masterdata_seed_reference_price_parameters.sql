-- ============================================================================
-- Migration: V20261227_2346__masterdata_seed_reference_price_parameters.sql
-- Domain:    masterdata
-- Generated: 2026-12-27 23:46:00
-- Note:      Seed 20 V4.0 Reference Price Engine cold-start [C] parameters.
-- ============================================================================

INSERT INTO system_parameters (param_key, param_value, value_type, description) VALUES
    ('RPE_CONF_WEIGHT_SAMPLE',        '0.35',                 'DECIMAL', 'RPE Algo 5: Confidence weight w1 for sample size S_sample [C]'),
    ('RPE_CONF_WEIGHT_MATCH',         '0.25',                 'DECIMAL', 'RPE Algo 5: Confidence weight w2 for match level S_match [C]'),
    ('RPE_CONF_WEIGHT_CONDITION',     '0.25',                 'DECIMAL', 'RPE Algo 5: Confidence weight w3 for condition quality S_condition [C]'),
    ('RPE_CONF_WEIGHT_RECENCY',       '0.15',                 'DECIMAL', 'RPE Algo 5: Confidence weight w4 for recency/source S_recency [C]'),
    ('RPE_CONF_N_TARGET',             '20',                   'INTEGER', 'RPE Algo 5: Target sample size N_target for S_sample saturation [C]'),
    ('RPE_CONF_HALF_LIFE_DAYS',       '180',                  'INTEGER', 'RPE Algo 5: Exponential recency half-life T_half in days [C]'),
    ('RPE_CONF_GAMMA_ASK',            '0.50',                 'DECIMAL', 'RPE Algo 5: Asking-price recency penalty gamma_ASK (< 0.833) [C]'),
    ('RPE_CONF_TIER_MEDIUM_MIN',      '0.55',                 'DECIMAL', 'RPE Algo 6: Minimum confidence score for MEDIUM tier [C]'),
    ('RPE_CONF_TIER_HIGH_MIN',        '0.75',                 'DECIMAL', 'RPE Algo 6: Minimum confidence score for HIGH tier [C]'),
    ('RPE_DEDUP_WINDOW_DAYS',         '30',                   'INTEGER', 'RPE Algo 2: Rolling deduplication window W_dedup in days [C]'),
    ('RPE_DEDUP_SPAM_RATIO_THRESHOLD','0.50',                 'DECIMAL', 'RPE Algo 2: Duplicate ratio threshold tau_dup for PR-08 spam alert [C]'),
    ('RPE_TUKEY_K_SOFT',              '1.50',                 'DECIMAL', 'RPE Algo 3: Tukey fence multiplier k_soft for PR-01 soft outlier [B]'),
    ('RPE_TUKEY_K_EXTREME',           '3.00',                 'DECIMAL', 'RPE Algo 3: Tukey fence multiplier k_extreme for PR-02 extreme outlier [B]'),
    ('RPE_DISPERSION_HIGH_THRESHOLD', '0.50',                 'DECIMAL', 'RPE Algo 3: Dispersion ratio IQR/Q2 threshold for PR-06 high dispersion [C]'),
    ('RPE_QUANTILE_METHOD',           'LINEAR_INTERPOLATION', 'STRING',  'RPE Algo 3: Quantile method (LINEAR_INTERPOLATION or NEAREST_RANK) [B]'),
    ('RPE_GRADE_FACTOR_A',            '1.00',                 'DECIMAL', 'RPE Algo 4: Condition grade A multiplier Factor(A) [C]'),
    ('RPE_GRADE_FACTOR_B',            '0.85',                 'DECIMAL', 'RPE Algo 4: Condition grade B multiplier Factor(B) [C]'),
    ('RPE_GRADE_FACTOR_C',            '0.70',                 'DECIMAL', 'RPE Algo 4: Condition grade C multiplier Factor(C) [C]'),
    ('RPE_GRADE_FACTOR_D',            '0.50',                 'DECIMAL', 'RPE Algo 4: Condition grade D multiplier Factor(D) [C]'),
    ('RPE_OPTICAL_CLA_OFFSET_VND',    '400000',               'INTEGER', 'RPE Algo 4: Fixed optical CLA offset Delta_opt in VND applied after scaling [C]'),
    ('RPE_STALE_OBSERVATION_DAYS',    '180',                  'INTEGER', 'RPE Algo 6: Median observation age in days triggering PR-09 stale data tag [C]');
