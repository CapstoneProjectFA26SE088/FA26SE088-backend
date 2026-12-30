-- Nguồn: docs/db/C5-community-moderation-ai-notification.sql (Cluster 5), UC57, BR-30
-- Bảng: (không có bảng) seed 7 tham số system_parameters của Scan Quality Assessment. Chỉ INSERT.

INSERT INTO system_parameters (param_key, param_value, value_type, description) VALUES
    ('SCAN_QUALITY_ENABLED',             '1',      'INTEGER', '1 = assess Preview Scans automatically after upload, 0 = off (UC57)'),
    ('SCAN_QUALITY_ANALYSIS_EDGE_PX',    '512',    'INTEGER', 'Long edge the preview is downscaled to before measuring, smooths film grain (UC57)'),
    ('SCAN_QUALITY_MIN_SHARPNESS',       '100.00', 'DECIMAL', '[TBC] Laplacian variance below this value = blurry (UC57, BR-30)'),
    ('SCAN_QUALITY_CLIPPED_MAX_PERCENT', '30',     'PERCENT', '[TBC] Share of crushed (luma <= 5) or blown (luma >= 250) pixels from which exposure is wrong (UC57, BR-30)'),
    ('SCAN_QUALITY_MEAN_LUMA_MIN',       '50',     'INTEGER', '[TBC] Mean luma below this value = UNDEREXPOSED (UC57, BR-30)'),
    ('SCAN_QUALITY_MEAN_LUMA_MAX',       '205',    'INTEGER', '[TBC] Mean luma above this value = OVEREXPOSED (UC57, BR-30)'),
    ('SCAN_QUALITY_MIN_LONG_EDGE_PX',    '1200',   'INTEGER', 'Preview long edge below this value = insufficient resolution (UC57, BR-30)');
