package com.fa26se088.filmlink.dto.dashboard.response;

/** UC56 (A5): một lab trong bảng xếp hạng theo số đơn đóng trong kỳ. */
public record TopLabResponse(Long labId, String name, long closedOrders) {}
