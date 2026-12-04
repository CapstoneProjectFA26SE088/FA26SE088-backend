package com.fa26se088.filmlink.service.ai.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StoragePurpose;
import com.fa26se088.filmlink.dto.ai.request.CreateFilmSimulationRequest;
import com.fa26se088.filmlink.dto.ai.response.FilmSimulationResponse;
import com.fa26se088.filmlink.dto.ai.response.SimulationFilmStockResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.entity.ai.FilmSimulation;
import com.fa26se088.filmlink.entity.ai.FilmStockSimulationProfile;
import com.fa26se088.filmlink.entity.ai.enums.FilmStockProfileStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.ai.FilmSimulationMapper;
import com.fa26se088.filmlink.repository.ai.FilmSimulationRepository;
import com.fa26se088.filmlink.repository.ai.FilmStockSimulationProfileRepository;
import com.fa26se088.filmlink.service.ai.FilmSimulationService;
import com.fa26se088.filmlink.service.ai.image.FormatPreset;
import com.fa26se088.filmlink.service.ai.image.GrainOps;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.simulation.FilmSimulationRenderer;
import com.fa26se088.filmlink.service.ai.simulation.FilmStockProfile;
import com.fa26se088.filmlink.service.ai.simulation.FilmStockProfileParser;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * UC76 (F-25), BR-70, BR-67: giả lập kết quả film.
 *
 * <p>{@link #create} <b>không</b> mở transaction bao cả hàm: xử lý ảnh (~1 giây) không giữ kết nối
 * DB. Đọc hồ sơ và ghi dòng mới mỗi việc một transaction ngắn của repository; ghi DB lỗi thì xoá
 * blob vừa upload.
 *
 * <p>Log INFO thời gian xử lý và kích thước ảnh; không log tên file người dùng.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FilmSimulationServiceImpl implements FilmSimulationService {

  /** BR-70: ảnh giả lập giữ 24 giờ. */
  static final Duration RETENTION = Duration.ofHours(24);

  static final int MIN_PUSH_PULL = -1;
  static final int MAX_PUSH_PULL = 2;

  static final double JPEG_QUALITY = 0.9;

  /** MSG40, {@code %s} = tên dòng phim. */
  static final String MSG40 =
      "Ảnh giả lập %s. Kết quả thật của lab có thể khác. Ảnh xem trước sẽ bị xoá sau 24 giờ.";

  /** MSG41, {@code %s} = tên dòng phim. */
  static final String MSG41 =
      "%s chưa giả lập được, hoặc push/pull nằm ngoài −1 đến +2 stop.";

  static final String EXPIRED_MESSAGE = "Ảnh giả lập đã hết hạn sau 24 giờ. Hãy tạo lại.";

  private final FilmStockSimulationProfileRepository profileRepository;
  private final FilmSimulationRepository simulationRepository;
  private final MasterdataService masterdataService;
  private final StorageClient storageClient;
  private final FilmSimulationMapper mapper;
  private final Clock clock;

  @Override
  @Transactional(readOnly = true)
  public List<SimulationFilmStockResponse> getSimulatableFilmStocks() {
    Map<Long, FilmStockProfile> profiles =
        profileRepository.findByStatus(FilmStockProfileStatus.ACTIVE).stream()
            .flatMap(
                row ->
                    FilmStockProfileParser.parse(row.getProfile()).stream()
                        .map(profile -> Map.entry(row.getFilmStockId(), profile)))
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    // getFilmStocks(null): chỉ dòng phim ACTIVE, đã sắp theo hãng rồi tên.
    return masterdataService.getFilmStocks(null).stream()
        .filter(stock -> profiles.containsKey(stock.id()))
        .map(
            stock ->
                new SimulationFilmStockResponse(
                    stock.id(),
                    stock.manufacturer(),
                    stock.stockName(),
                    stock.iso(),
                    profiles.get(stock.id()).monochrome()))
        .toList();
  }

  /**
   * BR-70, BR-67. Thứ tự kiểm (mọi trường hợp bị từ chối đều <b>không</b> lưu file nào):
   *
   * <ol>
   *   <li>{@code formatPreset} không thuộc 4 khung → 400 {@code VALIDATION_ERROR}.
   *   <li>{@code pushPullStops} ngoài −1 … +2 → 422 {@code AI_SIMULATION_NOT_AVAILABLE} (MSG41),
   *       trước cả khi đọc dòng phim.
   *   <li>Dòng phim không tồn tại → 404 {@code RESOURCE_NOT_FOUND}.
   *   <li>Dòng phim ngừng bán, không có hồ sơ ACTIVE, hoặc hồ sơ hỏng → 422 MSG41.
   *   <li>Ảnh không phải JPG / PNG, &gt; 10 MB, hỏng → 400 {@code VALIDATION_ERROR} (MSG08).
   *   <li>Pipeline tất định ({@link FilmSimulationRenderer}) → JPEG 0.9 → upload {@code
   *       AI_SIMULATION} → lưu dòng với {@code expires_at = now + 24h}. Lưu lỗi → xoá blob.
   * </ol>
   *
   * <p>BR-67: không đọc, không sửa đơn hay giá.
   */
  @Override
  public FilmSimulationResponse create(
      Long accountId, CreateFilmSimulationRequest request, MultipartFile file) {
    FormatPreset preset =
        FormatPreset.fromCode(request.formatPreset())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.VALIDATION_ERROR,
                        "Khung ảnh phải là 35MM, 120_645, 120_66 hoặc 120_67.",
                        Map.of("field", "formatPreset")));
    int stops = request.pushPullStops();
    if (stops < MIN_PUSH_PULL || stops > MAX_PUSH_PULL) {
      String name =
          masterdataService.findFilmStock(request.filmStockId()).map(this::stockName)
              .orElse("Dòng phim");
      throw notAvailable(name);
    }
    FilmStockResponse stock =
        masterdataService
            .findFilmStock(request.filmStockId())
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "Không tìm thấy dòng phim."));
    String stockName = stockName(stock);
    if (stock.status() != CatalogStatus.ACTIVE) {
      throw notAvailable(stockName);
    }
    FilmStockSimulationProfile profileRow =
        profileRepository
            .findByFilmStockId(stock.id())
            .filter(row -> row.getStatus() == FilmStockProfileStatus.ACTIVE)
            .orElseThrow(() -> notAvailable(stockName));
    FilmStockProfile profile =
        FilmStockProfileParser.parse(profileRow.getProfile())
            .orElseThrow(
                () -> {
                  log.warn(
                      "Film simulation profile of film stock {} is invalid", stock.id());
                  return notAvailable(stockName);
                });

    long start = System.nanoTime();
    byte[] input = readInput(file);
    BufferedImage decoded = ImageCodec.decode(input);
    String inputSha256 = ImageCodec.sha256Hex(input);
    int profileVersion = profileRow.getProfileVersion();
    long seed = GrainOps.seed(inputSha256, stock.id(), profileVersion, preset.code(), stops);
    BufferedImage rendered =
        FilmSimulationRenderer.render(
            decoded,
            profile,
            preset,
            stops,
            seed,
            FilmSimulationRenderer.labelText(stockName));
    byte[] output = ImageCodec.encodeJpeg(rendered, JPEG_QUALITY);
    String outputSha256 = ImageCodec.sha256Hex(output);
    long renderMs = Duration.ofNanos(System.nanoTime() - start).toMillis();

    String blobKey = upload(output);
    FilmSimulation saved;
    try {
      Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
      FilmSimulation simulation = new FilmSimulation();
      simulation.setAccountId(accountId);
      simulation.setFilmStockId(stock.id());
      simulation.setProfileVersion((short) profileVersion);
      simulation.setFormatPreset(preset.code());
      simulation.setPushPullStops((short) stops);
      simulation.setInputSha256(inputSha256);
      simulation.setOutputSha256(outputSha256);
      simulation.setPreviewBlobKey(blobKey);
      simulation.setWidthPx((short) rendered.getWidth());
      simulation.setHeightPx((short) rendered.getHeight());
      simulation.setCreatedAt(now);
      simulation.setExpiresAt(now.plus(RETENTION));
      saved = simulationRepository.save(simulation);
    } catch (RuntimeException ex) {
      deleteQuietly(blobKey);
      throw ex;
    }
    log.info(
        "Film simulation {}: stock {}, preset {}, push/pull {}, input {}x{} -> output {}x{},"
            + " {} bytes, render {} ms, total {} ms",
        saved.getId(),
        stock.id(),
        preset.code(),
        stops,
        decoded.getWidth(),
        decoded.getHeight(),
        rendered.getWidth(),
        rendered.getHeight(),
        output.length,
        renderMs,
        Duration.ofNanos(System.nanoTime() - start).toMillis());
    return toResponse(saved, stockName);
  }

  /** UC76: chỉ chủ ảnh xem được (người khác → 404); quá {@code expires_at} → 410 (BR-70). */
  @Override
  @Transactional(readOnly = true)
  public FilmSimulationResponse get(Long accountId, Long simulationId) {
    FilmSimulation simulation =
        simulationRepository
            .findById(simulationId)
            .filter(row -> row.getAccountId().equals(accountId))
            .orElseThrow(
                () ->
                    new BusinessException(
                        ErrorCode.AI_SIMULATION_NOT_FOUND, "Không tìm thấy ảnh giả lập."));
    if (!clock.instant().isBefore(simulation.getExpiresAt())) {
      throw new BusinessException(ErrorCode.AI_SIMULATION_EXPIRED, EXPIRED_MESSAGE);
    }
    String stockName =
        masterdataService.findFilmStock(simulation.getFilmStockId()).map(this::stockName)
            .orElse("Dòng phim");
    return toResponse(simulation, stockName);
  }

  /**
   * BR-70: lấy tối đa 500 dòng {@code expires_at < now}, xoá blob (lỗi blob → WARN, vẫn xoá dòng),
   * rồi xoá dòng. Chạy lại không lỗi (blob đã mất thì {@code delete} bỏ qua).
   */
  @Override
  @Transactional
  public int deleteExpired() {
    List<FilmSimulation> expired =
        simulationRepository.findTop500ByExpiresAtBeforeOrderByExpiresAtAsc(clock.instant());
    if (expired.isEmpty()) {
      return 0;
    }
    expired.forEach(row -> deleteQuietly(row.getPreviewBlobKey()));
    simulationRepository.deleteAllInBatch(expired);
    return expired.size();
  }

  private FilmSimulationResponse toResponse(FilmSimulation simulation, String stockName) {
    String previewUrl = storageClient.signedUrl(simulation.getPreviewBlobKey()).toString();
    return mapper.toResponse(simulation, stockName, previewUrl, MSG40.formatted(stockName));
  }

  private String stockName(FilmStockResponse stock) {
    return stock.manufacturer() + " " + stock.stockName();
  }

  private static BusinessException notAvailable(String stockName) {
    return new BusinessException(
        ErrorCode.AI_SIMULATION_NOT_AVAILABLE, MSG41.formatted(stockName));
  }

  private static byte[] readInput(MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw ImageCodec.invalidImage("Chưa chọn ảnh.");
    }
    if (file.getSize() > ImageCodec.MAX_INPUT_BYTES) {
      throw ImageCodec.invalidImage("Ảnh vượt quá 10 MB.");
    }
    try {
      return file.getBytes();
    } catch (IOException ex) {
      throw ImageCodec.invalidImage("Không đọc được ảnh gửi lên.");
    }
  }

  private String upload(byte[] jpeg) {
    try (InputStream content = new ByteArrayInputStream(jpeg)) {
      return storageClient.upload(StoragePurpose.AI_SIMULATION, "simulation.jpg", content, jpeg.length);
    } catch (IOException ex) {
      throw new IllegalStateException("Không đọc được ảnh giả lập", ex);
    }
  }

  private void deleteQuietly(String blobKey) {
    try {
      storageClient.delete(blobKey);
    } catch (RuntimeException ex) {
      log.warn("Could not delete film simulation blob {}", blobKey, ex);
    }
  }
}
