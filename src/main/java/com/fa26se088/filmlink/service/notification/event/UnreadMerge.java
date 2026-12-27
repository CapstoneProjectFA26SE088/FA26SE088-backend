package com.fa26se088.filmlink.service.notification.event;

import java.util.Objects;

/**
 * Gộp thông báo cùng một việc: người nhận còn thông báo <b>chưa đọc</b> có cùng {@code targetType}
 * và {@code targetId} thì đổi nội dung dòng đó thành {@code body}, không thêm dòng mới.
 *
 * <p>Nơi phát sự kiện phải khoá đối tượng tới hết transaction, nếu không hai sự kiện cùng lúc có thể
 * cùng thêm dòng mới.
 *
 * @param targetType nhóm gộp, tối đa 30 ký tự ({@code notifications.target_type})
 * @param targetId ID đối tượng trong nhóm
 * @param body nội dung thay thế khi gộp
 */
public record UnreadMerge(String targetType, Long targetId, String body) {

  public UnreadMerge {
    Objects.requireNonNull(targetType, "targetType");
    Objects.requireNonNull(targetId, "targetId");
    Objects.requireNonNull(body, "body");
  }
}
