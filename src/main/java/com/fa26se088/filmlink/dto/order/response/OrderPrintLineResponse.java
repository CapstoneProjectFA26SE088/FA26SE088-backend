package com.fa26se088.filmlink.dto.order.response;

import com.fa26se088.filmlink.dto.common.profile.PrintProfile;
import com.fa26se088.filmlink.dto.common.profile.ProfileSource;

/**
 * BR-63: một dòng in của đơn, giá đã chụp lúc tạo đơn.
 *
 * @param filmRollId {@code null} = in cho cả đơn
 * @param rollSequence số thứ tự cuộn tương ứng; {@code null} khi in cho cả đơn
 * @param billable tính lúc đọc, không lưu: {@code false} khi cuộn của dòng không nhận được / hỏng
 *     ({@code NOT_RECEIVED}, {@code DAMAGED}), hoặc dòng in cả đơn mà không còn cuộn nào dùng được
 * @param printProfile UC77, BR-71: giá trị in đã xác nhận lúc tạo đơn; {@code null} nếu không dùng
 * @param printProfileSource nguồn của {@code printProfile}; {@code null} nếu không dùng
 */
public record OrderPrintLineResponse(
    Long id,
    Long filmRollId,
    Short rollSequence,
    Long printSizeId,
    String code,
    String displayName,
    Short widthMm,
    Short heightMm,
    short quantity,
    long unitPriceVnd,
    long amountVnd,
    boolean billable,
    PrintProfile printProfile,
    ProfileSource printProfileSource) {}
