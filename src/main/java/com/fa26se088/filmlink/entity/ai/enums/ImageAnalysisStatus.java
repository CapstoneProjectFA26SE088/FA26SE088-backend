package com.fa26se088.filmlink.entity.ai.enums;

/**
 * Trạng thái một lần phân tích ảnh (UC40), khớp {@code ck_image_analyses_status}.
 *
 * <ul>
 *   <li>{@code PENDING}: vừa tạo, chờ xử lý nền.
 *   <li>{@code RETRYING}: dịch vụ AI lỗi / hết giờ / trả JSON hỏng, nằm trong hàng đợi thử lại
 *       (UH-08).
 *   <li>{@code COMPLETED}: đã có gợi ý; người dùng xác nhận hoặc sửa (BR-67).
 *   <li>{@code FAILED}: lỗi quá số lần thử; ảnh vẫn hiển thị, không có gợi ý.
 * </ul>
 */
public enum ImageAnalysisStatus {
  PENDING,
  RETRYING,
  COMPLETED,
  FAILED
}
