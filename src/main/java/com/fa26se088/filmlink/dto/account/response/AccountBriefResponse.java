package com.fa26se088.filmlink.dto.account.response;

/**
 * Thông tin tóm tắt của tài khoản cho domain tầng trên hiển thị danh sách/chi tiết mà không lộ dữ
 * liệu nhạy cảm.
 */
public record AccountBriefResponse(Long id, String fullName, String phoneNumber) {}
