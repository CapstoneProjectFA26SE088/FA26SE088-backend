package com.fa26se088.filmlink.dto.machine.response;

/** Công suất và số cuộn đã xếp trong ngày của một cặp quy trình và khổ phim (UC73). */
public record ProcessFormatCapacityResponse(
    Long filmProcessId,
    String filmProcessName,
    Long filmFormatId,
    String filmFormatName,
    int capacityRolls,
    int allocatedRolls) {}
