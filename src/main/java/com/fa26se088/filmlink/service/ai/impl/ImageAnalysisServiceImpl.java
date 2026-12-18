package com.fa26se088.filmlink.service.ai.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.ai.request.ConfirmImageAnalysisRequest;
import com.fa26se088.filmlink.dto.ai.response.ImageAnalysisResponse;
import com.fa26se088.filmlink.dto.ai.response.SimilarImageResponse;
import com.fa26se088.filmlink.dto.archive.response.ScanFileRefResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.entity.ai.AiInteraction;
import com.fa26se088.filmlink.entity.ai.ImageAnalysis;
import com.fa26se088.filmlink.entity.ai.enums.AiFeature;
import com.fa26se088.filmlink.entity.ai.enums.AiInteractionStatus;
import com.fa26se088.filmlink.entity.ai.enums.ImageAnalysisStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.ai.ImageAnalysisMapper;
import com.fa26se088.filmlink.repository.ai.AiInteractionRepository;
import com.fa26se088.filmlink.repository.ai.ImageAnalysisRepository;
import com.fa26se088.filmlink.repository.ai.ImageAnalysisRepository.SimilarRow;
import com.fa26se088.filmlink.service.ai.ImageAnalysisService;
import com.fa26se088.filmlink.service.ai.event.ImageAnalysisConfirmedEvent;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.order.DigitalFilmArchiveService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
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
import org.springframework.context.ApplicationEventPublisher;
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

  /** Hạn mức ảnh mỗi ngày đếm theo giờ Việt Nam, như hạn mức chatbot. */
  static final ZoneId VIETNAM_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

  static final String NOT_FOUND_MESSAGE = "Không tìm thấy phân tích ảnh.";

  private final ImageAnalysisRepository imageAnalysisRepository;
  private final AiInteractionRepository aiInteractionRepository;
  private final ArchiveService archiveService;
  private final DigitalFilmArchiveService digitalFilmArchiveService;
  private final MasterdataService masterdataService;
  private final SystemParameterService systemParameterService;
  private final StorageClient storageClient;
  private final ImageAnalysisDispatcher dispatcher;
  private final ImageAnalysisEmbedder embedder;
  private final ImageAnalysisMapper mapper;
  private final ImageAnalysisProperties properties;
  private final ApplicationEventPublisher eventPublisher;
  private final Clock clock;
  private final TransactionTemplate writeTx;
  private final TransactionTemplate readTx;

  public ImageAnalysisServiceImpl(
      ImageAnalysisRepository imageAnalysisRepository,
      AiInteractionRepository aiInteractionRepository,
      ArchiveService archiveService,
      DigitalFilmArchiveService digitalFilmArchiveService,
      MasterdataService masterdataService,
      SystemParameterService systemParameterService,
      StorageClient storageClient,
      ImageAnalysisDispatcher dispatcher,
      ImageAnalysisEmbedder embedder,
      ImageAnalysisMapper mapper,
      ImageAnalysisProperties properties,
      ApplicationEventPublisher eventPublisher,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.imageAnalysisRepository = imageAnalysisRepository;
    this.aiInteractionRepository = aiInteractionRepository;
    this.archiveService = archiveService;
    this.digitalFilmArchiveService = digitalFilmArchiveService;
    this.masterdataService = masterdataService;
    this.systemParameterService = systemParameterService;
    this.storageClient = storageClient;
    this.dispatcher = dispatcher;
    this.embedder = embedder;
    this.mapper = mapper;
    this.properties = properties;
    this.eventPublisher = eventPublisher;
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
              int requestedImages = createMissing(scanFileIds).size();
              List<Long> open = new ArrayList<>();
              for (ImageAnalysis analysis : imageAnalysisRepository.findByScanFileIdIn(scanFileIds)) {
                if (analysis.getStatus() == ImageAnalysisStatus.RETRYING) {
                  requestedImages++;
                }
                if (analysis.getStatus() == ImageAnalysisStatus.FAILED) {
                  requestedImages++;
                  analysis.setStatus(ImageAnalysisStatus.PENDING);
                  analysis.setAttemptCount((short) 0);
                  analysis.setLastError(null);
                  imageAnalysisRepository.save(analysis);
                }
                if (analysis.getStatus() != ImageAnalysisStatus.COMPLETED) {
                  open.add(analysis.getId());
                }
              }
              useDailyQuota(photographerAccountId, archiveRollId, requestedImages);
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

  /**
   * UC40: mỗi người yêu cầu phân tích tối đa {@code dailyImageQuota} ảnh mỗi ngày theo giờ Việt Nam.
   * Tính ảnh chưa từng phân tích, ảnh {@code FAILED} gửi lại và ảnh {@code RETRYING} được thử lại
   * ngay; ảnh {@code PENDING} đang chờ sẵn không tính lại, nên bấm hai lần không mất hạn mức.
   *
   * <p>Vượt thì ném 429 và transaction rollback: không ảnh nào được gửi. Không vượt thì ghi một dòng
   * {@code ai_interactions} có {@code user_account_id} để lần sau đếm.
   */
  private void useDailyQuota(Long accountId, Long archiveRollId, int requestedImages) {
    if (requestedImages == 0) {
      return;
    }
    int quota = properties.dailyImageQuota();
    Instant startOfDay =
        LocalDate.ofInstant(clock.instant(), VIETNAM_ZONE).atStartOfDay(VIETNAM_ZONE).toInstant();
    long used = aiInteractionRepository.sumRequestedImages(accountId, startOfDay);
    if (used + requestedImages > quota) {
      throw new BusinessException(
          ErrorCode.AI_IMAGE_ANALYSIS_QUOTA_EXCEEDED,
          "Mỗi ngày được yêu cầu phân tích tối đa "
              + quota
              + " ảnh, hôm nay còn "
              + Math.max(0, quota - used)
              + " ảnh; cuộn này cần "
              + requestedImages
              + " ảnh. Vui lòng quay lại vào ngày mai.");
    }
    AiInteraction request = new AiInteraction();
    request.setUserAccountId(accountId);
    request.setFeature(AiFeature.IMAGE_ANALYSIS);
    request.setStatus(AiInteractionStatus.SUCCEEDED);
    request.setFallback(false);
    request.setRequestPayload(
        Map.of("archiveRollId", archiveRollId, "requestedImages", requestedImages));
    aiInteractionRepository.save(request);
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
   *   <li>Tag hoặc dòng phim đang có hiệu lực thay đổi → xoá embedding cũ ngay trong transaction; sau
   *       commit luôn tạo lại embedding ở luồng nền.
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

    List<String> oldTags = ImageAnalysisEmbeddingText.effectiveStyleTags(analysis);
    Long oldFilmStockId = ImageAnalysisEmbeddingText.effectiveFilmStockId(analysis);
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
    if (!oldTags.equals(ImageAnalysisEmbeddingText.effectiveStyleTags(saved))
        || !Objects.equals(oldFilmStockId, ImageAnalysisEmbeddingText.effectiveFilmStockId(saved))) {
      imageAnalysisRepository.clearEmbedding(analysisId);
    }
    eventPublisher.publishEvent(new ImageAnalysisConfirmedEvent(analysisId));
    return mapper.toResponse(saved, filmStockNames(List.of(saved)), confidenceThreshold());
  }

  /**
   * UC40, BR-04, CR-14: domain order trả các cuộn trong archive của người gọi, domain archive trả
   * ảnh hiện hành của các cuộn đó; query vector chỉ tìm trong tập ảnh này.
   */
  @Override
  @Transactional(readOnly = true)
  public List<SimilarImageResponse> findSimilar(
      Long photographerAccountId, Long analysisId, int limit) {
    findOwn(photographerAccountId, analysisId);
    boolean currentModelSupported =
        ImageAnalysisRepository.SUPPORTED_EMBEDDING_MODEL.equals(
            systemParameterService.getString(SystemParameterKey.EMBEDDING_MODEL));
    if (!currentModelSupported || !imageAnalysisRepository.hasEmbedding(analysisId)) {
      throw new BusinessException(
          ErrorCode.AI_IMAGE_ANALYSIS_NOT_READY,
          "Ảnh chưa sẵn sàng để tìm ảnh tương tự. Vui lòng thử lại sau.");
    }
    List<Long> filmRollIds =
        digitalFilmArchiveService.getFilmRollIdsInArchiveOf(photographerAccountId);
    Map<Long, ScanFileRefResponse> scans =
        archiveService.getCurrentScanFileRefs(filmRollIds).stream()
            .collect(Collectors.toMap(ScanFileRefResponse::id, Function.identity()));
    if (scans.isEmpty()) {
      return List.of();
    }
    imageAnalysisRepository.enableIterativeScan();
    List<SimilarRow> rows =
        imageAnalysisRepository.findSimilar(
            analysisId, scans.keySet().toArray(Long[]::new), limit);
    Map<Long, ImageAnalysis> analyses =
        imageAnalysisRepository
            .findAllById(rows.stream().map(SimilarRow::getAnalysisId).toList())
            .stream()
            .collect(Collectors.toMap(ImageAnalysis::getId, Function.identity()));
    Map<Long, String> names = filmStockNames(analyses.values());
    Map<Long, Long> archiveRollIds =
        archiveService.getArchiveRollIds(
            analyses.values().stream()
                .map(analysis -> scans.get(analysis.getScanFileId()).filmRollId())
                .collect(Collectors.toSet()));
    return rows.stream()
        .map(
            row -> {
              ImageAnalysis analysis = analyses.get(row.getAnalysisId());
              ScanFileRefResponse scan = scans.get(analysis.getScanFileId());
              return new SimilarImageResponse(
                  analysis.getId(),
                  scan.id(),
                  archiveRollIds.get(scan.filmRollId()),
                  storageClient.signedUrl(scan.blobKey()).toString(),
                  similarity(row.getDistance()),
                  mapper.filmStock(
                      ImageAnalysisEmbeddingText.effectiveFilmStockId(analysis), names));
            })
        .toList();
  }

  /** Khoảng cách cosine 0..2 → độ giống 0..1, 3 chữ số thập phân. */
  static BigDecimal similarity(double distance) {
    return BigDecimal.valueOf(Math.clamp(1.0 - distance, 0.0, 1.0))
        .setScale(3, RoundingMode.HALF_UP);
  }

  @Override
  public void refreshEmbedding(Long analysisId) {
    dispatcher.dispatchEmbedding(analysisId);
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
    return processed + addMissingEmbeddings(deadline);
  }

  /** UC40: bổ sung embedding còn thiếu, dùng phần thời gian còn lại của lượt job. */
  private int addMissingEmbeddings(Instant deadline) {
    if (!clock.instant().isBefore(deadline) || !embedder.isReady()) {
      return 0;
    }
    List<Long> ids =
        readTx.execute(tx -> imageAnalysisRepository.findMissingEmbedding(RETRY_BATCH_SIZE));
    int embedded = 0;
    for (Long id : ids == null ? List.<Long>of() : ids) {
      if (!clock.instant().isBefore(deadline)) {
        log.info("Image embedding stopped after {}; the rest waits", RETRY_TIME_BUDGET);
        break;
      }
      if (dispatcher.embedNow(id)) {
        embedded++;
      }
    }
    return embedded;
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
    BigDecimal threshold = confidenceThreshold();
    return ordered.stream()
        .map(analysis -> mapper.toResponse(analysis, names, threshold))
        .toList();
  }

  private BigDecimal confidenceThreshold() {
    return systemParameterService.getDecimal(
        SystemParameterKey.IMAGE_ANALYSIS_CONFIDENCE_THRESHOLD);
  }

  /** Tên dòng phim (mọi trạng thái) của gợi ý và bản sửa, nạp một lần cho cả danh sách. */
  private Map<Long, String> filmStockNames(Collection<ImageAnalysis> analyses) {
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
