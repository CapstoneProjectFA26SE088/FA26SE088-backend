package com.fa26se088.filmlink.dto.order.response;

/** UC56 (N-11): lab của đơn kèm chủ lab, trong chi tiết đơn của Admin. */
public record AdminOrderLabResponse(
    Long id, String name, Long ownerAccountId, String ownerEmail) {}
