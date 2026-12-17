package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.dto.common.profile.ProfileSource;
import com.fa26se088.filmlink.dto.common.profile.ScanProfile;
import com.fa26se088.filmlink.entity.order.enums.FilmRollStatus;
import java.util.List;

/**
 * Một cuộn của Service Order, kèm giá đã chụp lúc tạo đơn. Tên dòng phim, khổ, quy trình và cảnh
 * báo nằm trong {@code film} (N-05); các trường id giữ lại cho client cũ.
 *
 * <p>{@code damageNote} và {@code damagePhotos} có giá trị khi cuộn ở trạng thái {@code DAMAGED}
 * (BR-26). Ba trường scan cuối (UC26, UC28) chỉ có giá trị theo người xem, còn lại {@code null}.
 *
 * @param damageNote mô tả tình trạng cuộn hỏng (BR-26); {@code null} nếu không hỏng
 * @param damagePhotos danh sách ảnh bằng chứng cuộn hỏng (link ký 15 phút); rỗng nếu không hỏng
 * @param archiveRollId Photographer: id cuộn trong Digital Film Archive, khi đơn đã giao scan
 * @param previewScanCount Film Lab Owner: số ảnh xem trước hiện hành của cuộn
 * @param fullResolutionLink Film Lab Owner: link file gốc đã kiểm (nếu đã gửi)
 * @param scanProfile UC77, BR-71: giá trị scan đã xác nhận lúc tạo đơn; {@code null} nếu không dùng
 * @param scanProfileSource nguồn của {@code scanProfile}; {@code null} nếu không dùng
 * @param film UC20, UC22 (N-05): thông tin đầy đủ của cuộn phim để hiển thị
 */
public record FilmRollResponse(
    Long id,
    Short rollSequence,
    Long filmStockId,
    String filmStockNameText,
    Long filmFormatId,
    Long filmProcessId,
    Long servicePackageId,
    Long servicePackageScanOptionId,
    Short exposureCount,
    Short shootingIso,
    Short pushPullStops,
    Long unitPriceVnd,
    Long scanOptionPriceVnd,
    Long pushPullSurchargeVnd,
    Long expressSurchargeVnd,
    FilmRollStatus status,
    String damageNote,
    List<FilmRollDamagePhotoResponse> damagePhotos,
    Long archiveRollId,
    Long previewScanCount,
    String fullResolutionLink,
    ScanProfile scanProfile,
    ProfileSource scanProfileSource,
    FilmRollContextResponse film) {}
