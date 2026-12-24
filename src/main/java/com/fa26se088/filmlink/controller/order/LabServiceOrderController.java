package com.fa26se088.filmlink.controller.order;

import com.fa26se088.filmlink.dto.archive.request.SetFullResolutionLinkRequest;
import com.fa26se088.filmlink.dto.archive.response.ScanFileResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.delivery.response.ShipmentResponse;
import com.fa26se088.filmlink.dto.order.request.ConfirmFilmReceiptRequest;
import com.fa26se088.filmlink.dto.order.request.ConfirmScheduleRequest;
import com.fa26se088.filmlink.dto.order.request.RecordFilmReturnRequest;
import com.fa26se088.filmlink.dto.order.request.RecordFilmRollDamageRequest;
import com.fa26se088.filmlink.dto.order.request.RecordProcessingStageRequest;
import com.fa26se088.filmlink.dto.order.request.RejectServiceOrderRequest;
import com.fa26se088.filmlink.dto.order.request.SearchLabServiceOrderRequest;
import com.fa26se088.filmlink.dto.order.response.FilmRollResponse;
import com.fa26se088.filmlink.dto.order.response.LabOrderProgressResponse;
import com.fa26se088.filmlink.dto.order.response.LabServiceOrderResponse;
import com.fa26se088.filmlink.dto.order.response.LabServiceOrderSummaryResponse;
import com.fa26se088.filmlink.dto.order.response.ScheduleProposalResponse;
import com.fa26se088.filmlink.dto.payment.request.RecordOrderPayAtLabRequest;
import com.fa26se088.filmlink.dto.payment.response.PayAtLabCollectionResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.order.LabOrderProgressService;
import com.fa26se088.filmlink.service.order.LabServiceOrderService;
import com.fa26se088.filmlink.service.order.OrderPayAtLabService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Encoding;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * UC22, UC23, UC69, UC24, UC26, UC27: Film Lab Owner xem, nhận Service Order, xác nhận nhận phim,
 * ngày hẹn trả, ghi công đoạn xử lý, giao scan và trả phim (hàng
 * đợi công việc của lab, tiền tố {@code /api/v1/lab/...} theo SPEC-00 §9). Lab luôn là lab của
 * tài khoản đang đăng nhập, không nhận {@code labId} từ client.
 */
@RestController
@RequestMapping("/api/v1/lab/orders")
@RequiredArgsConstructor
@PreAuthorize("hasRole('FILM_LAB_OWNER')")
@Tag(
    name = "Film Lab Orders",
    description =
        "Film Lab Owner xem, nhận Service Order, nhận phim và xác nhận ngày hẹn trả (UC22, UC23,"
            + " UC69)")
public class LabServiceOrderController {

  private final LabServiceOrderService labServiceOrderService;
  private final LabOrderProgressService labOrderProgressService;
  private final OrderPayAtLabService orderPayAtLabService;

  @GetMapping
  @Operation(
      summary = "Đơn của lab mình, mới nhất trước; lọc tuỳ chọn theo status",
      description = "Phân trang 20 dòng mặc định, tối đa 100.")
  public PageResponse<LabServiceOrderSummaryResponse> getMyOrders(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @ParameterObject @ModelAttribute SearchLabServiceOrderRequest request) {
    return labServiceOrderService.getMyOrders(account.id(), request);
  }

  @GetMapping("/{id}")
  @Operation(
      summary = "Chi tiết đơn của lab mình: cuộn, dòng in (kèm giá đã chụp) và Photographer",
      description =
          "Đơn không tồn tại hoặc thuộc lab khác → 404 ORDER_NOT_FOUND. printLines (BR-63): khổ,"
              + " kích thước, số lượng, cuộn (null = in cả đơn), giá đã chụp, billable (false khi"
              + " cuộn không nhận / hỏng, không tính vào finalTotalVnd); printSubtotalVnd = tổng"
              + " dòng billable. outstandingVnd (BR-18): số khách còn phải trả thêm (ONLINE, đã chốt"
              + " giá, chưa huỷ), khác → null. rolls[].film (N-05): tên phim, khổ, quy trình, loại"
              + " phim, ISO, pushPullLabel, crossProcess và warnings để tráng đúng thông số.")
  public LabServiceOrderResponse getMyOrder(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return labServiceOrderService.getMyOrder(account.id(), id);
  }

  @GetMapping("/{id}/progress")
  @Operation(
      summary = "Cây tiến trình đơn của lab mình: 9 bước, 6 công đoạn, cuộn phim, hành động hợp lệ",
      description =
          "UC22, N-10. Chỉ đọc. Đơn không tồn tại hoặc thuộc lab khác → 404 ORDER_NOT_FOUND."
              + " status → currentStep: AWAITING_PAYMENT → PAYMENT; AWAITING_LAB_CONFIRMATION →"
              + " LAB_CONFIRMATION; AWAITING_FILM → FILM_RECEIPT; AWAITING_MACHINE_ASSIGNMENT →"
              + " MACHINE_ASSIGNMENT; IN_PROCESSING → PROCESSING; AWAITING_TOP_UP → TOP_UP;"
              + " READY_FOR_HANDOVER → FILM_RETURN; DELIVERED → CLOSED (chờ khách xác nhận); CLOSED"
              + " → null; CANCELLED → FILM_RETURN nếu còn phải trả phim (BR-25), khác → null;"
              + " SUSPENDED → theo blocked.statusBeforeSuspension, actions rỗng. at có thể null ở"
              + " bước DONE khi hệ thống không có mốc. actions: FE hiện nút theo enabled và"
              + " disabledReason; hành động enabled vẫn có thể bị từ chối lúc thực thi nếu máy"
              + " không ACTIVE.")
  public LabOrderProgressResponse getProgress(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return labOrderProgressService.getProgress(account.id(), id);
  }

  @PostMapping("/{id}/accept")
  @Operation(
      summary = "Nhận đơn: AWAITING_LAB_CONFIRMATION → AWAITING_FILM",
      description = "Trạng thái khác hoặc đơn vừa bị người khác đổi → 409 ORDER_STATUS_CONFLICT.")
  public LabServiceOrderResponse accept(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return labServiceOrderService.accept(account.id(), id);
  }

  @PostMapping("/{id}/reject")
  @Operation(
      summary = "Từ chối đơn: AWAITING_LAB_CONFIRMATION hoặc AWAITING_FILM → CANCELLED",
      description =
          "UC22, BR-39. Từ chối được khi đơn đang chờ lab xác nhận hoặc chờ nhận phim. Bắt buộc"
              + " có lý do 10–500 ký tự. Hoàn 100% tiền tự động. Nếu phim đã gửi"
              + " đi mà lab từ chối (UH-09) thì tạo chiều trả phim phí lab chịu. Sai trạng thái →"
              + " 409 ORDER_STATUS_CONFLICT; lý do không hợp lệ → 400 VALIDATION_ERROR.")
  public LabServiceOrderResponse reject(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody RejectServiceOrderRequest request) {
    return labServiceOrderService.reject(account.id(), id, request);
  }

  @PostMapping(path = "/{id}/receipt", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(
      summary =
          "Xác nhận đã nhận phim, đếm cuộn, chốt giá: AWAITING_FILM → AWAITING_MACHINE_ASSIGNMENT"
              + " (0 cuộn → CANCELLED)",
      description =
          "UC23, BR-25, BR-18, UH-40, UH-25. Part `data` (JSON, Content-Type application/json):"
              + " mỗi cuộn đã khai báo đúng một lần với received true/false, note ≤ 500, addedRolls"
              + " (tuỳ chọn, tối đa 5, tổng đơn ≤ 25): mỗi phần tử một cuộn nhận thêm"
              + " {sameAsRollId, filmStockNameText?} cùng cấu hình và giá với cuộn mẫu. Part"
              + " `photos`: 1–10 ảnh JPG/PNG ≤ 10 MB (kiểm cả khi nhận 0 cuộn). Giá chốt > số đã"
              + " trả (ONLINE) → tạo một ORDER_TOP_UP PENDING, khách trả qua POST"
              + " /api/v1/payments/by-order/{id}/payment-url; giá chốt < số đã trả → hoàn phần dư."
              + " Nhận 0 cuộn và không có cuộn thêm → đơn CANCELLED, hoàn 100%, audit"
              + " ORDER_FLAGGED_FOR_ADMIN, trả 200 với đơn đã huỷ. Danh sách cuộn sai, cuộn thêm"
              + " sai / quá giới hạn, số ảnh sai → 400 VALIDATION_ERROR; sai trạng thái → 409"
              + " ORDER_STATUS_CONFLICT.")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      content =
          @Content(
              mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
              encoding = @Encoding(name = "data", contentType = MediaType.APPLICATION_JSON_VALUE)))
  public LabServiceOrderResponse confirmFilmReceipt(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestPart("data") ConfirmFilmReceiptRequest data,
      @RequestPart(value = "photos", required = false) List<MultipartFile> photos) {
    return labServiceOrderService.confirmFilmReceipt(account.id(), id, data, photos);
  }

  @GetMapping("/{id}/schedule-proposal")
  @Operation(
      summary = "Ngày hẹn trả đề xuất cho đơn AWAITING_MACHINE_ASSIGNMENT; không ghi DB",
      description =
          "UC69, BR-58–BR-61. Trạng thái khác → 409 ORDER_STATUS_CONFLICT; đơn của lab khác →"
              + " 404 ORDER_NOT_FOUND.")
  public ScheduleProposalResponse getScheduleProposal(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return labServiceOrderService.getScheduleProposal(account.id(), id);
  }

  @PostMapping("/{id}/schedule-confirmation")
  @Operation(
      summary = "Xác nhận ngày hẹn trả: AWAITING_MACHINE_ASSIGNMENT → IN_PROCESSING",
      description =
          "UC69, BR-07, BR-60. Body tuỳ chọn; không gửi promisedReturnAt = dùng ngày đề xuất. Ngày"
              + " sớm hơn đề xuất → 422 ORDER_PROMISED_DATE_TOO_EARLY; không còn máy ACTIVE tương thích"
              + " (UH-51) → 200, đơn CANCELLED và hoàn 100%; hết công suất →"
              + " 422 ORDER_SCHEDULE_INFEASIBLE; sai trạng thái → 409 ORDER_STATUS_CONFLICT.")
  public LabServiceOrderResponse confirmSchedule(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody(required = false) ConfirmScheduleRequest request) {
    return labServiceOrderService.confirmSchedule(account.id(), id, request);
  }

  @PostMapping("/{id}/stages")
  @Operation(
      summary = "Ghi công đoạn xử lý kế tiếp của đơn IN_PROCESSING; không đổi trạng thái đơn",
      description =
          "UC24, BR-07. Thứ tự RECEIVED → DEVELOPING → WASHING → DRYING → SCANNING → QC; RECEIVED"
              + " đã ghi lúc xác nhận lịch. Không phải công đoạn kế tiếp (nhảy cóc, lùi, lặp, đã"
              + " tới QC) → 422 ORDER_STAGE_OUT_OF_ORDER; đơn không IN_PROCESSING → 409"
              + " ORDER_STATUS_CONFLICT; note > 300 ký tự → 400 VALIDATION_ERROR.")
  public LabServiceOrderResponse recordStage(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody RecordProcessingStageRequest request) {
    return labServiceOrderService.recordStage(account.id(), id, request);
  }

  @GetMapping("/{id}/shipments")
  @Operation(
      summary = "Danh sách vận đơn giao nhận của đơn thuộc Film Lab (UC21, UC27)",
      description = "Đơn không tồn tại hoặc thuộc lab khác -> 404 ORDER_NOT_FOUND.")
  public List<ShipmentResponse> getLabOrderShipments(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return labServiceOrderService.getLabOrderShipments(account.id(), id);
  }

  @PostMapping(
      path = "/{id}/rolls/{rollId}/damage",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(
      summary = "Ghi nhận cuộn phim hỏng kèm ảnh bằng chứng, miễn phí cuộn và tính lại giá (BR-26)",
      description =
          "UC24, BR-26. Part `data` (JSON, Content-Type application/json): damageNote bắt buộc,"
              + " ≤ 500 ký tự. Part `photos`: 1–10 ảnh JPG/PNG ≤ 10 MB. Cuộn RECEIVED → DAMAGED,"
              + " miễn phí cuộn hỏng, tính lại finalTotalVnd (và tự động hoàn tiền phần chênh lệch"
              + " nếu khách đã thanh toán online dư). Đơn không IN_PROCESSING hoặc cuộn đã DAMAGED"
              + " → 409 ORDER_STATUS_CONFLICT; cuộn không thuộc đơn → 404 ORDER_ROLL_NOT_FOUND.")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      content =
          @Content(
              mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
              encoding = @Encoding(name = "data", contentType = MediaType.APPLICATION_JSON_VALUE)))
  public LabServiceOrderResponse recordRollDamage(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @PathVariable Long rollId,
      @Valid @RequestPart("data") RecordFilmRollDamageRequest data,
      @RequestPart(value = "photos", required = false) List<MultipartFile> photos) {
    return labServiceOrderService.recordRollDamage(account.id(), id, rollId, data, photos);
  }

  @PostMapping(path = "/{id}/rolls/{rollId}/scans", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(
      summary = "Thêm ảnh xem trước cho một cuộn của đơn IN_PROCESSING; trả mọi ảnh hiện có",
      description =
          "UC26, BR-08. Part `files`: 1–40 file JPG, mỗi file ≤ 5 MB, cạnh dài ≤ 2048 px; tối đa"
              + " 100 ảnh mỗi cuộn, số khung tăng tiếp. Số file sai → 400 VALIDATION_ERROR; không"
              + " phải JPEG → 400 STORAGE_FILE_TYPE_NOT_ALLOWED; > 5 MB → 413"
              + " STORAGE_FILE_TOO_LARGE; JPEG hỏng / quá 2048 px → 422 ARCHIVE_PREVIEW_INVALID;"
              + " quá 100 ảnh → 422 ARCHIVE_PREVIEW_LIMIT_REACHED. Một file lỗi thì không file nào"
              + " được lưu. Cuộn không thuộc đơn / chưa nhận → 404 ORDER_ROLL_NOT_FOUND; đơn không"
              + " IN_PROCESSING → 409 ORDER_STATUS_CONFLICT. BR-69: mỗi ảnh được đóng watermark"
              + " `© <tên Photographer> · FilmLink` ở góc dưới phải và ghi metadata tác giả (EXIF"
              + " Artist/Copyright, XMP dc:creator/dc:rights); metadata gốc (kể cả GPS) bị bỏ."
              + " `checksumSha256`, `sizeBytes` là của file sau khi đóng dấu (file tải về khớp"
              + " hash); `createdAt` là thời điểm upload. Không decode được → 422"
              + " ARCHIVE_PREVIEW_INVALID; sau khi đóng dấu vẫn > 5 MB → 400 VALIDATION_ERROR.")
  public List<ScanFileResponse> addPreviewScans(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @PathVariable Long rollId,
      @RequestPart(value = "files", required = false) List<MultipartFile> files) {
    return labServiceOrderService.addPreviewScans(account.id(), id, rollId, files);
  }

  @PutMapping("/{id}/rolls/{rollId}/full-resolution-link")
  @Operation(
      summary = "Gửi link file độ phân giải gốc của một cuộn; link phải truy cập được",
      description =
          "UC26, BR-08. url ≤ 1000 ký tự, http/https. Server gửi HEAD/GET tới link (≤ 5 giây, tối"
              + " đa 3 lần chuyển hướng) và cần mã 2xx; link không truy cập được hoặc trỏ tới địa"
              + " chỉ nội bộ → 422 ARCHIVE_LINK_UNREACHABLE. Gửi lại thì thay link cũ.")
  public FilmRollResponse setFullResolutionLink(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @PathVariable Long rollId,
      @Valid @RequestBody SetFullResolutionLinkRequest request) {
    return labServiceOrderService.setFullResolutionLink(account.id(), id, rollId, request);
  }

  @PostMapping("/{id}/scan-delivery")
  @Operation(
      summary = "Giao scan: IN_PROCESSING (công đoạn QC) → READY_FOR_HANDOVER / AWAITING_TOP_UP",
      description =
          "UC26, BR-18. Đơn ONLINE còn nợ (finalTotalVnd > số đã trả) → AWAITING_TOP_UP, có đúng"
              + " một ORDER_TOP_UP PENDING bằng outstandingVnd; khách trả xong (IPN) → đơn sang"
              + " READY_FOR_HANDOVER. Chưa tới QC → 422 ORDER_STAGE_OUT_OF_ORDER; còn cuộn RECEIVED thiếu ảnh xem trước"
              + " hoặc link file gốc → 422 ARCHIVE_DELIVERY_INCOMPLETE (property incompleteRolls);"
              + " đơn không IN_PROCESSING → 409 ORDER_STATUS_CONFLICT.")
  public LabServiceOrderResponse deliverScans(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return labServiceOrderService.deliverScans(account.id(), id);
  }

  @PostMapping(path = "/{id}/film-return", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @Operation(
      summary = "Trả phim tại lab hoặc giữ âm bản theo yêu cầu: READY_FOR_HANDOVER → DELIVERED",
      description =
          "UC27, BR-25. Part `data` (JSON, Content-Type application/json): keepNegativesAtLab"
              + " (bắt buộc), note ≤ 500. keepNegativesAtLab = false: part `photos` 1–10 ảnh"
              + " JPG/PNG ≤ 10 MB, ghi bàn giao COLLECTED_AT_LAB; số ảnh sai → 400"
              + " VALIDATION_ERROR. keepNegativesAtLab = true: không ghi bàn giao, ảnh gửi kèm bị"
              + " bỏ qua. Đơn CANCELLED còn filmReturnPending = true (huỷ sau khi lab nhận phim,"
              + " BR-25): bắt buộc keepNegativesAtLab = false (true → 400 VALIDATION_ERROR) và 1–10"
              + " ảnh; ghi COLLECTED_AT_LAB, đơn vẫn CANCELLED, filmReturnPending thành false. Sai"
              + " trạng thái (kể cả đơn đã huỷ không còn phải trả phim) → 409"
              + " ORDER_STATUS_CONFLICT; đơn của lab khác → 404 ORDER_NOT_FOUND. Gửi phim về bằng"
              + " vận chuyển chưa hỗ trợ.")
  @io.swagger.v3.oas.annotations.parameters.RequestBody(
      content =
          @Content(
              mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
              encoding = @Encoding(name = "data", contentType = MediaType.APPLICATION_JSON_VALUE)))
  public LabServiceOrderResponse returnFilm(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestPart("data") RecordFilmReturnRequest data,
      @RequestPart(value = "photos", required = false) List<MultipartFile> photos) {
    return labServiceOrderService.returnFilm(account.id(), id, data, photos);
  }

  @PostMapping("/{id}/pay-at-lab-collection")
  @ResponseStatus(HttpStatus.CREATED)
  @Operation(
      summary = "Ghi nhận đã thu tiền tại lab cho đơn PAY_AT_LAB (UC31, BR-24)",
      description =
          "UC31: chỉ áp dụng cho đơn PAY_AT_LAB sau khi lab đã nhận phim (từ"
              + " AWAITING_MACHINE_ASSIGNMENT đến DELIVERED). Số tiền phải khớp chính xác tổng đơn."
              + " Cho phép ghi lại tối đa 1 lần sau khi Photographer phản đối (DISPUTED). Mã lỗi:"
              + " ORDER_NOT_FOUND (404), PAY_AT_LAB_NOT_ALLOWED (409),"
              + " PAY_AT_LAB_ALREADY_RECORDED (409), PAY_AT_LAB_AMOUNT_MISMATCH (422),"
              + " VALIDATION_ERROR (400).")
  public PayAtLabCollectionResponse recordPayAtLabCollection(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @PathVariable Long id,
      @Valid @RequestBody RecordOrderPayAtLabRequest request) {
    return orderPayAtLabService.recordCollection(account.id(), id, request);
  }
}
