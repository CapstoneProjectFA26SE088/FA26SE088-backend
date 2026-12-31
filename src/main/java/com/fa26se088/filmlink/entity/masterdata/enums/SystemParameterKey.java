package com.fa26se088.filmlink.entity.masterdata.enums;

import lombok.Getter;

/**
 * Danh sách định danh các tham số hệ thống (ERD #52, UC54, BR-38). Quản lý có kiểu, không dùng
 * chuỗi rải rác.
 */
@Getter
public enum SystemParameterKey {

  /** Tỉ lệ hoa hồng mặc định của sàn, 0-30% (BR-10). */
  DEFAULT_COMMISSION_RATE(
      ParameterValueType.PERCENT, SystemParameterCategory.COMMISSION_AND_BILLING),

  /** Phí phạt khi Photographer hủy sau khi lab nhận phim, % trên số tiền đã thanh toán (BR-38). */
  ORDER_CANCELLATION_FEE_RATE(
      ParameterValueType.PERCENT, SystemParameterCategory.COMMISSION_AND_BILLING),

  /** Ngày đến hạn thanh toán nợ hoa hồng trong tháng tiếp theo, 1-28 (BR-20). */
  BILLING_DUE_DAY_OF_MONTH(
      ParameterValueType.INTEGER, SystemParameterCategory.COMMISSION_AND_BILLING),

  /** Số ngày quá hạn: Lab bị loại khỏi gợi ý (BR-21). */
  SANCTION_LEVEL_1_DAYS(ParameterValueType.INTEGER, SystemParameterCategory.COMMISSION_AND_BILLING),

  /** Số ngày quá hạn: Lab bị ẩn khỏi kết quả tìm kiếm (BR-21). */
  SANCTION_LEVEL_2_DAYS(ParameterValueType.INTEGER, SystemParameterCategory.COMMISSION_AND_BILLING),

  /** Số ngày quá hạn: Lab bị chặn nhận đơn hàng mới (BR-21). */
  SANCTION_LEVEL_3_DAYS(ParameterValueType.INTEGER, SystemParameterCategory.COMMISSION_AND_BILLING),

  /** Số ngày tự động hoàn tất đơn sau khi trả hàng nếu không khiếu nại (BR-24). */
  ORDER_AUTO_CLOSE_DAYS(ParameterValueType.INTEGER, SystemParameterCategory.ORDER_AND_EXPRESS),

  /** Số ngày tự động hủy đơn Self Drop-off nếu lab chưa nhận phim (BR-23). */
  SELF_DROPOFF_AUTO_CANCEL_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.ORDER_AND_EXPRESS),

  /** Thời hạn (giờ) để lab phản hồi chấp nhận hoặc từ chối đơn hàng mới. */
  LAB_RESPONSE_LIMIT_HOURS(ParameterValueType.INTEGER, SystemParameterCategory.ORDER_AND_EXPRESS),

  /** Thời hạn (ngày) cho phép yêu cầu quét lại (re-scan) (BR-27). */
  RESCAN_WINDOW_DAYS(ParameterValueType.INTEGER, SystemParameterCategory.COMMISSION_AND_BILLING),

  /** Hạn mức dung lượng lưu trữ số miễn phí (GB) cho mỗi Photographer. */
  FREE_STORAGE_QUOTA_GB(ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  /** Hạn mức số câu hỏi tư vấn Chatbot AI cho mỗi user mỗi ngày. */
  CHATBOT_DAILY_QUESTION_QUOTA(ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  // ---- Order / lab (M-02) ----

  /** Số ngày làm việc cam kết Express mặc định; lab được ghi đè 1 hoặc 2 (UC20, UC69). */
  EXPRESS_COMMITMENT_WORKING_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.ORDER_AND_EXPRESS),

  // ---- Payment (cụm 3) ----

  /** Thời hạn hiệu lực link thanh toán VNPay, phút (UC30, UC62). */
  PAYMENT_LINK_TTL_MINUTES(ParameterValueType.INTEGER, SystemParameterCategory.PAYMENT_AND_GATEWAY),

  /** Số giờ đơn ONLINE chưa thanh toán thì bị hủy (UH-18, non-screen #5). */
  UNPAID_ORDER_AUTO_CANCEL_HOURS(
      ParameterValueType.INTEGER, SystemParameterCategory.PAYMENT_AND_GATEWAY),

  /** Chu kỳ job đối soát giao dịch chưa nhận IPN, phút (UH-19, non-screen #4). */
  PAYMENT_RECONCILE_MINUTES(
      ParameterValueType.INTEGER, SystemParameterCategory.PAYMENT_AND_GATEWAY),

  /** Số ngày để Photographer xác nhận bản ghi Pay-at-Lab (UC31). */
  PAY_AT_LAB_CONFIRM_DAYS(ParameterValueType.INTEGER, SystemParameterCategory.PAYMENT_AND_GATEWAY),

  /** Số ngày làm việc để hoàn tiền giao dịch trùng (UH-20). */
  DUPLICATE_PAYMENT_REFUND_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.PAYMENT_AND_GATEWAY),

  // ---- Consignment / marketplace (cụm 4) ----

  /** Phí ký gửi mặc định của lab, % giá bán; lab được ghi đè (BR-54). */
  CONSIGNMENT_FEE_RATE(ParameterValueType.PERCENT, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Hoa hồng nền tảng trên một giao dịch ký gửi, % giá bán (BR-54). */
  CONSIGNMENT_COMMISSION_RATE(
      ParameterValueType.PERCENT, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Thời hạn ký gửi tính từ lúc chấp nhận, ngày (BR-53). */
  CONSIGNMENT_PERIOD_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Số ngày gia hạn khi chọn gia hạn lúc hết hạn ký gửi (BR-53). */
  CONSIGNMENT_EXTENSION_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Ngày thứ N của kỳ ký gửi thì nhắc người bán (BR-53). */
  CONSIGNMENT_REMINDER_DAY(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Số ngày để trả lời khi hết hạn ký gửi trước khi listing bị ẩn (BR-53). */
  CONSIGNMENT_EXPIRY_RESPONSE_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Khung giờ gửi hàng được mở trong N ngày tới (UC45). */
  CONSIGNMENT_BOOKING_HORIZON_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Số lịch hẹn đang chờ tối đa của một người bán cùng lúc (UC45). */
  CONSIGNMENT_MAX_PENDING_BOOKINGS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Số giờ sau khung hẹn thì lịch hẹn bị đánh dấu vắng mặt (UH-43). */
  CONSIGNMENT_NO_SHOW_HOURS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Số lần vắng mặt liên tiếp thì bị khóa đặt lịch (UH-43). */
  CONSIGNMENT_NO_SHOW_LIMIT(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Số ngày khóa đặt lịch sau khi vắng mặt quá nhiều (UH-43). */
  CONSIGNMENT_BOOKING_LOCK_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Hạn trả lời một vòng thương lượng giá, giờ (UC47). */
  PRICE_OFFER_RESPONSE_HOURS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Số vòng thương lượng tối đa trước khi đóng yêu cầu (UC47, UH-45). */
  PRICE_OFFER_MAX_ROUNDS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Số ngày để người bán nhận lại món bị từ chối / không bán được (UH-45). */
  CONSIGNMENT_COLLECTION_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Thời hạn yêu cầu trả hàng sau khi nhận món, ngày (BR-56). */
  CONSIGNMENT_RETURN_WINDOW_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** Đã thanh toán nhưng không đến nhận: Admin xử lý sau N ngày, nhắc ngày 7 và 12 (UH-47). */
  CONSIGNMENT_UNCOLLECTED_ADMIN_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  // ---- Reference Price Engine (V4.0 cold-start [C] parameters) ----

  /** RPE Algo 5: Trọng số w1 cho quy mô mẫu S_sample. */
  RPE_CONF_WEIGHT_SAMPLE(
      ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 5: Trọng số w2 cho mức độ khớp sản phẩm S_match. */
  RPE_CONF_WEIGHT_MATCH(
      ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 5: Trọng số w3 cho chất lượng tình trạng S_condition. */
  RPE_CONF_WEIGHT_CONDITION(
      ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 5: Trọng số w4 cho độ mới dữ liệu S_recency. */
  RPE_CONF_WEIGHT_RECENCY(
      ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 5: Quy mô mẫu mục tiêu N_target để S_sample đạt 1.0. */
  RPE_CONF_N_TARGET(ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 5: Chu kỳ bán rã độ mới T_half (ngày). */
  RPE_CONF_HALF_LIFE_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 5: Hệ số phạt nguồn giá rao bán gamma_ASK (< 0.833). */
  RPE_CONF_GAMMA_ASK(ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 6: Ngưỡng điểm tin cậy tối thiểu cho mức MEDIUM. */
  RPE_CONF_TIER_MEDIUM_MIN(
      ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 6: Ngưỡng điểm tin cậy tối thiểu cho mức HIGH. */
  RPE_CONF_TIER_HIGH_MIN(
      ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 2: Cửa sổ chống trùng lặp dữ liệu W_dedup (ngày). */
  RPE_DEDUP_WINDOW_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 2: Ngưỡng tỷ lệ trùng lặp tau_dup kích hoạt cảnh báo spam PR-08. */
  RPE_DEDUP_SPAM_RATIO_THRESHOLD(
      ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 3: Hệ số Tukey mềm k_soft (PR-01). */
  RPE_TUKEY_K_SOFT(ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 3: Hệ số Tukey cực đoan k_extreme (PR-02). */
  RPE_TUKEY_K_EXTREME(ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 3: Ngưỡng tỷ lệ phân tán IQR/Q2 kích hoạt PR-06. */
  RPE_DISPERSION_HIGH_THRESHOLD(
      ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 3: Phương pháp tính phân vị (LINEAR_INTERPOLATION hoặc NEAREST_RANK). */
  RPE_QUANTILE_METHOD(ParameterValueType.STRING, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 4: Hệ số điều chỉnh tình trạng hạng A. */
  RPE_GRADE_FACTOR_A(ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 4: Hệ số điều chỉnh tình trạng hạng B. */
  RPE_GRADE_FACTOR_B(ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 4: Hệ số điều chỉnh tình trạng hạng C. */
  RPE_GRADE_FACTOR_C(ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 4: Hệ số điều chỉnh tình trạng hạng D. */
  RPE_GRADE_FACTOR_D(ParameterValueType.DECIMAL, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 4: Chi phí vệ sinh/CLA quang học cố định Delta_opt (VND). */
  RPE_OPTICAL_CLA_OFFSET_VND(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  /** RPE Algo 6: Tuổi trung vị quan sát (ngày) kích hoạt cảnh báo dữ liệu cũ PR-09. */
  RPE_STALE_OBSERVATION_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.CONSIGNMENT_MARKETPLACE),

  // ---- Community / moderation (cụm 5) ----

  /** Số ngày được sửa Lab Review sau khi đăng (UC37). */
  LAB_REVIEW_EDIT_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.COMMUNITY_AND_MODERATION),

  /** Số Content Report tối đa mỗi user mỗi ngày (UC49, UH-29). */
  CONTENT_REPORT_DAILY_LIMIT(
      ParameterValueType.INTEGER, SystemParameterCategory.COMMUNITY_AND_MODERATION),

  /** Được khiếu nại tới N ngày sau khi đơn đóng (UC51). */
  COMPLAINT_WINDOW_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.COMMUNITY_AND_MODERATION),

  /** Số ngày để một bên gửi bằng chứng được yêu cầu (UC52). */
  COMPLAINT_INFO_RESPONSE_DAYS(
      ParameterValueType.INTEGER, SystemParameterCategory.COMMUNITY_AND_MODERATION),

  // ---- AI (cụm 5, M-05, M-06) ----

  /** Số lượt hội thoại gửi kèm làm ngữ cảnh cho Chatbot (UC19). */
  CHATBOT_CONTEXT_TURNS(ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  /** Số trích dẫn tối đa trong một câu trả lời của Chatbot (UC19). */
  CHATBOT_MAX_CITATIONS(ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  /** Số lab tối đa trong một lần gợi ý (UC18). */
  RECOMMENDATION_MAX_RESULTS(ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  /** Thời gian cache kết quả gợi ý theo user, phút (UC18). */
  RECOMMENDATION_CACHE_MINUTES(ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  /** Độ tin cậy tối thiểu để film stock được hiện làm gợi ý; user luôn xác nhận (UC40). */
  IMAGE_ANALYSIS_CONFIDENCE_THRESHOLD(
      ParameterValueType.DECIMAL, SystemParameterCategory.AI_AND_ARCHIVE),

  /** Model embedding hiện hành; đọc header cụm 5 trước khi đổi (M-05). */
  EMBEDDING_MODEL(ParameterValueType.STRING, SystemParameterCategory.AI_AND_ARCHIVE),

  // ---- Scan Quality Assessment (UC57, BR-30) ----

  /** UC57: 1 = tự chấm chất lượng Preview Scan sau khi upload, 0 = tắt. */
  SCAN_QUALITY_ENABLED(ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  /** UC57: thu ảnh về cạnh dài này (px) trước khi đo, để hạt phim không bị tính là nét. */
  SCAN_QUALITY_ANALYSIS_EDGE_PX(
      ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  /** UC57, BR-30: phương sai Laplacian dưới mức này là ảnh mờ. Mặc định 75 (đo trên 45 ảnh). */
  SCAN_QUALITY_MIN_SHARPNESS(ParameterValueType.DECIMAL, SystemParameterCategory.AI_AND_ARCHIVE),

  /**
   * UC57, BR-30: % điểm bết tối / cháy sáng từ mức này trở lên là sai phơi sáng. Mặc định 15 (đo trên
   * 45 ảnh).
   */
  SCAN_QUALITY_CLIPPED_MAX_PERCENT(
      ParameterValueType.PERCENT, SystemParameterCategory.AI_AND_ARCHIVE),

  /**
   * UC57, BR-30: độ sáng trung bình (0–255) dưới mức này là thiếu sáng. Mặc định 60 (đo trên 45 ảnh).
   */
  SCAN_QUALITY_MEAN_LUMA_MIN(ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  /** UC57, BR-30: độ sáng trung bình (0–255) trên mức này là thừa sáng. */
  SCAN_QUALITY_MEAN_LUMA_MAX(ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  /** UC57, BR-30: cạnh dài Preview Scan (px) dưới mức này là thiếu độ phân giải. */
  SCAN_QUALITY_MIN_LONG_EDGE_PX(
      ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  /** UC57: 1 = gửi ảnh bị gắn cờ mờ / phơi sáng cho LLM xác nhận lại, 0 = tắt. */
  SCAN_QUALITY_LLM_VERIFY_ENABLED(
      ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  /** UC57, BR-30: độ lệch chuẩn luma dưới mức này là ảnh ít chi tiết, không kết luận mờ. */
  SCAN_QUALITY_LOW_DETAIL_STDDEV(
      ParameterValueType.DECIMAL, SystemParameterCategory.AI_AND_ARCHIVE),

  /** UC57: số ảnh tối đa gửi LLM xác nhận mỗi ngày (giờ Việt Nam). */
  SCAN_QUALITY_LLM_DAILY_LIMIT(ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE),

  // ---- Archive (M-04) ----

  /** Số ngày sau khi giao trả để lab xác nhận xóa bản sao scan của mình (BR-44). */
  LAB_SCAN_RETENTION_DAYS(ParameterValueType.INTEGER, SystemParameterCategory.AI_AND_ARCHIVE);

  private final ParameterValueType expectedType;
  private final SystemParameterCategory category;

  SystemParameterKey(ParameterValueType expectedType, SystemParameterCategory category) {
    this.expectedType = expectedType;
    this.category = category;
  }
}
