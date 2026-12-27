package com.fa26se088.filmlink.service.machine.impl;

import com.fa26se088.filmlink.dto.machine.DayCapacity;
import com.fa26se088.filmlink.dto.machine.DayCapacity.GroupCapacity;
import com.fa26se088.filmlink.dto.machine.request.LabScheduleFilter;
import com.fa26se088.filmlink.dto.machine.response.LabScheduleDayResponse;
import com.fa26se088.filmlink.dto.machine.response.LabScheduleOrderResponse;
import com.fa26se088.filmlink.dto.machine.response.LabScheduleResponse;
import com.fa26se088.filmlink.dto.machine.response.ProcessFormatCapacityResponse;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.machine.enums.ServiceTier;
import com.fa26se088.filmlink.entity.masterdata.FilmFormat;
import com.fa26se088.filmlink.entity.masterdata.FilmProcess;
import com.fa26se088.filmlink.repository.masterdata.FilmFormatRepository;
import com.fa26se088.filmlink.repository.masterdata.FilmProcessRepository;
import com.fa26se088.filmlink.service.lab.LabAccessService;
import com.fa26se088.filmlink.service.machine.CapacitySchedulingService;
import com.fa26se088.filmlink.service.machine.LabScheduleService;
import com.fa26se088.filmlink.service.machine.impl.LabScheduleReader.ScheduledWork;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class LabScheduleServiceImpl implements LabScheduleService {

  private final LabAccessService labAccessService;
  private final CapacitySchedulingService capacitySchedulingService;
  private final LabScheduleReader labScheduleReader;
  private final FilmProcessRepository filmProcessRepository;
  private final FilmFormatRepository filmFormatRepository;
  private final Clock clock;

  @Override
  @Transactional(readOnly = true)
  public LabScheduleResponse getMySchedule(
      Long ownerAccountId, LocalDate from, int days, LabScheduleFilter filter) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    LocalDate firstDay =
        from != null ? from : LocalDate.now(clock.withZone(CapacitySchedulingEngine.VIETNAM_ZONE));

    List<DayCapacity> capacities = dailyCapacity(lab.getId(), firstDay, days, filter);
    Map<LocalDate, List<ScheduledWork>> workByDay =
        scheduledWork(lab.getId(), firstDay, firstDay.plusDays(days - 1L), filter).stream()
            .collect(Collectors.groupingBy(ScheduledWork::workDate));

    Set<ProcessFormat> pairs = new HashSet<>();
    capacities.forEach(day -> day.groups().forEach(group -> pairs.add(ProcessFormat.of(group))));
    workByDay.values().forEach(day -> day.forEach(work -> pairs.add(ProcessFormat.of(work))));
    CatalogNames names = loadNames(pairs);

    List<LabScheduleDayResponse> items =
        capacities.stream()
            .map(day -> toDay(day, workByDay.getOrDefault(day.date(), List.of()), names))
            .toList();
    Integer expressDailyCapPercent =
        lab.getExpressDailyCapPercent() == null ? null : lab.getExpressDailyCapPercent().intValue();
    return new LabScheduleResponse(firstDay, days, expressDailyCapPercent, items);
  }

  @Override
  @Transactional(readOnly = true)
  public List<LabScheduleOrderResponse> getMyScheduledOrders(
      Long ownerAccountId, LocalDate date, LabScheduleFilter filter) {
    FilmLab lab = labAccessService.requireOwnedLab(ownerAccountId);
    Predicate<ScheduledWork> atRisk =
        atRisk(dailyCapacity(lab.getId(), date, 1, filter).getFirst());
    List<ScheduledWork> works = scheduledWork(lab.getId(), date, date, filter);
    CatalogNames names =
        loadNames(works.stream().map(ProcessFormat::of).collect(Collectors.toSet()));
    return works.stream()
        .map(
            work ->
                new LabScheduleOrderResponse(
                    work.orderId(),
                    work.orderCode(),
                    work.serviceTier(),
                    work.rollCount(),
                    names.processes().get(work.filmProcessId()),
                    names.formats().get(work.filmFormatId()),
                    work.promisedReturnAt(),
                    atRisk.test(work)))
        .toList();
  }

  private List<DayCapacity> dailyCapacity(
      Long filmLabId, LocalDate from, int days, LabScheduleFilter filter) {
    return capacitySchedulingService.getDailyCapacity(
        filmLabId,
        from,
        days,
        filter.machineType(),
        filter.filmProcessId(),
        filter.filmFormatId());
  }

  private List<ScheduledWork> scheduledWork(
      Long filmLabId, LocalDate from, LocalDate to, LabScheduleFilter filter) {
    return labScheduleReader.findScheduledWork(
        filmLabId, from, to, filter.filmProcessId(), filter.filmFormatId(), clock.instant());
  }

  /**
   * UC73: đơn có nguy cơ trễ theo UH-14, hoặc đơn đang xử lý mà máy phục vụ dòng này mất công suất
   * do sự cố.
   */
  private static Predicate<ScheduledWork> atRisk(DayCapacity day) {
    Set<ProcessFormat> affected =
        day.groups().stream()
            .filter(GroupCapacity::affectedByIncident)
            .map(ProcessFormat::of)
            .collect(Collectors.toSet());
    return work ->
        work.atRisk() || (work.inProcessing() && affected.contains(ProcessFormat.of(work)));
  }

  private static LabScheduleDayResponse toDay(
      DayCapacity day, List<ScheduledWork> works, CatalogNames names) {
    int expressRolls = rolls(works, ServiceTier.EXPRESS);
    int standardRolls = rolls(works, ServiceTier.STANDARD);
    long atRiskOrders =
        works.stream().filter(atRisk(day)).map(ScheduledWork::orderId).distinct().count();
    return new LabScheduleDayResponse(
        day.date(),
        day.workingDay(),
        day.capacityRolls(),
        expressRolls + standardRolls,
        day.expressCapacityRolls(),
        expressRolls,
        standardRolls,
        day.reducedByIncident(),
        byProcessFormat(day, works, names),
        (int) atRiskOrders);
  }

  private static int rolls(List<ScheduledWork> works, ServiceTier tier) {
    return works.stream()
        .filter(work -> work.serviceTier() == tier)
        .mapToInt(ScheduledWork::rollCount)
        .sum();
  }

  /** Cặp đã xếp đơn nhưng lab không còn máy phục vụ (đổi cấu hình máy) vẫn hiện, công suất 0. */
  private static List<ProcessFormatCapacityResponse> byProcessFormat(
      DayCapacity day, List<ScheduledWork> works, CatalogNames names) {
    Map<ProcessFormat, Integer> allocated = new HashMap<>();
    works.forEach(work -> allocated.merge(ProcessFormat.of(work), work.rollCount(), Integer::sum));
    Map<ProcessFormat, Integer> capacity = new TreeMap<>();
    allocated.keySet().forEach(pair -> capacity.put(pair, 0));
    day.groups().forEach(group -> capacity.put(ProcessFormat.of(group), group.capacityRolls()));

    return capacity.entrySet().stream()
        .map(
            entry -> {
              ProcessFormat pair = entry.getKey();
              return new ProcessFormatCapacityResponse(
                  pair.filmProcessId(),
                  names.processes().get(pair.filmProcessId()),
                  pair.filmFormatId(),
                  names.formats().get(pair.filmFormatId()),
                  entry.getValue(),
                  allocated.getOrDefault(pair, 0));
            })
        .toList();
  }

  private CatalogNames loadNames(Collection<ProcessFormat> pairs) {
    Set<Long> processIds =
        pairs.stream().map(ProcessFormat::filmProcessId).collect(Collectors.toSet());
    Set<Long> formatIds =
        pairs.stream().map(ProcessFormat::filmFormatId).collect(Collectors.toSet());
    return new CatalogNames(
        filmProcessRepository.findAllById(processIds).stream()
            .collect(Collectors.toMap(FilmProcess::getId, FilmProcess::getDisplayName)),
        filmFormatRepository.findAllById(formatIds).stream()
            .collect(Collectors.toMap(FilmFormat::getId, FilmFormat::getDisplayName)));
  }

  private record CatalogNames(Map<Long, String> processes, Map<Long, String> formats) {}

  private record ProcessFormat(Long filmProcessId, Long filmFormatId)
      implements Comparable<ProcessFormat> {

    static ProcessFormat of(GroupCapacity group) {
      return new ProcessFormat(group.filmProcessId(), group.filmFormatId());
    }

    static ProcessFormat of(ScheduledWork work) {
      return new ProcessFormat(work.filmProcessId(), work.filmFormatId());
    }

    @Override
    public int compareTo(ProcessFormat other) {
      return Comparator.comparing(ProcessFormat::filmProcessId)
          .thenComparing(ProcessFormat::filmFormatId)
          .compare(this, other);
    }
  }
}
