package com.fa26se088.filmlink.service.masterdata.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.entity.masterdata.FilmFormat;
import com.fa26se088.filmlink.entity.masterdata.FilmProcess;
import com.fa26se088.filmlink.entity.masterdata.FilmStock;
import com.fa26se088.filmlink.entity.masterdata.ServiceType;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.masterdata.MasterdataMapper;
import com.fa26se088.filmlink.repository.masterdata.FilmFormatRepository;
import com.fa26se088.filmlink.repository.masterdata.FilmProcessRepository;
import com.fa26se088.filmlink.repository.masterdata.FilmStockRepository;
import com.fa26se088.filmlink.repository.masterdata.ServiceTypeRepository;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class MasterdataAdminServiceImplTest {

  @Mock private FilmProcessRepository filmProcessRepository;
  @Mock private FilmFormatRepository filmFormatRepository;
  @Mock private ServiceTypeRepository serviceTypeRepository;
  @Mock private FilmStockRepository filmStockRepository;
  @Mock private MasterdataUsageReader masterdataUsageReader;
  @Mock private MasterdataMapper masterdataMapper;
  @Mock private AuditLogService auditLogService;

  private MasterdataAdminServiceImpl service;

  @BeforeEach
  void setUp() {
    service =
        new MasterdataAdminServiceImpl(
            filmProcessRepository,
            filmFormatRepository,
            serviceTypeRepository,
            filmStockRepository,
            masterdataUsageReader,
            masterdataMapper,
            auditLogService);
  }

  @Test
  @DisplayName("P14-01 deleteFilmProcess throws 422 MASTERDATA_IN_USE with usages when referenced")
  void deleteFilmProcess_whenReferenced_throwsMasterdataInUseWithUsages() {
    FilmProcess process = new FilmProcess();
    ReflectionTestUtils.setField(process, "id", 1L);
    process.setCode("C41");
    process.setDisplayName("C-41");
    process.setStatus(CatalogStatus.ACTIVE);
    List<Map<String, Object>> usages =
        List.of(
            Map.of("table", "film_stocks", "count", 3L),
            Map.of("table", "service_packages", "count", 2L));
    when(filmProcessRepository.findById(1L)).thenReturn(Optional.of(process));
    when(masterdataUsageReader.findFilmProcessUsages(1L)).thenReturn(usages);

    assertThatThrownBy(() -> service.deleteFilmProcess(1L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.MASTERDATA_IN_USE);
              assertThat(ex.getProperties()).containsEntry("usages", usages);
            });

    verify(filmProcessRepository, never()).delete(process);
    verify(auditLogService)
        .recordSuccess(
            argThat(
                entry ->
                    entry.action() == AuditAction.MASTERDATA_DELETE_REJECTED
                        && entry.targetType() == AuditTargetType.FILM_PROCESS));
  }

  @Test
  @DisplayName("P14-02 deleteFilmFormat throws 422 MASTERDATA_IN_USE with usages when referenced")
  void deleteFilmFormat_whenReferenced_throwsMasterdataInUseWithUsages() {
    FilmFormat format = new FilmFormat();
    ReflectionTestUtils.setField(format, "id", 2L);
    format.setCode("135");
    format.setDisplayName("35mm");
    format.setStatus(CatalogStatus.ACTIVE);
    List<Map<String, Object>> usages = List.of(Map.of("table", "film_rolls", "count", 5L));
    when(filmFormatRepository.findById(2L)).thenReturn(Optional.of(format));
    when(masterdataUsageReader.findFilmFormatUsages(2L)).thenReturn(usages);

    assertThatThrownBy(() -> service.deleteFilmFormat(2L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.MASTERDATA_IN_USE);
              assertThat(ex.getProperties()).containsEntry("usages", usages);
            });

    verify(filmFormatRepository, never()).delete(format);
  }

  @Test
  @DisplayName("P14-03 deleteServiceType throws 422 MASTERDATA_IN_USE with usages when referenced")
  void deleteServiceType_whenReferenced_throwsMasterdataInUseWithUsages() {
    ServiceType serviceType = new ServiceType();
    ReflectionTestUtils.setField(serviceType, "id", 3L);
    serviceType.setCode("DEV_SCAN");
    serviceType.setDisplayName("Tráng & Scan");
    serviceType.setStatus(CatalogStatus.ACTIVE);
    List<Map<String, Object>> usages = List.of(Map.of("table", "service_packages", "count", 4L));
    when(serviceTypeRepository.findById(3L)).thenReturn(Optional.of(serviceType));
    when(masterdataUsageReader.findServiceTypeUsages(3L)).thenReturn(usages);

    assertThatThrownBy(() -> service.deleteServiceType(3L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.MASTERDATA_IN_USE);
              assertThat(ex.getProperties()).containsEntry("usages", usages);
            });

    verify(serviceTypeRepository, never()).delete(serviceType);
  }

  @Test
  @DisplayName("P14-04 deleteFilmStock throws 422 MASTERDATA_IN_USE with usages when referenced")
  void deleteFilmStock_whenReferenced_throwsMasterdataInUseWithUsages() {
    FilmProcess process = new FilmProcess();
    ReflectionTestUtils.setField(process, "id", 1L);
    FilmStock stock = new FilmStock();
    ReflectionTestUtils.setField(stock, "id", 4L);
    stock.setStockName("Gold 200");
    stock.setManufacturer("Kodak");
    stock.setIso((short) 200);
    stock.setDefaultFilmProcess(process);
    stock.setStatus(CatalogStatus.ACTIVE);
    List<Map<String, Object>> usages = List.of(Map.of("table", "image_analyses", "count", 1L));
    when(filmStockRepository.findById(4L)).thenReturn(Optional.of(stock));
    when(masterdataUsageReader.findFilmStockUsages(4L)).thenReturn(usages);

    assertThatThrownBy(() -> service.deleteFilmStock(4L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> {
              assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.MASTERDATA_IN_USE);
              assertThat(ex.getProperties()).containsEntry("usages", usages);
            });

    verify(filmStockRepository, never()).delete(stock);
  }

  @Test
  @DisplayName("P14-05 deleteFilmFormat deletes entity when no table references it")
  void deleteFilmFormat_whenUnused_deletesCleanly() {
    FilmFormat format = new FilmFormat();
    ReflectionTestUtils.setField(format, "id", 99L);
    format.setCode("UNUSED_FMT");
    format.setDisplayName("Unused Format");
    format.setStatus(CatalogStatus.ACTIVE);
    when(filmFormatRepository.findById(99L)).thenReturn(Optional.of(format));
    when(masterdataUsageReader.findFilmFormatUsages(99L)).thenReturn(List.of());

    service.deleteFilmFormat(99L);

    verify(filmFormatRepository).delete(format);
  }
}
