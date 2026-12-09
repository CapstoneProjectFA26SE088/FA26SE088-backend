package com.fa26se088.filmlink.service.lab;

import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.lab.request.SearchFilmLabRequest;
import com.fa26se088.filmlink.dto.lab.response.FilmLabCandidateResponse;
import com.fa26se088.filmlink.dto.lab.response.FilmLabComparisonResponse;
import com.fa26se088.filmlink.dto.lab.response.PublicFilmLabResponse;
import com.fa26se088.filmlink.dto.lab.response.PublicFilmLabSummaryResponse;
import java.util.List;

/**
 * UC05, UC17: Guest / Photographer xem và tìm Film Lab, không cần đăng nhập.
 *
 * <p>BR-34: chỉ lab đang bật nhận đơn và đủ điều kiện nhận đơn ({@link
 * FilmLabService#isReadyToAcceptOrders}: máy BR-57 + ít nhất một gói {@code ON_SALE}) mới hiển thị.
 * Lab khác coi như không tồn tại.
 */
public interface PublicFilmLabService {

  /** UC17: tìm lab theo master data, toạ độ / bán kính; sắp theo giá hoặc khoảng cách. */
  PageResponse<PublicFilmLabSummaryResponse> searchLabs(SearchFilmLabRequest request);

  /** UC05: trang lab công khai; lab không hiển thị thì {@code LAB_NOT_FOUND} (404). */
  PublicFilmLabResponse getLab(Long filmLabId);

  /**
   * UC17 (B1-02): so sánh 2–3 lab cạnh nhau, giữ thứ tự {@code ids}. {@code ids} rỗng, dưới 2, trên
   * 3 hoặc trùng → 400 {@code VALIDATION_ERROR}; lab không hiển thị (BR-34) hoặc không tồn tại →
   * 404 {@code LAB_NOT_FOUND}. {@code lat}, {@code lng} tuỳ chọn, phải đi cùng nhau.
   */
  FilmLabComparisonResponse compareLabs(List<Long> ids, Double lat, Double lng);

  /**
   * UC18: lab ứng viên cho gợi ý (domain ai gọi, R4). Cùng điều kiện hiển thị với {@link
   * #searchLabs} (BR-34), lọc cứng quy trình / khổ khi có, trong bán kính khi có toạ độ. Không
   * phân trang, sắp gần trước rồi rẻ trước. Kèm các cặp (khổ, quy trình) lab bán, điểm review và tỉ
   * lệ đúng hạn (BR-43). Không xét nợ hoa hồng: domain ai tự loại (BR-11).
   *
   * @param radiusKm bán kính (km); {@code null} hoặc không có toạ độ thì không lọc bán kính
   */
  List<FilmLabCandidateResponse> findRecommendationCandidates(
      Long filmProcessId, Long filmFormatId, Double lat, Double lng, Double radiusKm);
}
