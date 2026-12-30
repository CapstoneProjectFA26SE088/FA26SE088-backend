-- Nguồn: docs/db/C5-community-moderation-ai-notification.sql (Cluster 5), UC57, BR-30
-- Bảng: (không có bảng) seed 3 tham số system_parameters cho LLM xác nhận lại. Chỉ INSERT.

INSERT INTO system_parameters (param_key, param_value, value_type, description) VALUES
    ('SCAN_QUALITY_LLM_VERIFY_ENABLED', '1',     'INTEGER', '1 = send previews flagged blurry / badly exposed to the LLM for confirmation, 0 = off (UC57)'),
    ('SCAN_QUALITY_LOW_DETAIL_STDDEV',  '12.00', 'DECIMAL', '[TBC] Luma standard deviation below this value = low detail, never judged blurry (UC57, BR-30)'),
    ('SCAN_QUALITY_LLM_DAILY_LIMIT',    '300',   'INTEGER', 'Maximum previews sent to the LLM for confirmation per day, Vietnam time (UC57)');
