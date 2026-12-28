package com.fa26se088.filmlink.dto.machine.request;

import com.fa26se088.filmlink.entity.machine.enums.MachineType;

/**
 * Bộ lọc lịch công suất của lab (UC73); trường {@code null} = không lọc.
 *
 * @param machineType chỉ xem công suất máy tráng hoặc máy scan; không lọc đơn vì đơn nào cũng qua
 *     cả hai loại máy
 */
public record LabScheduleFilter(MachineType machineType, Long filmProcessId, Long filmFormatId) {}
