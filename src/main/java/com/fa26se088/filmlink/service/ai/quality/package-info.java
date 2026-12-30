/**
 * Thuật toán chấm chất lượng Preview Scan (UC57, BR-30). Các lớp thuần: không Spring, không DB,
 * không đọc file, tất định.
 *
 * <ul>
 *   <li>{@link com.fa26se088.filmlink.service.ai.quality.ScanQualityCalculator}: độ nét (phương sai
 *       Laplacian), phơi sáng (histogram luma), độ phân giải.
 *   <li>{@link com.fa26se088.filmlink.service.ai.quality.ScanQualityThresholds}: ngưỡng lấy từ
 *       {@code system_parameters}.
 *   <li>{@link com.fa26se088.filmlink.service.ai.quality.ScanQualityResult}: kết quả một ảnh.
 *   <li>{@link com.fa26se088.filmlink.service.ai.quality.ScanQualityLlmVerdictParser}: đọc JSON LLM
 *       trả về khi xác nhận lại.
 *   <li>{@link com.fa26se088.filmlink.service.ai.quality.ScanQualityDecision}: kết luận cảnh báo cuối
 *       cùng.
 * </ul>
 */
package com.fa26se088.filmlink.service.ai.quality;
