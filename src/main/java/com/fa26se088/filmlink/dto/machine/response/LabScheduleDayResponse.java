package com.fa26se088.filmlink.dto.machine.response;

import java.time.LocalDate;
import java.util.List;

/**
 * Một ngày trong lịch công suất của lab (UC73, BR-59, BR-61). Số cuộn tính theo bộ lọc của request.
 *
 * @param workingDay {@code false} = lab nghỉ, công suất 0
 * @param capacityRolls số cuộn xử lý được trong ngày, đã trừ thời gian sự cố máy
 * @param allocatedRolls số cuộn đã xếp vào ngày này
 * @param expressCapacityRolls phần công suất đơn Express được dùng
 * @param reducedByIncident có máy mất công suất trong ngày do sự cố đang mở
 * @param byProcessFormat công suất theo từng cặp quy trình và khổ phim; các cặp dùng chung máy nên
 *     tổng công suất các cặp có thể lớn hơn {@code capacityRolls}
 * @param atRiskOrderCount số đơn trong ngày có {@code atRisk = true}
 */
public record LabScheduleDayResponse(
    LocalDate date,
    boolean workingDay,
    int capacityRolls,
    int allocatedRolls,
    int expressCapacityRolls,
    int expressAllocatedRolls,
    int standardAllocatedRolls,
    boolean reducedByIncident,
    List<ProcessFormatCapacityResponse> byProcessFormat,
    int atRiskOrderCount) {}
