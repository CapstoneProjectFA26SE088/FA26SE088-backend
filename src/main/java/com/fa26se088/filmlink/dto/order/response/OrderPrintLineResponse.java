package com.fa26se088.filmlink.dto.order.response;

/**
 * BR-63: một dòng in của đơn, giá đã chụp lúc tạo đơn.
 *
 * @param filmRollId {@code null} = in cho cả đơn
 * @param rollSequence số thứ tự cuộn tương ứng; {@code null} khi in cho cả đơn
 * @param billable tính lúc đọc, không lưu: {@code false} khi cuộn của dòng không nhận được / hỏng
 *     ({@code NOT_RECEIVED}, {@code DAMAGED}), hoặc dòng in cả đơn mà không còn cuộn nào dùng được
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
    boolean billable) {}
