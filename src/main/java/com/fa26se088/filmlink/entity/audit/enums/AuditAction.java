package com.fa26se088.filmlink.entity.audit.enums;

/**
 * Thao tác nhạy cảm được ghi audit log (BR-32), lưu ở cột {@code audit_logs.action}
 * (varchar(100), không có CHECK).
 *
 * <p>Đặt tên theo mẫu {@code <DOMAIN>_<ĐỘNG_TỪ_QUÁ_KHỨ>}, chia nhóm theo domain như {@code
 * ErrorCode}. Chỉ thêm giá trị khi có code thật ghi thao tác đó; domain nào cần thì tự thêm vào
 * nhóm của mình.
 */
public enum AuditAction {
  // --- account ---
  ACCOUNT_PASSWORD_CHANGED,
  ACCOUNT_ADMIN_CREATED,

  /** SCR-03: đặt lại mật khẩu thành công qua luồng quên mật khẩu. */
  ACCOUNT_PASSWORD_RESET,

  /**
   * UC06: job định kỳ xoá hàng loạt tài khoản PENDING_VERIFICATION quá 24 giờ chưa xác thực email.
   * Actor là System (Scheduler). Target type USER_ACCOUNT, targetId = null (batch).
   */
  ACCOUNT_UNVERIFIED_PURGED,

  /** UC08: Admin duyệt đơn đăng ký mở Film Lab. */
  LAB_APPLICATION_APPROVED,

  /** UC08: Admin từ chối đơn đăng ký mở Film Lab. */
  LAB_APPLICATION_REJECTED,

  /** ACC-09: Cập nhật thông tin cá nhân tài khoản. */
  ACCOUNT_PROFILE_UPDATED,

  /** ACC-09: Vô hiệu hoá / xoá mềm tài khoản (chuyển trạng thái sang INACTIVE). */
  ACCOUNT_DEACTIVATED,

  /** UC10, BR-02: Admin duyệt hồ sơ Expert; after ghi {@code accountId} và role mới. */
  EXPERT_APPLICATION_APPROVED,

  /** UC10: Admin từ chối hồ sơ Expert; after ghi {@code accountId} và lý do. */
  EXPERT_APPLICATION_REJECTED,

  /** UC11, BR-36: Admin khoá tài khoản người dùng. */
  ACCOUNT_LOCKED,

  /** UC11, BR-36: Admin mở khoá tài khoản người dùng. */
  ACCOUNT_UNLOCKED,

  /** UC11, BR-01: Admin tạo tài khoản Moderator mới. */
  ACCOUNT_MODERATOR_CREATED,

  /** UC11, BR-05: Admin thu hồi quyền Moderator (vô hiệu hoá tài khoản). */
  ACCOUNT_MODERATOR_REVOKED,

  /** UH-04: Admin cấp lại mật khẩu tạm và gửi lại thông tin đăng nhập cho Film Lab Owner. */
  ACCOUNT_CREDENTIALS_RESENT,

  /** UC08: Admin yêu cầu bổ sung thông tin hồ sơ đăng ký Film Lab. */
  LAB_APPLICATION_INFORMATION_REQUESTED,

  /** UC08: Người đăng ký cập nhật bổ sung hồ sơ đăng ký Film Lab. */
  LAB_APPLICATION_UPDATED_BY_APPLICANT,

  /** Wave OTP-1: xác thực OTP thành công (không ghi mã OTP thô). */
  ACCOUNT_OTP_VERIFIED,

  /** Wave OTP-1: gửi lại mã OTP (không ghi mã OTP thô). */
  ACCOUNT_OTP_RESENT,

  /** Wave OTP-1: job định kỳ dọn dẹp OTP và token đặt lại mật khẩu đã hết hạn / tiêu thụ. */
  ACCOUNT_OTP_PURGED,

  /** Wave OTP-1: ghi nhận yêu cầu đặt lại mật khẩu qua email (không ghi mã OTP thô). */
  ACCOUNT_PASSWORD_RESET_REQUESTED,

  // --- masterdata (MD-02, UC54) ---
  MASTERDATA_CREATED,
  MASTERDATA_UPDATED,
  MASTERDATA_STATUS_CHANGED,
  MASTERDATA_DELETE_REJECTED,
  SYSTEM_PARAMETER_UPDATED,

  // --- lab ---
  /** UC12: Film Lab Owner bật/tắt nhận đơn; before/after ghi {@code acceptingOrders}. */
  LAB_ACCEPTING_ORDERS_CHANGED,

  /** UC13: Film Lab Owner tạo Service Package; after ghi tên, giá, trạng thái. */
  LAB_SERVICE_PACKAGE_CREATED,

  /** UC13: Film Lab Owner mở bán / ngừng bán Service Package; before/after ghi {@code status}. */
  LAB_SERVICE_PACKAGE_STATUS_CHANGED,

  /** UC13, BR-63: Film Lab Owner thay bảng giá in; before/after ghi số khổ và số bậc giá. */
  LAB_PRINT_PRICES_UPDATED,

  /**
   * UC77, BR-71: Film Lab Owner đặt / thay profile scan + in mặc định; before/after ghi {@code
   * profile}.
   */
  LAB_DEFAULT_PROFILE_UPDATED,

  // --- machine (UC68) ---
  /** UC68: Film Lab Owner khai báo máy tráng / máy scan mới; after ghi mã máy, loại máy, trạng thái. */
  MACHINE_CREATED,

  /** UC68: Film Lab Owner cập nhật cấu hình máy tráng / máy scan. */
  MACHINE_UPDATED,

  /** UC68: Film Lab Owner cập nhật cấu hình tham số lập lịch (qcBufferHours, expressDailyCapPercent, expressCommitmentWorkingDays). */
  LAB_SCHEDULING_SETTINGS_UPDATED,

  /** UC70: Film Lab Owner khai báo sự cố máy tráng / máy scan. */
  MACHINE_INCIDENT_REPORTED,

  /** UC70: Film Lab Owner xác nhận giải quyết xong sự cố và khôi phục máy ACTIVE. */
  MACHINE_INCIDENT_RESOLVED,

  /**
   * UH-14: một lần chạy job nhắc đơn quá hạn / có nguy cơ trễ ngày hẹn. Actor System, target type
   * {@code SERVICE_ORDER}, targetId = null (batch); after ghi số đơn {@code AT_RISK}, {@code
   * OVERDUE}, số lần nhắc lab và số đơn báo Admin.
   */
  ORDER_DEADLINE_ALERTS_SENT,

  /** UC72: Photographer phản hồi thông báo dời ngày hẹn trả do sự cố máy. */
  SCHEDULE_CHANGE_ANSWERED,

  /**
   * UC72, BR-62, UH-53: quá {@code response_due_at} mà khách chưa trả lời, hệ thống tự ghi {@code
   * WAIT}. Actor System; after ghi {@code autoAccepted = true}.
   */
  SCHEDULE_CHANGE_AUTO_ACCEPTED,

  // --- order ---
  /** UC20: Photographer tạo Service Order; after ghi mã đơn, lab, trạng thái, tổng tạm tính. */
  ORDER_CREATED,

  /** UC22: Film Lab Owner nhận Service Order; before/after ghi {@code status}. */
  ORDER_ACCEPTED,

  /**
   * UC23: Film Lab Owner xác nhận đã nhận phim và chốt giá; before/after ghi {@code status}, {@code
   * finalTotalVnd}, số cuộn nhận.
   */
  ORDER_FILM_RECEIVED,

  /**
   * UC69: Film Lab Owner xác nhận ngày hẹn trả, đơn sang {@code IN_PROCESSING}; before/after ghi
   * {@code status}, {@code promisedReturnAt}.
   */
  ORDER_SCHEDULE_CONFIRMED,

  /**
   * UC71: ngày hẹn trả đổi do sự cố máy; before/after ghi {@code promisedReturnAt}, after thêm
   * {@code machineIncidentId}, {@code requiresCustomerResponse}.
   */
  ORDER_PROMISED_DATE_CHANGED,

  /**
   * UC24, BR-07: Film Lab Owner ghi công đoạn xử lý kế tiếp; before/after ghi {@code stage}.
   */
  ORDER_STAGE_RECORDED,

  /**
   * UC26: Film Lab Owner giao scan (ảnh xem trước + link file gốc), đơn sang {@code
   * READY_FOR_HANDOVER}; before/after ghi {@code status}, after thêm số cuộn và số ảnh đã giao.
   */
  ORDER_SCANS_DELIVERED,

  /**
   * UC27: Film Lab Owner trả phim tại lab hoặc giữ âm bản theo yêu cầu, đơn sang {@code
   * DELIVERED}; before/after ghi {@code status}, after thêm {@code keepNegativesAtLab}.
   */
  ORDER_FILM_RETURNED,

  /** UC28: Photographer xác nhận đã nhận, đơn sang {@code CLOSED}; before/after ghi {@code status}. */
  ORDER_CLOSED,

  /**
   * UC60, BR-38: Photographer huỷ đơn trước khi lab nhận phim, đơn sang {@code CANCELLED};
   * before/after ghi {@code status}, after thêm {@code cancellationFeeVnd} và {@code reason}.
   */
  ORDER_CANCELLED,

  /**
   * UC24, BR-07: Admin lùi công đoạn xử lý của đơn (insert dòng mới {@code is_admin_reversion =
   * true}); before/after ghi {@code stage}, after thêm {@code adminReversion} và {@code note}.
   */
  ORDER_STAGE_REVERTED,

  /**
   * UC24, BR-26: Film Lab Owner ghi nhận cuộn phim hỏng kèm ảnh bằng chứng, miễn phí cuộn hỏng và
   * tính lại {@code finalTotalVnd}.
   */
  ORDER_ROLL_DAMAGED,

  /** UC30, BR-17: Thanh toán trực tuyến thành công, đơn chuyển sang chờ Lab xác nhận. */
  ORDER_PAID,

  /**
   * UC30, BR-18: khoản thanh toán bổ sung ({@code ORDER_TOP_UP}) thành công; before/after ghi
   * {@code status} (đơn {@code AWAITING_TOP_UP} trả đủ → {@code READY_FOR_HANDOVER}, trả sớm thì
   * không đổi), after thêm {@code paymentId}, {@code amountVnd}, {@code netPaidVnd}.
   */
  ORDER_TOP_UP_PAID,

  /**
   * UH-25 (B1-06): đơn cần Admin xem xét (không có cột cờ; Admin lọc audit log theo action này).
   * After ghi {@code reason} (ví dụ {@code ZERO_ROLLS_RECEIVED}), {@code declaredRollCount}, {@code
   * photoCount}, {@code refundVnd}.
   */
  ORDER_FLAGGED_FOR_ADMIN,

  /**
   * BR-36 (B1-17, UC11): tài khoản Photographer hoặc chủ lab của đơn bị khoá, đơn đang mở chuyển
   * sang {@code SUSPENDED}. Before ghi {@code status}; after ghi {@code status}, {@code
   * statusBeforeSuspension}, {@code accountId} (tài khoản bị khoá), {@code actorAccountId}.
   */
  ORDER_SUSPENDED,

  /**
   * BR-36 (B1-17, UC11): tài khoản được mở khoá và bên còn lại của đơn không bị khoá, đơn {@code
   * SUSPENDED} quay về {@code status_before_suspension}. Before / after ghi {@code status}; after
   * thêm {@code accountId}, {@code actorAccountId}.
   */
  ORDER_RESUMED,

  /**
   * BR-44 (TC-F15-03): request vào Digital Film Archive của Photographer ({@code
   * /api/v1/me/archive/**}) bị từ chối 403 ở tầng security (ví dụ Film Lab Owner gọi). Target
   * {@code USER_ACCOUNT} là tài khoản gọi; after ghi {@code method}, {@code path}.
   */
  ARCHIVE_ACCESS_DENIED,

  // --- archive (UC74, UC75) ---
  /** UC74, BR-66: Photographer cho lab dùng một khung làm ảnh mẫu; after ghi {@code filmLabId}. */
  SCAN_CONSENT_GRANTED,

  /** UC74, BR-66: Photographer thu hồi consent của một khung; after ghi {@code filmLabId}. */
  SCAN_CONSENT_REVOKED,

  /**
   * UC75, BR-65: Film Lab Owner xác nhận đã xoá bản sao scan của một đơn; reason là ghi chú, after
   * ghi {@code dueAt}, {@code confirmedAt}.
   */
  SCAN_COPY_DELETION_CONFIRMED,

  // --- payment ---
  PAYMENT_CREATED,
  PAYMENT_SUCCEEDED,
  PAYMENT_FAILED,
  PAYMENT_REFUNDED,
  PAYMENT_MANUAL_REFUND_COMPLETED,
  PAYMENT_CANCELLED,
  COMMISSION_RECORDED,
  COMMISSION_RATE_RULE_CREATED,
  COMMISSION_RATE_RULE_UPDATED,
  COMMISSION_RATE_RULE_DELETED,
  COMMISSION_DEBT_CREATED,
  COMMISSION_DEBT_SETTLED,
  COMMISSION_DEBT_REMINDER_RECORDED,
  LAB_SANCTION_APPLIED,
  LAB_SANCTION_LIFTED,
  PAYOUT_CREATED,
  PAYOUT_EXECUTED,
  PAYOUT_FAILED,
  PAYOUT_RETRIED,
  PAYOUT_ACCOUNT_UPDATED,
  PAYMENT_EXPIRED,
  PAY_AT_LAB_COLLECTION_RECORDED,
  PAY_AT_LAB_COLLECTION_CONFIRMED,
  PAY_AT_LAB_COLLECTION_DISPUTED,
  PAY_AT_LAB_ADMIN_ALERTED,

  /** Wave OTP-2 (AUD-02): IPN VNPay báo 00/00 sau khi giao dịch đã EXPIRED/CANCELLED, xếp hàng hoàn tiền thủ công. */
  PAYMENT_LATE_IPN_REFUND_QUEUED,

  // --- marketplace (consignment WF-05) ---
  CONSIGNMENT_SETTINGS_UPDATED,
  CONSIGNMENT_BOOKING_CREATED,
  CONSIGNMENT_BOOKING_CHECKED_IN,
  CONSIGNMENT_CONDITION_REPORTED,
  CONSIGNMENT_OFFER_CREATED,
  CONSIGNMENT_OFFER_ACCEPTED,
  CONSIGNMENT_LISTING_PUBLISHED,
  CONSIGNMENT_SALE_CREATED,
  CONSIGNMENT_SALE_PAID,
  CONSIGNMENT_SALE_COMPLETED,
  CONSIGNMENT_SALE_EXPIRED,
  CONSIGNMENT_OFFER_COUNTERED,
  CONSIGNMENT_OFFER_REJECTED,
  CONSIGNMENT_ITEM_COLLECTED,
  CONSIGNMENT_OFFER_EXPIRED,
  CONSIGNMENT_BOOKING_CANCELLED,
  CONSIGNMENT_BOOKING_MISSED,
  CONSIGNMENT_SALE_CANCELLED,
  CONSIGNMENT_ITEM_LOST_OR_DAMAGED,
  LISTING_UPDATED,
  LISTING_PRICE_REDUCTION_PROPOSED,
  LISTING_HIDDEN,
  LISTING_REMOVED,
  CONSIGNMENT_RETURN_REQUESTED,
  CONSIGNMENT_RETURN_ACCEPTED,
  CONSIGNMENT_RETURN_ESCALATED,
  CONSIGNMENT_RETURN_COMPLETED,
  CONSIGNMENT_UNCOLLECTED_ADMIN_ALERTED,
  /** Reference Price Engine: Admin nhập hàng loạt quan sát giá thị trường bên ngoài. */
  MARKET_OBSERVATIONS_IMPORTED,
  /** Reference Price Engine: Admin cập nhật trạng thái eligibility của quan sát giá thị trường. */
  MARKET_OBSERVATION_ELIGIBILITY_UPDATED,
  /** Reference Price Engine: Admin rà soát và xử lý ngoại lệ giá (PR-02 / PR-08). */
  PRICE_EXCEPTION_REVIEWED,

  // --- community ---
  /** UC37: Photographer đánh giá lab; after ghi đơn, lab, số sao, số ảnh (không ghi nội dung). */
  LAB_REVIEW_CREATED,

  /** UC37: người viết sửa đánh giá; before/after ghi số sao, số ảnh. */
  LAB_REVIEW_UPDATED,

  /** UC38: Film Lab Owner trả lời hoặc sửa câu trả lời; before/after ghi {@code replied}. */
  LAB_REVIEW_REPLIED,

  /** UC39: tác giả gỡ bài Photo Feed; before/after ghi {@code status}. */
  FEED_POST_REMOVED,

  /** UC39: chủ bài gỡ bình luận của người khác; before/after ghi {@code status}. */
  FEED_COMMENT_REMOVED,

  /** UC42: tác giả gỡ bài Expert; before/after ghi {@code status}, {@code kbStatus}. */
  EXPERT_ARTICLE_REMOVED,

  /** UC44, BR-29: Moderator duyệt bài vào Knowledge Base; before/after ghi {@code kbStatus}. */
  EXPERT_ARTICLE_KB_APPROVED,

  /** UC44: Moderator từ chối bài; before/after ghi {@code kbStatus}, after thêm lý do. */
  EXPERT_ARTICLE_KB_REJECTED,

  /** UC44: Moderator rút bài khỏi Knowledge Base; before/after ghi {@code kbStatus}. */
  EXPERT_ARTICLE_KB_WITHDRAWN,

  /** UC41: Moderator khoá thread Forum, kèm lý do; before/after ghi {@code locked}. */
  FORUM_THREAD_LOCKED,

  /** UC41: Moderator mở khoá thread Forum; before/after ghi {@code locked}. */
  FORUM_THREAD_UNLOCKED,

  // --- moderation (UC50) ---
  /**
   * UC50: Moderator giữ nội dung. Target là nội dung; before/after ghi {@code status}, after thêm
   * {@code moderationActionId}, số báo cáo đã xử lý và hình phạt (yêu cầu, thực áp, tự nâng mức).
   */
  MODERATION_CONTENT_KEPT,

  /** UC50: Moderator ẩn nội dung; dữ liệu như {@link #MODERATION_CONTENT_KEPT}. */
  MODERATION_CONTENT_HIDDEN,

  /** UC50: Moderator gỡ nội dung; dữ liệu như {@link #MODERATION_CONTENT_KEPT}. */
  MODERATION_CONTENT_REMOVED,

  /** UH-31: hoàn tác quyết định ẩn / gỡ; after ghi action gốc và việc gỡ khoá tạm. */
  MODERATION_CONTENT_RESTORED,

  /** UH-29: bác hàng loạt báo cáo của một người; target là tài khoản người gửi. */
  MODERATION_REPORTS_BULK_DISMISSED,

  /** UC51: Photographer hoặc Film Lab Owner tạo mới / gộp khiếu nại đơn hàng. */
  COMPLAINT_SUBMITTED,

  /** UC52: Admin yêu cầu bổ sung thông tin cho khiếu nại. */
  COMPLAINT_INFORMATION_REQUESTED,

  /** UC52: Admin kết luận và đóng khiếu nại. */
  COMPLAINT_RESOLVED,

  /** UC52: Hệ thống phát lệnh hoàn tiền từ kết luận khiếu nại. */
  COMPLAINT_REFUND_ISSUED,

  // --- delivery (UC21, UC27, BR-41) ---
  /** BR-41: Admin chuyển vận đơn sang chế độ xử lý thủ công (MANUAL). */
  SHIPMENT_MANUAL_MODE_ENABLED,

  /** UC21, BR-41: Admin cập nhật trạng thái vận đơn ở chế độ thủ công. */
  SHIPMENT_STATUS_UPDATED,

  // --- ai ---
  /**
   * UC19, BR-29: Admin lập chỉ mục lại Knowledge Base từ các Expert Article đã duyệt. Target type
   * {@code KNOWLEDGE_BASE_ENTRY}, targetId = null (batch); after ghi {@code articleCount}, {@code
   * chunkCount}, {@code embeddingModel}.
   */
  KNOWLEDGE_BASE_REINDEXED
}
