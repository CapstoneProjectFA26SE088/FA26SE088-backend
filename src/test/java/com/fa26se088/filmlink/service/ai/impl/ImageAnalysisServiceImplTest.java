package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.ai.request.ConfirmImageAnalysisRequest;
import com.fa26se088.filmlink.dto.ai.response.ImageAnalysisResponse;
import com.fa26se088.filmlink.dto.archive.response.ScanFileRefResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.entity.ai.AiInteraction;
import com.fa26se088.filmlink.entity.ai.ImageAnalysis;
import com.fa26se088.filmlink.entity.ai.enums.AiFeature;
import com.fa26se088.filmlink.entity.ai.enums.ImageAnalysisStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.ai.ImageAnalysisMapper;
import com.fa26se088.filmlink.repository.ai.AiInteractionRepository;
import com.fa26se088.filmlink.repository.ai.ImageAnalysisRepository;
import com.fa26se088.filmlink.service.ai.ImageAnalysisService;
import com.fa26se088.filmlink.service.ai.event.ImageAnalysisConfirmedEvent;
import com.fa26se088.filmlink.service.ai.impl.ImageAnalysisProcessor.Outcome;
import com.fa26se088.filmlink.service.ai.listener.ImageAnalysisEventListener;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import com.fa26se088.filmlink.service.archive.event.PreviewScansAddedEvent;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import com.fa26se088.filmlink.service.order.DigitalFilmArchiveService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

/** UC40, BR-67, UH-08: công tắc tính năng, giới hạn job thử lại, nguồn gốc tag, nạp tên theo lô. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ImageAnalysisServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-12-17T03:00:00Z");
  /** NOW = 10:00 giờ VN ngày 17/12 → đầu ngày là 17:00 UTC ngày 16/12. */
  private static final Instant START_OF_VN_DAY = Instant.parse("2026-12-16T17:00:00Z");
  private static final long OWNER_ID = 1L;
  private static final long ARCHIVE_ROLL_ID = 2L;
  private static final long FILM_ROLL_ID = 3L;
  private static final long PORTRA_ID = 7L;
  private static final long EKTAR_ID = 8L;

  @Mock private ImageAnalysisRepository imageAnalysisRepository;
  @Mock private AiInteractionRepository aiInteractionRepository;
  @Mock private ArchiveService archiveService;
  @Mock private DigitalFilmArchiveService digitalFilmArchiveService;
  @Mock private MasterdataService masterdataService;
  @Mock private SystemParameterService systemParameterService;
  @Mock private StorageClient storageClient;
  @Mock private ImageAnalysisDispatcher dispatcher;
  @Mock private ImageAnalysisEmbedder embedder;
  @Mock private ApplicationEventPublisher eventPublisher;
  @Mock private Clock clock;
  @Mock private PlatformTransactionManager transactionManager;

  @BeforeEach
  void setUp() {
    when(clock.instant()).thenReturn(NOW);
    when(archiveService.findFilmRollId(ARCHIVE_ROLL_ID)).thenReturn(Optional.of(FILM_ROLL_ID));
    when(digitalFilmArchiveService.isFilmRollInArchiveOf(OWNER_ID, FILM_ROLL_ID)).thenReturn(true);
    when(imageAnalysisRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(masterdataService.getFilmStocksByIds(anyCollection()))
        .thenReturn(List.of(stock(PORTRA_ID, "Portra 400"), stock(EKTAR_ID, "Ektar 100")));
    when(systemParameterService.getDecimal(SystemParameterKey.IMAGE_ANALYSIS_CONFIDENCE_THRESHOLD))
        .thenReturn(new BigDecimal("0.80"));
  }

  @Test
  @DisplayName("Func110-UTCID01 requestAnalysis with feature off throws AI_PROVIDER_UNAVAILABLE")
  void requestAnalysis_disabled() {
    assertThatThrownBy(() -> service(false).requestAnalysis(OWNER_ID, ARCHIVE_ROLL_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_PROVIDER_UNAVAILABLE));

    verifyNoInteractions(dispatcher, imageAnalysisRepository);
  }

  @Test
  @DisplayName("Func110-UTCID02 requestAnalysis by non-owner throws ARCHIVE_ROLL_NOT_FOUND")
  void requestAnalysis_notOwner() {
    assertThatThrownBy(() -> service(false).requestAnalysis(99L, ARCHIVE_ROLL_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ARCHIVE_ROLL_NOT_FOUND));
  }

  @Test
  @DisplayName("UC40: tính năng tắt → lab thêm ảnh xem trước không kích hoạt phân tích")
  void listener_disabled() {
    ImageAnalysisService target = mock(ImageAnalysisService.class);
    PreviewScansAddedEvent event = new PreviewScansAddedEvent(List.of(1L, 2L));

    new ImageAnalysisEventListener(target, properties(false)).onPreviewScansAdded(event);
    verifyNoInteractions(target);

    new ImageAnalysisEventListener(target, properties(true)).onPreviewScansAdded(event);
    verify(target).analyzeNewPreviews(List.of(1L, 2L));
  }

  @Test
  @DisplayName("UH-08: tính năng tắt → job thử lại không đụng hàng đợi, không tốn lượt thử")
  void retryQueued_disabled() {
    assertThat(service(false).retryQueued()).isZero();

    verifyNoInteractions(dispatcher, imageAnalysisRepository);
  }

  @Test
  @DisplayName("UH-08: AI treo → job dừng sau 30 giây, không chặn các job khác; phần còn lại để sau")
  void retryQueued_stopsAfterTimeBudget() {
    when(imageAnalysisRepository.findRetryQueue(any(), any(), any(), any()))
        .thenReturn(List.of(1L, 2L, 3L, 4L, 5L, 6L));
    // Mỗi ảnh mất 8 giây (hết giờ chờ LLM): bắt đầu ở giây 0, 8, 16, 24; giây 32 thì dừng.
    when(dispatcher.processNow(anyLong()))
        .thenAnswer(
            inv -> {
              Instant later = clock.instant().plusSeconds(8);
              when(clock.instant()).thenReturn(later);
              return Optional.of(Outcome.RETRYING);
            });

    assertThat(service(true).retryQueued()).isEqualTo(4);

    verify(dispatcher, times(4)).processNow(anyLong());
    verify(dispatcher, never()).processNow(5L);
  }

  @Test
  @DisplayName("BR-67, UC40: bỏ tag AI và thêm tag của mình → gợi ý của AI giữ nguyên để phân biệt")
  void confirm_keepsAiTagsSeparate() {
    ImageAnalysis analysis = completed(11L, 21L, PORTRA_ID);
    analysis.setStyleTags(List.of("portrait", "grainy"));
    when(imageAnalysisRepository.findById(11L)).thenReturn(Optional.of(analysis));
    when(archiveService.findScanFileRef(21L)).thenReturn(Optional.of(scan(21L)));

    ImageAnalysisResponse response =
        service(true)
            .confirm(
                OWNER_ID, 11L, new ConfirmImageAnalysisRequest(List.of("portrait", "night"), null));

    assertThat(response.styleTags()).containsExactly("portrait", "grainy");
    assertThat(response.confirmedStyleTags()).containsExactly("portrait", "night");
    assertThat(response.confirmed()).isTrue();
  }

  @Test
  @DisplayName("UC40: danh sách nhiều ảnh chỉ nạp tên dòng phim một lần, kể cả dòng đã ngừng dùng")
  void getAnalyses_loadsStockNamesOnce() {
    when(archiveService.getCurrentScanFileRefs(FILM_ROLL_ID))
        .thenReturn(List.of(scan(21L), scan(22L), scan(23L)));
    when(imageAnalysisRepository.findByScanFileIdIn(anyCollection()))
        .thenReturn(
            List.of(
                completed(11L, 21L, PORTRA_ID),
                completed(12L, 22L, EKTAR_ID),
                completed(13L, 23L, null)));

    List<ImageAnalysisResponse> responses = service(true).getAnalyses(OWNER_ID, ARCHIVE_ROLL_ID);

    assertThat(responses).extracting(ImageAnalysisResponse::scanFileId).containsExactly(21L, 22L, 23L);
    assertThat(responses.get(1).suggestedFilmStock().name()).isEqualTo("Kodak Ektar 100");
    assertThat(responses.get(2).suggestedFilmStock()).isNull();
    verify(masterdataService).getFilmStocksByIds(Set.of(PORTRA_ID, EKTAR_ID));
    verify(masterdataService, never()).findFilmStock(anyLong());
  }

  @Test
  @DisplayName("UC40: công tắc tắt → job không bổ sung embedding; bật → bổ sung dòng còn thiếu")
  void retryQueued_addsMissingEmbeddings() {
    when(embedder.isReady()).thenReturn(true);
    when(imageAnalysisRepository.findMissingEmbedding(anyInt())).thenReturn(List.of(5L, 6L));
    when(dispatcher.embedNow(5L)).thenReturn(false);
    when(dispatcher.embedNow(6L)).thenReturn(true);

    assertThat(service(false).retryQueued()).isZero();
    verify(dispatcher, never()).embedNow(anyLong());

    // Ảnh 5 lỗi không chặn ảnh 6.
    assertThat(service(true).retryQueued()).isEqualTo(1);
    verify(dispatcher).embedNow(6L);
  }

  @Test
  @DisplayName("UC40, UH-08: thử lại và bổ sung embedding dùng chung giới hạn 30 giây mỗi lượt")
  void retryQueued_sharesTimeBudgetWithEmbedding() {
    when(embedder.isReady()).thenReturn(true);
    when(imageAnalysisRepository.findRetryQueue(any(), any(), any(), any()))
        .thenReturn(List.of(1L, 2L));
    when(imageAnalysisRepository.findMissingEmbedding(anyInt()))
        .thenReturn(List.of(11L, 12L, 13L, 14L));
    when(dispatcher.processNow(anyLong()))
        .thenAnswer(
            inv -> {
              advanceClock(8);
              return Optional.of(Outcome.COMPLETED);
            });
    when(dispatcher.embedNow(anyLong()))
        .thenAnswer(
            inv -> {
              advanceClock(8);
              return true;
            });

    // Giây 0, 8: phân tích; giây 16, 24: embedding; giây 32 thì dừng.
    assertThat(service(true).retryQueued()).isEqualTo(4);
    verify(dispatcher, never()).embedNow(13L);
  }

  @Test
  @DisplayName("UC40: công tắc tắt → xác nhận không tạo lại embedding; bật → tạo lại")
  void listener_confirmed_respectsSwitch() {
    ImageAnalysisService target = mock(ImageAnalysisService.class);

    new ImageAnalysisEventListener(target, properties(false))
        .onAnalysisConfirmed(new ImageAnalysisConfirmedEvent(11L));
    verifyNoInteractions(target);

    new ImageAnalysisEventListener(target, properties(true))
        .onAnalysisConfirmed(new ImageAnalysisConfirmedEvent(11L));
    verify(target).refreshEmbedding(11L);
  }

  @Test
  @DisplayName("UC40, BR-67: nội dung đổi → xoá vector cũ; giữ nguyên gợi ý → giữ vector, vẫn báo embed lại")
  void confirm_clearsEmbeddingOnlyWhenContentChanges() {
    ImageAnalysis analysis = completed(11L, 21L, PORTRA_ID);
    analysis.setStyleTags(List.of("portrait"));
    when(masterdataService.findFilmStock(anyLong()))
        .thenReturn(Optional.of(stock(PORTRA_ID, "Portra 400")));
    when(imageAnalysisRepository.findById(11L)).thenReturn(Optional.of(analysis));
    when(archiveService.findScanFileRef(21L)).thenReturn(Optional.of(scan(21L)));

    service(true)
        .confirm(OWNER_ID, 11L, new ConfirmImageAnalysisRequest(List.of("portrait"), PORTRA_ID));
    verify(imageAnalysisRepository, never()).clearEmbedding(anyLong());

    service(true)
        .confirm(OWNER_ID, 11L, new ConfirmImageAnalysisRequest(List.of("portrait"), EKTAR_ID));
    verify(imageAnalysisRepository).clearEmbedding(11L);
    verify(eventPublisher, times(2)).publishEvent(new ImageAnalysisConfirmedEvent(11L));
  }

  @Test
  @DisplayName("Func110-UTCID03 requestAnalysis image 201 of the day is refused; next VN day is OK")
  void requestAnalysis_dailyQuota() {
    ImageAnalysis failed = completed(11L, 21L, null);
    when(archiveService.getCurrentScanFileRefs(FILM_ROLL_ID)).thenReturn(List.of(scan(21L)));
    when(imageAnalysisRepository.findByScanFileIdIn(anyCollection())).thenReturn(List.of(failed));
    // NOW = 10:00 giờ VN ngày 17/12 → đầu ngày là 17:00 UTC ngày 16/12.
    Instant today = Instant.parse("2026-12-16T17:00:00Z");
    Instant tomorrow = Instant.parse("2026-12-17T17:00:00Z");

    // Ảnh FAILED gửi lại cũng tính: đã dùng 199 → ảnh thứ 200 được, đã dùng 200 → ảnh 201 bị chặn.
    failed.setStatus(ImageAnalysisStatus.FAILED);
    when(aiInteractionRepository.sumRequestedImages(OWNER_ID, today)).thenReturn(199L);
    service(true).requestAnalysis(OWNER_ID, ARCHIVE_ROLL_ID);
    verify(dispatcher).dispatch(List.of(11L));
    ArgumentCaptor<AiInteraction> saved = ArgumentCaptor.forClass(AiInteraction.class);
    verify(aiInteractionRepository).save(saved.capture());
    assertThat(saved.getValue().getUserAccountId()).isEqualTo(OWNER_ID);
    assertThat(saved.getValue().getFeature()).isEqualTo(AiFeature.IMAGE_ANALYSIS);
    assertThat(saved.getValue().getRequestPayload())
        .isEqualTo(Map.of("archiveRollId", ARCHIVE_ROLL_ID, "requestedImages", 1));

    failed.setStatus(ImageAnalysisStatus.FAILED);
    when(aiInteractionRepository.sumRequestedImages(OWNER_ID, today)).thenReturn(200L);
    assertThatThrownBy(() -> service(true).requestAnalysis(OWNER_ID, ARCHIVE_ROLL_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex ->
                assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.AI_IMAGE_ANALYSIS_QUOTA_EXCEEDED));
    verify(dispatcher, times(1)).dispatch(anyList());

    // 00:00 giờ VN ngày 18/12: mốc đếm là ngày mới, chưa dùng ảnh nào.
    failed.setStatus(ImageAnalysisStatus.FAILED);
    when(clock.instant()).thenReturn(tomorrow);
    when(aiInteractionRepository.sumRequestedImages(OWNER_ID, tomorrow)).thenReturn(0L);
    service(true).requestAnalysis(OWNER_ID, ARCHIVE_ROLL_ID);
    verify(dispatcher, times(2)).dispatch(anyList());
  }

  @Test
  @DisplayName("Func110-UTCID04 requestAnalysis does not count PENDING or COMPLETED images")
  void requestAnalysis_pendingAndCompletedAreFree() {
    ImageAnalysis pending = completed(11L, 21L, null);
    pending.setStatus(ImageAnalysisStatus.PENDING);
    when(archiveService.getCurrentScanFileRefs(FILM_ROLL_ID))
        .thenReturn(List.of(scan(21L), scan(22L)));
    when(imageAnalysisRepository.findByScanFileIdIn(anyCollection()))
        .thenReturn(List.of(pending, completed(12L, 22L, PORTRA_ID)));

    service(true).requestAnalysis(OWNER_ID, ARCHIVE_ROLL_ID);

    verifyNoInteractions(aiInteractionRepository);
    verify(dispatcher).dispatch(List.of(11L));
  }

  @Test
  @DisplayName(
      "Func110-UTCID05 requestAnalysis creates rows for 2 new previews and uses 2 images")
  void requestAnalysis_newPreviewsUseQuota() {
    List<ImageAnalysis> stored = givenTwoNewPreviews();
    when(aiInteractionRepository.sumRequestedImages(OWNER_ID, START_OF_VN_DAY)).thenReturn(0L);

    List<ImageAnalysisResponse> result = service(true).requestAnalysis(OWNER_ID, ARCHIVE_ROLL_ID);

    assertThat(result).hasSize(2);
    assertThat(stored)
        .extracting(ImageAnalysis::getScanFileId, ImageAnalysis::getStatus)
        .containsExactly(
            tuple(21L, ImageAnalysisStatus.PENDING),
            tuple(22L, ImageAnalysisStatus.PENDING));
    verify(dispatcher).dispatch(List.of(11L, 12L));
    assertQuotaRowSaved(2);
  }

  @Test
  @DisplayName(
      "Func110-UTCID06 requestAnalysis reaching exactly 200 images (198 + 2) is allowed")
  void requestAnalysis_exactlyReachingQuotaIsAllowed() {
    givenTwoNewPreviews();
    when(aiInteractionRepository.sumRequestedImages(OWNER_ID, START_OF_VN_DAY)).thenReturn(198L);

    service(true).requestAnalysis(OWNER_ID, ARCHIVE_ROLL_ID);

    verify(dispatcher).dispatch(List.of(11L, 12L));
    assertQuotaRowSaved(2);
  }

  @Test
  @DisplayName(
      "Func110-UTCID07 requestAnalysis RETRYING image over quota throws QUOTA_EXCEEDED")
  void requestAnalysis_retryingImageCountsTowardQuota() {
    ImageAnalysis retrying = completed(11L, 21L, null);
    retrying.setStatus(ImageAnalysisStatus.RETRYING);
    when(archiveService.getCurrentScanFileRefs(FILM_ROLL_ID)).thenReturn(List.of(scan(21L)));
    when(imageAnalysisRepository.findByScanFileIdIn(anyCollection()))
        .thenReturn(List.of(retrying));
    when(aiInteractionRepository.sumRequestedImages(OWNER_ID, START_OF_VN_DAY)).thenReturn(200L);

    assertThatThrownBy(() -> service(true).requestAnalysis(OWNER_ID, ARCHIVE_ROLL_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex ->
                assertThat(ex.getErrorCode())
                    .isEqualTo(ErrorCode.AI_IMAGE_ANALYSIS_QUOTA_EXCEEDED));
    verify(dispatcher, never()).dispatch(anyList());
    verify(aiInteractionRepository, never()).save(any());
  }

  @Test
  @DisplayName(
      "Func110-UTCID08 requestAnalysis of unknown archive roll throws ARCHIVE_ROLL_NOT_FOUND")
  void requestAnalysis_unknownArchiveRoll() {
    when(archiveService.findFilmRollId(404L)).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service(true).requestAnalysis(OWNER_ID, 404L))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ARCHIVE_ROLL_NOT_FOUND));
    verifyNoInteractions(dispatcher, imageAnalysisRepository, aiInteractionRepository);
  }

  @Test
  @DisplayName("Func110-UTCID09 requestAnalysis of roll without previews returns empty list")
  void requestAnalysis_rollWithoutPreviews() {
    when(archiveService.getCurrentScanFileRefs(FILM_ROLL_ID)).thenReturn(List.of());

    List<ImageAnalysisResponse> result = service(true).requestAnalysis(OWNER_ID, ARCHIVE_ROLL_ID);

    assertThat(result).isEmpty();
    verify(dispatcher, never()).dispatch(anyList());
    verifyNoInteractions(aiInteractionRepository);
  }

  @Test
  @DisplayName(
      "Func110-UTCID10 requestAnalysis resets a FAILED image to PENDING with 0 attempts")
  void requestAnalysis_failedImageIsReset() {
    ImageAnalysis failed = completed(11L, 21L, null);
    failed.setStatus(ImageAnalysisStatus.FAILED);
    failed.setAttemptCount((short) 3);
    failed.setLastError("LLM timeout");
    when(archiveService.getCurrentScanFileRefs(FILM_ROLL_ID)).thenReturn(List.of(scan(21L)));
    when(imageAnalysisRepository.findByScanFileIdIn(anyCollection())).thenReturn(List.of(failed));
    when(aiInteractionRepository.sumRequestedImages(OWNER_ID, START_OF_VN_DAY)).thenReturn(0L);

    service(true).requestAnalysis(OWNER_ID, ARCHIVE_ROLL_ID);

    assertThat(failed.getStatus()).isEqualTo(ImageAnalysisStatus.PENDING);
    assertThat(failed.getAttemptCount()).isEqualTo((short) 0);
    assertThat(failed.getLastError()).isNull();
    verify(imageAnalysisRepository).save(failed);
    verify(dispatcher).dispatch(List.of(11L));
    assertQuotaRowSaved(1);
  }

  /** Hai ảnh xem trước 21, 22 chưa từng phân tích; dòng mới được gán id 11, 12 khi lưu. */
  private List<ImageAnalysis> givenTwoNewPreviews() {
    List<ImageAnalysis> stored = new ArrayList<>();
    when(archiveService.getCurrentScanFileRefs(FILM_ROLL_ID))
        .thenReturn(List.of(scan(21L), scan(22L)));
    when(imageAnalysisRepository.saveAll(any()))
        .thenAnswer(
            inv -> {
              List<ImageAnalysis> rows = inv.getArgument(0);
              for (ImageAnalysis row : rows) {
                ReflectionTestUtils.setField(row, "id", 11L + stored.size());
                stored.add(row);
              }
              return rows;
            });
    when(imageAnalysisRepository.findByScanFileIdIn(anyCollection()))
        .thenAnswer(inv -> List.copyOf(stored));
    return stored;
  }

  private void assertQuotaRowSaved(int requestedImages) {
    ArgumentCaptor<AiInteraction> saved = ArgumentCaptor.forClass(AiInteraction.class);
    verify(aiInteractionRepository).save(saved.capture());
    assertThat(saved.getValue().getUserAccountId()).isEqualTo(OWNER_ID);
    assertThat(saved.getValue().getFeature()).isEqualTo(AiFeature.IMAGE_ANALYSIS);
    assertThat(saved.getValue().getRequestPayload())
        .isEqualTo(Map.of("archiveRollId", ARCHIVE_ROLL_ID, "requestedImages", requestedImages));
  }

  @Test
  @DisplayName("UC40: độ giống = 1 − khoảng cách cosine, kẹp 0..1, 3 chữ số thập phân")
  void similarity_isClampedAndRounded() {
    assertThat(ImageAnalysisServiceImpl.similarity(0.0)).isEqualByComparingTo("1.000");
    assertThat(ImageAnalysisServiceImpl.similarity(0.12345)).isEqualByComparingTo("0.877");
    assertThat(ImageAnalysisServiceImpl.similarity(1.7)).isEqualByComparingTo("0");
    assertThat(ImageAnalysisServiceImpl.similarity(-0.0000001)).isEqualByComparingTo("1");
  }

  private void advanceClock(long seconds) {
    Instant later = clock.instant().plusSeconds(seconds);
    when(clock.instant()).thenReturn(later);
  }

  private ImageAnalysisServiceImpl service(boolean enabled) {
    return new ImageAnalysisServiceImpl(
        imageAnalysisRepository,
        aiInteractionRepository,
        archiveService,
        digitalFilmArchiveService,
        masterdataService,
        systemParameterService,
        storageClient,
        dispatcher,
        embedder,
        new ImageAnalysisMapper(),
        properties(enabled),
        eventPublisher,
        clock,
        transactionManager);
  }

  private static ImageAnalysisProperties properties(boolean enabled) {
    return new ImageAnalysisProperties(Duration.ofSeconds(8), 3, enabled, 200);
  }

  private static ImageAnalysis completed(Long id, Long scanFileId, Long filmStockId) {
    ImageAnalysis analysis = new ImageAnalysis();
    ReflectionTestUtils.setField(analysis, "id", id);
    analysis.setScanFileId(scanFileId);
    analysis.setStatus(ImageAnalysisStatus.COMPLETED);
    analysis.setPredictedFilmStockId(filmStockId);
    analysis.setFilmStockConfidence(filmStockId == null ? null : new BigDecimal("0.900"));
    return analysis;
  }

  private static ScanFileRefResponse scan(long id) {
    return new ScanFileRefResponse(
        id, FILM_ROLL_ID, (short) 1, "blob/" + id + ".jpg", true, (short) 64, (short) 48);
  }

  private static FilmStockResponse stock(long id, String name) {
    return new FilmStockResponse(
        id, name, "Kodak", (short) 400, 1L, "C-41", CatalogStatus.DISCONTINUED);
  }
}
