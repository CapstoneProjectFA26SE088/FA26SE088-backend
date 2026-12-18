package com.fa26se088.filmlink.controller.archive;

import com.fa26se088.filmlink.dto.archive.response.LabSampleResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.service.archive.ScanUsageConsentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * UC05, UC74: ảnh mẫu trên trang lab, không cần đăng nhập ({@code permitAll} trong {@code
 * SecurityConfig}). Ở domain archive vì dữ liệu là consent và Scan File; lab ở tầng dưới archive.
 */
@RestController
@RequestMapping("/api/v1/public/film-labs/{labId}/samples")
@RequiredArgsConstructor
@Tag(name = "Public Film Lab Samples", description = "Ảnh mẫu của lab (UC05, UC74)")
public class PublicLabSampleController {

  private final ScanUsageConsentService scanUsageConsentService;

  @GetMapping
  @Operation(
      summary = "Ảnh mẫu của lab, consent mới nhất trước",
      description =
          "BR-66, BR-69. Chỉ khung có consent đang hiệu lực của Photographer không bị khoá."
              + " previewUrl là ảnh xem trước có watermark, link ký 15 phút. Lab không tồn tại →"
              + " 404 LAB_NOT_FOUND. Phân trang 20 dòng mặc định, tối đa 100.")
  public PageResponse<LabSampleResponse> getSamples(
      @PathVariable Long labId, @ParameterObject Pageable pageable) {
    return scanUsageConsentService.getLabSamples(labId, pageable);
  }
}
