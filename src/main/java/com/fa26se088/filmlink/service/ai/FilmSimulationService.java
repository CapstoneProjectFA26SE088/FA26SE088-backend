package com.fa26se088.filmlink.service.ai;

import com.fa26se088.filmlink.dto.ai.request.CreateFilmSimulationRequest;
import com.fa26se088.filmlink.dto.ai.response.FilmSimulationResponse;
import com.fa26se088.filmlink.dto.ai.response.SimulationFilmStockResponse;
import java.util.List;
import org.springframework.web.multipart.MultipartFile;

/**
 * UC76 (F-25), BR-70, BR-67: giả lập kết quả film trên ảnh của Photographer. Tất định, không mô
 * hình sinh ảnh, không LLM; ảnh giữ 24 giờ; không đổi đơn, không đổi giá.
 */
public interface FilmSimulationService {

  /** Dòng phim đang bán (ACTIVE) có hồ sơ giả lập ACTIVE, sắp theo hãng rồi tên. */
  List<SimulationFilmStockResponse> getSimulatableFilmStocks();

  /** BR-70: tạo ảnh giả lập; xem Javadoc của implementation cho thứ tự kiểm. */
  FilmSimulationResponse create(
      Long accountId, CreateFilmSimulationRequest request, MultipartFile file);

  /** Ảnh giả lập của chính người dùng; người khác → 404, quá 24 giờ → 410. */
  FilmSimulationResponse get(Long accountId, Long simulationId);

  /**
   * BR-70: xoá tối đa 500 ảnh giả lập đã hết hạn (blob rồi dòng). Idempotent.
   *
   * @return số dòng đã xoá
   */
  int deleteExpired();
}
