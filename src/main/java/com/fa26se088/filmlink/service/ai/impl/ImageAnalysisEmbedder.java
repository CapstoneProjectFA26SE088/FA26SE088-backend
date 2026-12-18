package com.fa26se088.filmlink.service.ai.impl;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.llm.LlmClient.EmbeddingResult;
import com.fa26se088.filmlink.client.llm.LlmClientException;
import com.fa26se088.filmlink.entity.ai.ImageAnalysis;
import com.fa26se088.filmlink.entity.ai.enums.ImageAnalysisStatus;
import com.fa26se088.filmlink.entity.masterdata.enums.SystemParameterKey;
import com.fa26se088.filmlink.repository.ai.ImageAnalysisRepository;
import com.fa26se088.filmlink.service.masterdata.MasterdataService;
import com.fa26se088.filmlink.service.masterdata.SystemParameterService;
import jakarta.annotation.PreDestroy;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * UC40: tạo embedding của <b>một</b> phân tích {@code COMPLETED} để tìm ảnh tương tự.
 *
 * <p>Embedding là phần phụ: mọi lỗi chỉ log (không log nội dung), trạng thái phân tích giữ nguyên,
 * cột {@code embedding} còn {@code null} để job {@code image-analysis-retry} bổ sung. Không giữ
 * transaction trong lúc gọi LLM.
 */
@Slf4j
@Component
public class ImageAnalysisEmbedder {

  /** Nội dung đổi trong lúc đang embed (Photographer vừa sửa) thì embed lại, tối đa số lần này. */
  static final int MAX_ROUNDS = 3;

  private final ImageAnalysisRepository imageAnalysisRepository;
  private final LlmClient llmClient;
  private final MasterdataService masterdataService;
  private final SystemParameterService systemParameterService;
  private final ImageAnalysisProperties properties;
  private final TransactionTemplate readTx;
  private final TransactionTemplate writeTx;
  private final ExecutorService llmExecutor = Executors.newVirtualThreadPerTaskExecutor();

  public ImageAnalysisEmbedder(
      ImageAnalysisRepository imageAnalysisRepository,
      LlmClient llmClient,
      MasterdataService masterdataService,
      SystemParameterService systemParameterService,
      ImageAnalysisProperties properties,
      PlatformTransactionManager transactionManager) {
    this.imageAnalysisRepository = imageAnalysisRepository;
    this.llmClient = llmClient;
    this.masterdataService = masterdataService;
    this.systemParameterService = systemParameterService;
    this.properties = properties;
    this.readTx = new TransactionTemplate(transactionManager);
    this.readTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    this.readTx.setReadOnly(true);
    this.writeTx = new TransactionTemplate(transactionManager);
    this.writeTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  @PreDestroy
  void shutdown() {
    llmExecutor.shutdownNow();
  }

  /**
   * Có tạo được embedding lúc này không: tính năng bật, LLM đã cấu hình, {@code EMBEDDING_MODEL} là
   * model mà index hỗ trợ.
   */
  public boolean isReady() {
    if (!properties.enabled() || !llmClient.isAvailable()) {
      return false;
    }
    String model = systemParameterService.getString(SystemParameterKey.EMBEDDING_MODEL);
    if (!ImageAnalysisRepository.SUPPORTED_EMBEDDING_MODEL.equals(model)) {
      log.warn(
          "EMBEDDING_MODEL '{}' has no image_analyses index (expected '{}'); embedding skipped",
          model,
          ImageAnalysisRepository.SUPPORTED_EMBEDDING_MODEL);
      return false;
    }
    return true;
  }

  /**
   * UC40: tạo (lại) embedding từ nội dung hiện tại của phân tích. Không ném lỗi.
   *
   * @return {@code true} nếu đã ghi embedding
   */
  public boolean embed(Long analysisId) {
    try {
      if (!isReady()) {
        return false;
      }
      for (int round = 0; round < MAX_ROUNDS; round++) {
        Optional<String> text =
            readTx.execute(tx -> imageAnalysisRepository.findById(analysisId).map(this::textOf));
        if (text == null || text.isEmpty() || text.get().isEmpty()) {
          return false;
        }
        String vector = KnowledgeBaseText.toVectorLiteral(callLlm(text.get()));
        if (Boolean.TRUE.equals(writeTx.execute(tx -> save(analysisId, text.get(), vector)))) {
          log.info("Image analysis {} embedded", analysisId);
          return true;
        }
      }
      log.info("Image analysis {} kept changing while embedding; left to the job", analysisId);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    } catch (TimeoutException | ExecutionException | RuntimeException ex) {
      Throwable cause =
          ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
      log.warn(
          "Image analysis {} not embedded ({}); the retry job will pick it up",
          analysisId,
          cause.getClass().getSimpleName());
    }
    return false;
  }

  /**
   * Khoá dòng rồi mới so nội dung: lần xác nhận của Photographer hoặc đã commit trước (nội dung khác
   * → bỏ vector cũ) hoặc phải chờ (rồi tự xoá vector này). Không bao giờ giữ vector của nội dung cũ.
   */
  private boolean save(Long analysisId, String embeddedText, String vector) {
    boolean unchanged =
        imageAnalysisRepository
            .findForUpdateById(analysisId)
            .map(this::textOf)
            .filter(embeddedText::equals)
            .isPresent();
    return unchanged
        && imageAnalysisRepository.updateEmbedding(
                analysisId, ImageAnalysisRepository.SUPPORTED_EMBEDDING_MODEL, vector)
            == 1;
  }

  /** Chuỗi đem embed; rỗng khi chưa {@code COMPLETED} hoặc không có thông tin nào. */
  private String textOf(ImageAnalysis analysis) {
    if (analysis.getStatus() != ImageAnalysisStatus.COMPLETED) {
      return "";
    }
    Long filmStockId = ImageAnalysisEmbeddingText.effectiveFilmStockId(analysis);
    String filmStockName =
        filmStockId == null
            ? null
            : masterdataService.getFilmStocksByIds(List.of(filmStockId)).stream()
                .findFirst()
                .map(ImageAnalysisProcessor::displayName)
                .orElse(null);
    return ImageAnalysisEmbeddingText.of(analysis, filmStockName);
  }

  private float[] callLlm(String text)
      throws InterruptedException, ExecutionException, TimeoutException {
    Future<EmbeddingResult> future =
        llmExecutor.submit(
            () ->
                llmClient.embed(List.of(text), ImageAnalysisRepository.SUPPORTED_EMBEDDING_MODEL));
    EmbeddingResult result;
    try {
      result = future.get(properties.timeout().toMillis(), TimeUnit.MILLISECONDS);
    } finally {
      future.cancel(true);
    }
    if (result.vectors().size() != 1
        || result.vectors().getFirst().length != KnowledgeBaseText.EMBEDDING_DIMENSIONS) {
      throw new LlmClientException("Unexpected embedding shape");
    }
    return result.vectors().getFirst();
  }
}
