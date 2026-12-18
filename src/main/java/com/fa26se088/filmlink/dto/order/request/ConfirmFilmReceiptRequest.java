package com.fa26se088.filmlink.dto.order.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * UC23: part {@code data} (JSON) của {@code POST /api/v1/lab/orders/{id}/receipt}. Ảnh bằng chứng
 * gửi ở part {@code photos}.
 *
 * @param rolls mỗi cuộn đã khai báo của đơn đúng một lần
 * @param note ghi chú bàn giao, tối đa 500 ký tự
 * @param addedRolls UH-40: các cuộn nhận thêm (mỗi phần tử là một cuộn, tối đa 5); {@code null}
 *     hoặc rỗng = không thêm
 */
public record ConfirmFilmReceiptRequest(
    @NotEmpty(message = "Cần kết quả đếm của từng cuộn.")
        @Size(max = 25, message = "Một đơn tối đa 25 cuộn.")
        List<
                @NotNull(message = "Kết quả đếm của cuộn không được rỗng.") @Valid
                FilmRollReceiptRequest>
            rolls,
    @Size(max = 500, message = "Ghi chú tối đa 500 ký tự.") String note,
    @Size(max = 25, message = "Một đơn tối đa 25 cuộn.")
        List<@NotNull(message = "Cuộn thêm không được rỗng.") @Valid AddedFilmRollRequest>
            addedRolls) {}
