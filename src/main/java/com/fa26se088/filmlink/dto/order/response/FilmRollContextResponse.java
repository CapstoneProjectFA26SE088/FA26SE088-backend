package com.fa26se088.filmlink.dto.order.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/**
 * UC20, UC22 (N-05): thông tin đầy đủ của một cuộn phim để hiển thị, không cần tra danh mục theo
 * id. Cùng một nội dung cho báo giá, tạo đơn và chi tiết đơn.
 *
 * @param displayName {@code "{hãng} {tên}"} nếu có trong danh mục, ngược lại đúng chữ khách gõ
 * @param filmStock {@code null} khi khách gõ tên tự do
 * @param filmStockNameText tên khách gõ tự do; {@code null} khi chọn từ danh mục
 * @param format khổ phim, kể cả khi đã ngừng dùng
 * @param process quy trình lab sẽ tráng (theo gói), kể cả khi đã ngừng dùng
 * @param filmType bản chất của phim, không đổi khi tráng cross-process
 * @param filmTypeSource {@code filmType} suy ra từ dòng phim hay từ quy trình của gói
 * @param shootingIso ISO khách đã chụp; {@code null} nếu không khai báo
 * @param isoOffsetStops {@code log2(shootingIso / nominalIso)}, 1 chữ số thập phân; {@code null}
 *     khi thiếu một trong hai ISO
 * @param crossProcess quy trình của cuộn khác quy trình mặc định của dòng phim, gồm cả mức cần xác
 *     nhận ({@code CROSS_PROCESS}) và mức bị chặn ({@code INCOMPATIBLE_PROCESS}); tên tự do luôn
 *     {@code false} (không biết)
 * @param warnings cảnh báo, chỉ để hiển thị; rỗng nếu không có
 */
public record FilmRollContextResponse(
    @Schema(example = "Kodak Portra 400") String displayName,
    FilmRollStockResponse filmStock,
    String filmStockNameText,
    FilmRollCatalogItemResponse format,
    FilmRollCatalogItemResponse process,
    FilmType filmType,
    @Schema(example = "Phim âm bản màu") String filmTypeLabel,
    FilmTypeSource filmTypeSource,
    @Schema(example = "800") Short shootingIso,
    @Schema(example = "1") Short pushPullStops,
    @Schema(example = "Push +1") String pushPullLabel,
    @Schema(example = "1.0") BigDecimal isoOffsetStops,
    boolean crossProcess,
    List<FilmRollWarningResponse> warnings) {}
