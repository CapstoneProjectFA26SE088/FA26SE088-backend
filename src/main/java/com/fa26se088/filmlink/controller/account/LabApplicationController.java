package com.fa26se088.filmlink.controller.account;

import com.fa26se088.filmlink.dto.account.request.SubmitLabApplicationRequest;
import com.fa26se088.filmlink.dto.account.response.LabApplicationResponse;
import com.fa26se088.filmlink.service.account.LabApplicationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Encoding;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Controller công khai tiếp nhận, bổ sung và tra cứu đơn đăng ký mở Film Lab (UC07, UC08).
 */
@RestController
@RequestMapping("/api/v1/public/lab-applications")
@Tag(name = "Lab Application (Public)", description = "Đăng ký mở Film Lab cho Guest")
public class LabApplicationController {

  private final LabApplicationService labApplicationService;

  public LabApplicationController(LabApplicationService labApplicationService) {
    this.labApplicationService = labApplicationService;
  }

  /**
   * Guest nộp đơn đăng ký mở Film Lab mới kèm 1..5 file tài liệu pháp lý và danh sách documentTypes
   * tương ứng (UC07, UC08).
   */
  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Guest nộp đơn đăng ký mở Film Lab (UC07, UC08)",
      description =
          "Bắt buộc kèm 1..5 tệp tài liệu, danh sách documentTypes khớp độ dài và tối thiểu 1"
              + " BUSINESS_LICENSE (mã lỗi: LAB_APPLICATION_LICENSE_REQUIRED 400).")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      content =
          @Content(
              mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
              encoding = @Encoding(name = "data", contentType = MediaType.APPLICATION_JSON_VALUE)))
  public LabApplicationResponse submitApplication(
      @Valid @RequestPart("data") SubmitLabApplicationRequest request,
      @RequestPart("documents") List<MultipartFile> documents,
      @RequestParam(value = "documentTypes", required = false) List<String> documentTypes) {
    return labApplicationService.submitApplication(request, documents, documentTypes);
  }

  /**
   * Guest cập nhật và nộp lại hồ sơ đang ở trạng thái AWAITING_INFORMATION (UC08).
   */
  @PutMapping(path = "/{applicationCode}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(
      summary = "Guest bổ sung hồ sơ đăng ký mở Film Lab (UC08)",
      description =
          "Khớp contactEmail (không phân biệt hoa thường, sai trả 404). Chỉ áp dụng khi đơn đang"
              + " AWAITING_INFORMATION (khác trả 409). Gửi documents mới sẽ thay thế bộ cũ.")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      content =
          @Content(
              mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
              encoding = @Encoding(name = "data", contentType = MediaType.APPLICATION_JSON_VALUE)))
  public LabApplicationResponse updateApplication(
      @PathVariable String applicationCode,
      @Valid @RequestPart("data") SubmitLabApplicationRequest request,
      @RequestPart(value = "documents", required = false) List<MultipartFile> documents,
      @RequestParam(value = "documentTypes", required = false) List<String> documentTypes) {
    return labApplicationService.updateApplicationByApplicant(
        applicationCode, request, documents, documentTypes);
  }

  /**
   * Tra cứu tiến độ xử lý của đơn đăng ký theo mã application_code (MSG14).
   */
  @GetMapping("/{applicationCode}")
  @Operation(summary = "Tra cứu đơn đăng ký theo mã tra cứu (MSG14)")
  public LabApplicationResponse getApplicationByCode(@PathVariable String applicationCode) {
    return labApplicationService.getApplicationByCode(applicationCode);
  }
}
