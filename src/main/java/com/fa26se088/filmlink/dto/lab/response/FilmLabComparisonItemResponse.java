package com.fa26se088.filmlink.dto.lab.response;

import java.util.List;

/**
 * Một cột trong bảng so sánh lab (UC17). Chỉ dữ liệu công khai, không có liên hệ hay trường nội
 * bộ.
 *
 * @param distanceKm khoảng cách (km, 2 chữ số) tới toạ độ đã gửi; {@code null} khi không gửi toạ
 *     độ hoặc lab chưa có toạ độ
 * @param filmFormats khổ phim lab hỗ trợ (suy ra từ gói đang bán), theo {@code id}
 * @param filmProcesses quy trình lab hỗ trợ (suy ra từ gói đang bán), theo {@code id}
 * @param offers giá thấp nhất và thời gian trả ngắn nhất theo từng cặp (khổ, quy trình)
 * @param printAvailable lab có bảng giá in (BR-63)
 * @param standardTurnaroundDaysMin thời gian trả Standard ngắn nhất (ngày) trong các gói
 * @param standardTurnaroundDaysMax thời gian trả Standard dài nhất (ngày) trong các gói
 * @param expressCommitmentWorkingDays cam kết Express (ngày làm việc): giá trị riêng của lab, không
 *     có thì mặc định nền tảng {@code EXPRESS_COMMITMENT_WORKING_DAYS}
 * @param expressAvailable BR-61: lab có nhận hạng Express ({@code expressSurchargePercent > 0}); chưa
 *     nói còn suất hay không
 * @param expressSurchargePercent BR-63: phụ phí Express, % giá trị dịch vụ tráng/scan
 * @param averageRating điểm trung bình Lab Review đang hiển thị (1–5, 2 chữ số); {@code null} khi
 *     chưa có review
 * @param reviewCount số Lab Review đang hiển thị
 * @param onTimeRate tỉ lệ đơn trả đúng hạn 90 ngày gần nhất (0..1, BR-43); {@code null} khi dưới 3
 *     đơn đã tới hạn
 * @param acceptingOrders lab đang nhận đơn (luôn {@code true} vì lab không nhận đơn không hiển thị,
 *     BR-34)
 */
public record FilmLabComparisonItemResponse(
    Long id,
    String labName,
    String addressLine,
    String district,
    String province,
    Double distanceKm,
    List<CatalogRefResponse> filmFormats,
    List<CatalogRefResponse> filmProcesses,
    List<FilmLabOfferResponse> offers,
    boolean printAvailable,
    Short standardTurnaroundDaysMin,
    Short standardTurnaroundDaysMax,
    Integer expressCommitmentWorkingDays,
    boolean expressAvailable,
    Short expressSurchargePercent,
    Double averageRating,
    long reviewCount,
    Double onTimeRate,
    boolean acceptingOrders) {}
