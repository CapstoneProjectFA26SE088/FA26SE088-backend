package com.fa26se088.filmlink.controller.ai;

import com.fa26se088.filmlink.dto.ai.request.LabRecommendationRequest;
import com.fa26se088.filmlink.dto.ai.response.LabRecommendationResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.ai.LabRecommendationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * UC18 (F-07, B1-01): AI gợi ý Film Lab. PHOTOGRAPHY_EXPERT kế thừa quyền PHOTOGRAPHER (BR-05).
 */
@RestController
@RequestMapping("/api/v1/ai/lab-recommendations")
@RequiredArgsConstructor
@Tag(name = "AI - Lab Recommendation", description = "AI gợi ý Film Lab phù hợp (UC18)")
public class LabRecommendationController {

  private final LabRecommendationService labRecommendationService;

  @GetMapping
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  @Operation(
      summary = "[Photographer] Gợi ý tối đa 10 Film Lab kèm điểm và một câu lý do (UC18)",
      description =
          "Tham số (tuỳ chọn): lat, lng (đi cùng nhau, không thì 400); radiusKm 1–50, mặc định"
              + " 10, chỉ dùng khi có toạ độ; filmFormatId, filmProcessId = bộ lọc đang áp dụng"
              + " (lọc cứng). Không gửi toạ độ: không lọc bán kính, bỏ yếu tố khoảng cách."
              + " Chỉ lab hiển thị công khai (BR-34: đã duyệt, đang nhận đơn, đủ máy, có gói"
              + " có giá). BR-11: lab nợ hoa hồng quá hạn / đang bị chế tài bị loại (vẫn tìm"
              + " thấy ở tìm kiếm thường)."
              + " Điểm 0..100 tất định: khớp hồ sơ 35, khoảng cách 25, Lab Review 15, đúng hạn"
              + " 15 (BR-43), lịch sử đơn 10; BR-28: không dùng mức hoa hồng; sponsored luôn"
              + " false (chưa có Subscription). Sắp điểm giảm dần, hoà thì gần hơn."
              + " fallback = true: AI không viết được lý do (quá 1,5 giây / lỗi / hết quota)"
              + " → câu lý do rule-based, messageCode = MSG29 (UH-08), thứ tự và điểm không đổi."
              + " cached = true: kết quả lấy từ cache 15 phút của user (không gọi AI)."
              + " radiusExpandedTo: không còn lab trong bán kính nên đã tự nới một bậc"
              + " (10 → 20 → 50), kèm notice; vẫn rỗng → items rỗng, 200."
              + " coldStart = true: user chưa có đơn, gợi ý theo bộ lọc, khoảng cách, rating."
              + " Luôn trả trong ≤ 2 giây (NFR-REL-04). Gợi ý không đổi dữ liệu (BR-67).")
  public LabRecommendationResponse recommend(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @ParameterObject @ModelAttribute LabRecommendationRequest request) {
    return labRecommendationService.recommend(account.id(), request);
  }
}
