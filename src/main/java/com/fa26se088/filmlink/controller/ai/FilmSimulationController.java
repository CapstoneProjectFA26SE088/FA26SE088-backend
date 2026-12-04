package com.fa26se088.filmlink.controller.ai;

import com.fa26se088.filmlink.dto.ai.request.CreateFilmSimulationRequest;
import com.fa26se088.filmlink.dto.ai.response.FilmSimulationResponse;
import com.fa26se088.filmlink.dto.ai.response.SimulationFilmStockResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.ai.FilmSimulationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * UC76 (F-25), BR-70, BR-67: giả lập kết quả film. PHOTOGRAPHY_EXPERT kế thừa quyền PHOTOGRAPHER
 * (BR-05). So sánh nhiều dòng phim là FE gọi POST nhiều lần.
 */
@RestController
@RequestMapping("/api/v1/ai/simulations")
@RequiredArgsConstructor
@Tag(
    name = "AI - Film Simulation",
    description =
        "Giả lập kết quả film trên ảnh của Photographer (UC76, BR-70). Tất định: cùng ảnh, dòng"
            + " phim, khung và push/pull cho ảnh giống hệt từng byte. Không đổi đơn, không đổi"
            + " giá (BR-67).")
public class FilmSimulationController {

  private final FilmSimulationService filmSimulationService;

  @GetMapping("/film-stocks")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  @Operation(
      summary = "[Photographer] Dòng phim giả lập được (UC76)",
      description =
          "Dòng phim đang bán có hồ sơ giả lập ACTIVE: filmStockId, manufacturer, stockName, iso,"
              + " monochrome. Dùng dựng dropdown; dòng phim không có trong danh sách sẽ bị từ chối"
              + " MSG41.")
  public List<SimulationFilmStockResponse> filmStocks() {
    return filmSimulationService.getSimulatableFilmStocks();
  }

  @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  @ResponseStatus(HttpStatus.CREATED)
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  @Operation(
      summary = "[Photographer] Tạo ảnh giả lập film (UC76, BR-70)",
      description =
          "multipart: file (JPG/PNG ≤ 10 MB), filmStockId, formatPreset (35MM = 3:2, 120_645 ="
              + " 4:3, 120_66 = 1:1, 120_67 = 7:6; crop giữa ảnh, giữ hướng ngang/dọc),"
              + " pushPullStops (−1 … +2). Áp hồ sơ dòng phim (đường cong tông, ma trận màu, bão"
              + " hoà, halation, hạt) bằng pipeline TẤT ĐỊNH: cùng đầu vào → cùng outputSha256,"
              + " không dùng mô hình sinh ảnh hay LLM. Ảnh trả về là JPEG cạnh dài ≤ 2048 px, có"
              + " nhãn \"SIMULATION · {dòng phim}\" góc dưới trái, kèm notice = MSG40; xoá sau 24"
              + " giờ (expiresAt). Lỗi: file không phải JPG/PNG hoặc > 10 MB → 400 VALIDATION_ERROR"
              + " (messageCode MSG08, field file); formatPreset sai → 400; push/pull ngoài −1 …"
              + " +2, dòng phim chưa có hồ sơ giả lập hoặc ngừng bán → 422"
              + " AI_SIMULATION_NOT_AVAILABLE (MSG41); dòng phim không tồn tại → 404. Bị từ chối"
              + " thì không lưu file nào. Không đổi đơn, không đổi giá (BR-67).")
  public FilmSimulationResponse create(
      @AuthenticationPrincipal AuthenticatedAccount account,
      @Valid @ModelAttribute CreateFilmSimulationRequest request,
      @RequestPart("file") MultipartFile file) {
    return filmSimulationService.create(account.id(), request, file);
  }

  @GetMapping("/{id}")
  @PreAuthorize("hasRole('PHOTOGRAPHER')")
  @Operation(
      summary = "[Photographer] Xem lại ảnh giả lập của mình (UC76)",
      description =
          "Trả previewUrl mới (link ký có hạn). Ảnh của người khác hoặc đã bị dọn → 404"
              + " AI_SIMULATION_NOT_FOUND. Quá 24 giờ → 410 Gone, AI_SIMULATION_EXPIRED: \"Ảnh giả"
              + " lập đã hết hạn sau 24 giờ. Hãy tạo lại.\"")
  public FilmSimulationResponse get(
      @AuthenticationPrincipal AuthenticatedAccount account, @PathVariable Long id) {
    return filmSimulationService.get(account.id(), id);
  }
}
