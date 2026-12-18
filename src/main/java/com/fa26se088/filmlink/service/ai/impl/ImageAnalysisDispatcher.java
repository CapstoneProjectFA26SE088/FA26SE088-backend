package com.fa26se088.filmlink.service.ai.impl;

import com.fa26se088.filmlink.service.ai.impl.ImageAnalysisProcessor.Outcome;
import jakarta.annotation.PreDestroy;
import java.util.Collection;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * UC40: chạy {@link ImageAnalysisProcessor} rồi {@link ImageAnalysisEmbedder} trên virtual thread,
 * tối đa {@value #MAX_CONCURRENT} ảnh cùng lúc (giới hạn chi phí / rate limit LLM). Người
 * gọi (upload của lab, API của Photographer) <b>không</b> chờ.
 *
 * <p>Mỗi dòng chỉ có một luồng xử lý trong instance này ({@code inFlight}): job thử lại và xử lý
 * nền không đếm trùng lần thử. Lỗi bất ngờ chỉ log, dòng giữ nguyên trạng thái để job thử lại.
 */
@Slf4j
@Component
public class ImageAnalysisDispatcher {

  static final int MAX_CONCURRENT = 3;

  private final ImageAnalysisProcessor processor;
  private final ImageAnalysisEmbedder embedder;
  private final Semaphore permits = new Semaphore(MAX_CONCURRENT);
  private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

  public ImageAnalysisDispatcher(
      ImageAnalysisProcessor processor, ImageAnalysisEmbedder embedder) {
    this.processor = processor;
    this.embedder = embedder;
  }

  @PreDestroy
  void shutdown() {
    executor.shutdownNow();
  }

  /** Giao các dòng cho xử lý nền rồi trả về ngay. Dòng đang được xử lý thì bỏ qua. */
  public void dispatch(Collection<Long> analysisIds) {
    for (Long id : analysisIds) {
      if (!inFlight.add(id)) {
        continue;
      }
      try {
        executor.execute(() -> runGuarded(id));
      } catch (RejectedExecutionException ex) {
        inFlight.remove(id);
        log.warn("Image analysis {} not dispatched: executor is shut down", id);
      }
    }
  }

  /**
   * Xử lý đồng bộ một dòng trong luồng gọi (job thử lại), vẫn tôn trọng giới hạn đồng thời.
   *
   * @return rỗng nếu dòng đang được luồng khác xử lý
   */
  public Optional<Outcome> processNow(Long analysisId) {
    if (!inFlight.add(analysisId)) {
      return Optional.empty();
    }
    try {
      permits.acquire();
    } catch (InterruptedException ex) {
      inFlight.remove(analysisId);
      Thread.currentThread().interrupt();
      return Optional.empty();
    }
    try {
      return Optional.of(processAndEmbed(analysisId));
    } finally {
      permits.release();
      inFlight.remove(analysisId);
    }
  }

  /**
   * Tạo lại embedding ở luồng nền rồi trả về ngay (Photographer vừa xác nhận / sửa). Không dùng
   * {@code inFlight}: nếu một lần embed khác đang chạy với nội dung cũ, {@link
   * ImageAnalysisEmbedder} tự phát hiện và không ghi vector cũ.
   */
  public void dispatchEmbedding(Long analysisId) {
    try {
      executor.execute(() -> embedNow(analysisId));
    } catch (RejectedExecutionException ex) {
      log.warn("Image analysis {} not re-embedded: executor is shut down", analysisId);
    }
  }

  /**
   * Tạo embedding đồng bộ trong luồng gọi, tôn trọng giới hạn đồng thời. Không ném lỗi.
   *
   * @return {@code true} nếu đã ghi embedding
   */
  public boolean embedNow(Long analysisId) {
    try {
      permits.acquire();
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return false;
    }
    try {
      return embedder.embed(analysisId);
    } finally {
      permits.release();
    }
  }

  /** Embedding chạy sau khi phân tích đã commit {@code COMPLETED}; lỗi không đổi kết quả. */
  private Outcome processAndEmbed(Long analysisId) {
    Outcome outcome = processor.process(analysisId);
    if (outcome == Outcome.COMPLETED) {
      embedder.embed(analysisId);
    }
    return outcome;
  }

  private void runGuarded(Long analysisId) {
    boolean acquired = false;
    try {
      permits.acquire();
      acquired = true;
      processAndEmbed(analysisId);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    } catch (RuntimeException ex) {
      log.error("Image analysis {} crashed; the retry job will pick it up", analysisId, ex);
    } finally {
      if (acquired) {
        permits.release();
      }
      inFlight.remove(analysisId);
    }
  }
}
