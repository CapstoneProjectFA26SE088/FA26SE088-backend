package com.fa26se088.filmlink.repository.moderation;

import com.fa26se088.filmlink.entity.moderation.AccountSuspension;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountSuspensionRepository extends JpaRepository<AccountSuspension, Long> {

  Optional<AccountSuspension> findByModerationActionId(Long moderationActionId);

  List<AccountSuspension> findByModerationActionIdIn(Collection<Long> moderationActionIds);

  /** Lúc tài khoản hết bị khoá tạm; rỗng khi không có khoá nào còn hiệu lực. */
  @Query(
      """
      select max(s.endsAt) from AccountSuspension s
      where s.userAccountId = :accountId and s.liftedAt is null and s.endsAt > :now
      """)
  Optional<Instant> findActiveUntil(@Param("accountId") Long accountId, @Param("now") Instant now);
}
