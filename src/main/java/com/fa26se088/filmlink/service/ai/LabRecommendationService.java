package com.fa26se088.filmlink.service.ai;

import com.fa26se088.filmlink.dto.ai.request.LabRecommendationRequest;
import com.fa26se088.filmlink.dto.ai.response.LabRecommendationCriteriaResponse;
import com.fa26se088.filmlink.dto.ai.response.LabRecommendationResponse;

/** UC18 (F-07, B1-01): AI gợi ý Film Lab cho Photographer. */
public interface LabRecommendationService {

  /**
   * UC18, BR-11, BR-28, BR-34, BR-43, BR-67: tối đa {@code RECOMMENDATION_MAX_RESULTS} lab, điểm
   * rule-based tất định, mỗi lab một câu lý do (AI, hoặc rule-based khi LLM không khả dụng). Trả
   * trong ≤ 2 giây kể cả khi LLM treo (NFR-REL-04); không đổi dữ liệu nghiệp vụ.
   */
  LabRecommendationResponse recommend(Long accountId, LabRecommendationRequest request);

  /** UC18 (N-04): mô tả cách chấm điểm gợi ý, giống nhau cho mọi user; không I/O, không gọi AI. */
  LabRecommendationCriteriaResponse getCriteria();
}
