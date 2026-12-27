package com.fa26se088.filmlink.controller.machine;

import com.fa26se088.filmlink.dto.machine.request.LabScheduleFilter;
import com.fa26se088.filmlink.dto.machine.response.LabScheduleOrderResponse;
import com.fa26se088.filmlink.dto.machine.response.LabScheduleResponse;
import com.fa26se088.filmlink.entity.machine.enums.MachineType;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.service.machine.LabScheduleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Film Lab Owner xem lịch công suất máy và hàng đợi của lab mình (UC73, SCR-72). */
@RestController
@RequestMapping("/api/v1/film-labs/me/schedule")
@RequiredArgsConstructor
@PreAuthorize("hasRole('FILM_LAB_OWNER')")
@Tag(
    name = "Film Lab Schedule",
    description = "Lịch công suất máy và hàng đợi của Film Lab (UC73, SCR-72)")
public class LabScheduleController {

  private final LabScheduleService labScheduleService;

  @GetMapping
  @Operation(
      summary = "Lịch công suất từng ngày của lab, tối đa 14 ngày (UC73, BR-59, BR-61)",
      description =
          "from (yyyy-MM-dd) mặc định hôm nay theo giờ Việt Nam. Không có machineType: công suất ="
              + " min(máy tráng, máy scan); có machineType: công suất của riêng loại máy đó. Lỗi:"
              + " days ngoài 1-14 hoặc from sai định dạng -> 400 VALIDATION_ERROR; lab không có máy"
              + " ACTIVE -> 422 LAB_MACHINES_NOT_READY (MSG32); tài khoản chưa có lab -> 404"
              + " LAB_NOT_FOUND.")
  public LabScheduleResponse getMySchedule(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(defaultValue = "14") @Min(1) @Max(14) int days,
      @RequestParam(required = false) MachineType machineType,
      @RequestParam(required = false) Long filmProcessId,
      @RequestParam(required = false) Long filmFormatId,
      @AuthenticationPrincipal AuthenticatedAccount account) {
    return labScheduleService.getMySchedule(
        account.id(), from, days, new LabScheduleFilter(machineType, filmProcessId, filmFormatId));
  }

  @GetMapping("/{date}")
  @Operation(
      summary = "Các đơn được xếp vào một ngày của lab (UC73)",
      description =
          "Express trước, cùng hạng thì đơn nhận phim trước đứng trước. Đơn có nhiều quy trình hoặc"
              + " khổ phim trong ngày thì mỗi cặp là một dòng. atRisk = có nguy cơ trễ hẹn (UH-14)"
              + " hoặc đơn đang xử lý mà máy phục vụ dòng đó mất công suất do sự cố. Lỗi như API"
              + " lịch.")
  public List<LabScheduleOrderResponse> getMyScheduledOrders(
      @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
      @RequestParam(required = false) MachineType machineType,
      @RequestParam(required = false) Long filmProcessId,
      @RequestParam(required = false) Long filmFormatId,
      @AuthenticationPrincipal AuthenticatedAccount account) {
    return labScheduleService.getMyScheduledOrders(
        account.id(), date, new LabScheduleFilter(machineType, filmProcessId, filmFormatId));
  }
}
