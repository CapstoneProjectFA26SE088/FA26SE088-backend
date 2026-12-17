package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.dto.ai.request.ConfirmImageAnalysisRequest;
import com.fa26se088.filmlink.dto.ai.response.ImageAnalysisResponse;
import com.fa26se088.filmlink.dto.archive.response.ScanFileRefResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.entity.ai.ImageAnalysis;
import com.fa26se088.filmlink.entity.ai.enums.ImageAnalysisStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.mapper.ai.ImageAnalysisMapper;
import com.fa26se088.filmlink.repository.ai.ImageAnalysisRepository;
import com.fa26se088.filmlink.service.ai.ImageAnalysisService;
import com.fa26se088.filmlink.service.ai.impl.ImageAnalysisProcessor.Outcome;
import com.fa26se088.filmlink.service.ai.listener.ImageAnalysisEventListener;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import com.fa26se088.filmlink.service.archive.event.PreviewScansAddedEvent;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import com.fa26se088.filmlink.service.order.DigitalFilmArchiveService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;

/** UC40, BR-67, UH-08: công tắc tính năng, giới hạn job thử lại, nguồn gốc tag, nạp tên theo lô. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ImageAnalysisServiceImplTest {

  private static final Instant NOW = Instant.parse("2026-12-17T03:00:00Z");
  private static final long OWNER_ID = 1L;
  private static final long ARCHIVE_ROLL_ID = 2L;
  private static final long FILM_ROLL_ID = 3L;
  private static final long PORTRA_ID = 7L;
  private static final long EKTAR_ID = 8L;

  @Mock private ImageAnalysisRepository imageAnalysisRepository;
  @Mock private ArchiveService archiveService;
  @Mock private DigitalFilmArchiveService digitalFilmArchiveService;
  @Mock private MasterdataService masterdataService;
  @Mock private ImageAnalysisDispatcher dispatcher;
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
  }

  @Test
  @DisplayName("UC40: tính năng tắt → yêu cầu phân tích trả 503, không tạo dòng, không gọi AI")
  void requestAnalysis_disabled() {
    assertThatThrownBy(() -> service(false).requestAnalysis(OWNER_ID, ARCHIVE_ROLL_ID))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_PROVIDER_UNAVAILABLE));

    verifyNoInteractions(dispatcher, imageAnalysisRepository);
  }

  @Test
  @DisplayName("UC40, BR-04: cuộn không phải của mình → 404 kể cả khi tính năng tắt")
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

  private ImageAnalysisServiceImpl service(boolean enabled) {
    return new ImageAnalysisServiceImpl(
        imageAnalysisRepository,
        archiveService,
        digitalFilmArchiveService,
        masterdataService,
        dispatcher,
        new ImageAnalysisMapper(),
        properties(enabled),
        clock,
        transactionManager);
  }

  private static ImageAnalysisProperties properties(boolean enabled) {
    return new ImageAnalysisProperties(Duration.ofSeconds(8), 3, enabled);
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
    return new ScanFileRefResponse(id, FILM_ROLL_ID, (short) 1, "blob/" + id + ".jpg", true);
  }

  private static FilmStockResponse stock(long id, String name) {
    return new FilmStockResponse(
        id, name, "Kodak", (short) 400, 1L, "C-41", CatalogStatus.DISCONTINUED);
  }
}
