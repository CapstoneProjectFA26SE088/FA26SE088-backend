package com.fa26se088.filmlink.dto.lab.response;

import java.math.BigDecimal;
import java.util.List;

/**
 * Trang lab công khai (UC05): hồ sơ, giờ mở cửa (theo ngày), ảnh mẫu (link ký có hạn, NFR-PRI-02)
 * và bảng giá (gói {@code ON_SALE} có master data còn ACTIVE, rẻ trước). Không có thông tin liên hệ
 * ({@code contactEmail}, {@code contactPhone}) và các trường nội bộ của lab ({@code
 * qcBufferHours}, {@code expressDailyCapPercent}, trạng thái nhận đơn).
 *
 * <p>{@code printPrices} (BR-63): bảng giá in theo khổ còn ACTIVE, nhỏ trước; rỗng = lab không
 * nhận in.
 *
 * <p>{@code expressAvailable} (BR-61): lab có nhận hạng Express, tức {@code
 * expressSurchargePercent > 0}; chưa nói còn suất hay không (báo giá trả lời theo giỏ cuộn). {@code
 * expressSurchargePercent} (BR-63): phụ phí Express, % giá trị dịch vụ tráng/scan.
 * {@code expressCommitmentWorkingDays}: cam kết Express (ngày làm việc), giá trị riêng của lab, không
 * có thì mặc định nền tảng (như API so sánh).
 */
public record PublicFilmLabResponse(
    Long id,
    String labName,
    String description,
    String addressLine,
    String district,
    String province,
    BigDecimal latitude,
    BigDecimal longitude,
    List<FilmLabOpeningHourResponse> openingHours,
    List<FilmLabImageResponse> images,
    List<PublicServicePackageResponse> packages,
    List<PrintSizePriceResponse> printPrices,
    boolean expressAvailable,
    Short expressSurchargePercent,
    Integer expressCommitmentWorkingDays) {}
