-- Chỉ chạy ở schema test. UC57: không tự chấm chất lượng khi lab upload preview, nếu không luồng nền
-- tạo dòng scan_quality_assessments giữa lúc test khác dọn scan_files (vướng khoá ngoại).
-- ScanQualityIntegrationTest bật lại cho riêng nó.
UPDATE system_parameters SET param_value = '0' WHERE param_key = 'SCAN_QUALITY_ENABLED';
-- Không test nào được gọi LLM thật: bật lại chỉ trong test đã thay LlmClient bằng mock.
UPDATE system_parameters SET param_value = '0' WHERE param_key = 'SCAN_QUALITY_LLM_VERIFY_ENABLED';
