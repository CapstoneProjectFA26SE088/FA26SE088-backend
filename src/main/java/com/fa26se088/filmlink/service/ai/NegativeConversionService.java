package com.fa26se088.filmlink.service.ai;

import com.fa26se088.filmlink.dto.ai.request.CreateNegativeConversionRequest;
import com.fa26se088.filmlink.dto.ai.request.SaveNegativeConversionRequest;
import com.fa26se088.filmlink.dto.ai.response.NegativeConversionResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

/**
 * UC78 (F-27), BR-72: chuyển ảnh chụp / scan tại nhà của âm bản C-41 hoặc đen trắng thành dương
 * bản. Kiểm âm bản, tìm khung, đảo màu là tất định; cân bằng màu do AI chỉ là gợi ý. Bản lưu mang
 * bằng chứng BR-69; ảnh tạm giữ 24 giờ (BR-70).
 *
 * <p>"Lưu vào archive" của UC78: Digital Film Archive hiện gắn với cuộn phim của đơn ({@code
 * archive_rolls.film_roll_id NOT NULL}), nên ảnh tự chuyển được giữ ở {@code negative_conversions}
 * và liệt kê riêng bằng {@link #listSaved}.
 */
public interface NegativeConversionService {

  /** BR-72: chuyển một ảnh; xem Javadoc của implementation cho thứ tự kiểm. */
  NegativeConversionResponse create(
      Long accountId, CreateNegativeConversionRequest request, MultipartFile file);

  /** Bản chuyển của chính người dùng; người khác → 404; chưa lưu mà quá 24 giờ → 410. */
  NegativeConversionResponse get(Long accountId, Long conversionId);

  /**
   * BR-72, BR-69: áp cân bằng màu Photographer chấp nhận / chỉnh, đóng watermark + EXIF/XMP +
   * SHA-256 rồi lưu. Lưu lần nữa ghi đè bản trước. Quá 24 giờ → 410.
   */
  NegativeConversionResponse save(
      Long accountId, Long conversionId, SaveNegativeConversionRequest request);

  /** UC78: các bản đã lưu của người dùng, mới nhất trước. */
  PageResponse<NegativeConversionResponse> listSaved(Long accountId, Pageable pageable);

  /**
   * BR-70: dọn tối đa 500 + 500 bản quá hạn: chưa lưu → xoá file và dòng; đã lưu → chỉ xoá ảnh tạm
   * (trung tính, đã áp gợi ý), giữ bản đã lưu. Idempotent.
   */
  CleanupResult deleteExpired();

  /**
   * Kết quả một lần dọn.
   *
   * @param deletedUnsaved số bản chưa lưu đã xoá hẳn
   * @param trimmedSaved số bản đã lưu được xoá ảnh tạm
   */
  record CleanupResult(int deletedUnsaved, int trimmedSaved) {

    public boolean isEmpty() {
      return deletedUnsaved == 0 && trimmedSaved == 0;
    }
  }
}
