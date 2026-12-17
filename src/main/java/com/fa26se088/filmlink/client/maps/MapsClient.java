package com.fa26se088.filmlink.client.maps;

import java.util.List;
import java.util.Optional;

/**
 * N-01, N-02: dịch vụ bản đồ bên ngoài. Service chỉ biết interface này; URL, key và định dạng
 * response của nhà cung cấp nằm trong implementation.
 *
 * <p>Mọi lỗi gọi API đều là {@link MapsClientException}. Không có kết quả không phải là lỗi: trả
 * {@link Optional#empty()} hoặc danh sách rỗng.
 */
public interface MapsClient {

  /** Đã có API key để gọi nhà cung cấp hay chưa. */
  boolean isConfigured();

  /** Địa chỉ văn bản → địa điểm khớp nhất. */
  Optional<MapsPlace> geocode(String address);

  /** Toạ độ → địa điểm khớp nhất. */
  Optional<MapsPlace> reverse(double latitude, double longitude);

  /** Gợi ý địa chỉ khi gõ (N-01). Danh sách theo thứ tự của nhà cung cấp, chưa cắt theo limit. */
  List<MapsSuggestion> autocomplete(AutocompleteQuery query);

  /**
   * Chi tiết địa điểm theo {@code placeId} (N-02).
   *
   * @param sessionToken phiên gõ địa chỉ, có thể {@code null}
   */
  Optional<MapsPlace> placeDetail(String placeId, String sessionToken);

  /**
   * Yêu cầu gợi ý địa chỉ.
   *
   * @param input phần địa chỉ người dùng đã gõ
   * @param sessionToken phiên gõ địa chỉ, có thể {@code null}
   * @param latitude vĩ độ để ưu tiên kết quả gần; {@code null} cùng lúc với {@code longitude}
   * @param longitude kinh độ để ưu tiên kết quả gần; {@code null} cùng lúc với {@code latitude}
   */
  record AutocompleteQuery(String input, String sessionToken, Double latitude, Double longitude) {}

  /** Một địa điểm. {@code province}, {@code district}, {@code ward} có thể {@code null}. */
  record MapsPlace(
      String formattedAddress,
      double latitude,
      double longitude,
      String placeId,
      String province,
      String district,
      String ward) {}

  /** Một gợi ý địa chỉ, chưa có toạ độ. {@code secondaryText} có thể {@code null}. */
  record MapsSuggestion(
      String placeId, String description, String mainText, String secondaryText) {}
}
