package com.fa26se088.filmlink.repository.ai;

import com.fa26se088.filmlink.entity.ai.AiInteraction;
import com.fa26se088.filmlink.entity.ai.enums.AiFeature;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AiInteractionRepository extends JpaRepository<AiInteraction, Long> {

  /**
   * B1-12, UC19: số lần dùng một tính năng AI của tài khoản từ thời điểm {@code from} (đầu ngày theo
   * giờ Việt Nam). Mỗi câu hỏi chatbot ghi đúng một dòng {@code ai_interactions}.
   */
  long countByUserAccountIdAndFeatureAndCreatedAtGreaterThanEqual(
      Long userAccountId, AiFeature feature, Instant from);

  /**
   * UC40: tổng số ảnh tài khoản đã yêu cầu phân tích từ thời điểm {@code from}. Mỗi lần yêu cầu ghi
   * một dòng {@code ai_interactions} có {@code request_payload.requestedImages}; dòng của tác vụ nền
   * có {@code user_account_id = null} nên không bị đếm.
   */
  @Query(
      value =
          "SELECT coalesce(sum(CAST(request_payload ->> 'requestedImages' AS bigint)), 0)"
              + " FROM ai_interactions"
              + " WHERE user_account_id = :accountId AND feature = 'IMAGE_ANALYSIS'"
              + " AND created_at >= :from",
      nativeQuery = true)
  long sumRequestedImages(@Param("accountId") Long accountId, @Param("from") Instant from);
}
