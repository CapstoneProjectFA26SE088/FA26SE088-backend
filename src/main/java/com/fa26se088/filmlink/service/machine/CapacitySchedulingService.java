package com.fa26se088.filmlink.service.machine;

import com.fa26se088.filmlink.dto.machine.CapacityProposal;
import com.fa26se088.filmlink.dto.machine.CapacityRequest;
import com.fa26se088.filmlink.dto.machine.DayCapacity;
import com.fa26se088.filmlink.dto.machine.ExpressAvailability;
import com.fa26se088.filmlink.dto.machine.RollGroup;
import com.fa26se088.filmlink.entity.machine.enums.MachineType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * Dịch vụ tính toán công suất lab và xác nhận lịch hẹn trả đơn hàng (BR-58–BR-61, UC69).
 */
public interface CapacitySchedulingService {

  /**
   * Đề xuất ngày hẹn trả và phân bổ công suất dự kiến cho đơn hàng (Read-only, không ghi DB).
   *
   * @param request thông tin đơn hàng và các nhóm cuộn phim cần tính toán
   * @return kết quả đề xuất gồm tính khả thi, phân bổ ngày và ngày hẹn trả dự kiến
   */
  CapacityProposal propose(CapacityRequest request);

  /**
   * Khóa lịch hẹn trả chính thức và lưu phân bổ vào {@code order_capacity_allocations}.
   *
   * @param request thông tin đơn hàng cần khóa lịch
   * @param promisedReturnAt thời điểm hẹn trả chính thức được xác nhận
   * @return kết quả xác nhận lịch hẹn trả
   */
  CapacityProposal confirm(CapacityRequest request, Instant promisedReturnAt);

  /**
   * Kiểm tra phòng lab có máy tương thích đang ở trạng thái {@code ACTIVE} để thực hiện công đoạn
   * tráng ({@code PROCESSOR}) hoặc scan ({@code SCANNER}) cho toàn bộ nhóm cuộn phim đã nhận.
   *
   * @param filmLabId ID phòng lab
   * @param machineType loại máy cần kiểm tra ({@code PROCESSOR} hoặc {@code SCANNER})
   * @param groups danh sách nhóm cuộn phim {@code RECEIVED} của đơn
   * @return lý do không khả dụng nếu thiếu máy tương thích đang hoạt động; rỗng nếu đạt yêu cầu
   */
  default Optional<String> findStageMachineUnavailabilityReason(
      Long filmLabId, MachineType machineType, List<RollGroup> groups) {
    return Optional.empty();
  }

  /**
   * Kiểm tra phòng lab đã khai báo máy tráng ({@code PROCESSOR}) và máy scan ({@code SCANNER})
   * tương thích (không ở trạng thái {@code DOWN}) cho toàn bộ nhóm cuộn phim khi khách báo giá /
   * tạo đơn (TC014, UC20).
   *
   * @param filmLabId ID phòng lab
   * @param groups danh sách nhóm cuộn phim khách muốn đặt
   * @return lý do không hỗ trợ nếu thiếu máy tương thích hoặc máy đang {@code DOWN}; rỗng nếu hợp
   *     lệ
   */
  default Optional<String> findOrderMachineUnavailabilityReason(
      Long filmLabId, List<RollGroup> groups) {
    return Optional.empty();
  }

  /**
   * BR-61, UH-54: lab còn suất Express trong khoảng ngày cam kết cho các nhóm cuộn này không (báo
   * giá và tạo đơn UC20). Chỉ đọc: không ghi phân bổ, không giữ suất.
   *
   * @param filmLabId ID phòng lab
   * @param from thời điểm bắt đầu tính cam kết (lúc báo giá / tạo đơn)
   * @param groups các nhóm cuộn phim khách muốn đặt
   * @return tình trạng suất và hạn cam kết Express
   */
  ExpressAvailability checkExpressAvailability(
      Long filmLabId, Instant from, List<RollGroup> groups);

  /**
   * UC73, BR-59, BR-61: công suất từng ngày của lab, cùng cách tính với {@link #propose}. Chỉ đọc.
   * Trả về mọi cặp quy trình và khổ phim mà lab có cả máy tráng lẫn máy scan phục vụ, thoả bộ lọc.
   * Số câu truy vấn không phụ thuộc {@code days} hay số máy.
   *
   * @param filmLabId ID phòng lab
   * @param from ngày đầu tiên (giờ Việt Nam)
   * @param days số ngày cần xem
   * @param machineType chỉ xem công suất của một loại máy; {@code null} = min của hai loại
   * @param filmProcessId chỉ xem một quy trình; {@code null} = mọi quy trình
   * @param filmFormatId chỉ xem một khổ phim; {@code null} = mọi khổ
   * @return mỗi ngày một phần tử, theo thứ tự ngày
   * @throws com.fa26se088.filmlink.exception.BusinessException {@code LAB_MACHINES_NOT_READY} khi
   *     lab không có máy nào {@code ACTIVE}
   */
  default List<DayCapacity> getDailyCapacity(
      Long filmLabId,
      LocalDate from,
      int days,
      MachineType machineType,
      Long filmProcessId,
      Long filmFormatId) {
    return List.of();
  }

  /**
   * Nhả công suất: xoá toàn bộ {@code order_capacity_allocations} của đơn (đơn bị huỷ). Idempotent:
   * đơn không còn phân bổ nào thì không làm gì. Tham gia transaction đang mở của bên gọi.
   *
   * @param serviceOrderId ID đơn hàng dịch vụ
   */
  void release(Long serviceOrderId);
}

