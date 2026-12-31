package com.fa26se088.filmlink.exception;

import lombok.Getter;
import org.springframework.http.HttpStatus;

/**
 * Mã lỗi trả cho client trong property {@code errorCode} của {@code ProblemDetail}.
 *
 * <p>Đặt tên theo mẫu {@code <DOMAIN>_<LÝ_DO>}. {@code messageCode} là mã thông báo hiển thị của
 * SRS (Appendix 5.3, MSG01–MSG37): FE dùng mã này để chọn câu tiếng Việt (CR-13). Lỗi không có
 * thông báo tương ứng trong SRS thì {@code messageCode = null}.
 */
@Getter
public enum ErrorCode {
  // --- Chung ---
  VALIDATION_ERROR(HttpStatus.BAD_REQUEST, null),
  RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  REQUEST_NOT_SUPPORTED(HttpStatus.METHOD_NOT_ALLOWED, null),
  BUSINESS_RULE_VIOLATION(HttpStatus.UNPROCESSABLE_CONTENT, null),
  INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, null),
  /**
   * Xung đột ghi đồng thời (Optimistic Locking, {@code @Version}) mà service không tự đổi sang mã
   * riêng của domain; {@code GlobalExceptionHandler} dùng mã này.
   */
  CONCURRENT_UPDATE_CONFLICT(HttpStatus.CONFLICT, null),

  // --- Xác thực / phân quyền ---
  AUTHENTICATION_REQUIRED(HttpStatus.UNAUTHORIZED, null),
  ACCESS_DENIED(HttpStatus.FORBIDDEN, null),

  // --- account ---
  ACCOUNT_INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "MSG09"),
  ACCOUNT_NOT_VERIFIED(HttpStatus.FORBIDDEN, null),
  ACCOUNT_LOCKED(HttpStatus.FORBIDDEN, null),
  /** UC50: Moderator khoá tạm 7 hoặc 30 ngày; body có {@code suspendedUntil}, {@code reason}. */
  ACCOUNT_SUSPENDED(HttpStatus.FORBIDDEN, null),
  /** NFR-SEC-07: khoá đăng nhập tạm thời 15 phút sau 5 lần sai liên tiếp (MSG10). */
  ACCOUNT_TEMPORARILY_LOCKED(HttpStatus.TOO_MANY_REQUESTS, "MSG10"),
  ACCOUNT_INVALID_TOKEN(HttpStatus.UNAUTHORIZED, null),
  ACCOUNT_OTP_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "MSG11"),
  /** UH-36: gửi lại OTP quá nhanh (chưa đủ 60 giây giữa 2 lần gửi liên tiếp) (MSG12). */
  ACCOUNT_OTP_RESEND_TOO_FAST(HttpStatus.TOO_MANY_REQUESTS, "MSG12"),
  /** UH-36: gửi lại OTP quá số lần cho phép (tối đa 3 lần trong cửa sổ 15 phút) (MSG12). */
  ACCOUNT_OTP_RESEND_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "MSG12"),
  ACCOUNT_REGISTRATION_REJECTED(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC02: mật khẩu cũ không đúng khi đổi mật khẩu. */
  ACCOUNT_OLD_PASSWORD_INVALID(HttpStatus.BAD_REQUEST, null),
  /** UC02: mật khẩu mới trùng với mật khẩu hiện tại. */
  ACCOUNT_NEW_PASSWORD_SAME_AS_OLD(HttpStatus.BAD_REQUEST, null),
  ACCOUNT_EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT, null),
  /** UC07: số lượng file giấy tờ pháp lý không nằm trong khoảng 1..5 file. */
  LAB_APPLICATION_DOCUMENT_COUNT_INVALID(HttpStatus.BAD_REQUEST, null),
  /** BR-16: dịch vụ, quy trình hoặc khổ phim trong đơn đăng ký không tồn tại hoặc không ACTIVE. */
  LAB_APPLICATION_CATALOG_NOT_ACTIVE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC08: không tìm thấy đơn đăng ký lab. */
  LAB_APPLICATION_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UC08: đơn đăng ký lab đã được duyệt hoặc từ chối trước đó. */
  LAB_APPLICATION_ALREADY_REVIEWED(HttpStatus.CONFLICT, null),
  /** UC08: xung đột phiên bản (Optimistic Locking) khi 2 Admin cùng xử lý một đơn đăng ký lab. */
  LAB_APPLICATION_CONFLICT(HttpStatus.CONFLICT, null),
  /** UC09: tài khoản đang có một hồ sơ nâng cấp Expert chờ duyệt. */
  EXPERT_APPLICATION_PENDING_EXISTS(HttpStatus.CONFLICT, null),
  /** UC09, BR-02: tài khoản đã là Photography Expert. */
  EXPERT_ALREADY_GRANTED(HttpStatus.CONFLICT, null),
  /** UC10: hồ sơ Expert không còn chờ duyệt, kể cả khi hai Admin quyết định cùng lúc. */
  EXPERT_APPLICATION_ALREADY_DECIDED(HttpStatus.CONFLICT, null),
  /** UC11: Admin không được tự khoá chính tài khoản đang đăng nhập. */
  ACCOUNT_SELF_LOCK_NOT_ALLOWED(HttpStatus.CONFLICT, null),
  /** UC11, BR-36: chủ lab đang có đơn mở; yêu cầu xác nhận trước khi khoá tài khoản. */
  ACCOUNT_LOCK_CONFIRMATION_REQUIRED(HttpStatus.CONFLICT, null),
  /** UC11: không thể thu hồi quyền Moderator của tài khoản không phải Moderator. */
  ACCOUNT_ROLE_CHANGE_NOT_ALLOWED(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC11: trạng thái tài khoản không hợp lệ cho thao tác khoá / mở khoá / cấp lại mật khẩu. */
  ACCOUNT_STATUS_INVALID(HttpStatus.CONFLICT, null),
  /** UC08: hồ sơ đăng ký Film Lab phải có ít nhất 1 tài liệu loại BUSINESS_LICENSE. */
  LAB_APPLICATION_LICENSE_REQUIRED(HttpStatus.BAD_REQUEST, null),
  /** Wave OTP-1 (AUD-03): tài khoản bắt buộc đổi mật khẩu tạm trước khi gọi API nghiệp vụ. */
  ACCOUNT_MUST_CHANGE_PASSWORD(HttpStatus.FORBIDDEN, null),
  /** Wave OTP-1 (AUD-05): tài khoản đã bị vô hiệu hoá (INACTIVE). */
  ACCOUNT_INACTIVE(HttpStatus.FORBIDDEN, null),
  /** Wave OTP-1: vượt quá giới hạn tần suất yêu cầu. */
  RATE_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, null),

  // --- lab ---
  LAB_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  LAB_ACCESS_DENIED(HttpStatus.FORBIDDEN, null),
  /** UC12: tối đa 20 ảnh mẫu mỗi lab. */
  LAB_IMAGE_LIMIT_REACHED(HttpStatus.UNPROCESSABLE_CONTENT, "MSG08"),
  /** Ảnh không tồn tại hoặc thuộc lab khác (không lộ id ảnh của lab khác). */
  LAB_IMAGE_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** BR-57: chưa có máy PROCESSOR và máy SCANNER đang ACTIVE thì không được bật nhận đơn. */
  LAB_MACHINES_NOT_READY(HttpStatus.UNPROCESSABLE_CONTENT, "MSG32"),
  /** Gói không tồn tại hoặc thuộc lab khác (không lộ id gói của lab khác). */
  LAB_PACKAGE_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UC13: tên gói trùng một gói khác của cùng lab (không phân biệt hoa thường). */
  LAB_PACKAGE_NAME_DUPLICATE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** BR-16: Service Type / Film Process / Film Format không tồn tại hoặc không còn ACTIVE. */
  LAB_PACKAGE_MASTERDATA_INACTIVE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC13: mức scan bị bỏ khi sửa gói đang được {@code film_rolls} tham chiếu; nên ngừng bán gói. */
  LAB_SCAN_OPTION_IN_USE(HttpStatus.CONFLICT, null),
  /** UC13, BR-63: khổ in trong bảng giá in không tồn tại hoặc không còn ACTIVE (BR-16). */
  LAB_PRINT_SIZE_NOT_ACTIVE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC13, BR-63: một khổ in trong bảng giá thiếu bậc giá cho số lượng từ 1 tấm. */
  LAB_PRINT_PRICE_BASE_TIER_MISSING(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC14, BR-44: tài khoản không có đơn nào với lab (không lộ khách của lab khác). */
  LAB_CUSTOMER_NOT_FOUND(HttpStatus.NOT_FOUND, null),

  // --- machine (UC68, BR-57, BR-58) ---
  /** Máy không tồn tại hoặc thuộc lab khác (không lộ id máy của lab khác). */
  MACHINE_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UC68: mã máy trùng một máy khác trong cùng lab (không phân biệt hoa thường). */
  MACHINE_CODE_DUPLICATE(HttpStatus.CONFLICT, null),
  /** BR-16: Film Process hoặc Film Format của máy không tồn tại hoặc không còn ACTIVE. */
  MACHINE_MASTERDATA_INACTIVE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC70: không tìm thấy sự cố của máy. */
  MACHINE_INCIDENT_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UC70: sự cố của máy đã được giải quyết trước đó. */
  MACHINE_INCIDENT_ALREADY_RESOLVED(HttpStatus.CONFLICT, null),
  /**
   * UH-53: lượt đổi lịch đã được hệ thống tự chấp nhận (WAIT) và lab đã bắt đầu tráng, khách không
   * còn đổi sang Huỷ được; hướng khách mở khiếu nại.
   */
  SCHEDULE_CHANGE_RESPONSE_CLOSED(HttpStatus.CONFLICT, null),

  // --- order ---
  /** UC20, BR-34, BR-57: lab chưa bật nhận đơn hoặc chưa đủ điều kiện nhận đơn. */
  ORDER_LAB_NOT_ACCEPTING(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC20: gói không thuộc lab, không ON_SALE, hoặc master data của gói đã ngừng dùng (BR-16). */
  ORDER_PACKAGE_NOT_ORDERABLE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC20: khổ phim của cuộn khác khổ phim của gói. */
  ORDER_FILM_FORMAT_MISMATCH(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC20: mức scan không thuộc gói đã chọn. */
  ORDER_SCAN_OPTION_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC20: gói không nhận push/pull mà cuộn có số stop khác 0. */
  ORDER_PUSH_PULL_NOT_AVAILABLE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC20: dòng phim không có trong danh mục hoặc đã ngừng dùng (BR-16). */
  ORDER_FILM_STOCK_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** Phương án chưa hỗ trợ ở giai đoạn này: Express, Parcel Shipping, COD. */
  ORDER_OPTION_NOT_SUPPORTED(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** Đơn không tồn tại hoặc thuộc lab khác (không lộ đơn của lab khác). */
  ORDER_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UC22: thao tác không hợp lệ với trạng thái hiện tại của đơn, hoặc đơn vừa bị người khác đổi. */
  ORDER_STATUS_CONFLICT(HttpStatus.CONFLICT, null),
  /** UC69, UH-51: lab không đủ máy / công suất phù hợp để xử lý đơn. */
  ORDER_SCHEDULE_INFEASIBLE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** BR-60: ngày hẹn trả lab chọn sớm hơn ngày đề xuất; lab chỉ được dời muộn hơn. */
  ORDER_PROMISED_DATE_TOO_EARLY(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** BR-07, UC24: công đoạn ghi không phải công đoạn kế tiếp (nhảy cóc, lùi, lặp, hoặc đã tới QC). */
  ORDER_STAGE_OUT_OF_ORDER(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /**
   * TC014, TC019, UC20, UC24: lab chưa khai báo máy tương thích hoặc không có máy tráng/scan đang
   * hoạt động cho đơn hàng / công đoạn yêu cầu.
   */
  ORDER_MACHINE_UNAVAILABLE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC26: cuộn không thuộc đơn, hoặc không ở trạng thái RECEIVED (không lộ cuộn của đơn khác). */
  ORDER_ROLL_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UC20, BR-63: khổ in không còn ACTIVE hoặc Film Lab không có giá in cho khổ đó. */
  ORDER_PRINT_SIZE_NOT_OFFERED(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC20 (N-05): cuộn cross-process (dòng phim khác quy trình của gói) chưa được khách xác nhận. */
  ORDER_CROSS_PROCESS_UNCONFIRMED(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC20 (N-05): quy trình của gói làm hỏng phim hoặc hoá chất của lab; xác nhận cũng không gỡ. */
  ORDER_FILM_PROCESS_INCOMPATIBLE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** BR-61, BR-63: lab không nhận hạng Express ({@code express_surcharge_percent = 0}). */
  ORDER_EXPRESS_NOT_OFFERED(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** BR-61, UH-54: lab hết suất Express trong khoảng ngày cam kết. */
  ORDER_EXPRESS_FULL(HttpStatus.CONFLICT, null),
  /** UC31, BR-24: đơn PAY_AT_LAB chưa được Photographer xác nhận thu tiền nên chưa thể đóng. */
  ORDER_PAY_AT_LAB_NOT_CONFIRMED(HttpStatus.CONFLICT, null),

  // --- archive ---
  /** UC26: link file gốc không truy cập được (không trả 2xx, quá thời gian, host nội bộ). */
  ARCHIVE_LINK_UNREACHABLE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC26: giao scan khi còn cuộn RECEIVED thiếu ảnh xem trước hoặc thiếu link file gốc đã kiểm. */
  ARCHIVE_DELIVERY_INCOMPLETE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC26: ảnh xem trước không đọc được như JPEG hoặc cạnh dài vượt 2048 px. */
  ARCHIVE_PREVIEW_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC26: vượt 100 ảnh xem trước hiện hành của một cuộn ({@code ck_scan_files_frame}). */
  ARCHIVE_PREVIEW_LIMIT_REACHED(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC28: cuộn không có trong archive của người xem (không tồn tại, của người khác, chưa giao). */
  ARCHIVE_ROLL_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UC74, BR-66: khung thuộc đơn chưa {@code DELIVERED} / {@code CLOSED}. */
  SCAN_CONSENT_NOT_ALLOWED(HttpStatus.CONFLICT, null),
  /**
   * UC75, BR-65: có đơn chưa tới hạn, đã xác nhận, có khiếu nại đang mở hoặc không thuộc lab;
   * property {@code orders} liệt kê từng đơn và lý do.
   */
  SCAN_DELETION_NOT_CONFIRMABLE(HttpStatus.CONFLICT, null),

  // --- payment ---
  PAYMENT_GATEWAY_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, null),
  PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  PAYMENT_INVALID_STATE(HttpStatus.CONFLICT, null),
  PAYMENT_ACCESS_DENIED(HttpStatus.FORBIDDEN, null),
  PAYOUT_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  PAYOUT_INVALID_STATE(HttpStatus.CONFLICT, null),
  PAYOUT_RECEIPT_REQUIRED(HttpStatus.BAD_REQUEST, null),
  PAYOUT_ACCOUNT_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  PAYOUT_ACCOUNT_REQUIRED(HttpStatus.UNPROCESSABLE_CONTENT, null),
  PAYMENT_RECEIPT_REQUIRED(HttpStatus.BAD_REQUEST, null),
  COMMISSION_RATE_RULE_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  COMMISSION_RATE_RULE_ALREADY_EXISTS(HttpStatus.CONFLICT, null),
  COMMISSION_RATE_RULE_INVALID_TARGET(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC31: số tiền thu tại lab không khớp tổng tiền cần thu của đơn hàng. */
  PAY_AT_LAB_AMOUNT_MISMATCH(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC31: đơn hàng đã được ghi nhận thu tiền tại lab trước đó (hoặc đã vượt giới hạn ghi lại). */
  PAY_AT_LAB_ALREADY_RECORDED(HttpStatus.CONFLICT, null),
  /** UC31: đơn hàng không dùng PAY_AT_LAB hoặc chưa ở trạng thái cho phép ghi nhận thu tiền. */
  PAY_AT_LAB_NOT_ALLOWED(HttpStatus.CONFLICT, null),

  // --- marketplace (consignment WF-05) ---
  CONSIGNMENT_NOT_ACCEPTING(HttpStatus.UNPROCESSABLE_CONTENT, null),
  CONSIGNMENT_SLOT_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, null),
  CONSIGNMENT_SLOT_FULL(HttpStatus.CONFLICT, null),
  CONSIGNMENT_BOOKING_LIMIT_EXCEEDED(HttpStatus.UNPROCESSABLE_CONTENT, null),
  CONSIGNMENT_BOOKING_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  CONSIGNMENT_ITEM_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  CONSIGNMENT_STATUS_CONFLICT(HttpStatus.CONFLICT, null),
  CONSIGNMENT_CHECK_CODE_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, null),
  CONSIGNMENT_OFFER_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  CONSIGNMENT_LISTING_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  CONSIGNMENT_LISTING_UNAVAILABLE(HttpStatus.CONFLICT, null),
  CONSIGNMENT_SELF_PURCHASE_FORBIDDEN(HttpStatus.UNPROCESSABLE_CONTENT, null),
  CONSIGNMENT_SALE_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  CONSIGNMENT_OFFER_EXPIRED(HttpStatus.CONFLICT, null),
  CONSIGNMENT_OFFER_MAX_ROUNDS_EXCEEDED(HttpStatus.CONFLICT, "MSG35"),
  /** UC48: tin ký gửi đang bị khoá giữ chỗ (LOCKED) hoặc đã bán (SOLD), không thể chỉnh sửa. */
  LISTING_LOCKED(HttpStatus.CONFLICT, null),
  /** UC48: xung đột phiên bản (Optimistic Locking) khi cập nhật tin ký gửi. */
  LISTING_VERSION_CONFLICT(HttpStatus.CONFLICT, null),
  /** UC66: đã quá thời hạn 7 ngày kể từ lúc bàn giao để yêu cầu trả hàng ký gửi. */
  CONSIGNMENT_RETURN_WINDOW_EXPIRED(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** Reference Price Engine: không tìm thấy snapshot giá tham khảo. */
  REFERENCE_PRICE_SNAPSHOT_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** Reference Price Engine: thiết bị chưa có biên bản kiểm định ACCEPTED để định giá (BR-51). */
  CONDITION_REPORT_REQUIRED_FOR_VALUATION(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** Reference Price Engine: không tìm thấy bản ghi quan sát giá thị trường. */
  MARKET_OBSERVATION_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** Reference Price Engine: không tìm thấy bản ghi rà soát ngoại lệ giá cho Admin. */
  PRICE_EXCEPTION_REVIEW_NOT_FOUND(HttpStatus.NOT_FOUND, null),

  // --- community (UC37, UC38, UC39, UC43, UC44) ---
  /** Đơn chưa có đánh giá, hoặc đánh giá không thuộc người gọi (không lộ là có tồn tại). */
  REVIEW_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UC37, BR-33: đơn chưa CLOSED hoặc đã huỷ. */
  REVIEW_ORDER_NOT_ELIGIBLE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC37, BR-33: mỗi đơn chỉ có một đánh giá. */
  REVIEW_ALREADY_EXISTS(HttpStatus.CONFLICT, null),
  /** UC37: quá {@code LAB_REVIEW_EDIT_DAYS} ngày kể từ lúc tạo đánh giá. */
  REVIEW_EDIT_WINDOW_EXPIRED(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC37, UC38: sửa hoặc trả lời đánh giá đang bị ẩn / gỡ. */
  REVIEW_NOT_VISIBLE(HttpStatus.CONFLICT, null),
  /** UC39: bài không có ảnh hoặc quá 10 ảnh. */
  FEED_IMAGE_COUNT_INVALID(HttpStatus.BAD_REQUEST, null),
  /** UC39: gửi cả {@code filmStockId} và {@code filmStockNameText}. */
  FEED_FILM_STOCK_CONFLICT(HttpStatus.BAD_REQUEST, null),
  /** UC39: thích, bình luận hoặc sửa bài đã bị ẩn / gỡ. */
  FEED_POST_NOT_VISIBLE(HttpStatus.CONFLICT, null),
  /** UC39: sửa bình luận đã bị ẩn / gỡ. */
  FEED_COMMENT_NOT_VISIBLE(HttpStatus.CONFLICT, null),
  /** UC43: đề xuất bài không PUBLISHED, hoặc bài đang chờ duyệt / đã ở trong Knowledge Base. */
  ARTICLE_KB_SUBMISSION_INVALID(HttpStatus.CONFLICT, null),
  /**
   * UC44: duyệt / từ chối bài không chờ duyệt hoặc đã bị tác giả sửa (khác {@code version}), hoặc
   * rút bài không ở trong Knowledge Base.
   */
  ARTICLE_KB_REVIEW_INVALID(HttpStatus.CONFLICT, null),
  /** UC41: thread không tồn tại, không hiển thị, hoặc không phải của người gọi (sửa, gỡ). */
  FORUM_THREAD_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UC41: câu trả lời không tồn tại, không hiển thị, hoặc không phải của người gọi. */
  FORUM_ANSWER_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UC41: tác giả sửa thread hoặc câu trả lời của mình đang bị Moderator ẩn. */
  FORUM_CONTENT_NOT_VISIBLE(HttpStatus.CONFLICT, null),
  /** UC41: trả lời hoặc sửa khi thread đã bị khoá. */
  FORUM_THREAD_LOCKED(HttpStatus.CONFLICT, null),
  /** UC41: khoá thread đã khoá, hoặc mở khoá thread chưa khoá. */
  FORUM_THREAD_LOCK_INVALID(HttpStatus.CONFLICT, null),
  /** UC41: câu chọn là hay nhất không thuộc thread, không hiển thị, hoặc của chính tác giả. */
  FORUM_ANSWER_NOT_ACCEPTABLE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** LI-01: tài khoản không có trang cá nhân công khai; không nói lý do. */
  PUBLIC_PROFILE_NOT_FOUND(HttpStatus.NOT_FOUND, null),

  // --- moderation (UC49, UC50) ---
  /** UC49, UC50: loại nội dung chưa hỗ trợ báo cáo / kiểm duyệt (forum, tin ký gửi). */
  REPORT_TARGET_NOT_SUPPORTED(HttpStatus.BAD_REQUEST, null),
  /** UC49: báo cáo nội dung của chính mình. */
  REPORT_OWN_CONTENT(HttpStatus.BAD_REQUEST, null),
  /** UC49: mỗi người báo cáo một nội dung một lần, kể cả khi báo cáo cũ đã xử lý. */
  REPORT_ALREADY_SUBMITTED(HttpStatus.CONFLICT, null),
  /** UH-29: vượt {@code CONTENT_REPORT_DAILY_LIMIT} trong ngày (giờ Việt Nam). */
  REPORT_DAILY_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, null),
  /** UC50: nội dung không còn báo cáo OPEN, thường do Moderator khác đã xử lý. */
  MODERATION_NO_OPEN_REPORT(HttpStatus.CONFLICT, null),
  /** UC50: {@code contentRevision} không khớp, nội dung đã đổi sau khi Moderator mở xem. */
  MODERATION_CONTENT_CHANGED(HttpStatus.CONFLICT, null),
  /** UC50: quyết định không hợp với trạng thái hiện tại của nội dung. */
  MODERATION_DECISION_INVALID(HttpStatus.CONFLICT, null),
  /** UC50: hình phạt đi kèm KEEP, hoặc khoá tài khoản ngoài thẩm quyền của Moderator. */
  MODERATION_SANCTION_NOT_ALLOWED(HttpStatus.BAD_REQUEST, null),
  /** UH-31: action không đủ điều kiện hoàn tác. */
  MODERATION_RESTORE_INVALID(HttpStatus.CONFLICT, null),
  /** UC51, UC52: khiếu nại không tồn tại hoặc người gọi không thuộc hai bên liên quan. */
  COMPLAINT_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UC51: đơn hàng đã quá thời hạn khiếu nại kể từ ngày đóng đơn. */
  COMPLAINT_WINDOW_EXPIRED(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC52: trạng thái khiếu nại không hợp lệ cho thao tác yêu cầu. */
  COMPLAINT_STATUS_INVALID(HttpStatus.CONFLICT, null),
  /** UC52: số tiền hoàn vượt quá số tiền thực thu ròng của đơn hàng. */
  COMPLAINT_REFUND_EXCEEDS_PAID(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** UC51: file bằng chứng khiếu nại vượt giới hạn số lượng, dung lượng hoặc định dạng. */
  COMPLAINT_EVIDENCE_INVALID(HttpStatus.BAD_REQUEST, null),

  // --- delivery / geocoding (client/maps, client/delivery) ---
  /** DEL-GEO-01: API key Google Maps chưa được cấu hình. */
  GEOCODING_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, null),
  /** DEL-GEO-01: Không tìm thấy kết quả tọa độ hoặc địa chỉ tương ứng. */
  GEOCODING_NO_RESULT(HttpStatus.NOT_FOUND, null),
  /** DEL-GEO-01: Lỗi khi kết nối hoặc gọi API bên ngoài (Google Maps Geocoding). */
  GEOCODING_API_ERROR(HttpStatus.BAD_GATEWAY, null),
  /** Chưa bật Delivery Partner nào (ví dụ {@code GHN_ENABLED=false} trên CI / máy dev). */
  DELIVERY_PROVIDER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, null),
  /** UC21, UC27: vận đơn không tồn tại hoặc không thuộc quyền xem của người gọi. */
  SHIPMENT_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UC21, BR-41: trạng thái hoặc chế độ vận đơn không hợp lệ cho thao tác yêu cầu. */
  SHIPMENT_STATUS_INVALID(HttpStatus.CONFLICT, null),
  /** UC21: webhook đối tác giao nhận không hợp lệ hoặc thiếu secret xác thực. */
  DELIVERY_WEBHOOK_UNAUTHORIZED(HttpStatus.UNAUTHORIZED, null),

  // --- notification / email (client/notification) ---
  NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** UH-37: Lỗi gửi email qua SMTP hoặc dịch vụ mail không khả dụng. */
  EMAIL_SEND_FAILED(HttpStatus.SERVICE_UNAVAILABLE, null),

  // --- storage (client/storage) ---
  STORAGE_FILE_TYPE_NOT_ALLOWED(HttpStatus.BAD_REQUEST, null),
  STORAGE_FILE_TOO_LARGE(HttpStatus.CONTENT_TOO_LARGE, null),
  /** Sai chữ ký và hết hạn dùng chung một mã, không tiết lộ lý do. */
  STORAGE_LINK_INVALID(HttpStatus.FORBIDDEN, null),
  /** UH-39: storage lỗi thì báo rõ, phần khác vẫn chạy. */
  STORAGE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, null),

  // --- masterdata (MD-02, UC54) ---
  /** Mã code đã tồn tại trong bảng danh mục (BR-16). */
  MASTERDATA_CODE_DUPLICATE(HttpStatus.CONFLICT, null),
  /** Danh mục đang được tham chiếu, không thể xóa cứng; phải chuyển sang DISCONTINUED (BR-16). */
  MASTERDATA_IN_USE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** Tham số hệ thống không tồn tại (UC54). */
  SYSTEM_PARAMETER_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** Giá trị tham số hệ thống không hợp lệ hoặc vi phạm ràng buộc miền giá trị / thứ tự (BR-38). */
  SYSTEM_PARAMETER_INVALID_VALUE(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /** Xung đột phiên bản cập nhật tham số hệ thống do có người khác cập nhật trước (Optimistic Locking). */
  SYSTEM_PARAMETER_CONFLICT(HttpStatus.CONFLICT, null),
  /**
   * Tham số không sửa được qua màn hình tham số (ví dụ {@code EMBEDDING_MODEL}: đổi model phải
   * re-embed Knowledge Base theo quy trình ở header cụm 5).
   */
  SYSTEM_PARAMETER_READ_ONLY(HttpStatus.UNPROCESSABLE_CONTENT, null),

  // --- ai ---
  /** LLM API chưa cấu hình hoặc lỗi, với thao tác không có câu trả lời dự phòng (reindex, UC40). */
  AI_PROVIDER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, null),
  /** UC19: session chatbot không tồn tại hoặc của người khác (không lộ session của người khác). */
  AI_CHAT_SESSION_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /**
   * B1-12, UC19: tài khoản đã dùng hết hạn mức câu hỏi chatbot trong ngày (giờ Việt Nam), tham số
   * {@code CHATBOT_DAILY_QUESTION_QUOTA}.
   */
  AI_CHATBOT_QUOTA_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "MSG27"),
  /**
   * UC77, BR-71: mô tả màu mong muốn không nói về màu sắc / cảm giác ảnh (LLM trả {@code relevant =
   * false}); Photographer cần viết lại.
   */
  AI_PROFILE_NOT_RELEVANT(HttpStatus.UNPROCESSABLE_CONTENT, null),
  /**
   * UC76, BR-70: dòng phim chưa có hồ sơ giả lập ACTIVE (hoặc hồ sơ hỏng, dòng phim ngừng bán), hoặc
   * push/pull nằm ngoài −1 … +2 stop.
   */
  AI_SIMULATION_NOT_AVAILABLE(HttpStatus.UNPROCESSABLE_CONTENT, "MSG41"),
  /** UC76: ảnh giả lập không tồn tại, đã bị job dọn xoá, hoặc của người khác. */
  AI_SIMULATION_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** BR-70: ảnh giả lập đã quá 24 giờ; Photographer tạo lại. */
  AI_SIMULATION_EXPIRED(HttpStatus.GONE, null),
  /**
   * UC78, BR-72: ảnh gửi lên đã là dương bản (ảnh thường, ảnh in, slide E-6), không phải âm bản C-41
   * hay đen trắng.
   */
  AI_NOT_A_NEGATIVE(HttpStatus.UNPROCESSABLE_CONTENT, "MSG43"),
  /** UC78: bản chuyển âm bản không tồn tại, đã bị job dọn xoá, hoặc của người khác. */
  AI_NEGATIVE_CONVERSION_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /** BR-72, BR-70: bản chuyển chưa lưu đã quá 24 giờ (hoặc lưu lại sau 24 giờ); chuyển lại. */
  AI_NEGATIVE_CONVERSION_EXPIRED(HttpStatus.GONE, null),
  /** UC57: chấm chất lượng scan đang tắt ({@code SCAN_QUALITY_ENABLED = 0}). */
  SCAN_QUALITY_DISABLED(HttpStatus.CONFLICT, null),
  /** UC40, BR-04: phân tích ảnh không tồn tại hoặc ảnh không nằm trong archive của mình. */
  AI_IMAGE_ANALYSIS_NOT_FOUND(HttpStatus.NOT_FOUND, null),
  /**
   * UC40, BR-67: chỉ xác nhận / sửa được gợi ý khi phân tích đã {@code COMPLETED}; chỉ tìm được ảnh
   * tương tự khi ảnh nguồn đã có embedding.
   */
  AI_IMAGE_ANALYSIS_NOT_READY(HttpStatus.CONFLICT, null),
  /**
   * UC40: tài khoản đã yêu cầu phân tích quá số ảnh cho phép trong ngày (giờ Việt Nam), cấu hình
   * {@code filmlink.ai.image-analysis.daily-image-quota}.
   */
  AI_IMAGE_ANALYSIS_QUOTA_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, null);

  private final HttpStatus httpStatus;
  private final String messageCode;

  ErrorCode(HttpStatus httpStatus, String messageCode) {
    this.httpStatus = httpStatus;
    this.messageCode = messageCode;
  }
}
