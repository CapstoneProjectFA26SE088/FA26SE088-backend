package com.fa26se088.filmlink.dto.account.response;

/** Tóm tắt thông tin Film Lab gắn với tài khoản chủ lab (UC11). */
public record AdminAccountLabSummaryResponse(
    Long id, String labName, boolean acceptingOrders) {}
