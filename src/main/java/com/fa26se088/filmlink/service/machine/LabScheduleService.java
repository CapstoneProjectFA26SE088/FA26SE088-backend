package com.fa26se088.filmlink.service.machine;

import com.fa26se088.filmlink.dto.machine.request.LabScheduleFilter;
import com.fa26se088.filmlink.dto.machine.response.LabScheduleOrderResponse;
import com.fa26se088.filmlink.dto.machine.response.LabScheduleResponse;
import java.time.LocalDate;
import java.util.List;

/** Lịch công suất máy và hàng đợi của lab (UC73, SCR-72). Chỉ đọc. */
public interface LabScheduleService {

  /**
   * Lịch công suất từng ngày của lab thuộc chủ lab đang đăng nhập.
   *
   * @param from ngày đầu tiên; {@code null} = hôm nay theo giờ Việt Nam
   * @param days số ngày, 1–14
   */
  LabScheduleResponse getMySchedule(
      Long ownerAccountId, LocalDate from, int days, LabScheduleFilter filter);

  /**
   * Các phần việc được xếp vào một ngày: Express trước, cùng hạng thì đơn nhận phim trước đứng
   * trước (BR-61).
   */
  List<LabScheduleOrderResponse> getMyScheduledOrders(
      Long ownerAccountId, LocalDate date, LabScheduleFilter filter);
}
