package com.fa26se088.filmlink.service.marketplace.pricing;

import com.fa26se088.filmlink.dto.marketplace.pricing.response.OfferEvaluationResponse;
import com.fa26se088.filmlink.dto.marketplace.pricing.response.ReferencePriceSnapshotResponse;
import com.fa26se088.filmlink.security.AuthenticatedAccount;

/**
 * Service điều phối FilmLink Reference Price Engine (V4.0 — Layer 1 đến Layer 4).
 *
 * <p>Mọi giá gợi ý và cảnh báo đều mang tính tham vấn ({@code block = false}); tuyệt đối không tự
 * động ghi đè {@code agreed_price_vnd} hoặc chặn luồng thương lượng UC47.
 */
public interface ReferencePriceEngineService {

  /**
   * Đánh giá giá tham khảo cho một thiết bị ký gửi đã có biên bản kiểm định {@code ACCEPTED}
   * (UC46 -> UC47, BR-51), lưu bản chụp bất biến {@code reference_price_snapshots} và trả về DTO.
   */
  ReferencePriceSnapshotResponse evaluateForItem(Long consignmentItemId);

  /**
   * Đánh giá giá tham khảo cho thiết bị ký gửi thuộc Film Lab của chủ tài khoản đang đăng nhập
   * (UC46 -> UC47, BR-51).
   */
  ReferencePriceSnapshotResponse evaluateForLabItem(
      Long consignmentItemId, AuthenticatedAccount ownerAccount);

  /**
   * Đối chiếu mức giá đề xuất (UC47) với một {@code reference_price_snapshots} đã lưu để tích lũy
   * thẻ quy tắc không chặn ({@code PR-01}..{@code PR-10}).
   */
  OfferEvaluationResponse evaluateOfferAgainstSnapshot(Long snapshotId, Long proposedPriceVnd);

  /** Truy xuất một bản chụp giá tham khảo bất biến theo {@code snapshotId}. */
  ReferencePriceSnapshotResponse getSnapshot(Long snapshotId);

  /**
   * Truy xuất bản chụp giá tham khảo bất biến theo {@code snapshotId} sau khi xác thực quyền sở hữu
   * Film Lab (UC47).
   */
  ReferencePriceSnapshotResponse getSnapshotForLab(
      Long snapshotId, AuthenticatedAccount ownerAccount);
}
