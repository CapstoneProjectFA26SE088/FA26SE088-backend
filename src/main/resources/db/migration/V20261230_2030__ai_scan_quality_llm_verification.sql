-- Nguồn: docs/db/C5-community-moderation-ai-notification.sql (Cluster 5), UC57, BR-30
-- Bảng: scan_quality_assessments: thêm tiêu chí ảnh ít chi tiết và kết quả LLM xác nhận lại.
-- Chỉ thêm cột / constraint và điền dữ liệu cũ; ck_scan_quality_assessments_warning giữ nguyên.

ALTER TABLE scan_quality_assessments
    ADD COLUMN luma_std_dev      numeric(6,2),
    ADD COLUMN is_low_detail     boolean      NOT NULL DEFAULT false,
    ADD COLUMN llm_verdict       varchar(20),
    ADD COLUMN llm_reason        varchar(300),
    ADD COLUMN llm_model         varchar(100),
    ADD COLUMN llm_verified_at   timestamptz,
    ADD COLUMN effective_warning boolean      NOT NULL DEFAULT false;

-- Dòng cũ chưa có LLM xác nhận: giữ nguyên cảnh báo của thuật toán.
UPDATE scan_quality_assessments
SET llm_verdict = CASE
        WHEN is_blurry OR exposure_assessment <> 'CORRECT' THEN 'UNVERIFIED'
        ELSE 'NOT_APPLICABLE'
    END,
    effective_warning = has_warning;

ALTER TABLE scan_quality_assessments ALTER COLUMN llm_verdict SET NOT NULL;

ALTER TABLE scan_quality_assessments
    ADD CONSTRAINT ck_scan_quality_assessments_verdict CHECK (
        llm_verdict IN ('NOT_APPLICABLE', 'CONFIRMED', 'DISMISSED', 'UNVERIFIED')),
    -- Độ phân giải là số đo khách quan nên LLM không gỡ được; chỉ DISMISSED gỡ cờ mờ / phơi sáng.
    ADD CONSTRAINT ck_scan_quality_assessments_effective CHECK (
        effective_warning = (NOT is_resolution_sufficient
            OR ((is_blurry OR exposure_assessment <> 'CORRECT') AND llm_verdict <> 'DISMISSED'))),
    ADD CONSTRAINT ck_scan_quality_assessments_low_detail CHECK (NOT (is_low_detail AND is_blurry));
