package com.fa26se088.filmlink.controller.ai;

import com.fa26se088.filmlink.dto.ai.request.SuggestScanPrintProfileRequest;
import com.fa26se088.filmlink.dto.ai.response.ScanPrintProfileRangesResponse;
import com.fa26se088.filmlink.dto.ai.response.ScanPrintProfileResponse;
import com.fa26se088.filmlink.service.ai.ScanPrintProfileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * UC77 (F-26), BR-71: AI đề xuất profile scan + in. PHOTOGRAPHY_EXPERT kế thừa quyền PHOTOGRAPHER
 * (BR-05). Profile chỉ được lưu khi tạo đơn ({@code profile} trong {@code POST /api/v1/orders}).
 */
@RestController
@RequestMapping("/api/v1/ai/scan-print-profiles")
@RequiredArgsConstructor
@Tag(
    name = "AI - Scan & Print Profile",
    description = "AI đề xuất hồ sơ scan và in từ mô tả màu mong muốn (UC77, BR-71)")
public class ScanPrintProfileController {

  private final ScanPrintProfileService scanPrintProfileService;

  @PostMapping
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  @Operation(
      summary = "[Photographer] Xin profile scan + in từ mô tả màu mong muốn (UC77)",
      description =
          "description 1–300 ký tự (rỗng → 400 MSG02, quá 300 → 400 MSG08). Trả profile đã kẹp"
              + " vào khoảng (xem GET /ranges): temperature, tint, saturation, contrast,"
              + " brightness -100..100; density -2.0..2.0 bước 0.1; cyan, magenta, yellow"
              + " -50..50; paperSurface GLOSS | LUSTRE | MATTE. Mỗi giá trị có một câu giải thích"
              + " (explanations); clampedFields liệt kê trường AI trả ngoài khoảng đã bị kẹp."
              + " AI chỉ là gợi ý (BR-67), không đổi giá (BR-63)."
              + " LLM lỗi / quá 5 giây / chưa cấu hình: vẫn 200, source = LAB_DEFAULT (profile"
              + " mặc định của lab) hoặc NEUTRAL (mọi giá trị 0, giấy LUSTRE), fallbackMessage ="
              + " MSG42 kèm tên lab, explanations rỗng."
              + " Mô tả không nói về màu / look → 422 AI_PROFILE_NOT_RELEVANT."
              + " Lab không tồn tại → 404 LAB_NOT_FOUND. Không ghi DB.")
  public ScanPrintProfileResponse suggest(
      @Valid @RequestBody SuggestScanPrintProfileRequest request) {
    return scanPrintProfileService.suggest(request);
  }

  @GetMapping("/ranges")
  @PreAuthorize("hasAnyRole('PHOTOGRAPHER', 'FILM_LAB_OWNER')")
  @Operation(
      summary = "[Photographer, Film Lab Owner] Khoảng giá trị để dựng slider (BR-71)",
      description =
          "scan / print: trường → {min, max, step}; paperSurfaces và defaultPaperSurface (LUSTRE)."
              + " Film Lab Owner dùng cho màn profile mặc định của lab.")
  public ScanPrintProfileRangesResponse ranges() {
    return scanPrintProfileService.ranges();
  }
}
