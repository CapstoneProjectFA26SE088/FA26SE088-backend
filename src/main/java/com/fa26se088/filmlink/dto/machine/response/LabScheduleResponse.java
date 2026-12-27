package com.fa26se088.filmlink.dto.machine.response;

import java.time.LocalDate;
import java.util.List;

/**
 * Lịch công suất của lab (UC73).
 *
 * @param from ngày đầu tiên (giờ Việt Nam)
 * @param days số ngày trong {@code items}
 * @param expressDailyCapPercent BR-61: phần công suất tối đa mỗi ngày cho đơn Express (%); {@code
 *     null} = không giới hạn
 * @param items mỗi ngày một phần tử, kể cả ngày nghỉ
 */
public record LabScheduleResponse(
    LocalDate from, int days, Integer expressDailyCapPercent, List<LabScheduleDayResponse> items) {}
