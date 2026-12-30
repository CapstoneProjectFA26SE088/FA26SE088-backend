package com.fa26se088.filmlink.service.ai.impl;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.ai.response.ScanQualityFrameResponse;
import com.fa26se088.filmlink.dto.ai.response.ScanQualityQueuedResponse;
import com.fa26se088.filmlink.dto.ai.response.ScanQualityReportResponse;
import com.fa26se088.filmlink.dto.ai.response.ScanQualityRollResponse;
import com.fa26se088.filmlink.dto.ai.response.ScanQualityStatus;
import com.fa26se088.filmlink.dto.ai.response.ScanQualitySummaryResponse;
import com.fa26se088.filmlink.dto.archive.response.ScanFileRefResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollResponse;
import com.fa26se088.filmlink.entity.ai.AiInteraction;
import com.fa26se088.filmlink.entity.ai.ScanQualityAssessment;
import com.fa26se088.filmlink.entity.ai.enums.AiFeature;
import com.fa26se088.filmlink.entity.ai.enums.AiInteractionStatus;
import com.fa26se088.filmlink.entity.ai.enums.ExposureAssessment;
import com.fa26se088.filmlink.entity.ai.enums.ScanQualityLlmVerdict;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.ai.ScanQualityMapper;
import com.fa26se088.filmlink.repository.ai.AiInteractionRepository;
import com.fa26se088.filmlink.repository.ai.ScanQualityAssessmentRepository;
import com.fa26se088.filmlink.service.ai.ScanQualityAssessmentService;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.impl.ScanQualityLlmVerifier.Verification;
import com.fa26se088.filmlink.service.ai.quality.ScanQualityCalculator;
import com.fa26se088.filmlink.service.ai.quality.ScanQualityDecision;
import com.fa26se088.filmlink.service.ai.quality.ScanQualityResult;
import com.fa26se088.filmlink.service.ai.quality.ScanQualityThresholds;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.order.LabServiceOrderService;
import java.awt.image.BufferedImage;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * UC57, BR-30: chấm chất lượng Preview Scan bằng {@link ScanQualityCalculator}, rồi nhờ {@link
 * ScanQualityLlmVerifier} xác nhận lại ảnh bị gắn cờ mờ / phơi sáng.
 *
 * <p>Quyền (CR-14): hỏi domain order {@link LabServiceOrderService#getMyOrder}, nên đơn không tồn
 * tại hoặc thuộc lab khác trả đúng {@code ORDER_NOT_FOUND} như {@code GET /api/v1/lab/orders/{id}}.
 *
 * <p>{@link #assessNewPreviews} được gọi trong pha {@code AFTER_COMMIT} của upload nên mọi truy cập
 * DB dùng transaction riêng ({@code REQUIRES_NEW}).
 */
@Slf4j
@Service
public class ScanQualityAssessmentServiceImpl implements ScanQualityAssessmentService {

  static final String MODEL_NAME = "classic-cv-v1";

  static final String REASON_VERIFY_OFF = "Tính năng xác nhận AI đang tắt";

  private static final Comparator<ScanFileRefResponse> BY_FRAME =
      Comparator.comparing(
              ScanFileRefResponse::frameNumber, Comparator.nullsLast(Comparator.naturalOrder()))
          .thenComparing(ScanFileRefResponse::id);

  private final ScanQualityAssessmentRepository scanQualityAssessmentRepository;
  private final AiInteractionRepository aiInteractionRepository;
  private final ArchiveService archiveService;
  private final LabServiceOrderService labServiceOrderService;
  private final SystemParameterService systemParameterService;
  private final StorageClient storageClient;
  private final ScanQualityDispatcher dispatcher;
  private final ScanQualityLlmVerifier llmVerifier;
  private final ScanQualityMapper mapper;
  private final Clock clock;
  private final TransactionTemplate writeTx;
  private final TransactionTemplate readTx;

  public ScanQualityAssessmentServiceImpl(
      ScanQualityAssessmentRepository scanQualityAssessmentRepository,
      AiInteractionRepository aiInteractionRepository,
      ArchiveService archiveService,
      LabServiceOrderService labServiceOrderService,
      SystemParameterService systemParameterService,
      StorageClient storageClient,
      ScanQualityDispatcher dispatcher,
      ScanQualityLlmVerifier llmVerifier,
      ScanQualityMapper mapper,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.scanQualityAssessmentRepository = scanQualityAssessmentRepository;
    this.aiInteractionRepository = aiInteractionRepository;
    this.archiveService = archiveService;
    this.labServiceOrderService = labServiceOrderService;
    this.systemParameterService = systemParameterService;
    this.storageClient = storageClient;
    this.dispatcher = dispatcher;
    this.llmVerifier = llmVerifier;
    this.mapper = mapper;
    this.clock = clock;
    this.writeTx = new TransactionTemplate(transactionManager);
    this.writeTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.readTx = new TransactionTemplate(transactionManager);
    this.readTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.readTx.setReadOnly(true);
  }

  /** UC57; xem Javadoc ở interface. Mỗi lô ghi một dòng {@code ai_interactions} khi chấm xong. */
  @Override
  public int assessNewPreviews(Collection<Long> scanFileIds) {
    if (scanFileIds == null || scanFileIds.isEmpty()) {
      return 0;
    }
    List<Long> missing =
        readTx.execute(tx -> isEnabled() ? withoutAssessment(scanFileIds) : List.<Long>of());
    if (missing == null || missing.isEmpty()) {
      return 0;
    }
    long start = System.nanoTime();
    return dispatcher.dispatch(
        missing, this::assessOne, outcomes -> recordBatch(outcomes, elapsedMs(start)));
  }

  /**
   * UC57, BR-30: tải và chấm ngoài transaction, chỉ mở transaction ngắn để lưu. Luồng khác đã lưu
   * trước ({@code uq_scan_quality_assessments_scan}) → {@link Outcome#SKIPPED}. Kết quả thuật toán được
   * lưu trước khi gọi LLM, nên LLM lỗi không làm mất; kết quả trả về theo thuật toán.
   */
  @Override
  public Outcome assessOne(Long scanFileId) {
    try {
      if (scanQualityAssessmentRepository.existsByScanFileId(scanFileId)) {
        return Outcome.SKIPPED;
      }
      ScanFileRefResponse scan = archiveService.findScanFileRef(scanFileId).orElse(null);
      if (scan == null) {
        log.warn("Scan quality: scan file {} not found", scanFileId);
        return Outcome.FAILED;
      }
      BufferedImage image = ImageCodec.decode(storageClient.download(scan.blobKey()));
      ScanQualityResult result =
          ScanQualityCalculator.assess(image, scan.widthPx(), scan.heightPx(), thresholds());
      log.debug("Scan quality of scan file {}: {}", scanFileId, result);
      Outcome outcome = save(scanFileId, result);
      if (outcome != Outcome.SKIPPED && needsVerification(result) && isLlmVerifyEnabled()) {
        verifyAndUpdate(scanFileId, image, result);
      }
      return outcome;
    } catch (RuntimeException ex) {
      log.warn("Scan quality: could not assess scan file {}", scanFileId, ex);
      return Outcome.FAILED;
    }
  }

  /**
   * UC57: gửi LLM xác nhận lại một ảnh đang {@code UNVERIFIED}. Cờ và độ nét giữ theo kết quả đã lưu;
   * chỉ đo lại các số không lưu DB.
   */
  Outcome reverifyOne(Long scanFileId) {
    try {
      ScanQualityAssessment stored =
          scanQualityAssessmentRepository.findByScanFileId(scanFileId).orElse(null);
      ScanFileRefResponse scan = archiveService.findScanFileRef(scanFileId).orElse(null);
      if (stored == null || scan == null || !isAwaitingVerification(stored)) {
        return Outcome.SKIPPED;
      }
      BufferedImage image = ImageCodec.decode(storageClient.download(scan.blobKey()));
      ScanQualityResult measured =
          ScanQualityCalculator.assess(image, scan.widthPx(), scan.heightPx(), thresholds());
      ScanQualityResult result =
          new ScanQualityResult(
              stored.getSharpnessScore(),
              stored.isBlurry(),
              stored.getExposureAssessment(),
              stored.isResolutionSufficient(),
              stored.isWarning(),
              measured.darkPct(),
              measured.brightPct(),
              measured.meanLuma(),
              measured.lumaStdDev(),
              stored.isLowDetail());
      return verifyAndUpdate(scanFileId, image, result);
    } catch (RuntimeException ex) {
      log.warn("Scan quality: could not verify scan file {} again", scanFileId, ex);
      return Outcome.FAILED;
    }
  }

  /** UC57, CR-14: chỉ ảnh hiện hành; cuộn chưa có ảnh vẫn có trong kết quả với danh sách rỗng. */
  @Override
  @Transactional(readOnly = true)
  public ScanQualityReportResponse getOrderReport(Long ownerAccountId, Long orderId) {
    List<Long> filmRollIds = ownFilmRollIds(ownerAccountId, orderId);
    List<ScanFileRefResponse> scans = archiveService.getCurrentScanFileRefs(filmRollIds);
    Map<Long, ScanQualityAssessment> byScan =
        scans.isEmpty()
            ? Map.of()
            : scanQualityAssessmentRepository
                .findByScanFileIdIn(scans.stream().map(ScanFileRefResponse::id).toList())
                .stream()
                .collect(
                    Collectors.toMap(ScanQualityAssessment::getScanFileId, Function.identity()));
    Map<Long, List<ScanFileRefResponse>> byRoll =
        scans.stream().collect(Collectors.groupingBy(ScanFileRefResponse::filmRollId));
    List<ScanQualityRollResponse> rolls =
        filmRollIds.stream()
            .map(
                filmRollId ->
                    new ScanQualityRollResponse(
                        filmRollId,
                        byRoll.getOrDefault(filmRollId, List.of()).stream()
                            .sorted(BY_FRAME)
                            .map(scan -> mapper.toFrame(scan, byScan.get(scan.id())))
                            .toList()))
            .toList();
    return new ScanQualityReportResponse(orderId, summary(rolls), rolls);
  }

  /** UC57, CR-14: kiểm quyền trước, rồi mới báo tính năng đang tắt. */
  @Override
  public ScanQualityQueuedResponse assessMissing(Long ownerAccountId, Long orderId) {
    List<Long> filmRollIds = ownFilmRollIds(ownerAccountId, orderId);
    if (!isEnabled()) {
      throw new BusinessException(
          ErrorCode.SCAN_QUALITY_DISABLED, "Tính năng chấm chất lượng scan đang tắt.");
    }
    List<Long> scanFileIds =
        archiveService.getCurrentScanFileRefs(filmRollIds).stream()
            .map(ScanFileRefResponse::id)
            .toList();
    // Lấy danh sách chờ xác nhận trước khi chấm ảnh mới, để ảnh vừa chấm không bị giao hai lần.
    List<Long> awaitingVerification = awaitingVerification(scanFileIds);
    int queued = assessNewPreviews(scanFileIds);
    if (!awaitingVerification.isEmpty()) {
      queued +=
          dispatcher.dispatch(
              awaitingVerification,
              this::reverifyOne,
              outcomes -> log.info("Scan quality LLM: {} previews verified again", outcomes.size()));
    }
    return new ScanQualityQueuedResponse(queued);
  }

  private List<Long> awaitingVerification(List<Long> scanFileIds) {
    if (scanFileIds.isEmpty() || !isLlmVerifyEnabled()) {
      return List.of();
    }
    return scanQualityAssessmentRepository.findByScanFileIdIn(scanFileIds).stream()
        .filter(ScanQualityAssessmentServiceImpl::isAwaitingVerification)
        .map(ScanQualityAssessment::getScanFileId)
        .toList();
  }

  private static boolean isAwaitingVerification(ScanQualityAssessment assessment) {
    return assessment.getLlmVerdict() == ScanQualityLlmVerdict.UNVERIFIED
        && ScanQualityDecision.needsVerification(
            assessment.isBlurry(), assessment.getExposureAssessment());
  }

  private static boolean needsVerification(ScanQualityResult result) {
    return ScanQualityDecision.needsVerification(result.blurry(), result.exposure());
  }

  /**
   * UC57, BR-30: gọi LLM ngoài transaction rồi cập nhật bằng một transaction ngắn. Dòng đã được luồng
   * khác xác nhận thì giữ nguyên.
   */
  private Outcome verifyAndUpdate(Long scanFileId, BufferedImage image, ScanQualityResult result) {
    try {
      Verification verification = llmVerifier.verify(scanFileId, image, result);
      writeTx.executeWithoutResult(
          tx ->
              scanQualityAssessmentRepository
                  .findByScanFileId(scanFileId)
                  .filter(ScanQualityAssessmentServiceImpl::isAwaitingVerification)
                  .ifPresent(
                      row -> {
                        row.setLlmVerdict(verification.verdict());
                        row.setLlmReason(verification.reason());
                        row.setLlmModel(verification.model());
                        if (verification.verifiedAt() != null) {
                          row.setLlmVerifiedAt(verification.verifiedAt());
                        }
                        row.setEffectiveWarning(
                            ScanQualityDecision.effectiveWarning(
                                row.isResolutionSufficient(),
                                row.isBlurry(),
                                row.getExposureAssessment(),
                                verification.verdict()));
                        scanQualityAssessmentRepository.save(row);
                      }));
      return verification.verdict() == ScanQualityLlmVerdict.UNVERIFIED
          ? Outcome.FAILED
          : Outcome.ASSESSED;
    } catch (RuntimeException ex) {
      log.warn("Scan quality: could not store the LLM verdict of scan file {}", scanFileId, ex);
      return Outcome.FAILED;
    }
  }

  private List<Long> ownFilmRollIds(Long ownerAccountId, Long orderId) {
    return labServiceOrderService.getMyOrder(ownerAccountId, orderId).rolls().stream()
        .map(FilmRollResponse::id)
        .sorted()
        .toList();
  }

  private List<Long> withoutAssessment(Collection<Long> scanFileIds) {
    Set<Long> missing = new LinkedHashSet<>(scanFileIds);
    scanQualityAssessmentRepository
        .findByScanFileIdIn(scanFileIds)
        .forEach(assessment -> missing.remove(assessment.getScanFileId()));
    return List.copyOf(missing);
  }

  private Outcome save(Long scanFileId, ScanQualityResult result) {
    ScanQualityAssessment assessment = new ScanQualityAssessment();
    assessment.setScanFileId(scanFileId);
    assessment.setSharpnessScore(result.sharpnessScore());
    assessment.setBlurry(result.blurry());
    assessment.setExposureAssessment(result.exposure());
    assessment.setResolutionSufficient(result.resolutionSufficient());
    assessment.setWarning(result.warning());
    assessment.setAssessedAt(clock.instant().truncatedTo(ChronoUnit.MICROS));
    assessment.setLumaStdDev(result.lumaStdDev());
    assessment.setLowDetail(result.lowDetail());
    ScanQualityLlmVerdict verdict =
        needsVerification(result)
            ? ScanQualityLlmVerdict.UNVERIFIED
            : ScanQualityLlmVerdict.NOT_APPLICABLE;
    assessment.setLlmVerdict(verdict);
    if (verdict == ScanQualityLlmVerdict.UNVERIFIED && !isLlmVerifyEnabled()) {
      assessment.setLlmReason(REASON_VERIFY_OFF);
    }
    assessment.setEffectiveWarning(
        ScanQualityDecision.effectiveWarning(
            result.resolutionSufficient(), result.blurry(), result.exposure(), verdict));
    try {
      writeTx.executeWithoutResult(
          tx -> scanQualityAssessmentRepository.saveAndFlush(assessment));
    } catch (DataIntegrityViolationException ex) {
      if (scanQualityAssessmentRepository.existsByScanFileId(scanFileId)) {
        return Outcome.SKIPPED;
      }
      throw ex;
    }
    return result.warning() ? Outcome.ASSESSED_WITH_WARNING : Outcome.ASSESSED;
  }

  /**
   * UC57: một dòng {@code ai_interactions} cho cả lô. {@code FAILED} chỉ khi mọi ảnh lỗi; lỗi một
   * phần vẫn là {@code SUCCEEDED}, số ảnh lỗi nằm ở {@code response_payload.failed} và {@code
   * error_message}.
   */
  private void recordBatch(List<Outcome> outcomes, int latencyMs) {
    int total = outcomes.size();
    int withWarning = Collections.frequency(outcomes, Outcome.ASSESSED_WITH_WARNING);
    int assessed = withWarning + Collections.frequency(outcomes, Outcome.ASSESSED);
    int failed = Collections.frequency(outcomes, Outcome.FAILED);

    AiInteraction interaction = new AiInteraction();
    interaction.setUserAccountId(null);
    interaction.setFeature(AiFeature.SCAN_QUALITY_ASSESSMENT);
    interaction.setStatus(
        failed == total ? AiInteractionStatus.FAILED : AiInteractionStatus.SUCCEEDED);
    interaction.setFallback(false);
    interaction.setModelName(MODEL_NAME);
    interaction.setRequestPayload(Map.of("scanFileCount", total));
    Map<String, Object> response = new LinkedHashMap<>();
    response.put("assessed", assessed);
    response.put("withWarning", withWarning);
    response.put("failed", failed);
    interaction.setResponsePayload(response);
    interaction.setErrorMessage(
        failed == 0 ? null : failed + "/" + total + " preview scans could not be assessed");
    interaction.setLatencyMs(latencyMs);
    writeTx.executeWithoutResult(tx -> aiInteractionRepository.save(interaction));
    log.info(
        "Scan quality batch: {} previews, {} assessed, {} with warning, {} failed, {} ms",
        total,
        assessed,
        withWarning,
        failed,
        latencyMs);
  }

  private boolean isEnabled() {
    return systemParameterService.getInteger(SystemParameterKey.SCAN_QUALITY_ENABLED) != 0;
  }

  private boolean isLlmVerifyEnabled() {
    return systemParameterService.getInteger(SystemParameterKey.SCAN_QUALITY_LLM_VERIFY_ENABLED) != 0;
  }

  private ScanQualityThresholds thresholds() {
    return new ScanQualityThresholds(
        systemParameterService.getInteger(SystemParameterKey.SCAN_QUALITY_ANALYSIS_EDGE_PX),
        systemParameterService.getDecimal(SystemParameterKey.SCAN_QUALITY_MIN_SHARPNESS),
        systemParameterService.getPercent(SystemParameterKey.SCAN_QUALITY_CLIPPED_MAX_PERCENT),
        systemParameterService.getInteger(SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN),
        systemParameterService.getInteger(SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MAX),
        systemParameterService.getInteger(SystemParameterKey.SCAN_QUALITY_MIN_LONG_EDGE_PX),
        systemParameterService.getDecimal(SystemParameterKey.SCAN_QUALITY_LOW_DETAIL_STDDEV));
  }

  private static ScanQualitySummaryResponse summary(List<ScanQualityRollResponse> rolls) {
    List<ScanQualityFrameResponse> frames =
        rolls.stream().flatMap(roll -> roll.frames().stream()).toList();
    int assessed = count(frames, frame -> frame.status() == ScanQualityStatus.ASSESSED);
    return new ScanQualitySummaryResponse(
        frames.size(),
        assessed,
        frames.size() - assessed,
        count(frames, frame -> Boolean.TRUE.equals(frame.effectiveWarning())),
        count(frames, frame -> Boolean.TRUE.equals(frame.blurry())),
        count(frames, frame -> frame.exposure() == ExposureAssessment.UNDEREXPOSED),
        count(frames, frame -> frame.exposure() == ExposureAssessment.OVEREXPOSED),
        count(frames, frame -> Boolean.FALSE.equals(frame.resolutionSufficient())),
        count(frames, frame -> Boolean.TRUE.equals(frame.warning())),
        count(frames, frame -> frame.llmVerdict() == ScanQualityLlmVerdict.DISMISSED),
        count(frames, frame -> frame.llmVerdict() == ScanQualityLlmVerdict.UNVERIFIED));
  }

  private static int count(
      List<ScanQualityFrameResponse> frames, Predicate<ScanQualityFrameResponse> condition) {
    return (int) frames.stream().filter(condition).count();
  }

  private static int elapsedMs(long startNanos) {
    return (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - startNanos) / 1_000_000L);
  }
}
