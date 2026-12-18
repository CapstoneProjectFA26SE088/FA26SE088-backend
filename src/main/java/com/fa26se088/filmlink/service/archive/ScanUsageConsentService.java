package com.fa26se088.filmlink.service.archive;

import com.fa26se088.filmlink.dto.archive.response.LabSampleResponse;
import com.fa26se088.filmlink.dto.archive.response.SampleConsentFrameResponse;
import com.fa26se088.filmlink.dto.common.PageResponse;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.data.domain.Pageable;

/**
 * UC74, BR-66: consent dùng khung làm ảnh mẫu và ảnh mẫu trên trang lab.
 *
 * <p>Như {@link ArchiveService}, domain archive không biết khung thuộc đơn của ai: domain order
 * kiểm quyền sở hữu và trạng thái đơn trước khi gọi các method cấp / thu hồi, trong transaction của
 * mình.
 */
public interface ScanUsageConsentService {

  /**
   * Khoá các khung hiện hành để hai request cùng khung chạy lần lượt.
   *
   * @return id khung → {@code film_roll_id}; id không tồn tại hoặc không còn hiện hành thì không có
   */
  Map<Long, Long> lockCurrentFrames(Collection<Long> scanFileIds);

  /** Id các khung đang có consent hiệu lực trong {@code scanFileIds}. */
  Set<Long> getConsentedFrameIds(Collection<Long> scanFileIds);

  /** Khung hiện hành của một cuộn kèm trạng thái consent, theo số khung. */
  List<SampleConsentFrameResponse> getRollFrames(Long filmRollId);

  /** Các khung {@code scanFileIds} kèm trạng thái consent, theo cuộn rồi số khung. */
  List<SampleConsentFrameResponse> getFrames(Collection<Long> scanFileIds);

  /**
   * BR-66: cấp consent cho {@code filmLabId}. Khung đang có consent thì bỏ qua.
   *
   * @return số khung vừa được cấp
   */
  int grant(Long filmLabId, Long grantedByAccountId, Collection<Long> scanFileIds);

  /** BR-66: thu hồi consent. Khung chưa có consent thì bỏ qua. */
  void revoke(Collection<Long> scanFileIds);

  /**
   * Ảnh mẫu của lab: khung có consent đang hiệu lực, cấp mới nhất trước. Dựng trực tiếp từ consent
   * nên thu hồi là mất ngay.
   *
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code LAB_NOT_FOUND} (404)
   */
  PageResponse<LabSampleResponse> getLabSamples(Long filmLabId, Pageable pageable);
}
