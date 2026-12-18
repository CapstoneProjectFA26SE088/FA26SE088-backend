package com.fa26se088.filmlink.service.lab.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.common.PageResponse;
import com.fa26se088.filmlink.dto.lab.request.SearchFilmLabRequest;
import com.fa26se088.filmlink.dto.lab.response.CatalogRefResponse;
import com.fa26se088.filmlink.dto.lab.response.FilmLabCandidateResponse;
import com.fa26se088.filmlink.dto.lab.response.FilmLabComparisonItemResponse;
import com.fa26se088.filmlink.dto.lab.response.FilmLabComparisonResponse;
import com.fa26se088.filmlink.dto.lab.response.FilmLabImageResponse;
import com.fa26se088.filmlink.dto.lab.response.FilmLabOfferResponse;
import com.fa26se088.filmlink.dto.lab.response.PublicFilmLabResponse;
import com.fa26se088.filmlink.dto.lab.response.PublicFilmLabSummaryResponse;
import com.fa26se088.filmlink.dto.lab.response.PublicServicePackageResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmFormatResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmProcessResponse;
import com.fa26se088.filmlink.dto.masterdata.response.ServiceTypeResponse;
import com.fa26se088.filmlink.entity.lab.FilmLab;
import com.fa26se088.filmlink.entity.lab.ServicePackage;
import com.fa26se088.filmlink.entity.lab.ServicePackageScanOption;
import com.fa26se088.filmlink.entity.lab.enums.ServicePackageStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.exception.GlobalExceptionHandler.FieldViolation;
import com.fa26se088.filmlink.mapper.lab.FilmLabMapper;
import com.fa26se088.filmlink.mapper.lab.ServicePackageMapper;
import com.fa26se088.filmlink.repository.lab.FilmLabImageRepository;
import com.fa26se088.filmlink.repository.lab.FilmLabOpeningHourRepository;
import com.fa26se088.filmlink.repository.lab.FilmLabRepository;
import com.fa26se088.filmlink.repository.lab.FilmLabRepository.PublicLabSearchRow;
import com.fa26se088.filmlink.repository.lab.ServicePackageRepository;
import com.fa26se088.filmlink.repository.lab.ServicePackageScanOptionRepository;
import com.fa26se088.filmlink.service.lab.FilmLabService;
import com.fa26se088.filmlink.service.lab.PrintPriceService;
import com.fa26se088.filmlink.service.lab.PublicFilmLabService;
import com.fa26se088.filmlink.service.lab.impl.LabPerformanceReader.LabPerformance;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PublicFilmLabServiceImpl implements PublicFilmLabService {

  /** CR-01: mặc định 20 dòng mỗi trang, tối đa 100 (khớp {@code spring.data.web.pageable}). */
  static final int DEFAULT_PAGE_SIZE = 20;

  static final int MAX_PAGE_SIZE = 100;

  private static final String SORT_DISTANCE = "distance";

  private final FilmLabRepository filmLabRepository;
  private final FilmLabOpeningHourRepository filmLabOpeningHourRepository;
  private final FilmLabImageRepository filmLabImageRepository;
  private final ServicePackageRepository servicePackageRepository;
  private final ServicePackageScanOptionRepository scanOptionRepository;
  private final FilmLabService filmLabService;
  private final MasterdataService masterdataService;
  private final StorageClient storageClient;
  private final FilmLabMapper filmLabMapper;
  private final ServicePackageMapper servicePackageMapper;
  private final PrintPriceService printPriceService;
  private final LabPerformanceReader labPerformanceReader;
  private final SystemParameterService systemParameterService;

  /** UC17: so sánh tối đa 3 lab cạnh nhau. */
  static final int COMPARE_MAX_LABS = 3;

  static final int COMPARE_MIN_LABS = 2;

  static final String COMPARE_TOO_MANY_MESSAGE = "Chỉ so sánh tối đa 3 Film Lab.";

  private static final double EARTH_RADIUS_KM = 6371.0;

  /**
   * UC17, BR-34: lab khớp nếu có ít nhất một gói {@code ON_SALE} khớp <b>tất cả</b> bộ lọc đã gửi;
   * giá của lab là giá thấp nhất trong các gói đó. Có {@code radiusKm} (1–50) thì chỉ lấy lab có
   * toạ độ và nằm trong bán kính (Haversine). {@code radiusKm} và {@code sort=distance} cần {@code
   * lat}, {@code lng}.
   *
   * <p>SQL lọc cờ nhận đơn, gói và khoảng cách; điều kiện máy (BR-57) lọc tiếp ở đây qua {@link
   * FilmLabService#isReadyToAcceptOrders} để chỉ có một chỗ định nghĩa "lab sẵn sàng nhận đơn"
   * (bảng {@code machines} thuộc domain machine). Vì vậy phân trang làm sau bước lọc, trên bộ nhớ.
   */
  @Override
  @Transactional(readOnly = true)
  public PageResponse<PublicFilmLabSummaryResponse> searchLabs(SearchFilmLabRequest request) {
    boolean sortByDistance = validateSearch(request);
    int page = request.page() == null ? 0 : request.page();
    int size =
        request.size() == null ? DEFAULT_PAGE_SIZE : Math.min(request.size(), MAX_PAGE_SIZE);

    List<PublicLabSearchRow> visible =
        filmLabRepository
            .searchPublicLabCandidates(
                request.filmProcessId(),
                request.filmFormatId(),
                request.serviceTypeId(),
                request.lat(),
                request.lng(),
                request.radiusKm(),
                sortByDistance)
            .stream()
            .filter(row -> filmLabService.isReadyToAcceptOrders(row.getId()))
            .toList();

    long total = visible.size();
    int from = (int) Math.min((long) page * size, total);
    int to = (int) Math.min((long) from + size, total);
    List<PublicFilmLabSummaryResponse> content =
        visible.subList(from, to).stream()
            .map(row -> filmLabMapper.toPublicSummary(row, signedUrlOrNull(row.getCoverBlobKey())))
            .toList();
    int totalPages = (int) ((total + size - 1) / size);
    return new PageResponse<>(content, page, size, total, totalPages, to < total);
  }

  /**
   * UC05, BR-34: lab không bật nhận đơn hoặc chưa đủ điều kiện nhận đơn thì trả {@code
   * LAB_NOT_FOUND} như lab không tồn tại. Bảng giá chỉ gồm gói {@code ON_SALE} có master data còn
   * ACTIVE (BR-16), rẻ trước; lab không còn gói nào như vậy cũng trả {@code LAB_NOT_FOUND} (khớp
   * kết quả tìm kiếm). Ảnh kèm link ký có hạn (NFR-PRI-02). BR-63: kèm bảng giá in (khổ ACTIVE).
   */
  @Override
  @Transactional(readOnly = true)
  public PublicFilmLabResponse getLab(Long filmLabId) {
    FilmLab lab =
        filmLabRepository
            .findById(filmLabId)
            .filter(FilmLab::isAcceptingOrders)
            .filter(found -> filmLabService.isReadyToAcceptOrders(found.getId()))
            .orElseThrow(PublicFilmLabServiceImpl::labNotFound);
    List<PublicServicePackageResponse> packages = displayablePackages(lab.getId());
    if (packages.isEmpty()) {
      throw labNotFound();
    }

    List<FilmLabImageResponse> images =
        filmLabImageRepository.findByFilmLabIdOrderByDisplayOrder(lab.getId()).stream()
            .map(
                image ->
                    filmLabMapper.toImageResponse(image, storageClient.signedUrl(image.getBlobKey())))
            .toList();
    return filmLabMapper.toPublicResponse(
        lab,
        filmLabOpeningHourRepository.findByFilmLabIdOrderByDayOfWeek(lab.getId()),
        images,
        packages,
        printPriceService.getPublicPrintPrices(lab.getId()),
        expressCommitmentWorkingDays(lab));
  }

  /**
   * UC17 (B1-02, TC-F07-02): so sánh 2–3 lab. Kiểm {@code ids} trước (400), rồi từng lab theo đúng
   * điều kiện của {@link #getLab} (BR-34): không tồn tại, không nhận đơn, thiếu máy hoặc không còn
   * gói đang bán có master data ACTIVE → 404 {@code LAB_NOT_FOUND}.
   *
   * <p>Ba lab là nhỏ: mỗi lab một lần tra lab, một lần kiểm sẵn sàng, một lần đọc bảng giá in; gói,
   * review và tỉ lệ đúng hạn đọc chung một lần cho cả ba.
   */
  @Override
  @Transactional(readOnly = true)
  public FilmLabComparisonResponse compareLabs(List<Long> ids, Double lat, Double lng) {
    validateCompare(ids, lat, lng);
    List<FilmLab> labs =
        ids.stream()
            .map(
                id ->
                    filmLabRepository
                        .findById(id)
                        .filter(FilmLab::isAcceptingOrders)
                        .filter(found -> filmLabService.isReadyToAcceptOrders(found.getId()))
                        .orElseThrow(PublicFilmLabServiceImpl::labNotFound))
            .toList();
    Map<Long, LabOffers> offers = offersByLab(ids);
    if (ids.stream().anyMatch(id -> !offers.containsKey(id))) {
      throw labNotFound();
    }
    Map<Long, LabPerformance> performance = labPerformanceReader.read(ids);
    List<FilmLabComparisonItemResponse> items =
        labs.stream()
            .map(
                lab -> {
                  LabOffers labOffers = offers.get(lab.getId());
                  LabPerformance stats =
                      performance.getOrDefault(lab.getId(), LabPerformance.EMPTY);
                  return new FilmLabComparisonItemResponse(
                      lab.getId(),
                      lab.getLabName(),
                      lab.getAddressLine(),
                      lab.getDistrict(),
                      lab.getProvince(),
                      distanceKm(lat, lng, lab.getLatitude(), lab.getLongitude()),
                      labOffers.filmFormats(),
                      labOffers.filmProcesses(),
                      labOffers.offers(),
                      !printPriceService.getPublicPrintPrices(lab.getId()).isEmpty(),
                      labOffers.minTurnaroundDays(),
                      labOffers.maxTurnaroundDays(),
                      expressCommitmentWorkingDays(lab),
                      lab.isExpressOffered(),
                      lab.getExpressSurchargePercent(),
                      stats.averageRating(),
                      stats.reviewCount(),
                      stats.onTimeRate(),
                      lab.isAcceptingOrders());
                })
            .toList();
    return new FilmLabComparisonResponse(items);
  }

  /** BR-61: cam kết Express riêng của lab, không có thì mặc định nền tảng. */
  private int expressCommitmentWorkingDays(FilmLab lab) {
    return lab.getExpressCommitmentWorkingDays() == null
        ? systemParameterService.getInteger(SystemParameterKey.EXPRESS_COMMITMENT_WORKING_DAYS)
        : lab.getExpressCommitmentWorkingDays();
  }

  /**
   * UC18, BR-34: dùng lại đúng câu SQL và bước lọc máy của {@link #searchLabs}, sắp gần trước. Lab
   * không còn cặp (khổ, quy trình) nào có master data ACTIVE thì bị bỏ (SQL đã đảm bảo, đây chỉ là
   * chốt chặn).
   */
  @Override
  @Transactional(readOnly = true)
  public List<FilmLabCandidateResponse> findRecommendationCandidates(
      Long filmProcessId, Long filmFormatId, Double lat, Double lng, Double radiusKm) {
    boolean hasCoordinates = lat != null && lng != null;
    List<PublicLabSearchRow> rows =
        filmLabRepository
            .searchPublicLabCandidates(
                filmProcessId,
                filmFormatId,
                null,
                hasCoordinates ? lat : null,
                hasCoordinates ? lng : null,
                hasCoordinates ? radiusKm : null,
                hasCoordinates)
            .stream()
            .filter(row -> filmLabService.isReadyToAcceptOrders(row.getId()))
            .toList();
    if (rows.isEmpty()) {
      return List.of();
    }
    List<Long> labIds = rows.stream().map(PublicLabSearchRow::getId).toList();
    Map<Long, LabOffers> offers = offersByLab(labIds);
    Map<Long, LabPerformance> performance = labPerformanceReader.read(labIds);
    return rows.stream()
        .filter(row -> offers.containsKey(row.getId()))
        .map(
            row -> {
              LabPerformance stats = performance.getOrDefault(row.getId(), LabPerformance.EMPTY);
              return new FilmLabCandidateResponse(
                  row.getId(),
                  row.getLabName(),
                  row.getAddressLine(),
                  row.getDistrict(),
                  row.getProvince(),
                  row.getMinPriceVnd(),
                  row.getDistanceKm(),
                  offers.get(row.getId()).offers(),
                  stats.averageRating(),
                  stats.reviewCount(),
                  stats.onTimeRate());
            })
        .toList();
  }

  /**
   * Gom gói {@code ON_SALE} của nhiều lab (một query) thành các cặp (khổ, quy trình) với giá thấp
   * nhất và thời gian trả ngắn nhất; chỉ gói có Service Type, Film Process, Film Format còn ACTIVE
   * (BR-16). Lab không còn gói nào như vậy thì không có trong map.
   */
  private Map<Long, LabOffers> offersByLab(List<Long> labIds) {
    Map<Long, CatalogRefResponse> serviceTypes =
        byId(
            masterdataService.getServiceTypes(),
            ServiceTypeResponse::id,
            item -> new CatalogRefResponse(item.id(), item.code(), item.displayName()));
    Map<Long, CatalogRefResponse> filmProcesses =
        byId(
            masterdataService.getFilmProcesses(),
            FilmProcessResponse::id,
            item -> new CatalogRefResponse(item.id(), item.code(), item.displayName()));
    Map<Long, CatalogRefResponse> filmFormats =
        byId(
            masterdataService.getFilmFormats(),
            FilmFormatResponse::id,
            item -> new CatalogRefResponse(item.id(), item.code(), item.displayName()));

    Map<Long, List<ServicePackage>> packagesByLab =
        servicePackageRepository
            .findByFilmLabIdInAndStatus(labIds, ServicePackageStatus.ON_SALE)
            .stream()
            .filter(
                servicePackage ->
                    serviceTypes.containsKey(servicePackage.getServiceTypeId())
                        && filmProcesses.containsKey(servicePackage.getFilmProcessId())
                        && filmFormats.containsKey(servicePackage.getFilmFormatId()))
            .collect(Collectors.groupingBy(ServicePackage::getFilmLabId));

    Map<Long, LabOffers> result = new LinkedHashMap<>();
    packagesByLab.forEach(
        (labId, packages) -> {
          Map<List<Long>, List<ServicePackage>> byPair =
              packages.stream()
                  .collect(
                      Collectors.groupingBy(
                          servicePackage ->
                              List.of(
                                  servicePackage.getFilmFormatId(),
                                  servicePackage.getFilmProcessId())));
          List<FilmLabOfferResponse> offers = new ArrayList<>();
          byPair.forEach(
              (pair, pairPackages) ->
                  offers.add(
                      new FilmLabOfferResponse(
                          filmFormats.get(pair.get(0)),
                          filmProcesses.get(pair.get(1)),
                          pairPackages.stream()
                              .map(ServicePackage::getPriceVnd)
                              .min(Long::compare)
                              .orElseThrow(),
                          pairPackages.stream()
                              .map(ServicePackage::getTurnaroundDays)
                              .min(Short::compare)
                              .orElseThrow())));
          offers.sort(
              Comparator.comparing((FilmLabOfferResponse offer) -> offer.filmFormat().id())
                  .thenComparing(offer -> offer.filmProcess().id()));
          result.put(
              labId,
              new LabOffers(
                  offers,
                  distinctRefs(offers.stream().map(FilmLabOfferResponse::filmFormat).toList()),
                  distinctRefs(offers.stream().map(FilmLabOfferResponse::filmProcess).toList()),
                  packages.stream()
                      .map(ServicePackage::getTurnaroundDays)
                      .min(Short::compare)
                      .orElseThrow(),
                  packages.stream()
                      .map(ServicePackage::getTurnaroundDays)
                      .max(Short::compare)
                      .orElseThrow()));
        });
    return result;
  }

  private static List<CatalogRefResponse> distinctRefs(List<CatalogRefResponse> refs) {
    return refs.stream()
        .collect(Collectors.toMap(CatalogRefResponse::id, ref -> ref, (a, b) -> a))
        .values()
        .stream()
        .sorted(Comparator.comparing(CatalogRefResponse::id))
        .toList();
  }

  /** UC17: kiểm danh sách lab cần so sánh và cặp toạ độ; lỗi → 400 {@code VALIDATION_ERROR}. */
  private static void validateCompare(List<Long> ids, Double lat, Double lng) {
    if ((lat == null) != (lng == null)) {
      throw fieldError(lat != null ? "lng" : "lat", "lat và lng phải gửi cùng nhau.");
    }
    requireCoordinate("lat", lat, 90);
    requireCoordinate("lng", lng, 180);
    if (ids == null || ids.isEmpty() || ids.stream().anyMatch(id -> id == null || id <= 0)) {
      throw fieldError("ids", "Chọn từ 2 tới 3 Film Lab để so sánh.");
    }
    if (ids.size() > COMPARE_MAX_LABS) {
      throw fieldError("ids", COMPARE_TOO_MANY_MESSAGE);
    }
    if (ids.size() < COMPARE_MIN_LABS) {
      throw fieldError("ids", "Chọn ít nhất 2 Film Lab để so sánh.");
    }
    if (new HashSet<>(ids).size() != ids.size()) {
      throw fieldError("ids", "Mỗi Film Lab chỉ chọn một lần.");
    }
  }

  /** HD-02: toạ độ trong [-limit, limit]; {@code NaN} và vô cực cũng bị từ chối. */
  private static void requireCoordinate(String field, Double value, int limit) {
    if (value != null && !(Math.abs(value) <= limit)) {
      throw fieldError(field, field + " phải từ -" + limit + " đến " + limit + ".");
    }
  }

  /**
   * Khoảng cách Haversine (km, 2 chữ số), cùng công thức với SQL tìm kiếm; {@code null} khi thiếu
   * toạ độ của người dùng hoặc của lab.
   */
  static Double distanceKm(Double lat, Double lng, BigDecimal labLat, BigDecimal labLng) {
    if (lat == null || lng == null || labLat == null || labLng == null) {
      return null;
    }
    double dLat = Math.toRadians(labLat.doubleValue() - lat);
    double dLng = Math.toRadians(labLng.doubleValue() - lng);
    double a =
        Math.pow(Math.sin(dLat / 2), 2)
            + Math.cos(Math.toRadians(lat))
                * Math.cos(Math.toRadians(labLat.doubleValue()))
                * Math.pow(Math.sin(dLng / 2), 2);
    double km = 2 * EARTH_RADIUS_KM * Math.asin(Math.sqrt(Math.min(1.0, a)));
    return BigDecimal.valueOf(km).setScale(2, RoundingMode.HALF_UP).doubleValue();
  }

  /** Các cặp (khổ, quy trình) của một lab, khổ / quy trình hỗ trợ và khoảng thời gian trả. */
  private record LabOffers(
      List<FilmLabOfferResponse> offers,
      List<CatalogRefResponse> filmFormats,
      List<CatalogRefResponse> filmProcesses,
      Short minTurnaroundDays,
      Short maxTurnaroundDays) {}

  /**
   * Gói {@code ON_SALE} có Service Type, Film Process, Film Format đều còn ACTIVE (BR-16). Danh mục
   * ACTIVE lấy qua {@link MasterdataService} (có cache, bị xoá khi Admin đổi trạng thái), nên gói có
   * master data đã ngừng dùng không có trong các map và bị bỏ.
   */
  private List<PublicServicePackageResponse> displayablePackages(Long filmLabId) {
    List<ServicePackage> packages =
        servicePackageRepository.findByFilmLabIdAndStatusOrderByPriceVndAscIdAsc(
            filmLabId, ServicePackageStatus.ON_SALE);
    Map<Long, List<ServicePackageScanOption>> optionsByPackage =
        scanOptionRepository
            .findByServicePackageIdInOrderByPriceVndAscIdAsc(
                packages.stream().map(ServicePackage::getId).toList())
            .stream()
            .collect(Collectors.groupingBy(ServicePackageScanOption::getServicePackageId));

    Map<Long, CatalogRefResponse> serviceTypes =
        byId(
            masterdataService.getServiceTypes(),
            ServiceTypeResponse::id,
            item -> new CatalogRefResponse(item.id(), item.code(), item.displayName()));
    Map<Long, CatalogRefResponse> filmProcesses =
        byId(
            masterdataService.getFilmProcesses(),
            FilmProcessResponse::id,
            item -> new CatalogRefResponse(item.id(), item.code(), item.displayName()));
    Map<Long, CatalogRefResponse> filmFormats =
        byId(
            masterdataService.getFilmFormats(),
            FilmFormatResponse::id,
            item -> new CatalogRefResponse(item.id(), item.code(), item.displayName()));

    return packages.stream()
        .filter(
            servicePackage ->
                serviceTypes.containsKey(servicePackage.getServiceTypeId())
                    && filmProcesses.containsKey(servicePackage.getFilmProcessId())
                    && filmFormats.containsKey(servicePackage.getFilmFormatId()))
        .map(
            servicePackage ->
                servicePackageMapper.toPublicResponse(
                    servicePackage,
                    optionsByPackage.getOrDefault(servicePackage.getId(), List.of()),
                    serviceTypes.get(servicePackage.getServiceTypeId()),
                    filmProcesses.get(servicePackage.getFilmProcessId()),
                    filmFormats.get(servicePackage.getFilmFormatId())))
        .toList();
  }

  /** Kiểm ràng buộc giữa các tham số tìm kiếm; trả {@code true} nếu sắp theo khoảng cách. */
  private static boolean validateSearch(SearchFilmLabRequest request) {
    boolean hasLat = request.lat() != null;
    boolean hasLng = request.lng() != null;
    if (hasLat != hasLng) {
      throw fieldError(hasLat ? "lng" : "lat", "lat và lng phải gửi cùng nhau.");
    }
    if (request.radiusKm() != null && !hasLat) {
      throw fieldError("radiusKm", "Tìm theo bán kính cần gửi lat và lng.");
    }
    boolean sortByDistance =
        request.sort() != null && SORT_DISTANCE.equals(request.sort().toLowerCase(Locale.ROOT));
    if (sortByDistance && !hasLat) {
      throw fieldError("sort", "Sắp xếp theo khoảng cách cần gửi lat và lng.");
    }
    return sortByDistance;
  }

  private URI signedUrlOrNull(String blobKey) {
    return blobKey == null ? null : storageClient.signedUrl(blobKey);
  }

  private static <T> Map<Long, CatalogRefResponse> byId(
      List<T> items, Function<T, Long> id, Function<T, CatalogRefResponse> toRef) {
    return items.stream().collect(Collectors.toMap(id, toRef));
  }

  private static BusinessException labNotFound() {
    return new BusinessException(ErrorCode.LAB_NOT_FOUND, "Không tìm thấy Film Lab.");
  }

  private static BusinessException fieldError(String field, String message) {
    return new BusinessException(
        ErrorCode.VALIDATION_ERROR,
        message,
        Map.of("errors", List.of(new FieldViolation(field, message))));
  }
}
