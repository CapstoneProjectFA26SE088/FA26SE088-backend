package com.fa26se088.filmlink.service.moderation.impl;

import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.ContentReport;
import com.fa26se088.filmlink.entity.moderation.ModerationAction;
import com.fa26se088.filmlink.entity.moderation.enums.ModerationDecision;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.service.notification.event.NotificationEvent;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * UC50: thông báo {@code MODERATION}. Tác giả không được biết ai báo cáo; người báo cáo không được
 * biết hình phạt của tác giả.
 *
 * <p>Thông báo trong app cắt ở 500 ký tự, nên hình phạt luôn đứng trước lý do.
 */
@Component
@RequiredArgsConstructor
class ModerationNotifier {

  private static final DateTimeFormatter VIETNAM_TIME =
      DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy").withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

  private final ApplicationEventPublisher eventPublisher;

  void notifyDecision(
      ModerationAction action, Instant suspensionEndsAt, List<ContentReport> reports) {
    boolean kept = action.getDecision() == ModerationDecision.KEEP;
    String content = nameOf(action.getTargetType());
    if (kept) {
      send(
          action.getContentAuthorAccountId(),
          "Nội dung của bạn được giữ nguyên",
          "Kiểm duyệt viên đã xem xét " + content + " của bạn và giữ nguyên nội dung này.");
    } else {
      String result = action.getDecision() == ModerationDecision.HIDE ? "bị ẩn" : "bị gỡ";
      send(
          action.getContentAuthorAccountId(),
          "Nội dung của bạn đã " + result,
          "Một "
              + content
              + " của bạn đã "
              + result
              + " do vi phạm quy định nội dung."
              + sanctionText(action, suspensionEndsAt)
              + " Lý do: "
              + action.getReason());
    }
    String outcome =
        kept ? "Kiểm duyệt viên không phát hiện vi phạm." : "Nội dung vi phạm đã được xử lý.";
    for (ContentReport report : reports) {
      send(
          report.getReporterAccountId(),
          "Báo cáo của bạn đã được xử lý",
          "Báo cáo của bạn về một " + content + " đã được xem xét. " + outcome);
    }
  }

  /** {@code status} là trạng thái sau hoàn tác: hiện lại, hoặc vẫn ẩn do quyết định ẩn trước đó. */
  void notifyRestored(ModerationAction action, ContentStatus status, boolean suspensionLifted) {
    boolean visible = status == ContentStatus.VISIBLE;
    send(
        action.getContentAuthorAccountId(),
        visible ? "Nội dung của bạn đã được khôi phục" : "Quyết định gỡ nội dung đã được hoàn tác",
        "Một quyết định kiểm duyệt trước đó đã được hoàn tác, "
            + nameOf(action.getTargetType())
            + (visible
                ? " của bạn hiển thị trở lại."
                : " của bạn không còn bị gỡ nhưng vẫn đang bị ẩn theo quyết định ẩn trước đó.")
            + (suspensionLifted ? " Tài khoản của bạn không còn bị khoá bởi quyết định đó." : "")
            + " Lý do: "
            + action.getReason());
  }

  private static String sanctionText(ModerationAction action, Instant suspensionEndsAt) {
    return switch (action.getAuthorSanction()) {
      case NONE -> "";
      case WARNING -> " Bạn nhận một cảnh báo; tái phạm có thể bị khoá tài khoản.";
      case LOCK_7_DAYS, LOCK_30_DAYS ->
          " Tài khoản của bạn bị khoá tới " + VIETNAM_TIME.format(suspensionEndsAt) + ".";
    };
  }

  private static String nameOf(ModeratableContentType targetType) {
    return switch (targetType) {
      case PHOTO_FEED_POST -> "bài đăng";
      case PHOTO_FEED_COMMENT -> "bình luận";
      case LAB_REVIEW -> "đánh giá";
      case FORUM_THREAD -> "chủ đề";
      case FORUM_ANSWER -> "câu trả lời";
      case CONSIGNMENT_LISTING -> "tin ký gửi";
    };
  }

  private void send(Long accountId, String title, String body) {
    eventPublisher.publishEvent(
        new NotificationEvent(accountId, NotificationType.MODERATION, title, body, null));
  }
}
