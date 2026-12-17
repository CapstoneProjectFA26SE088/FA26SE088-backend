package com.fa26se088.filmlink.service.archive;

import com.fa26se088.filmlink.dto.archive.response.ArchiveRollResponse;
import com.fa26se088.filmlink.dto.archive.response.ArchiveRollSummaryResponse;
import com.fa26se088.filmlink.dto.archive.response.RollScanStatusResponse;
import com.fa26se088.filmlink.dto.archive.response.ScanFileRefResponse;
import com.fa26se088.filmlink.dto.archive.response.ScanFileResponse;
import com.fa26se088.filmlink.dto.archive.response.StampedImageResponse;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.web.multipart.MultipartFile;

/**
 * UC26, UC28, BR-08: Preview Scan, link file độ phân giải gốc và Digital Film Archive của từng
 * cuộn.
 *
 * <p>Domain archive (tầng 2) chỉ biết {@code film_roll_id}: không đọc Service Order, không biết
 * Photographer hay lab. Domain gọi (order) tự kiểm quyền sở hữu, trạng thái đơn, công đoạn và khoá
 * dòng đơn trước khi gọi, trong transaction của mình.
 */
public interface ArchiveService {

  /** UC26: số file tối đa trong một lần upload. */
  int MAX_FILES_PER_UPLOAD = 40;

  /** UC26: số ảnh xem trước hiện hành tối đa của một cuộn ({@code ck_scan_files_frame} 0–100). */
  int MAX_PREVIEWS_PER_ROLL = 100;

  /**
   * UC26, BR-08, BR-69: thêm ảnh xem trước cho một cuộn, kèm bằng chứng bản quyền.
   *
   * <p>Thứ tự xử lý:
   *
   * <ol>
   *   <li>Kiểm mọi file gốc trước khi xử lý file nào: JPEG thật, ≤ 5 MB, cạnh dài ≤ 2048 px.
   *   <li>BR-69, với từng file: decode → watermark nhìn thấy {@code © <tên Photographer> ·
   *       FilmLink} ở góc dưới phải → encode JPEG (bỏ toàn bộ metadata gốc, kể cả GPS) → EXIF
   *       {@code Artist} = tên, {@code Copyright} = {@code © <năm> <tên>} → XMP {@code dc:creator},
   *       {@code dc:rights} cùng giá trị → SHA-256 của byte cuối cùng.
   *   <li>Upload file đã đóng dấu; {@code checksumSha256} và kích thước trả về là của file đó, nên
   *       file tải từ Digital Film Archive khớp hash đã lưu; {@code createdAt} là thời điểm upload.
   * </ol>
   *
   * @param copyrightHolderName tên Photographer chủ đơn, không null; rỗng hoặc toàn khoảng trắng →
   *     dùng {@code "FilmLink Photographer"}
   * @return mọi ảnh hiện hành của cuộn sau khi thêm, theo số khung
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code VALIDATION_ERROR} (số file
   *     ngoài 1–40, hoặc file đã đóng dấu vẫn > 5 MB), {@code STORAGE_FILE_TYPE_NOT_ALLOWED}
   *     (không phải JPEG), {@code STORAGE_FILE_TOO_LARGE} (> 5 MB), {@code ARCHIVE_PREVIEW_INVALID}
   *     (JPEG hỏng / không decode được / quá 2048 px), {@code ARCHIVE_PREVIEW_LIMIT_REACHED} (vượt
   *     100 ảnh mỗi cuộn), {@code STORAGE_UNAVAILABLE}
   */
  List<ScanFileResponse> addPreviewScans(
      Long filmRollId, List<MultipartFile> files, String copyrightHolderName);

  /**
   * UC26: kiểm link file gốc truy cập được rồi lưu (upsert theo {@code film_roll_id}, {@code
   * link_verified_at = now}).
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ARCHIVE_LINK_UNREACHABLE}
   *     (422)
   */
  RollScanStatusResponse setFullResolutionLink(Long filmRollId, String url);

  /**
   * UC26: tình trạng scan của nhiều cuộn (số ảnh hiện hành, link đã kiểm). Mọi id gửi vào đều có
   * trong kết quả.
   */
  Map<Long, RollScanStatusResponse> getScanStatuses(Collection<Long> filmRollIds);

  /**
   * UC26: đánh dấu đã giao scan ({@code delivered_at = now}) cho các cuộn. Người gọi đã kiểm mọi
   * cuộn có dòng archive.
   */
  void markDelivered(Collection<Long> filmRollIds);

  /**
   * UC28: một trang archive trong tập cuộn domain order đã lọc theo quyền, giao scan mới nhất
   * trước. Mỗi dòng có số ảnh và link có chữ ký của ảnh bìa (không N+1).
   */
  Page<ArchiveRollSummaryResponse> getArchiveRolls(
      Collection<Long> filmRollIds, int page, int size);

  /** UC28: {@code film_roll_id} của một dòng archive, để domain order kiểm quyền. */
  Optional<Long> findFilmRollId(Long archiveRollId);

  /**
   * UC28: chi tiết một dòng archive kèm ảnh xem trước (link có chữ ký 15 phút).
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ARCHIVE_ROLL_NOT_FOUND} (404)
   */
  ArchiveRollResponse getArchiveRoll(Long archiveRollId);

  /**
   * BR-69 cho ảnh không thuộc cuộn nào (F-27, UC78: ảnh âm bản đã chuyển dương bản). Cùng quy trình
   * với {@link #addPreviewScans}: decode → watermark {@code © <tên> · FilmLink} góc dưới phải →
   * encode JPEG (bỏ metadata gốc) → EXIF {@code Artist}/{@code Copyright} → XMP {@code
   * dc:creator}/{@code dc:rights} → SHA-256 của byte cuối. Không upload, không ghi DB.
   *
   * @param jpeg ảnh JPEG, cạnh dài ≤ 2048 px
   * @param holderName tên chủ ảnh; null, rỗng hoặc toàn khoảng trắng → {@code "FilmLink
   *     Photographer"}
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code ARCHIVE_PREVIEW_INVALID}
   *     (không decode được), {@code VALIDATION_ERROR} (vẫn &gt; 5 MB sau khi giảm chất lượng)
   */
  StampedImageResponse stampCopyright(byte[] jpeg, String holderName);

  /**
   * UC40: tham chiếu nội bộ của một ảnh xem trước (kể cả ảnh không còn hiện hành), để domain ai tải
   * ảnh phân tích và domain order kiểm quyền theo {@code filmRollId}. Không có thì rỗng.
   */
  Optional<ScanFileRefResponse> findScanFileRef(Long scanFileId);

  /** UC40: ảnh xem trước hiện hành của một cuộn theo số khung (tham chiếu nội bộ, không ký link). */
  List<ScanFileRefResponse> getCurrentScanFileRefs(Long filmRollId);

  /**
   * UC40: ảnh xem trước hiện hành của nhiều cuộn trong một query. Người gọi đã lọc {@code
   * filmRollIds} theo quyền. Rỗng thì không truy vấn.
   */
  List<ScanFileRefResponse> getCurrentScanFileRefs(Collection<Long> filmRollIds);

  /** UC40: {@code film_roll_id} → id dòng archive; cuộn chưa có dòng archive thì không có. */
  Map<Long, Long> getArchiveRollIds(Collection<Long> filmRollIds);
}
