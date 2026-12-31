-- Nguồn: docs/db/C5-community-moderation-ai-notification.sql (Cluster 5), UC57, BR-30
-- Bảng: (không có bảng) đổi ngưỡng mặc định của 3 tham số SCAN_QUALITY_*. Chỉ UPDATE.
--
-- Căn cứ: bộ đo 45 ảnh có nhãn, ngày 31/12/2026, chỉ thuật toán (A):
--   Mờ         100 -> 75                 precision  73.3% ->  78.6%, recall  78.6% ->  78.6%
--   Phơi sáng  30% / 50 -> 15% / 60      precision  62.5% ->  69.2%, recall  35.7% ->  64.3%
-- LLM gpt-6-luna (D') được đo cùng bộ ảnh; xem docs UC57.
-- Chỉ đổi dòng còn đúng giá trị seed của V20261230_1750; giá trị Admin đã chỉnh được giữ nguyên.

UPDATE system_parameters
   SET param_value = '75.00', version = version + 1, updated_at = now(),
       description = 'Laplacian variance below this value = blurry; tuned on 45 labelled previews, 31/12/2026 (UC57, BR-30)'
 WHERE param_key = 'SCAN_QUALITY_MIN_SHARPNESS' AND param_value = '100.00';

UPDATE system_parameters
   SET param_value = '15', version = version + 1, updated_at = now(),
       description = 'Share of crushed (luma <= 5) or blown (luma >= 250) pixels from which exposure is wrong; tuned on 45 labelled previews, 31/12/2026 (UC57, BR-30)'
 WHERE param_key = 'SCAN_QUALITY_CLIPPED_MAX_PERCENT' AND param_value = '30';

UPDATE system_parameters
   SET param_value = '60', version = version + 1, updated_at = now(),
       description = 'Mean luma below this value = UNDEREXPOSED; tuned on 45 labelled previews, 31/12/2026 (UC57, BR-30)'
 WHERE param_key = 'SCAN_QUALITY_MEAN_LUMA_MIN' AND param_value = '50';
