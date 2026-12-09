package com.fa26se088.filmlink.service.ai.impl;

import com.fa26se088.filmlink.dto.ai.response.LabRecommendationResponse;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * Cache gợi ý lab trong bộ nhớ (UC18: 15 phút mỗi user, {@code RECOMMENDATION_CACHE_MINUTES}).
 * Không thêm thư viện: {@link ConcurrentHashMap} + thời điểm hết hạn, mục hết hạn được dọn mỗi lần
 * đọc. Mất khi khởi động lại app, không chia sẻ giữa nhiều instance (chấp nhận được: chỉ để giảm
 * chi phí LLM).
 */
final class LabRecommendationCache {

  private final ConcurrentHashMap<Key, Entry> entries = new ConcurrentHashMap<>();

  /**
   * Khoá cache: tài khoản + tham số đã chuẩn hoá (toạ độ làm tròn 3 chữ số ≈ 110 m, bán kính, bộ
   * lọc).
   */
  record Key(Long accountId, String params) {}

  private record Entry(LabRecommendationResponse response, Instant expiresAt) {}

  /** Kết quả còn hạn của {@code key}; dọn mọi mục đã hết hạn. */
  Optional<LabRecommendationResponse> get(Key key, Instant now) {
    entries.values().removeIf(entry -> !entry.expiresAt().isAfter(now));
    Entry entry = entries.get(key);
    return entry == null ? Optional.empty() : Optional.of(entry.response());
  }

  void put(Key key, LabRecommendationResponse response, Instant expiresAt) {
    entries.put(key, new Entry(response, expiresAt));
  }

  /**
   * Thay kết quả của {@code key} (ví dụ LLM trả lý do sau khi request đã dùng dự phòng), giữ nguyên
   * hạn. Mục không còn hoặc đã hết hạn thì bỏ qua.
   */
  void update(Key key, UnaryOperator<LabRecommendationResponse> change, Instant now) {
    entries.computeIfPresent(
        key,
        (ignored, entry) ->
            entry.expiresAt().isAfter(now)
                ? new Entry(change.apply(entry.response()), entry.expiresAt())
                : null);
  }
}
