package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatMessage;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatResult;
import com.fa26se088.filmlink.client.llm.LlmClientException;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.dto.archive.response.ScanFileRefResponse;
import com.fa26se088.filmlink.dto.masterdata.response.FilmStockResponse;
import com.fa26se088.filmlink.entity.ai.AiInteraction;
import com.fa26se088.filmlink.entity.ai.ImageAnalysis;
import com.fa26se088.filmlink.entity.ai.enums.AiFeature;
import com.fa26se088.filmlink.entity.ai.enums.AiInteractionStatus;
import com.fa26se088.filmlink.entity.ai.enums.ImageAnalysisStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.repository.ai.AiInteractionRepository;
import com.fa26se088.filmlink.repository.ai.ImageAnalysisRepository;
import com.fa26se088.filmlink.service.ai.impl.ImageAnalysisProcessor.Outcome;
import com.fa26se088.filmlink.service.archive.ArchiveService;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** UC40, BR-67, UH-08: processor đếm lần thử và chuyển trạng thái (LLM luôn là mock). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ImageAnalysisProcessorTest {

  private static final long ANALYSIS_ID = 11L;
  private static final long SCAN_ID = 21L;
  private static final long PORTRA_ID = 1L;

  @Mock private ImageAnalysisRepository imageAnalysisRepository;
  @Mock private AiInteractionRepository aiInteractionRepository;
  @Mock private ArchiveService archiveService;
  @Mock private StorageClient storageClient;
  @Mock private LlmClient llmClient;
  @Mock private MasterdataService masterdataService;
  @Mock private SystemParameterService systemParameterService;
  @Mock private PlatformTransactionManager transactionManager;

  private ImageAnalysisProcessor processor;
  private ImageAnalysis analysis;

  @BeforeEach
  void setUp() throws IOException {
    processor =
        new ImageAnalysisProcessor(
            imageAnalysisRepository,
            aiInteractionRepository,
            archiveService,
            storageClient,
            llmClient,
            masterdataService,
            systemParameterService,
            new ImageAnalysisProperties(Duration.ofSeconds(2), 3, true),
            transactionManager);
    when(transactionManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
    analysis = new ImageAnalysis();
    analysis.setScanFileId(SCAN_ID);
    when(imageAnalysisRepository.findById(ANALYSIS_ID)).thenReturn(Optional.of(analysis));
    when(imageAnalysisRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(archiveService.findScanFileRef(SCAN_ID))
        .thenReturn(Optional.of(new ScanFileRefResponse(SCAN_ID, 5L, (short) 1, "blob/a.jpg", true)));
    when(storageClient.download("blob/a.jpg")).thenReturn(jpeg(1200, 800));
    when(llmClient.isAvailable()).thenReturn(true);
    when(masterdataService.getFilmStocks(null))
        .thenReturn(
            List.of(
                new FilmStockResponse(
                    PORTRA_ID, "Portra 400", "Kodak", (short) 400, 1L, "C-41", CatalogStatus.ACTIVE),
                new FilmStockResponse(
                    2L, "Ektar 100", "Kodak", (short) 100, 1L, "C-41", CatalogStatus.ACTIVE)));
    when(systemParameterService.getDecimal(SystemParameterKey.IMAGE_ANALYSIS_CONFIDENCE_THRESHOLD))
        .thenReturn(new BigDecimal("0.80"));
  }

  @Test
  @DisplayName("B1-11 processor: confidence ≥ ngưỡng → COMPLETED, có dòng phim gợi ý, ghi ai_interactions SUCCEEDED")
  void process_success() {
    llmReturns(
        "{\"filmStock\":\"Kodak Portra 400\",\"confidence\":0.91,"
            + "\"styleTags\":[\"portrait\",\"warm-tone\"],\"description\":\"Chân dung.\"}");

    assertThat(processor.process(ANALYSIS_ID)).isEqualTo(Outcome.COMPLETED);

    assertThat(analysis.getStatus()).isEqualTo(ImageAnalysisStatus.COMPLETED);
    assertThat(analysis.getAttemptCount()).isEqualTo((short) 1);
    assertThat(analysis.getPredictedFilmStockId()).isEqualTo(PORTRA_ID);
    assertThat(analysis.getFilmStockConfidence()).isEqualByComparingTo("0.910");
    assertThat(analysis.getStyleTags()).containsExactly("portrait", "warm-tone");
    assertThat(analysis.isConfirmed()).isFalse();
    AiInteraction interaction = savedInteraction();
    assertThat(interaction.getFeature()).isEqualTo(AiFeature.IMAGE_ANALYSIS);
    assertThat(interaction.getStatus()).isEqualTo(AiInteractionStatus.SUCCEEDED);
    assertThat(interaction.getUserAccountId()).isNull();
    assertThat(interaction.getPromptTokens()).isEqualTo(900);
  }

  @Test
  @DisplayName("B1-11 processor: gửi ảnh ≤ 512 px và danh sách tên dòng phim, không gửi định danh tài khoản")
  void process_sendsSmallImageAndStockNames() throws IOException {
    llmReturns("{\"filmStock\":null,\"confidence\":0,\"styleTags\":[]}");

    processor.process(ANALYSIS_ID);

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<ChatMessage>> messages = ArgumentCaptor.forClass(List.class);
    ArgumentCaptor<byte[]> image = ArgumentCaptor.forClass(byte[].class);
    verify(llmClient).chatWithImage(messages.capture(), image.capture(), any());
    BufferedImage sent = ImageIO.read(new ByteArrayInputStream(image.getValue()));
    assertThat(Math.max(sent.getWidth(), sent.getHeight())).isEqualTo(512);
    String system = messages.getValue().get(0).content();
    assertThat(system).contains("Kodak Ektar 100; Kodak Portra 400").contains("black-and-white");
  }

  @Test
  @DisplayName("B1-11 confidence dưới ngưỡng → không có dòng phim gợi ý, vẫn lưu confidence và style tag")
  void process_belowThreshold() {
    llmReturns(
        "{\"filmStock\":\"Kodak Portra 400\",\"confidence\":0.5,\"styleTags\":[\"street\"]}");

    assertThat(processor.process(ANALYSIS_ID)).isEqualTo(Outcome.COMPLETED);

    assertThat(analysis.getPredictedFilmStockId()).isNull();
    assertThat(analysis.getFilmStockConfidence()).isEqualByComparingTo("0.500");
    assertThat(analysis.getStyleTags()).containsExactly("street");
  }

  @Test
  @DisplayName("UC40: không phải ảnh phim → không gắn dòng phim, chỉ giữ style tag tìm được")
  void process_notAFilmPhoto() {
    llmReturns("{\"filmStock\":null,\"confidence\":0.95,\"styleTags\":[\"night\"]}");

    assertThat(processor.process(ANALYSIS_ID)).isEqualTo(Outcome.COMPLETED);

    assertThat(analysis.getPredictedFilmStockId()).isNull();
    assertThat(analysis.getFilmStockConfidence()).isNull();
    assertThat(analysis.getStyleTags()).containsExactly("night");
  }

  @Test
  @DisplayName("B1-11 processor: LLM lỗi → RETRYING, đếm lần thử; lần thứ 3 → FAILED")
  void process_failureCountsAttempts() {
    when(llmClient.chatWithImage(anyList(), any(), any()))
        .thenThrow(new LlmClientException("HTTP 429"));

    assertThat(processor.process(ANALYSIS_ID)).isEqualTo(Outcome.RETRYING);
    assertThat(analysis.getStatus()).isEqualTo(ImageAnalysisStatus.RETRYING);
    assertThat(analysis.getAttemptCount()).isEqualTo((short) 1);
    assertThat(analysis.getLastError()).isEqualTo("LLM call failed: LlmClientException");

    assertThat(processor.process(ANALYSIS_ID)).isEqualTo(Outcome.RETRYING);
    assertThat(processor.process(ANALYSIS_ID)).isEqualTo(Outcome.FAILED);
    assertThat(analysis.getStatus()).isEqualTo(ImageAnalysisStatus.FAILED);
    assertThat(analysis.getAttemptCount()).isEqualTo((short) 3);
    assertThat(analysis.getStyleTags()).isNull();

    assertThat(processor.process(ANALYSIS_ID)).isEqualTo(Outcome.SKIPPED);
    assertThat(analysis.getAttemptCount()).isEqualTo((short) 3);
    assertThat(savedInteraction().getStatus()).isEqualTo(AiInteractionStatus.FAILED);
  }

  @Test
  @DisplayName("B1-11 processor: JSON hỏng hoặc LLM chưa cấu hình → một lần lỗi (RETRYING)")
  void process_invalidJsonOrUnavailable() {
    llmReturns("Xin lỗi, tôi không chắc.");
    assertThat(processor.process(ANALYSIS_ID)).isEqualTo(Outcome.RETRYING);
    assertThat(analysis.getLastError()).isEqualTo("LLM returned an unusable JSON result");

    when(llmClient.isAvailable()).thenReturn(false);
    assertThat(processor.process(ANALYSIS_ID)).isEqualTo(Outcome.RETRYING);
    assertThat(analysis.getAttemptCount()).isEqualTo((short) 2);
    assertThat(analysis.getLastError()).isEqualTo("LLM provider is not configured");
  }

  @Test
  @DisplayName("B1-11 processor: LLM quá thời gian chờ → RETRYING")
  void process_timeout() {
    processor =
        new ImageAnalysisProcessor(
            imageAnalysisRepository,
            aiInteractionRepository,
            archiveService,
            storageClient,
            llmClient,
            masterdataService,
            systemParameterService,
            new ImageAnalysisProperties(Duration.ofMillis(100), 3, true),
            transactionManager);
    when(llmClient.chatWithImage(anyList(), any(), any()))
        .thenAnswer(
            inv -> {
              Thread.sleep(2_000);
              return null;
            });

    assertThat(processor.process(ANALYSIS_ID)).isEqualTo(Outcome.RETRYING);
    assertThat(analysis.getLastError()).startsWith("LLM call timed out");
  }

  @Test
  @DisplayName("B1-11 processor: dòng đã COMPLETED → bỏ qua, không gọi LLM")
  void process_skipsCompleted() {
    analysis.setStatus(ImageAnalysisStatus.COMPLETED);

    assertThat(processor.process(ANALYSIS_ID)).isEqualTo(Outcome.SKIPPED);
    verify(llmClient, never()).chatWithImage(anyList(), any(), any());
    verify(imageAnalysisRepository, never()).save(eq(analysis));
  }

  private void llmReturns(String content) {
    when(llmClient.chatWithImage(anyList(), any(), any()))
        .thenReturn(new ChatResult(content, "gpt-4o-mini", 900, 60));
  }

  private AiInteraction savedInteraction() {
    ArgumentCaptor<AiInteraction> captor = ArgumentCaptor.forClass(AiInteraction.class);
    verify(aiInteractionRepository, atLeastOnce()).save(captor.capture());
    return captor.getValue();
  }

  private static byte[] jpeg(int width, int height) throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "jpg", out);
    return out.toByteArray();
  }
}
