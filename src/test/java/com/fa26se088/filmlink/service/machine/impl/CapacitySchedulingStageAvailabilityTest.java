package com.fa26se088.filmlink.service.machine.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.machine.RollGroup;
import com.fa26se088.filmlink.entity.machine.Machine;
import com.fa26se088.filmlink.entity.machine.MachineWorkingHour;
import com.fa26se088.filmlink.entity.machine.enums.MachineStatus;
import com.fa26se088.filmlink.entity.machine.enums.MachineType;
import com.fa26se088.filmlink.entity.masterdata.FilmFormat;
import com.fa26se088.filmlink.entity.masterdata.FilmProcess;
import com.fa26se088.filmlink.repository.lab.FilmLabOpeningHourRepository;
import com.fa26se088.filmlink.repository.lab.FilmLabRepository;
import com.fa26se088.filmlink.repository.machine.MachineRepository;
import com.fa26se088.filmlink.repository.machine.OrderCapacityAllocationRepository;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class CapacitySchedulingStageAvailabilityTest {

  private static final Long LAB_ID = 10L;
  private static final Long PROCESS_C41 = 1L;
  private static final Long PROCESS_BW = 2L;
  private static final Long FORMAT_135 = 100L;
  private static final Long FORMAT_120 = 101L;

  @Mock private FilmLabRepository filmLabRepository;
  @Mock private FilmLabOpeningHourRepository filmLabOpeningHourRepository;
  @Mock private MachineRepository machineRepository;
  @Mock private OrderCapacityAllocationRepository allocationRepository;
  @Mock private JdbcTemplate jdbcTemplate;

  private CapacitySchedulingServiceImpl schedulingService;

  @BeforeEach
  void setUp() {
    schedulingService =
        new CapacitySchedulingServiceImpl(
            filmLabRepository,
            filmLabOpeningHourRepository,
            machineRepository,
            allocationRepository,
            jdbcTemplate);
  }

  @Test
  @DisplayName(
      "TC019: Máy tráng B&W duy nhất đang MAINTENANCE -> chặn DEVELOPING đơn B&W, vẫn cho đơn C-41")
  void findStageMachineUnavailabilityReason_processorMaintenance_blocksOnlyMatchingProcess() {
    Machine procC41 =
        configuredMachine(
            1L,
            MachineType.PROCESSOR,
            MachineStatus.ACTIVE,
            Set.of(PROCESS_C41),
            Set.of(FORMAT_135));
    Machine procBw =
        configuredMachine(
            2L,
            MachineType.PROCESSOR,
            MachineStatus.MAINTENANCE,
            Set.of(PROCESS_BW),
            Set.of(FORMAT_135));
    when(machineRepository.findByFilmLabIdOrderByIdAsc(LAB_ID))
        .thenReturn(List.of(procC41, procBw));

    Optional<String> bwReason =
        schedulingService.findStageMachineUnavailabilityReason(
            LAB_ID, MachineType.PROCESSOR, List.of(new RollGroup(PROCESS_BW, FORMAT_135, 1, 36)));
    assertThat(bwReason).isPresent();
    assertThat(bwReason.get()).contains("máy tráng");

    Optional<String> c41Reason =
        schedulingService.findStageMachineUnavailabilityReason(
            LAB_ID, MachineType.PROCESSOR, List.of(new RollGroup(PROCESS_C41, FORMAT_135, 1, 36)));
    assertThat(c41Reason).isEmpty();
  }

  @Test
  @DisplayName(
      "TC019: Một máy tráng DOWN nhưng có máy tráng dự phòng cùng quy trình & khổ phim đang ACTIVE"
          + " -> cho phép DEVELOPING")
  void findStageMachineUnavailabilityReason_backupActiveProcessor_allowsDeveloping() {
    Machine downProc =
        configuredMachine(
            1L, MachineType.PROCESSOR, MachineStatus.DOWN, Set.of(PROCESS_BW), Set.of(FORMAT_135));
    Machine backupProc =
        configuredMachine(
            2L,
            MachineType.PROCESSOR,
            MachineStatus.ACTIVE,
            Set.of(PROCESS_BW),
            Set.of(FORMAT_135));
    when(machineRepository.findByFilmLabIdOrderByIdAsc(LAB_ID))
        .thenReturn(List.of(downProc, backupProc));

    Optional<String> reason =
        schedulingService.findStageMachineUnavailabilityReason(
            LAB_ID, MachineType.PROCESSOR, List.of(new RollGroup(PROCESS_BW, FORMAT_135, 2, 36)));
    assertThat(reason).isEmpty();
  }

  @Test
  @DisplayName(
      "TC019: Máy scan hỗ trợ khổ phim đang DOWN hoặc MAINTENANCE -> chặn SCANNING; ACTIVE -> cho"
          + " phép")
  void findStageMachineUnavailabilityReason_scannerStatus_blocksWhenNotActive() {
    Machine scanner135Down =
        configuredMachine(
            3L, MachineType.SCANNER, MachineStatus.DOWN, Set.of(), Set.of(FORMAT_135));
    Machine scanner120Active =
        configuredMachine(
            4L, MachineType.SCANNER, MachineStatus.ACTIVE, Set.of(), Set.of(FORMAT_120));
    when(machineRepository.findByFilmLabIdOrderByIdAsc(LAB_ID))
        .thenReturn(List.of(scanner135Down, scanner120Active));

    Optional<String> scan135Reason =
        schedulingService.findStageMachineUnavailabilityReason(
            LAB_ID, MachineType.SCANNER, List.of(new RollGroup(PROCESS_C41, FORMAT_135, 1, 36)));
    assertThat(scan135Reason).isPresent();
    assertThat(scan135Reason.get()).contains("máy scan");

    Optional<String> scan120Reason =
        schedulingService.findStageMachineUnavailabilityReason(
            LAB_ID, MachineType.SCANNER, List.of(new RollGroup(PROCESS_C41, FORMAT_120, 1, 12)));
    assertThat(scan120Reason).isEmpty();
  }

  @Test
  @DisplayName(
      "Fixture machines không có workingHours/filmFormats: cho phép khi còn ACTIVE, chặn khi tất"
          + " cả MAINTENANCE/DOWN")
  void findStageMachineUnavailabilityReason_fixtureOnlyMachines_checksActiveByType() {
    Machine bareProcActive = bareMachine(1L, MachineType.PROCESSOR, MachineStatus.ACTIVE);
    Machine bareScannerMaintenance =
        bareMachine(2L, MachineType.SCANNER, MachineStatus.MAINTENANCE);
    when(machineRepository.findByFilmLabIdOrderByIdAsc(LAB_ID))
        .thenReturn(List.of(bareProcActive, bareScannerMaintenance));

    assertThat(
            schedulingService.findStageMachineUnavailabilityReason(
                LAB_ID,
                MachineType.PROCESSOR,
                List.of(new RollGroup(PROCESS_C41, FORMAT_135, 1, 36))))
        .isEmpty();

    assertThat(
            schedulingService.findStageMachineUnavailabilityReason(
                LAB_ID,
                MachineType.SCANNER,
                List.of(new RollGroup(PROCESS_C41, FORMAT_135, 1, 36))))
        .isPresent();
  }

  @Test
  @DisplayName(
      "TC014: Lab chỉ khai báo máy tráng C-41 (135) & scan (135) -> chặn đơn B&W hoặc khổ 120,"
          + " cho phép đơn C-41 (135)")
  void tc014_findOrderMachineUnavailabilityReason_rejectsUndeclaredProcessOrFormat() {
    Machine procC41 =
        configuredMachine(
            1L,
            MachineType.PROCESSOR,
            MachineStatus.ACTIVE,
            Set.of(PROCESS_C41),
            Set.of(FORMAT_135));
    Machine scanner135 =
        configuredMachine(
            2L, MachineType.SCANNER, MachineStatus.ACTIVE, Set.of(), Set.of(FORMAT_135));
    when(machineRepository.findByFilmLabIdOrderByIdAsc(LAB_ID))
        .thenReturn(List.of(procC41, scanner135));

    assertThat(
            schedulingService.findOrderMachineUnavailabilityReason(
                LAB_ID, List.of(new RollGroup(PROCESS_BW, FORMAT_135, 1, 36))))
        .isPresent()
        .get()
        .asString()
        .contains("máy tráng");

    assertThat(
            schedulingService.findOrderMachineUnavailabilityReason(
                LAB_ID, List.of(new RollGroup(PROCESS_C41, FORMAT_120, 1, 12))))
        .isPresent();

    assertThat(
            schedulingService.findOrderMachineUnavailabilityReason(
                LAB_ID, List.of(new RollGroup(PROCESS_C41, FORMAT_135, 2, 36))))
        .isEmpty();
  }

  @Test
  @DisplayName(
      "TC014: Máy tráng phù hợp đang DOWN -> chặn đặt đơn; máy đang MAINTENANCE -> vẫn cho đặt"
          + " đơn; thiếu máy scan khổ 120 -> chặn")
  void tc014_findOrderMachineUnavailabilityReason_handlesDownMaintenanceAndScannerFormat() {
    Machine procBwDown =
        configuredMachine(
            1L, MachineType.PROCESSOR, MachineStatus.DOWN, Set.of(PROCESS_BW), Set.of(FORMAT_135));
    Machine procC41Maint =
        configuredMachine(
            2L,
            MachineType.PROCESSOR,
            MachineStatus.MAINTENANCE,
            Set.of(PROCESS_C41),
            Set.of(FORMAT_135, FORMAT_120));
    Machine scanner135Only =
        configuredMachine(
            3L, MachineType.SCANNER, MachineStatus.ACTIVE, Set.of(), Set.of(FORMAT_135));
    when(machineRepository.findByFilmLabIdOrderByIdAsc(LAB_ID))
        .thenReturn(List.of(procBwDown, procC41Maint, scanner135Only));

    assertThat(
            schedulingService.findOrderMachineUnavailabilityReason(
                LAB_ID, List.of(new RollGroup(PROCESS_BW, FORMAT_135, 1, 36))))
        .isPresent()
        .get()
        .asString()
        .contains("máy tráng");

    assertThat(
            schedulingService.findOrderMachineUnavailabilityReason(
                LAB_ID, List.of(new RollGroup(PROCESS_C41, FORMAT_135, 1, 36))))
        .isEmpty();

    assertThat(
            schedulingService.findOrderMachineUnavailabilityReason(
                LAB_ID, List.of(new RollGroup(PROCESS_C41, FORMAT_120, 1, 12))))
        .isPresent()
        .get()
        .asString()
        .contains("máy scan");
  }

  private static Machine configuredMachine(
      Long id,
      MachineType type,
      MachineStatus status,
      Set<Long> processIds,
      Set<Long> formatIds) {
    Machine machine = bareMachine(id, type, status);
    Set<FilmProcess> processes =
        processIds.stream()
            .map(
                pid -> {
                  FilmProcess p = new FilmProcess();
                  ReflectionTestUtils.setField(p, "id", pid);
                  return p;
                })
            .collect(java.util.stream.Collectors.toSet());
    Set<FilmFormat> formats =
        formatIds.stream()
            .map(
                fid -> {
                  FilmFormat f = new FilmFormat();
                  ReflectionTestUtils.setField(f, "id", fid);
                  return f;
                })
            .collect(java.util.stream.Collectors.toSet());
    machine.setFilmProcesses(processes);
    machine.setFilmFormats(formats);

    MachineWorkingHour wh = new MachineWorkingHour();
    wh.setDayOfWeek((short) 1);
    wh.setClosed(false);
    wh.setOpensAt(LocalTime.of(8, 0));
    wh.setClosesAt(LocalTime.of(17, 0));
    machine.addWorkingHour(wh);
    return machine;
  }

  private static Machine bareMachine(Long id, MachineType type, MachineStatus status) {
    Machine machine = new Machine();
    ReflectionTestUtils.setField(machine, "id", id);
    machine.setFilmLabId(LAB_ID);
    machine.setMachineCode(type.name() + "-" + id);
    machine.setMachineType(type);
    machine.setCapacityPerHour(10);
    machine.setStatus(status);
    return machine;
  }
}
