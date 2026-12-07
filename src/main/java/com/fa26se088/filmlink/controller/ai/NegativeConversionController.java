package com.fa26se088.filmlink.controller.ai;

import com.fa26se088.filmlink.dto.ai.request.CreateNegativeConversionRequest;
import com.fa26se088.filmlink.dto.ai.request.SaveNegativeConversionRequest;
import com.fa26se088.filmlink.dto.ai.response.NegativeConversionResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.ai.NegativeConversionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * UC78 (F-27), BR-72: chuyển ảnh chụp / scan tại nhà của âm bản thành dương bản. Mọi tài khoản đã
 * đăng nhập (BR-04).
 */
@RestController
@RequestMapping("/api/v1/ai/negative-conversions")
@RequiredArgsConstructor
@Tag(
    name = "AI - Negative Conversion",
    description =
        "Chuyển âm bản C-41 / đen trắng → dương bản (UC78, BR-72). Kiểm âm bản, tìm khung, đảo màu"
            + " và bỏ mặt nạ cam là TẤT ĐỊNH; cân bằng màu do AI chỉ là gợi ý, Photographer chấp"
            + " nhận hoặc chỉnh rồi lưu. Ảnh tạm giữ 24 giờ; bản đã lưu có watermark, EXIF/XMP tác"
            + " giả, SHA-256 (BR-69).")
public class NegativeConversionController {

  private final NegativeConversionService negativeConversionService;

  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize("isAuthenticated()")
  @Operation(
      summary = "[Đã đăng nhập] Chuyển ảnh âm bản thành dương bản (UC78, BR-72)",
      description =
          "multipart: file (JPG / PNG / TIFF ≤ 20 MB, ảnh chụp điện thoại hoặc scan tại nhà của"
              + " âm bản), filmType (C41 = âm bản màu, BW = đen trắng). Xử lý trên bản có cạnh dài"
              + " ≤ 2048 px: kiểm là âm bản → cắt viền nền phim (không tìm thấy thì dùng cả ảnh,"
              + " frameDetected = false) → đảo màu, bỏ mặt nạ cam → JPEG trung tính (neutralUrl;"
              + " invertedSha256 giống hệt cho cùng ảnh và loại phim). Gợi ý cân bằng màu"
              + " (suggestedBalance: temperature, tint -100..100 như profile scan F-26, explanation"
              + " tiếng Việt) và ảnh đã áp gợi ý (suggestedUrl). balanceSource: AI = LLM vision"
              + " gợi ý; AUTO_WHITE_BALANCE = AI lỗi / quá 5 giây / chưa cấu hình, dùng cân bằng"
              + " trắng tự động grey-world, messageCode = MSG29 (vẫn 201, vẫn chỉnh tay được);"
              + " NOT_APPLICABLE = phim đen trắng (0, 0). Ảnh tạm bị xoá sau 24 giờ (expiresAt)."
              + " Lỗi: file thiếu, không phải JPG/PNG/TIFF, > 20 MB hoặc hỏng → 400"
              + " VALIDATION_ERROR (messageCode MSG08, field file); filmType sai → 400; ảnh đã là"
              + " dương bản hoặc slide E-6 → 422 AI_NOT_A_NEGATIVE (MSG43). Bị từ chối thì không"
              + " lưu file nào. Chỉ ảnh và tham số được gửi cho AI, không gửi thông tin tài khoản.")
  public NegativeConversionResponse create(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @ModelAttribute CreateNegativeConversionRequest request,
      @RequestPart("file") MultipartFile file) {
    return negativeConversionService.create(account.id(), request, file);
  }

  @GetMapping("/{id}")
  @PreAuthorize("isAuthenticated()")
  @Operation(
      summary = "[Đã đăng nhập] Xem lại một bản chuyển của mình (UC78)",
      description =
          "Trả link ký mới. Của người khác hoặc đã bị dọn → 404 AI_NEGATIVE_CONVERSION_NOT_FOUND."
              + " Chưa lưu mà quá 24 giờ → 410 AI_NEGATIVE_CONVERSION_EXPIRED. Đã lưu thì luôn trả"
              + " savedUrl, savedSha256, savedBalance; neutralUrl / suggestedUrl = null sau 24"
              + " giờ.")
  public NegativeConversionResponse get(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return negativeConversionService.get(account.id(), id);
  }

  @PostMapping("/{id}/save")
  @PreAuthorize("isAuthenticated()")
  @Operation(
      summary = "[Đã đăng nhập] Lưu dương bản với cân bằng màu đã chọn (UC78, BR-72, BR-69)",
      description =
          "Body {temperature, tint}: giá trị gợi ý Photographer chấp nhận hoặc đã chỉnh; ngoài"
              + " -100..100 thì kẹp về biên. Áp lên ảnh trung tính, đóng watermark \"© {họ tên} ·"
              + " FilmLink\", EXIF Artist/Copyright, XMP dc:creator/dc:rights, SHA-256 trên byte"
              + " cuối (savedSha256), rồi lưu (savedUrl). Lưu lần nữa thì ghi đè bản trước. Quá 24"
              + " giờ → 410 AI_NEGATIVE_CONVERSION_EXPIRED; của người khác → 404.")
  public NegativeConversionResponse save(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody SaveNegativeConversionRequest request) {
    return negativeConversionService.save(account.id(), id, request);
  }

  @GetMapping
  @PreAuthorize("isAuthenticated()")
  @Operation(
      summary = "[Đã đăng nhập] Các dương bản tự chuyển đã lưu của tôi (UC78)",
      description =
          "Phần \"Digital Film Archive\" cá nhân của F-27: chỉ bản đã lưu, mới nhất trước, mặc"
              + " định 20 bản mỗi trang. Digital Film Archive của đơn gắn với cuộn phim"
              + " (archive_rolls), nên ảnh tự chuyển được liệt kê riêng ở đây.")
  public PageResponse<NegativeConversionResponse> listSaved(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
    return negativeConversionService.listSaved(account.id(), pageable);
  }
}
