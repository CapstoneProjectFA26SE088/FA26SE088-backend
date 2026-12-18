package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.llm.LlmClient.EmbeddingResult;
import com.fa26se088.filmlink.client.llm.LlmClientException;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.entity.ai.ImageAnalysis;
import com.fa26se088.filmlink.entity.ai.enums.ImageAnalysisStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.repository.ai.ImageAnalysisRepository;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** UC40, BR-67, UH-08: chuỗi đem embed và cách xử lý lỗi (LLM luôn là mock). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ImageAnalysisEmbedderTest {

  private static final long ID = 11L;
  private static final long PORTRA_ID = 7L;
  private static final long EKTAR_ID = 8L;
  private static final String MODEL = "text-embedding-3-small";

  @Mock private ImageAnalysisRepository repository;
  @Mock private LlmClient llmClient;
  @Mock private MasterdataService masterdataService;
  @Mock private SystemParameterService systemParameterService;
  @Mock private PlatformTransactionManager transactionManager;

  private ImageAnalysis analysis;
  private ImageAnalysisEmbedder embedder;

  @BeforeEach
  void setUp() {
    analysis = new ImageAnalysis();
    analysis.setStatus(ImageAnalysisStatus.COMPLETED);
    analysis.setDescription("Chân dung ngoài trời.");
    analysis.setStyleTags(List.of("portrait", "warm-tone"));
    analysis.setPredictedFilmStockId(PORTRA_ID);
    when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    when(repository.findById(ID)).thenReturn(Optional.of(analysis));
    when(repository.findForUpdateById(ID)).thenReturn(Optional.of(analysis));
    when(repository.updateEmbedding(anyLong(), anyString(), anyString())).thenReturn(1);
    when(llmClient.isAvailable()).thenReturn(true);
    when(llmClient.embed(anyList(), anyString())).thenReturn(result(1_536));
    when(systemParameterService.getString(SystemParameterKey.EMBEDDING_MODEL)).thenReturn(MODEL);
    when(masterdataService.getFilmStocksByIds(anyCollection()))
        .thenAnswer(
            inv ->
                inv.getArgument(0, List.class).contains(EKTAR_ID)
                    ? List.of(stock(EKTAR_ID, "Ektar 100"))
                    : List.of(stock(PORTRA_ID, "Portra 400")));
    embedder = embedder(true, Duration.ofSeconds(2));
  }

  @AfterEach
  void tearDown() {
    embedder.shutdown();
  }

  @Test
  @DisplayName("UC40: chưa xác nhận → embed mô tả + tag AI + dòng phim AI; ghi vector và model")
  void embed_aiSuggestion() {
    assertThat(embedder.embed(ID)).isTrue();

    verify(llmClient)
        .embed(
            List.of("Chân dung ngoài trời.\nportrait, warm-tone\nKodak Portra 400"), MODEL);
    verify(repository).updateEmbedding(eq(ID), eq(MODEL), startsWith("[0.5,"));
  }

  @Test
  @DisplayName("UC40, BR-67: đã xác nhận / sửa → embed tag và dòng phim của Photographer")
  void embed_userChoiceWins() {
    analysis.setConfirmed(true);
    analysis.setConfirmedStyleTags(List.of("night"));
    analysis.setCorrectedFilmStockId(EKTAR_ID);

    assertThat(embedder.embed(ID)).isTrue();

    verify(llmClient).embed(List.of("Chân dung ngoài trời.\nnight\nKodak Ektar 100"), MODEL);
  }

  @Test
  @DisplayName("UC40: công tắc tắt, LLM chưa cấu hình hoặc sai EMBEDDING_MODEL → không gọi embed")
  void embed_notReady() {
    assertThat(embedder(false, Duration.ofSeconds(2)).embed(ID)).isFalse();

    when(systemParameterService.getString(SystemParameterKey.EMBEDDING_MODEL)).thenReturn("other");
    assertThat(embedder.embed(ID)).isFalse();

    when(llmClient.isAvailable()).thenReturn(false);
    assertThat(embedder.embed(ID)).isFalse();

    verify(llmClient, never()).embed(anyList(), anyString());
  }

  @Test
  @DisplayName("UH-08: embed lỗi, hết giờ hoặc sai số chiều → không ném lỗi, không ghi, vẫn COMPLETED")
  void embed_failuresAreSwallowed() {
    when(llmClient.embed(anyList(), anyString())).thenThrow(new LlmClientException("HTTP 429"));
    assertThat(embedder.embed(ID)).isFalse();

    doReturn(result(3)).when(llmClient).embed(anyList(), anyString());
    assertThat(embedder.embed(ID)).isFalse();

    doAnswer(
            inv -> {
              Thread.sleep(2_000);
              return result(1_536);
            })
        .when(llmClient)
        .embed(anyList(), anyString());
    assertThat(embedder(true, Duration.ofMillis(100)).embed(ID)).isFalse();

    verify(repository, never()).updateEmbedding(anyLong(), anyString(), anyString());
    assertThat(analysis.getStatus()).isEqualTo(ImageAnalysisStatus.COMPLETED);
  }

  @Test
  @DisplayName("UC40: Photographer sửa trong lúc đang embed → bỏ vector cũ, embed lại nội dung mới")
  void embed_contentChangedMeanwhile() {
    when(llmClient.embed(anyList(), anyString()))
        .thenAnswer(
            inv -> {
              analysis.setCorrectedFilmStockId(EKTAR_ID);
              return result(1_536);
            });

    assertThat(embedder.embed(ID)).isTrue();

    verify(llmClient, times(2)).embed(anyList(), anyString());
    verify(repository, times(1)).updateEmbedding(anyLong(), anyString(), anyString());
  }

  @Test
  @DisplayName("UC40: chưa COMPLETED hoặc không có gì để embed → không gọi LLM")
  void embed_nothingToEmbed() {
    analysis.setStatus(ImageAnalysisStatus.RETRYING);
    assertThat(embedder.embed(ID)).isFalse();

    analysis.setStatus(ImageAnalysisStatus.COMPLETED);
    analysis.setDescription(" ");
    analysis.setStyleTags(List.of());
    analysis.setPredictedFilmStockId(null);
    assertThat(embedder.embed(ID)).isFalse();

    verify(llmClient, never()).embed(anyList(), anyString());
  }

  private ImageAnalysisEmbedder embedder(boolean enabled, Duration timeout) {
    return new ImageAnalysisEmbedder(
        repository,
        llmClient,
        masterdataService,
        systemParameterService,
        new ImageAnalysisProperties(timeout, 3, enabled, 200),
        transactionManager);
  }

  private static EmbeddingResult result(int dimensions) {
    float[] vector = new float[dimensions];
    vector[0] = 0.5f;
    return new EmbeddingResult(List.of(vector), MODEL, 12);
  }

  private static FilmStockResponse stock(long id, String name) {
    return new FilmStockResponse(
        id, name, "Kodak", (short) 400, 1L, "C-41", CatalogStatus.ACTIVE);
  }
}
