package com.fa26se088.filmlink.repository.machine;

import com.fa26se088.filmlink.entity.machine.Machine;
import com.fa26se088.filmlink.entity.machine.enums.MachineStatus;
import com.fa26se088.filmlink.entity.machine.enums.MachineType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Truy vấn dữ liệu thiết bị máy tráng và máy scan của Film Lab (UC68, BR-57).
 */
public interface MachineRepository extends JpaRepository<Machine, Long> {

  List<Machine> findByFilmLabIdOrderByIdAsc(Long filmLabId);

  /** UC73: máy của lab kèm quy trình và khổ phim trong một câu truy vấn. */
  @Query(
      "select distinct m from Machine m left join fetch m.filmProcesses"
          + " left join fetch m.filmFormats where m.filmLabId = :filmLabId order by m.id")
  List<Machine> findWithCatalogByFilmLabId(@Param("filmLabId") Long filmLabId);

  /**
   * UC73: máy của lab kèm giờ hoạt động trong một câu truy vấn. Tách khỏi {@link
   * #findWithCatalogByFilmLabId} để {@code workingHours} (List) không bị nhân dòng; gọi trong cùng
   * transaction thì hai câu nạp vào cùng các entity.
   */
  @Query(
      "select distinct m from Machine m left join fetch m.workingHours"
          + " where m.filmLabId = :filmLabId order by m.id")
  List<Machine> findWithWorkingHoursByFilmLabId(@Param("filmLabId") Long filmLabId);

  Optional<Machine> findByIdAndFilmLabId(Long id, Long filmLabId);

  boolean existsByFilmLabIdAndMachineCodeIgnoreCase(Long filmLabId, String machineCode);

  boolean existsByFilmLabIdAndMachineTypeAndStatus(
      Long filmLabId, MachineType machineType, MachineStatus status);
}
