package com.fa26se088.filmlink.service.machine;

import com.fa26se088.filmlink.dto.machine.response.OrderScheduleChangeResponse;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Dịch vụ xử lý phản hồi của khách hàng khi đơn hàng bị thay đổi ngày hẹn trả (UC72).
 */
public interface ScheduleChangeService {

  /**
   * Tiếp nhận câu trả lời của khách hàng cho thông báo dời lịch do sự cố máy.
   *
   * @param scheduleChangeId ID bản ghi thay đổi lịch hẹn trả
   * @param serviceOrderId ID đơn hàng dịch vụ
   * @param choice lựa chọn của khách hàng: WAIT (chờ), CANCEL (hủy hoàn tiền), TRANSFER (chuyển lab)
   * @param note ghi chú hoặc yêu cầu bổ sung từ khách hàng (có thể null)
   */
  void answer(Long scheduleChangeId, Long serviceOrderId, String choice, String note);

  /**
   * BR-62, UH-53: các lượt đổi lịch cần khách trả lời đã quá {@code response_due_at} mà chưa có
   * lựa chọn thì ghi {@code WAIT}, ghi audit {@code SCHEDULE_CHANGE_AUTO_ACCEPTED}, báo khách và
   * lab. Idempotent: lượt đã có lựa chọn không bị ghi lại.
   *
   * @return số lượt đổi lịch vừa được tự chấp nhận
   */
  default int autoAcceptOverdue() {
    return 0;
  }

  /**
   * Lấy toàn bộ lịch sử thay đổi lịch hẹn trả của một đơn hàng (mới nhất trước) (TC022, TC023).
   *
   * @param serviceOrderId ID đơn hàng dịch vụ
   * @return danh sách phiếu đổi lịch kèm trạng thái phản hồi của khách hàng
   */
  default List<OrderScheduleChangeResponse> getByServiceOrderId(Long serviceOrderId) {
    return List.of();
  }

  /**
   * Lấy gộp lịch sử thay đổi lịch hẹn trả cho nhiều đơn hàng theo {@code serviceOrderId} (tránh
   * N+1) (TC022, TC023).
   *
   * @param serviceOrderIds tập hợp ID đơn hàng dịch vụ
   * @return bản đồ {@code serviceOrderId ->} danh sách phiếu đổi lịch (mới nhất trước)
   */
  default Map<Long, List<OrderScheduleChangeResponse>> getByServiceOrderIds(
      Collection<Long> serviceOrderIds) {
    return Map.of();
  }
}

