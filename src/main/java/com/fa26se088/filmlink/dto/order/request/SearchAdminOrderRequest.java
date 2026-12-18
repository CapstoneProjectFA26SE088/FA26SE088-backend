package com.fa26se088.filmlink.dto.order.request;

import com.fa26se088.filmlink.dto.common.validation.InstantRange;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.utils.PageableUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/**
 * UC56 (N-11): bộ lọc danh sách đơn của Admin, nhận qua query string.
 *
 * @param status một hoặc nhiều trạng thái; bỏ trống = mọi trạng thái
 * @param q tìm gần đúng theo mã đơn, email hoặc tên Photographer; chuỗi trắng = không tìm
 * @param from {@code createdAt >= from}
 * @param to {@code createdAt < to}
 * @param sort {@code createdAt}: mới nhất trước; {@code promisedReturnAt}: hẹn trả sớm nhất trước,
 *     đơn chưa có ngày hẹn ở cuối
 */
public record SearchAdminOrderRequest(
    List<ServiceOrderStatus> status,
    @Positive Long labId,
    @Size(min = 2, max = 100) @Pattern(regexp = "[^\\x00]*", message = "Chứa ký tự không hợp lệ.")
        String q,
    @InstantRange Instant from,
    @InstantRange Instant to,
    Boolean overdueOnly,
    @Min(0) @Max(PageableUtils.MAX_PAGE) Integer page,
    @Min(1) @Max(100) Integer size,
    @Pattern(
            regexp = SORT_CREATED_AT + "|" + SORT_PROMISED_RETURN_AT,
            message = "Chỉ nhận createdAt hoặc promisedReturnAt.")
        @Schema(allowableValues = {SORT_CREATED_AT, SORT_PROMISED_RETURN_AT})
        String sort) {

  public static final String SORT_CREATED_AT = "createdAt";
  public static final String SORT_PROMISED_RETURN_AT = "promisedReturnAt";

  /** FE gửi tham số rỗng ({@code ?q=&sort=}) thì coi như không gửi. */
  public SearchAdminOrderRequest {
    q = q == null || q.isBlank() ? null : q.strip();
    sort = sort == null || sort.isBlank() ? null : sort;
  }
}
