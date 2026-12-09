package com.fa26se088.filmlink.dto.order.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * UC23, UH-40: một cuộn lab nhận thêm lúc nhận phim (khách gửi nhiều hơn số đã khai báo), cùng cấu
 * hình (gói, khổ, quy trình, tuỳ chọn scan, giá đã chụp) với một cuộn đã khai báo của đơn.
 *
 * @param sameAsRollId id cuộn đã khai báo của chính đơn này dùng làm mẫu
 * @param filmStockNameText tên dòng phim của cuộn thêm (tuỳ chọn); trống thì dùng dòng phim của
 *     cuộn mẫu
 */
public record AddedFilmRollRequest(
    @NotNull(message = "Thiếu sameAsRollId.") Long sameAsRollId,
    @Size(max = 100, message = "Tên dòng phim tối đa 100 ký tự.") String filmStockNameText) {}
