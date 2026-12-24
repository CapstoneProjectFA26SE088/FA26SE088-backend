package com.fa26se088.filmlink.repository.account;

import com.fa26se088.filmlink.entity.account.PasswordResetToken;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, Long> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT t FROM PasswordResetToken t WHERE t.tokenHash = :tokenHash")
  Optional<PasswordResetToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);

  @Modifying
  @Query(
      "UPDATE PasswordResetToken t SET t.invalidatedAt = :now "
          + "WHERE t.userAccount.id = :userAccountId "
          + "AND t.consumedAt IS NULL AND t.invalidatedAt IS NULL")
  int invalidateAllActiveByAccountId(
      @Param("userAccountId") Long userAccountId, @Param("now") Instant now);

  @Modifying
  @Query(
      "DELETE FROM PasswordResetToken t "
          + "WHERE t.createdAt < :cutoff "
          + "AND (t.expiresAt < :now OR t.consumedAt IS NOT NULL OR t.invalidatedAt IS NOT NULL)")
  int deleteOldInactive(@Param("cutoff") Instant cutoff, @Param("now") Instant now);
}
