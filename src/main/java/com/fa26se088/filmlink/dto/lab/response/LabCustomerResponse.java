package com.fa26se088.filmlink.dto.lab.response;

import java.time.Instant;

/**
 * Một khách trong danh sách khách hàng của lab (UC14). Mọi số liệu chỉ tính trên đơn của khách tại
 * lab này (BR-44); không có email.
 *
 * @param orderCount số đơn, kể cả đơn đã huỷ (bằng số dòng lịch sử đơn)
 * @param totalServiceValueVnd tổng giá chốt (chưa chốt thì giá tạm tính) của các đơn không bị huỷ
 * @param lastOrderAt ngày đặt đơn gần nhất
 * @param accountLocked tài khoản đang bị Admin khoá
 * @param contactPhone số điện thoại ghi trên đơn gần nhất; {@code null} khi đơn đó không có số (tự
 *     mang phim tới lab)
 */
public record LabCustomerResponse(
    Long accountId,
    String displayName,
    long orderCount,
    long totalServiceValueVnd,
    Instant lastOrderAt,
    boolean accountLocked,
    String contactPhone) {}
