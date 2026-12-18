package com.fa26se088.filmlink.dto.community.request;

import jakarta.validation.constraints.Size;

/**
 * UC39: phần {@code data} khi đăng bài và body khi sửa bài (sửa thay toàn bộ các trường này; trường
 * không gửi hoặc {@code null} là xoá giá trị). Mọi trường đều tuỳ chọn.
 *
 * @param filmLabId lab đã dùng; bài của Film Lab Owner bỏ qua giá trị này, luôn là lab của mình
 */
public record SaveFeedPostRequest(
    @Size(max = 2000, message = "Mô tả tối đa 2000 ký tự.") String caption,
    Long filmStockId,
    @Size(max = 100, message = "Tên phim tối đa 100 ký tự.") String filmStockNameText,
    @Size(max = 100, message = "Tên máy ảnh tối đa 100 ký tự.") String camera,
    Long filmLabId) {}
