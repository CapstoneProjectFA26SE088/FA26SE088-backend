package com.fa26se088.filmlink.controller.ai;

import com.fa26se088.filmlink.dto.ai.request.ConfirmImageAnalysisRequest;
import com.fa26se088.filmlink.dto.ai.request.RequestImageAnalysisRequest;
import com.fa26se088.filmlink.dto.ai.response.ImageAnalysisResponse;
import com.fa26se088.filmlink.dto.ai.response.SimilarImageResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.ai.ImageAnalysisService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * UC40 (F-24), BR-67, BR-04: phân tích ảnh xem trước trong Digital Film Archive. PHOTOGRAPHY_EXPERT
 * kế thừa quyền PHOTOGRAPHER (BR-05).
 */
@RestController
@RequestMapping("/api/v1/ai/image-analyses")
@RequiredArgsConstructor
@PreAuthorize("hasRole('PHOTOGRAPHER')")
@Tag(
    name = "AI - Image Analysis",
    description =
        "Phân tích ảnh xem trước trong kho phim số (UC40, F-24): AI GỢI Ý dòng phim (kèm độ tin"
            + " cậy) và style tag; Photographer XÁC NHẬN hoặc SỬA (BR-67), AI không tự gắn tag."
            + " Phân tích chạy nền ngay khi lab thêm ảnh xem trước; dịch vụ AI lỗi thì ảnh vẫn hiển"
            + " thị, phân tích vào hàng đợi thử lại (RETRYING), quá số lần thử → FAILED (UH-08)."
            + " Chỉ ảnh trong archive của chính mình (BR-04); người khác → 404.")
public class ImageAnalysisController {

  private final ImageAnalysisService imageAnalysisService;

  @PostMapping
  @ResponseStatus(HttpStatus.ACCEPTED)
  @Operation(
      summary = "[Photographer] Yêu cầu phân tích các ảnh xem trước của một cuộn (UC40)",
      description =
          "Body {archiveRollId}. Mọi ảnh xem trước hiện hành của cuộn chưa COMPLETED được đưa vào"
              + " xử lý nền ngay (ảnh chưa có phân tích → PENDING; FAILED → phân tích lại từ đầu)."
              + " Trả 202 với trạng thái hiện tại (thường còn PENDING); gọi GET để xem kết quả."
              + " Cuộn không nằm trong archive của mình → 404 ARCHIVE_ROLL_NOT_FOUND. Tính năng đang"
              + " tắt → 503 AI_PROVIDER_UNAVAILABLE. Số ảnh mỗi người yêu cầu trong một ngày (giờ"
              + " Việt Nam) có giới hạn, mặc định 200, tính cả gửi lại ảnh FAILED; vượt → 429"
              + " AI_IMAGE_ANALYSIS_QUOTA_EXCEEDED, không ảnh nào được gửi. Chỉ ảnh 512 px"
              + " được gửi cho AI, không gửi thông tin tài khoản.")
  public List<ImageAnalysisResponse> requestAnalysis(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @RequestBody RequestImageAnalysisRequest request) {
    return imageAnalysisService.requestAnalysis(account.id(), request.archiveRollId());
  }

  @GetMapping
  @Operation(
      summary = "[Photographer] Gợi ý phân tích ảnh của một cuộn (UC40, BR-67)",
      description =
          "Theo số khung. status: PENDING | RETRYING | COMPLETED | FAILED. Mọi trường gợi ý chỉ là"
              + " GỢI Ý: suggestedFilmStock {id, name} (null nếu AI không chọn được dòng phim nào"
              + " trong danh mục, ví dụ ảnh không giống ảnh phim), confidence 0..1, lowConfidence"
              + " (true = dưới ngưỡng IMAGE_ANALYSIS_CONFIDENCE_THRESHOLD, vẫn có"
              + " suggestedFilmStock), styleTags (gợi ý thô), description (tiếng Việt). Lựa chọn"
              + " của Photographer:"
              + " confirmed, confirmedStyleTags, correctedFilmStock, confirmedAt, correctedAt."
              + " Ảnh chưa có phân tích không có trong danh sách. Cuộn không phải của mình → 404"
              + " ARCHIVE_ROLL_NOT_FOUND.")
  public List<ImageAnalysisResponse> getAnalyses(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @RequestParam("archiveRollId") Long archiveRollId) {
    return imageAnalysisService.getAnalyses(account.id(), archiveRollId);
  }

  @GetMapping("/{id}/similar")
  @Operation(
      summary = "[Photographer] Ảnh tương tự trong kho phim của mình (UC40)",
      description =
          "Giống nhất trước, không gồm chính ảnh đó. Chỉ tìm trong archive của mình (BR-04)."
              + " limit 1..20, mặc định 8 (ngoài khoảng → 400 VALIDATION_ERROR). Mỗi ảnh:"
              + " analysisId, scanFileId, archiveRollId, previewUrl (link có chữ ký, hết hạn),"
              + " similarity 0..1, filmStock {id, name} (bản Photographer sửa nếu có, không thì"
              + " gợi ý của AI; có thể null). So theo mô tả, tag và dòng phim, không so pixel."
              + " Không có ảnh nào khác → []. Ảnh không phải của mình → 404"
              + " AI_IMAGE_ANALYSIS_NOT_FOUND; ảnh chưa sẵn sàng để so → 409"
              + " AI_IMAGE_ANALYSIS_NOT_READY.")
  public List<SimilarImageResponse> findSimilar(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @RequestParam(value = "limit", defaultValue = "8") @Min(1) @Max(20) int limit) {
    return imageAnalysisService.findSimilar(account.id(), id, limit);
  }

  @PutMapping("/{id}/confirmation")
  @Operation(
      summary = "[Photographer] Xác nhận / sửa gợi ý của AI (UC40, BR-67)",
      description =
          "Body {styleTags: [...], filmStockId: id | null}. styleTags là tag giữ lại, chỉ lấy trong"
              + " bộ: portrait, street, landscape, architecture, night, warm-tone, cool-tone,"
              + " high-contrast, grainy, black-and-white, pastel, vintage (ngoài bộ → 400"
              + " VALIDATION_ERROR, field styleTags). filmStockId khác gợi ý → lưu là bản sửa"
              + " (correctedFilmStock, correctedAt); null hoặc bằng gợi ý → không ghi sửa. Xác"
              + " nhận lại thì ghi đè. Chưa COMPLETED → 409 AI_IMAGE_ANALYSIS_NOT_READY; không"
              + " phải ảnh của mình → 404 AI_IMAGE_ANALYSIS_NOT_FOUND; dòng phim không tồn tại →"
              + " 400 VALIDATION_ERROR (field filmStockId).")
  public ImageAnalysisResponse confirm(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody ConfirmImageAnalysisRequest request) {
    return imageAnalysisService.confirm(account.id(), id, request);
  }
}
