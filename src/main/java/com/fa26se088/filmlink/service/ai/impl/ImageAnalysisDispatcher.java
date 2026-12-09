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
 * UC40: chạy {@link ImageAnalysisProcessor} trên virtual thread, tối đa {@value #MAX_CONCURRENT}
 * ảnh cùng lúc (giới hạn chi phí / rate limit LLM). Người gọi (upload của lab, API của Photographer)
 * <b>không</b> chờ.
 *
 * <p>Mỗi dòng chỉ có một luồng xử lý trong instance này ({@code inFlight}): job thử lại và xử lý
 * nền không đếm trùng lần thử. Lỗi bất ngờ chỉ log, dòng giữ nguyên trạng thái để job thử lại.
 */
@Slf4j
@Component
public class ImageAnalysisDispatcher {

  static final int MAX_CONCURRENT = 3;

  private final ImageAnalysisProcessor processor;
  private final Semaphore permits = new Semaphore(MAX_CONCURRENT);
  private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

  public ImageAnalysisDispatcher(ImageAnalysisProcessor processor) {
    this.processor = processor;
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
      return Optional.of(processor.process(analysisId));
    } finally {
      permits.release();
      inFlight.remove(analysisId);
    }
  }

  private void runGuarded(Long analysisId) {
    boolean acquired = false;
    try {
      permits.acquire();
      acquired = true;
      processor.process(analysisId);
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
