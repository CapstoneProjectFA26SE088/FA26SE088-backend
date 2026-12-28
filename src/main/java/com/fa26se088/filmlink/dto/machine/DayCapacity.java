package com.fa26se088.filmlink.dto.machine;

import java.time.LocalDate;
import java.util.List;

/**
 * Công suất một ngày của lab, tính bằng đúng cách xếp lịch đơn hàng (UC73, BR-59, BR-61).
 *
 * @param date ngày làm việc theo giờ Việt Nam
 * @param workingDay lab mở cửa trong ngày; {@code false} thì mọi công suất bằng 0
 * @param capacityRolls số cuộn xử lý được, đã trừ thời gian sự cố
 * @param expressCapacityRolls phần của {@code capacityRolls} mà đơn Express được dùng
 * @param reducedByIncident có máy mất công suất trong ngày do sự cố đang mở
 * @param groups công suất theo từng cặp quy trình và khổ phim
 */
public record DayCapacity(
    LocalDate date,
    boolean workingDay,
    int capacityRolls,
    int expressCapacityRolls,
    boolean reducedByIncident,
    List<GroupCapacity> groups) {

  /**
   * Công suất của một cặp quy trình và khổ phim.
   *
   * @param affectedByIncident có máy tráng <b>hoặc</b> máy scan phục vụ cặp này mất công suất do sự
   *     cố, kể cả khi lịch chỉ xem một loại máy
   */
  public record GroupCapacity(
      Long filmProcessId, Long filmFormatId, int capacityRolls, boolean affectedByIncident) {}
}
