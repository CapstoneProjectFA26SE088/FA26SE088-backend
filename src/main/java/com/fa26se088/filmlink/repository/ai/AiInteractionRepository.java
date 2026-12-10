package com.fa26se088.filmlink.repository.ai;

import com.fa26se088.filmlink.entity.ai.AiInteraction;
import com.fa26se088.filmlink.entity.ai.enums.AiFeature;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AiInteractionRepository extends JpaRepository<AiInteraction, Long> {

  /**
   * B1-12, UC19: số lần dùng một tính năng AI của tài khoản từ thời điểm {@code from} (đầu ngày theo
   * giờ Việt Nam). Mỗi câu hỏi chatbot ghi đúng một dòng {@code ai_interactions}.
   */
  long countByUserAccountIdAndFeatureAndCreatedAtGreaterThanEqual(
      Long userAccountId, AiFeature feature, Instant from);
}
