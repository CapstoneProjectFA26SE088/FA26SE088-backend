package com.fa26se088.filmlink.dto.lab.response;

import java.util.List;

/**
 * UC18: một lab ứng viên cho domain ai xếp hạng gợi ý. Chỉ lab hiển thị công khai (BR-34: đã duyệt,
 * đang nhận đơn, đủ máy, có gói {@code ON_SALE}) và khớp bộ lọc khổ / quy trình.
 *
 * @param minPriceVnd giá thấp nhất trong các gói khớp bộ lọc
 * @param distanceKm khoảng cách (km) tới toạ độ đã gửi; {@code null} khi không gửi toạ độ
 * @param offers mọi cặp (khổ, quy trình) lab đang bán, không chỉ cặp khớp bộ lọc
 * @param averageRating điểm trung bình Lab Review đang hiển thị; {@code null} khi chưa có
 * @param reviewCount số Lab Review đang hiển thị
 * @param onTimeRate tỉ lệ trả đúng hạn 90 ngày (BR-43); {@code null} khi chưa đủ dữ liệu
 */
public record FilmLabCandidateResponse(
    Long id,
    String labName,
    String addressLine,
    String district,
    String province,
    Long minPriceVnd,
    Double distanceKm,
    List<FilmLabOfferResponse> offers,
    Double averageRating,
    long reviewCount,
    Double onTimeRate) {}
