package com.fa26se088.filmlink.dto.machine.response;

import com.fa26se088.filmlink.entity.machine.enums.ScheduleChangeChoice;
import com.fa26se088.filmlink.entity.machine.enums.ScheduleChangeStep;
import java.time.Instant;

/**
 * Chi tiết một lần thay đổi ngày hẹn trả gắn trong dữ liệu đơn hàng cho Chủ Lab và Photographer
 * (TC022, TC023, UC71, UC72).
 *
 * @param id ID bản ghi thay đổi lịch
 * @param serviceOrderId ID đơn hàng dịch vụ
 * @param machineIncidentId ID sự cố máy gây ra thay đổi lịch
 * @param stepApplied bước xử lý đã áp dụng (ví dụ {@code RESCHEDULED})
 * @param oldPromisedAt thời điểm hẹn trả cũ
 * @param newPromisedAt thời điểm hẹn trả mới
 * @param requiresResponse {@code true} nếu ngày mới vượt quá cam kết dịch vụ và cần khách phản hồi
 * @param responseDueAt hạn phản hồi 48 giờ của khách hàng (null nếu không yêu cầu phản hồi)
 * @param customerChoice lựa chọn khách hàng đã gửi ({@code WAIT}, {@code CANCEL}, {@code TRANSFER}
 *     hoặc null nếu chưa phản hồi)
 * @param customerResponseStatus trạng thái phản hồi chuẩn hóa: {@code NOT_REQUIRED}, {@code
 *     PENDING}, {@code WAIT}, {@code CANCEL}, hoặc {@code TRANSFER}
 * @param customerNote ghi chú của khách hàng khi phản hồi
 * @param respondedAt thời điểm khách hàng phản hồi (null nếu chưa phản hồi)
 * @param createdAt thời điểm ghi nhận thay đổi lịch
 */
public record OrderScheduleChangeResponse(
    Long id,
    Long serviceOrderId,
    Long machineIncidentId,
    ScheduleChangeStep stepApplied,
    Instant oldPromisedAt,
    Instant newPromisedAt,
    boolean requiresResponse,
    Instant responseDueAt,
    ScheduleChangeChoice customerChoice,
    String customerResponseStatus,
    String customerNote,
    Instant respondedAt,
    Instant createdAt) {}
