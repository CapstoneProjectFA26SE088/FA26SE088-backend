package com.fa26se088.filmlink.service.ai.impl;

import com.fa26se088.filmlink.dto.ai.request.ConfirmImageAnalysisRequest;
import com.fa26se088.filmlink.dto.ai.response.ImageAnalysisResponse;
import com.fa26se088.filmlink.dto.archive.response.ScanFileRefResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.entity.ai.ImageAnalysis;
import com.fa26se088.filmlink.entity.ai.enums.ImageAnalysisStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.ai.ImageAnalysisMapper;
import com.fa26se088.filmlink.repository.ai.ImageAnalysisRepository;
import com.fa26se088.filmlink.service.ai.ImageAnalysisService;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import com.fa26se088.filmlink.service.order.DigitalFilmArchiveService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * UC40 (F-24), BR-67, BR-04, UH-08: phân tích ảnh xem trước, gợi ý dòng phim + style tag.
 *
 * <p>Quyền (BR-04, CR-14): ai (tầng 4) hỏi domain order {@link
 * DigitalFilmArchiveService#isFilmRollInArchiveOf} — cuộn {@code RECEIVED} của đơn thuộc
 * Photographer và đơn đã giao scan. Không phải của mình → 404, không lộ dữ liệu người khác.
 *
 * <p>{@link #analyzeNewPreviews} và {@link #requestAnalysis} ghi dòng {@code PENDING} bằng
 * transaction riêng ({@code REQUIRES_NEW}) rồi mới giao cho {@link ImageAnalysisDispatcher}: luồng
 * nền luôn thấy dòng đã commit, người gọi không chờ AI.
 */
@Slf4j
@Service
public class ImageAnalysisServiceImpl implements ImageAnalysisService {

  /** Dòng PENDING nằm quá lâu (app khởi động lại giữa chừng) được job thử lại nhặt. */
  static final Duration STALE_PENDING = Duration.ofMinutes(15);

  /**
   * Job thử lại chạy trên luồng scheduler dùng chung: hết thời gian này thì dừng, phần còn lại để
   * lần sau. Nếu không, 50 ảnh đều hết giờ chờ LLM sẽ chặn các job chạy mỗi phút (hết hạn payment).
   */
  static final Duration RETRY_TIME_BUDGET = Duration.ofSeconds(30);

  static final String NOT_FOUND_MESSAGE = "Không tìm thấy phân tích ảnh.";

  private final ImageAnalysisRepository imageAnalysisRepository;
  private final ArchiveService archiveService;
  private final DigitalFilmArchiveService digitalFilmArchiveService;
  private final MasterdataService masterdataService;
  private final ImageAnalysisDispatcher dispatcher;
  private final ImageAnalysisMapper mapper;
  private final ImageAnalysisProperties properties;
  private final Clock clock;
  private final TransactionTemplate writeTx;
  private final TransactionTemplate readTx;

  public ImageAnalysisServiceImpl(
      ImageAnalysisRepository imageAnalysisRepository,
      ArchiveService archiveService,
      DigitalFilmArchiveService digitalFilmArchiveService,
      MasterdataService masterdataService,
      ImageAnalysisDispatcher dispatcher,
      ImageAnalysisMapper mapper,
      ImageAnalysisProperties properties,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.imageAnalysisRepository = imageAnalysisRepository;
    this.archiveService = archiveService;
    this.digitalFilmArchiveService = digitalFilmArchiveService;
    this.masterdataService = masterdataService;
    this.dispatcher = dispatcher;
    this.mapper = mapper;
    this.properties = properties;
    this.clock = clock;
    this.writeTx = new TransactionTemplate(transactionManager);
    this.writeTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.readTx = new TransactionTemplate(transactionManager);
    this.readTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.readTx.setReadOnly(true);
  }

  /** UC40: kích hoạt tự động khi Preview Scan được thêm (bất đồng bộ). */
  @Override
  public void analyzeNewPreviews(Collection<Long> scanFileIds) {
    if (scanFileIds == null || scanFileIds.isEmpty()) {
      return;
    }
    List<Long> created = writeTx.execute(tx -> createMissing(scanFileIds));
    if (created != null && !created.isEmpty()) {
      dispatcher.dispatch(created);
    }
  }

  /** UC40, BR-04; xem Javadoc ở interface. */
  @Override
  public List<ImageAnalysisResponse> requestAnalysis(
      Long photographerAccountId, Long archiveRollId) {
    Long filmRollId = ownFilmRollId(photographerAccountId, archiveRollId);
    if (!properties.enabled()) {
      throw new BusinessException(
          ErrorCode.AI_PROVIDER_UNAVAILABLE, "Tính năng phân tích ảnh đang tạm tắt.");
    }
    List<Long> scanFileIds = currentScanFileIds(filmRollId);
    List<Long> toDispatch =
        writeTx.execute(
            tx -> {
              createMissing(scanFileIds);
              List<Long> open = new ArrayList<>();
              for (ImageAnalysis analysis : imageAnalysisRepository.findByScanFileIdIn(scanFileIds)) {
                if (analysis.getStatus() == ImageAnalysisStatus.FAILED) {
                  analysis.setStatus(ImageAnalysisStatus.PENDING);
                  analysis.setAttemptCount((short) 0);
                  analysis.setLastError(null);
                  imageAnalysisRepository.save(analysis);
                }
                if (analysis.getStatus() != ImageAnalysisStatus.COMPLETED) {
                  open.add(analysis.getId());
                }
              }
              return open;
            });
    if (toDispatch != null && !toDispatch.isEmpty()) {
      dispatcher.dispatch(toDispatch);
    }
    log.info(
        "Image analysis requested for archive roll {}: {} previews, {} queued",
        archiveRollId,
        scanFileIds.size(),
        toDispatch == null ? 0 : toDispatch.size());
    return readTx.execute(tx -> responses(scanFileIds));
  }

  /** UC40, BR-04, CR-14. */
  @Override
  @Transactional(readOnly = true)
  public List<ImageAnalysisResponse> getAnalyses(Long photographerAccountId, Long archiveRollId) {
    Long filmRollId = ownFilmRollId(photographerAccountId, archiveRollId);
    return responses(currentScanFileIds(filmRollId));
  }

  /**
   * BR-67, UC40 (TC-F24-01, TC-F24-02):
   *
   * <ul>
   *   <li>Không có / ảnh không nằm trong archive của mình → 404 {@code AI_IMAGE_ANALYSIS_NOT_FOUND}.
   *   <li>Chưa {@code COMPLETED} → 409 {@code AI_IMAGE_ANALYSIS_NOT_READY}.
   *   <li>Tag ngoài bộ cố định → 400 {@code VALIDATION_ERROR} ({@code field = styleTags}); bỏ trùng,
   *       giữ thứ tự.
   *   <li>Ghi {@code is_confirmed = true}, {@code confirmed_at}, {@code confirmed_by_account_id},
   *       {@code confirmed_style_tags}. {@code style_tags} (gợi ý thô) giữ nguyên.
   *   <li>{@code filmStockId} khác gợi ý → {@code corrected_film_stock_id}, {@code corrected_at},
   *       {@code corrected_by_account_id}; {@code null} hoặc bằng gợi ý → xoá ba cột này (xác nhận
   *       lại là ghi đè). Dòng phim không tồn tại → 400 {@code VALIDATION_ERROR} ({@code field =
   *       filmStockId}).
   * </ul>
   */
  @Override
  @Transactional
  public ImageAnalysisResponse confirm(
      Long photographerAccountId, Long analysisId, ConfirmImageAnalysisRequest request) {
    ImageAnalysis analysis = findOwn(photographerAccountId, analysisId);
    if (analysis.getStatus() != ImageAnalysisStatus.COMPLETED) {
      throw new BusinessException(
          ErrorCode.AI_IMAGE_ANALYSIS_NOT_READY,
          "Ảnh chưa phân tích xong (trạng thái " + analysis.getStatus() + "); chưa xác nhận được.");
    }
    List<String> tags = validTags(request.styleTags());
    Long filmStockId = request.filmStockId();
    if (filmStockId != null && masterdataService.findFilmStock(filmStockId).isEmpty()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR,
          "Dòng phim không tồn tại.",
          Map.of("field", "filmStockId"));
    }

    Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
    analysis.setConfirmed(true);
    analysis.setConfirmedAt(now);
    analysis.setConfirmedByAccountId(photographerAccountId);
    analysis.setConfirmedStyleTags(tags);
    if (filmStockId != null && !filmStockId.equals(analysis.getPredictedFilmStockId())) {
      analysis.setCorrectedFilmStockId(filmStockId);
      analysis.setCorrectedAt(now);
      analysis.setCorrectedByAccountId(photographerAccountId);
    } else {
      analysis.setCorrectedFilmStockId(null);
      analysis.setCorrectedAt(null);
      analysis.setCorrectedByAccountId(null);
    }
    ImageAnalysis saved = imageAnalysisRepository.save(analysis);
    return mapper.toResponse(saved, filmStockNames(List.of(saved)));
  }

  /** UH-08; xem Javadoc ở interface. Một dòng lỗi không chặn dòng khác. */
  @Override
  public int retryQueued() {
    if (!properties.enabled()) {
      return 0;
    }
    Instant staleBefore = clock.instant().minus(STALE_PENDING);
    List<Long> ids =
        readTx.execute(
            tx ->
                imageAnalysisRepository.findRetryQueue(
                    ImageAnalysisStatus.RETRYING,
                    ImageAnalysisStatus.PENDING,
                    staleBefore,
                    PageRequest.of(0, RETRY_BATCH_SIZE)));
    int processed = 0;
    Instant deadline = clock.instant().plus(RETRY_TIME_BUDGET);
    for (Long id : ids == null ? List.<Long>of() : ids) {
      if (!clock.instant().isBefore(deadline)) {
        log.info("Image analysis retry stopped after {}; the rest waits", RETRY_TIME_BUDGET);
        break;
      }
      try {
        if (dispatcher.processNow(id).isPresent()) {
          processed++;
        }
      } catch (RuntimeException ex) {
        log.error("Image analysis {} failed in retry job", id, ex);
      }
    }
    return processed;
  }

  /** Tạo dòng PENDING cho ảnh chưa có ({@code uq_image_analyses_scan}); trả id các dòng mới. */
  private List<Long> createMissing(Collection<Long> scanFileIds) {
    Set<Long> existing =
        imageAnalysisRepository.findByScanFileIdIn(scanFileIds).stream()
            .map(ImageAnalysis::getScanFileId)
            .collect(Collectors.toSet());
    List<ImageAnalysis> rows = new ArrayList<>();
    for (Long scanFileId : new LinkedHashSet<>(scanFileIds)) {
      if (!existing.contains(scanFileId)) {
        ImageAnalysis analysis = new ImageAnalysis();
        analysis.setScanFileId(scanFileId);
        analysis.setStatus(ImageAnalysisStatus.PENDING);
        analysis.setAttemptCount((short) 0);
        rows.add(analysis);
      }
    }
    return imageAnalysisRepository.saveAll(rows).stream().map(ImageAnalysis::getId).toList();
  }

  private Long ownFilmRollId(Long photographerAccountId, Long archiveRollId) {
    return archiveService
        .findFilmRollId(archiveRollId)
        .filter(
            filmRollId ->
                digitalFilmArchiveService.isFilmRollInArchiveOf(photographerAccountId, filmRollId))
        .orElseThrow(
            () ->
                new BusinessException(
                    ErrorCode.ARCHIVE_ROLL_NOT_FOUND, "Không tìm thấy cuộn trong kho phim số."));
  }

  private List<Long> currentScanFileIds(Long filmRollId) {
    return archiveService.getCurrentScanFileRefs(filmRollId).stream()
        .map(ScanFileRefResponse::id)
        .toList();
  }

  private ImageAnalysis findOwn(Long photographerAccountId, Long analysisId) {
    return imageAnalysisRepository
        .findById(analysisId)
        .filter(analysis -> analysis.getScanFileId() != null)
        .filter(
            analysis ->
                archiveService
                    .findScanFileRef(analysis.getScanFileId())
                    .map(
                        scan ->
                            digitalFilmArchiveService.isFilmRollInArchiveOf(
                                photographerAccountId, scan.filmRollId()))
                    .orElse(false))
        .orElseThrow(
            () -> new BusinessException(ErrorCode.AI_IMAGE_ANALYSIS_NOT_FOUND, NOT_FOUND_MESSAGE));
  }

  /** Phân tích theo thứ tự ảnh (số khung); ảnh chưa có dòng thì không có trong danh sách. */
  private List<ImageAnalysisResponse> responses(List<Long> scanFileIds) {
    if (scanFileIds.isEmpty()) {
      return List.of();
    }
    Map<Long, ImageAnalysis> byScan =
        imageAnalysisRepository.findByScanFileIdIn(scanFileIds).stream()
            .collect(Collectors.toMap(ImageAnalysis::getScanFileId, Function.identity()));
    List<ImageAnalysis> ordered =
        scanFileIds.stream().map(byScan::get).filter(Objects::nonNull).toList();
    Map<Long, String> names = filmStockNames(ordered);
    return ordered.stream().map(analysis -> mapper.toResponse(analysis, names)).toList();
  }

  /** Tên dòng phim (mọi trạng thái) của gợi ý và bản sửa, nạp một lần cho cả danh sách. */
  private Map<Long, String> filmStockNames(List<ImageAnalysis> analyses) {
    Set<Long> ids =
        analyses.stream()
            .flatMap(
                analysis ->
                    Stream.of(
                        analysis.getPredictedFilmStockId(), analysis.getCorrectedFilmStockId()))
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    return masterdataService.getFilmStocksByIds(ids).stream()
        .collect(Collectors.toMap(FilmStockResponse::id, ImageAnalysisProcessor::displayName));
  }

  private static List<String> validTags(List<String> requested) {
    List<String> tags = new ArrayList<>();
    for (String raw : requested) {
      String tag = raw == null ? null : raw.strip();
      if (!ImageAnalysisResultParser.isKnownStyleTag(tag)) {
        throw new BusinessException(
            ErrorCode.VALIDATION_ERROR,
            "Tag '"
                + raw
                + "' không thuộc bộ style tag: "
                + String.join(", ", ImageAnalysisResultParser.STYLE_TAGS)
                + ".",
            Map.of("field", "styleTags"));
      }
      if (!tags.contains(tag)) {
        tags.add(tag);
      }
    }
    return tags;
  }
}
