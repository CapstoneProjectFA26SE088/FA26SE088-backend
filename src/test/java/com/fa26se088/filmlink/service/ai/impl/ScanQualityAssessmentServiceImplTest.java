package com.fa26se088.filmlink.service.ai.impl;

import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.checkerboard;
import static com.fa26se088.filmlink.service.ai.quality.ScanQualityTestImages.gradient;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.archive.response.ScanFileRefResponse;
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
import com.fa26se088.filmlink.service.ai.listener.ScanQualityEventListener;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import com.fa26se088.filmlink.service.archive.event.PreviewScansAddedEvent;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.order.LabServiceOrderService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.beans.BeanUtils;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

/** UC57, BR-30: Func161 assessNewPreviews. Dispatcher thật, nên kết quả nền được chờ có giới hạn. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ScanQualityAssessmentServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-12-30T03:00:00Z");
  private static final long WAIT_MS = 10_000;
  private static final long GOOD = 1L;
  private static final long DARK = 2L;
  private static final long CORRUPT = 3L;

  @Mock private ScanQualityAssessmentRepository assessmentRepository;
  @Mock private AiInteractionRepository aiInteractionRepository;
  @Mock private ArchiveService archiveService;
  @Mock private LabServiceOrderService labServiceOrderService;
  @Mock private SystemParameterService systemParameterService;
  @Mock private StorageClient storageClient;
  @Mock private PlatformTransactionManager transactionManager;
  @Mock private ScanQualityLlmVerifier llmVerifier;
  @Spy private ScanQualityDispatcher dispatcher = new ScanQualityDispatcher();

  private ScanQualityAssessmentServiceImpl service;

  @BeforeEach
  void setUp() {
    enabled(1);
    integer(SystemParameterKey.SCAN_QUALITY_ANALYSIS_EDGE_PX, 512);
    integer(SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MIN, 50);
    integer(SystemParameterKey.SCAN_QUALITY_MEAN_LUMA_MAX, 205);
    integer(SystemParameterKey.SCAN_QUALITY_MIN_LONG_EDGE_PX, 1200);
    when(systemParameterService.getDecimal(SystemParameterKey.SCAN_QUALITY_MIN_SHARPNESS))
        .thenReturn(new BigDecimal("100.00"));
    when(systemParameterService.getPercent(SystemParameterKey.SCAN_QUALITY_CLIPPED_MAX_PERCENT))
        .thenReturn(30.0);
    when(systemParameterService.getDecimal(SystemParameterKey.SCAN_QUALITY_LOW_DETAIL_STDDEV))
        .thenReturn(new BigDecimal("12.00"));
    when(archiveService.findScanFileRef(anyLong()))
        .thenAnswer(inv -> Optional.of(scan(inv.getArgument(0))));
    byte[] good = ImageCodec.encodeJpeg(checkerboard(200, 160, 8, 40, 215), 0.95);
    byte[] dark = ImageCodec.encodeJpeg(gradient(200, 160, 0, 60), 0.95);
    when(storageClient.download("blob/" + GOOD)).thenReturn(good);
    when(storageClient.download("blob/" + DARK)).thenReturn(dark);
    when(storageClient.download("blob/" + CORRUPT)).thenReturn(new byte[] {1, 2, 3});
    service =
        new ScanQualityAssessmentServiceImpl(
            assessmentRepository,
            aiInteractionRepository,
            archiveService,
            labServiceOrderService,
            systemParameterService,
            storageClient,
            dispatcher,
            llmVerifier,
            new ScanQualityMapper(),
            Clock.fixed(NOW, ZoneOffset.UTC),
            transactionManager);
  }

  @AfterEach
  void tearDown() {
    dispatcher.shutdown();
  }

  @Test
  @DisplayName("Func161-UTCID01 assessNewPreviews saves one row per new preview and one AI interaction")
  void assessNewPreviews_savesRows() {
    assertThat(service.assessNewPreviews(List.of(GOOD, DARK))).isEqualTo(2);

    AiInteraction interaction = awaitInteraction();
    assertThat(interaction.getFeature()).isEqualTo(AiFeature.SCAN_QUALITY_ASSESSMENT);
    assertThat(interaction.getStatus()).isEqualTo(AiInteractionStatus.SUCCEEDED);
    assertThat(interaction.getUserAccountId()).isNull();
    assertThat(interaction.isFallback()).isFalse();
    assertThat(interaction.getModelName()).isEqualTo("classic-cv-v1");
    assertThat(interaction.getRequestPayload()).isEqualTo(Map.of("scanFileCount", 2));
    assertThat(interaction.getResponsePayload()).isEqualTo(counts(2, 1, 0));
    assertThat(interaction.getErrorMessage()).isNull();
    assertThat(interaction.getLatencyMs()).isNotNegative();

    ScanQualityAssessment good = savedRow(GOOD);
    assertThat(good.isWarning()).isFalse();
    assertThat(good.getSharpnessScore()).isGreaterThan(new BigDecimal("100"));
    assertThat(good.getAssessedAt()).isEqualTo(NOW);
    ScanQualityAssessment dark = savedRow(DARK);
    assertThat(dark.isWarning()).isTrue();
    assertThat(dark.isBlurry()).isTrue();
    assertThat(dark.getExposureAssessment()).isEqualTo(ExposureAssessment.UNDEREXPOSED);
    assertThat(dark.isResolutionSufficient()).isTrue();
  }

  @Test
  @DisplayName("Func161-UTCID02 assessNewPreviews does nothing when SCAN_QUALITY_ENABLED is 0")
  void assessNewPreviews_disabled() {
    enabled(0);

    assertThat(service.assessNewPreviews(List.of(GOOD))).isZero();

    assertNothingDone();
  }

  @Test
  @DisplayName("Func161-UTCID03 assessNewPreviews of an empty list does nothing")
  void assessNewPreviews_empty() {
    assertThat(service.assessNewPreviews(List.of())).isZero();

    assertNothingDone();
  }

  @Test
  @DisplayName("Func161-UTCID04 assessNewPreviews of a null list does nothing")
  void assessNewPreviews_null() {
    assertThat(service.assessNewPreviews(null)).isZero();

    assertNothingDone();
  }

  @Test
  @DisplayName("Func161-UTCID05 assessNewPreviews skips a preview that already has an assessment")
  void assessNewPreviews_skipsAssessed() {
    alreadyAssessed(GOOD);

    assertThat(service.assessNewPreviews(List.of(GOOD, DARK))).isEqualTo(1);

    assertThat(awaitInteraction().getResponsePayload()).isEqualTo(counts(1, 1, 0));
    savedRow(DARK);
    verify(assessmentRepository, never()).saveAndFlush(argThat(row -> row.getScanFileId() == GOOD));
    verify(storageClient, never()).download("blob/" + GOOD);
  }

  @Test
  @DisplayName("Func161-UTCID06 assessNewPreviews queues nothing when every preview is assessed")
  void assessNewPreviews_allAssessed() {
    alreadyAssessed(GOOD);

    assertThat(service.assessNewPreviews(List.of(GOOD))).isZero();

    assertNothingDone();
  }

  @Test
  @DisplayName("Func161-UTCID07 assessNewPreviews queues a repeated id only once")
  void assessNewPreviews_duplicateIds() {
    assertThat(service.assessNewPreviews(List.of(GOOD, GOOD))).isEqualTo(1);

    assertThat(awaitInteraction().getResponsePayload()).isEqualTo(counts(1, 0, 0));
  }

  @Test
  @DisplayName("Func161-UTCID08 assessNewPreviews keeps assessing others when one image is corrupt")
  void assessNewPreviews_oneCorrupt() {
    assertThat(service.assessNewPreviews(List.of(CORRUPT, GOOD))).isEqualTo(2);

    AiInteraction interaction = awaitInteraction();
    assertThat(interaction.getStatus()).isEqualTo(AiInteractionStatus.SUCCEEDED);
    assertThat(interaction.getResponsePayload()).isEqualTo(counts(1, 0, 1));
    assertThat(interaction.getErrorMessage()).startsWith("1/2");
    savedRow(GOOD);
    verify(assessmentRepository, never())
        .saveAndFlush(argThat(row -> row.getScanFileId() == CORRUPT));
  }

  @Test
  @DisplayName("Func161-UTCID09 assessNewPreviews logs a FAILED interaction when every image fails")
  void assessNewPreviews_allFail() {
    service.assessNewPreviews(List.of(CORRUPT));

    AiInteraction interaction = awaitInteraction();
    assertThat(interaction.getStatus()).isEqualTo(AiInteractionStatus.FAILED);
    assertThat(interaction.getResponsePayload()).isEqualTo(counts(0, 0, 1));
    verify(assessmentRepository, never()).saveAndFlush(any());
  }

  @Test
  @DisplayName("Func161-UTCID10 assessNewPreviews treats a concurrent duplicate row as skipped")
  void assessNewPreviews_uniqueViolation() {
    when(assessmentRepository.existsByScanFileId(GOOD)).thenReturn(false, true);
    when(assessmentRepository.saveAndFlush(any()))
        .thenThrow(new DataIntegrityViolationException("uq_scan_quality_assessments_scan"));

    service.assessNewPreviews(List.of(GOOD));

    AiInteraction interaction = awaitInteraction();
    assertThat(interaction.getStatus()).isEqualTo(AiInteractionStatus.SUCCEEDED);
    assertThat(interaction.getResponsePayload()).isEqualTo(counts(0, 0, 0));
  }

  @Test
  @DisplayName("UC57, CR-14: đơn của lab khác → ORDER_NOT_FOUND kể cả khi tính năng tắt, không chấm gì")
  void assessMissing_checksOwnershipFirst() {
    enabled(0);
    when(labServiceOrderService.getMyOrder(9L, 5L))
        .thenThrow(new BusinessException(ErrorCode.ORDER_NOT_FOUND, "x"));

    assertThatThrownBy(() -> service.assessMissing(9L, 5L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ORDER_NOT_FOUND));

    assertNothingDone();
  }

  @Test
  @DisplayName("UC57: xác nhận AI tắt → ảnh có cờ là UNVERIFIED, giữ cảnh báo, không gọi LLM")
  void assessOne_verificationOff() {
    service.assessOne(DARK);

    ScanQualityAssessment row = savedRow(DARK);
    assertThat(row.getLlmVerdict()).isEqualTo(ScanQualityLlmVerdict.UNVERIFIED);
    assertThat(row.getLlmReason()).isEqualTo(ScanQualityAssessmentServiceImpl.REASON_VERIFY_OFF);
    assertThat(row.isEffectiveWarning()).isTrue();
    verifyNoInteractions(llmVerifier);
  }

  @Test
  @DisplayName("UC57: ảnh không có cờ mờ / phơi sáng → NOT_APPLICABLE, không gọi LLM")
  void assessOne_noFlag() {
    integer(SystemParameterKey.SCAN_QUALITY_LLM_VERIFY_ENABLED, 1);

    service.assessOne(GOOD);

    assertThat(savedRow(GOOD).getLlmVerdict()).isEqualTo(ScanQualityLlmVerdict.NOT_APPLICABLE);
    assertThat(savedRow(GOOD).isEffectiveWarning()).isFalse();
    verifyNoInteractions(llmVerifier);
  }

  @Test
  @DisplayName("UC57, BR-30: DISMISSED → gỡ cảnh báo cuối cùng, has_warning của thuật toán giữ nguyên")
  void assessOne_dismissed() {
    integer(SystemParameterKey.SCAN_QUALITY_LLM_VERIFY_ENABLED, 1);
    ScanQualityAssessment stored = storeRowOnSave();
    when(llmVerifier.verify(anyLong(), any(), any()))
        .thenReturn(new Verification(ScanQualityLlmVerdict.DISMISSED, "Cảnh đêm.", "m", NOW, null));

    assertThat(service.assessOne(DARK))
        .isEqualTo(ScanQualityAssessmentService.Outcome.ASSESSED_WITH_WARNING);

    assertThat(stored.getLlmVerdict()).isEqualTo(ScanQualityLlmVerdict.DISMISSED);
    assertThat(stored.getLlmReason()).isEqualTo("Cảnh đêm.");
    assertThat(stored.getLlmModel()).isEqualTo("m");
    assertThat(stored.getLlmVerifiedAt()).isEqualTo(NOW);
    assertThat(stored.isEffectiveWarning()).isFalse();
    assertThat(stored.isWarning()).isTrue();
  }

  @Test
  @DisplayName("UC57: bước LLM hỏng bất ngờ → kết quả thuật toán vẫn được lưu và vẫn cảnh báo")
  void assessOne_verifierCrashes() {
    integer(SystemParameterKey.SCAN_QUALITY_LLM_VERIFY_ENABLED, 1);
    when(llmVerifier.verify(anyLong(), any(), any())).thenThrow(new IllegalStateException("x"));

    assertThat(service.assessOne(DARK))
        .isEqualTo(ScanQualityAssessmentService.Outcome.ASSESSED_WITH_WARNING);

    assertThat(savedRow(DARK).getLlmVerdict()).isEqualTo(ScanQualityLlmVerdict.UNVERIFIED);
    assertThat(savedRow(DARK).isEffectiveWarning()).isTrue();
  }

  @Test
  @DisplayName("UC57: lỗi khi giao việc chấm không lan ra upload của lab")
  void listener_swallowsErrors() {
    ScanQualityAssessmentService target = mock(ScanQualityAssessmentService.class);
    doThrow(new IllegalStateException("db down")).when(target).assessNewPreviews(anyCollection());
    ScanQualityEventListener listener = new ScanQualityEventListener(target);

    assertThatCode(() -> listener.onPreviewScansAdded(new PreviewScansAddedEvent(List.of(1L))))
        .doesNotThrowAnyException();
    verify(target).assessNewPreviews(List.of(1L));
  }

  // --- helpers ---

  /** Không đọc ảnh, không giao việc nền, không ghi bảng nào. */
  private void assertNothingDone() {
    verifyNoInteractions(dispatcher, storageClient, aiInteractionRepository);
    verify(assessmentRepository, never()).saveAndFlush(any());
    verify(assessmentRepository, never()).save(any());
  }

  private AiInteraction awaitInteraction() {
    ArgumentCaptor<AiInteraction> captor = ArgumentCaptor.forClass(AiInteraction.class);
    verify(aiInteractionRepository, timeout(WAIT_MS)).save(captor.capture());
    return captor.getValue();
  }

  private ScanQualityAssessment savedRow(long scanFileId) {
    ArgumentCaptor<ScanQualityAssessment> captor =
        ArgumentCaptor.forClass(ScanQualityAssessment.class);
    verify(assessmentRepository, atLeastOnce()).saveAndFlush(captor.capture());
    List<ScanQualityAssessment> rows =
        captor.getAllValues().stream().filter(row -> row.getScanFileId() == scanFileId).toList();
    assertThat(rows).hasSize(1);
    return rows.get(0);
  }

  /** Dòng vừa lưu được đọc lại ở bước cập nhật. */
  private ScanQualityAssessment storeRowOnSave() {
    ScanQualityAssessment stored = new ScanQualityAssessment();
    when(assessmentRepository.saveAndFlush(any()))
        .thenAnswer(
            inv -> {
              BeanUtils.copyProperties(inv.getArgument(0), stored);
              return stored;
            });
    when(assessmentRepository.findByScanFileId(DARK)).thenReturn(Optional.of(stored));
    return stored;
  }

  private void alreadyAssessed(long scanFileId) {
    ScanQualityAssessment existing = new ScanQualityAssessment();
    existing.setScanFileId(scanFileId);
    when(assessmentRepository.findByScanFileIdIn(anyCollection())).thenReturn(List.of(existing));
  }

  private void enabled(int value) {
    integer(SystemParameterKey.SCAN_QUALITY_ENABLED, value);
  }

  private void integer(SystemParameterKey key, int value) {
    when(systemParameterService.getInteger(key)).thenReturn(value);
  }

  private static Map<String, Object> counts(int assessed, int withWarning, int failed) {
    return Map.of("assessed", assessed, "withWarning", withWarning, "failed", failed);
  }

  private static ScanFileRefResponse scan(long id) {
    return new ScanFileRefResponse(
        id, 5L, (short) id, "blob/" + id, true, (short) 2048, (short) 1365);
  }
}
