package com.fa26se088.filmlink.dto.delivery.response;

/**
 * N-01: một gợi ý địa chỉ khi người dùng gõ. Chưa có toạ độ: FE gọi tiếp {@code
 * /geocoding/places/{placeId}} khi người dùng chọn.
 *
 * @param placeId mã địa điểm của dịch vụ bản đồ
 * @param description địa chỉ đầy đủ để hiển thị một dòng
 * @param mainText phần chính (số nhà, tên đường, tên địa điểm)
 * @param secondaryText phần phụ (phường/xã, tỉnh/thành), có thể {@code null}
 */
public record AddressSuggestionResponse(
    String placeId, String description, String mainText, String secondaryText) {}
