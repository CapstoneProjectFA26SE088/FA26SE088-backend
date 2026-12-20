package com.fa26se088.filmlink.dto.order.request;

import com.fa26se088.filmlink.dto.common.validation.InstantRange;
import com.fa26se088.filmlink.entity.machine.enums.ServiceTier;
import com.fa26se088.filmlink.entity.order.enums.FilmHandoverMethod;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.utils.PhoneUtils;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * UC20: body chung cho báo giá ({@code POST /api/v1/orders/quote}) và tạo đơn ({@code POST
 * /api/v1/orders}). Giới hạn độ dài khớp cột của {@code service_orders}.
 *
 * <p>Service kiểm thêm: {@code idempotencyKey} bắt buộc khi tạo đơn (báo giá thì bỏ qua); PICKUP
 * bắt buộc địa chỉ, quận, tỉnh, số điện thoại và khung giờ lấy {@code start < end}; các phương án
 * chưa hỗ trợ (PARCEL_SHIPPING, COD) bị từ chối 422. EXPRESS (BR-61) cần lab nhận Express (422) và
 * còn suất trong khoảng ngày cam kết (409).
 *
 * @param idempotencyKey NFR-REL-02: gửi lại cùng khoá thì trả đơn đã tạo, không tạo đơn mới
 * @param customerPhone nhận cả dạng có khoảng trắng, dấu chấm, gạch ngang, ngoặc hoặc {@code +84};
 *     lưu dạng {@code 0901234567}
 * @param rolls 1–20 cuộn (UC20)
 * @param printLines BR-63: tối đa 20 dòng in; {@code null} hoặc rỗng = không in
 * @param profile UC77, BR-71: profile scan + in đã xác nhận; {@code null} = không dùng profile. Báo
 *     giá bỏ qua (BR-63)
 */
public record CreateServiceOrderRequest(
    UUID idempotencyKey,
    @NotNull Long filmLabId,
    @NotNull ServiceTier serviceTier,
    @NotNull FilmHandoverMethod filmHandoverMethod,
    @NotNull PaymentMethod paymentMethod,
    @Size(max = 500) String specialRequest,
    @Size(max = 255) String customerAddressLine,
    @Size(max = 100) String customerDistrict,
    @Size(max = 100) String customerProvince,
    @Pattern(
            regexp = PhoneUtils.VN_PHONE_REGEX,
            message = "Số điện thoại phải là số Việt Nam: 0 hoặc +84 và 9–10 chữ số.")
        String customerPhone,
    @InstantRange Instant pickupWindowStartAt,
    @InstantRange Instant pickupWindowEndAt,
    @NotNull @Size(min = 1, max = 20) List<@NotNull @Valid FilmRollRequest> rolls,
    @Size(max = 20) List<@NotNull @Valid PrintLineRequest> printLines,
    @Valid ConfirmedProfileRequest profile) {

  /** HD-02: chuẩn hoá số điện thoại trước khi Bean Validation kiểm và service lưu. */
  public CreateServiceOrderRequest {
    customerPhone = PhoneUtils.normalizeVn(customerPhone);
  }
}
