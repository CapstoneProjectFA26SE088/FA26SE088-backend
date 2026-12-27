package com.fa26se088.filmlink.entity.audit.enums;

/**
 * Loại bản ghi bị tác động, lưu ở cột {@code audit_logs.target_type} (varchar(50), không có CHECK).
 * Cùng với {@code target_id} tạo thành khoá tra lịch sử một bản ghi ({@code ix_audit_logs_target}).
 *
 * <p>Tên là entity theo glossary, viết UPPER_SNAKE_CASE. Chia nhóm theo domain như {@code
 * ErrorCode}; domain nào cần thì tự thêm vào nhóm của mình.
 */
public enum AuditTargetType {
  // --- account ---
  USER_ACCOUNT,
  LAB_REGISTRATION_APPLICATION,
  /** UC09, UC10: hồ sơ nâng cấp Photography Expert. */
  EXPERT_UPGRADE_APPLICATION,

  // --- masterdata (MD-02, UC54) ---
  FILM_PROCESS,
  FILM_FORMAT,
  SERVICE_TYPE,
  FILM_STOCK,
  SYSTEM_PARAMETER,

  // --- lab ---
  FILM_LAB,
  /** UC13: gói dịch vụ trong bảng giá của lab. */
  SERVICE_PACKAGE,

  // --- machine (UC68) ---
  /** UC68: thiết bị máy tráng / máy scan của lab. */
  MACHINE,
  /** UC70: sự cố thiết bị máy tráng / máy scan của lab. */
  MACHINE_INCIDENT,
  /** UC71, UC72: bản ghi thay đổi lịch hẹn trả đơn hàng do sự cố máy. */
  SCHEDULE_CHANGE,

  // --- order ---
  /** UC20: đơn dịch vụ tráng / scan. */
  SERVICE_ORDER,

  // --- archive ---
  /** UC74: khung ảnh xem trước được cấp / thu hồi consent ảnh mẫu. */
  SCAN_FILE,

  // --- payment ---
  PAYMENT,
  COMMISSION,
  COMMISSION_RATE_RULE,
  COMMISSION_DEBT,
  LAB_SANCTION,
  PAYOUT,
  PAYOUT_ACCOUNT,

  // --- marketplace (consignment WF-05) ---
  CONSIGNMENT_LAB_SETTINGS,
  CONSIGNMENT_BOOKING,
  CONSIGNMENT_ITEM,
  CONDITION_REPORT,
  PRICE_OFFER,
  CONSIGNMENT_LISTING,
  CONSIGNMENT_SALE,
  CONSIGNMENT_RETURN_REQUEST,
  /** Reference Price Engine: bản ghi quan sát giá thị trường (Layer 1 &amp; 2). */
  MARKET_PRICE_OBSERVATION,
  /** Reference Price Engine: hàng đợi rà soát ngoại lệ giá bởi Admin (PR-02 / PR-08). */
  PRICE_EXCEPTION_REVIEW,

  // --- community ---
  /** UC37, UC38: đánh giá lab. */
  LAB_REVIEW,
  /** UC39: bài Photo Feed, gồm bài PR của lab. */
  PHOTO_FEED_POST,
  /** UC39, UC50: bình luận trên Photo Feed. */
  PHOTO_FEED_COMMENT,
  /** UC42, UC43, UC44: bài viết của Photography Expert. */
  EXPERT_ARTICLE,
  /** UC41, UC50: thread của Forum. */
  FORUM_THREAD,
  /** UC41, UC50: câu trả lời của Forum. */
  FORUM_ANSWER,

  // --- ai ---
  /** Knowledge Base Entry (ERD #46): chunk của Expert Article đã duyệt (BR-29). */
  KNOWLEDGE_BASE_ENTRY,

  // --- delivery ---
  /** UC21, UC27: vận đơn giao nhận phim với đối tác vận chuyển. */
  SHIPMENT,

  // --- moderation ---
  /** UC51, UC52: khiếu nại tiền bạc / đơn hàng / giao dịch ký gửi. */
  COMPLAINT
}
