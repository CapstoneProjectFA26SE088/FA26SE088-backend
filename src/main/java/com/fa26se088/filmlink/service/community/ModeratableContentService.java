package com.fa26se088.filmlink.service.community;

import com.fa26se088.filmlink.dto.community.response.ModerationContextResponse;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.community.enums.ContentStatus;
import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import java.net.URI;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Cổng nội dung kiểm duyệt được cho domain moderation (UC49, UC50). Mỗi loại nội dung là một bean;
 * thêm loại mới là thêm một bean, không sửa luồng chung của moderation.
 */
public interface ModeratableContentService {

  ModeratableContentType targetType();

  /** Nội dung ở mọi trạng thái, kể cả HIDDEN và REMOVED; id không tồn tại thì không có. */
  List<ContentSnapshot> findAll(Collection<Long> ids);

  /**
   * Khoá dòng nội dung ({@code SELECT ... FOR UPDATE}) tới hết transaction rồi đọc. Phải gọi trong
   * transaction đang mở.
   */
  Optional<ContentSnapshot> lock(Long id);

  /**
   * Đổi trạng thái nội dung đã khoá bằng {@link #lock}.
   *
   * @throws IllegalStateException khi trạng thái hiện tại khác {@code expected}
   */
  void changeStatus(Long id, ContentStatus expected, ContentStatus next);

  /**
   * Nội dung tại một thời điểm.
   *
   * @param text null khi bài feed không có caption
   * @param revision chuỗi opaque, đổi mỗi khi nội dung hoặc trạng thái đổi
   */
  record ContentSnapshot(
      ModeratableContentType targetType,
      Long targetId,
      ContentStatus status,
      Long authorAccountId,
      String authorName,
      UserAccountRole authorRole,
      String text,
      List<URI> imageUrls,
      ModerationContextResponse context,
      Instant createdAt,
      Instant updatedAt,
      String revision) {}
}
