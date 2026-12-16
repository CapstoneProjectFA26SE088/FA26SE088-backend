package com.fa26se088.filmlink.repository.moderation;

import com.fa26se088.filmlink.entity.community.enums.ModeratableContentType;
import com.fa26se088.filmlink.entity.moderation.ModerationAction;
import com.fa26se088.filmlink.entity.moderation.enums.AuthorSanction;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Chỉ ghi thêm và đọc. Kế thừa {@link Repository} thay vì {@code JpaRepository} để không có sẵn các
 * method xoá.
 */
public interface ModerationActionRepository extends Repository<ModerationAction, Long> {

  ModerationAction save(ModerationAction action);

  Optional<ModerationAction> findById(Long id);

  /** Lịch sử xử lý một nội dung, cũ nhất trước. */
  @Query(
      """
      select a from ModerationAction a
      where a.targetType = :targetType and a.targetId = :targetId
      order by a.createdAt, a.id
      """)
  List<ModerationAction> findHistory(
      @Param("targetType") ModeratableContentType targetType, @Param("targetId") Long targetId);

  /** UH-30: hình phạt của tác giả từ {@code since}, bỏ những quyết định đã bị hoàn tác. */
  @Query(
      """
      select a.authorSanction from ModerationAction a
      where a.contentAuthorAccountId = :authorId
        and a.authorSanction <> AuthorSanction.NONE
        and a.createdAt >= :since
        and not exists (select 1 from ModerationAction r where r.revertsActionId = a.id)
      """)
  List<AuthorSanction> findSanctionsInForce(
      @Param("authorId") Long authorId, @Param("since") Instant since);
}
