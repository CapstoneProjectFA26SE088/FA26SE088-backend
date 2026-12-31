package com.fa26se088.filmlink.service.ai.impl;

import com.fa26se088.filmlink.service.ai.ScanQualityAssessmentService.Outcome;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;
import java.util.function.Function;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * UC57: chạy việc chấm ảnh trên virtual thread, tối đa {@value #MAX_CONCURRENT} ảnh cùng lúc (mỗi
 * ảnh giữ một bản giải mã trong RAM). Người gọi (upload của lab) <b>không</b> chờ.
 *
 * <p>Mỗi ảnh chỉ có một luồng xử lý trong instance này ({@code inFlight}). Việc chấm được truyền vào
 * dạng hàm để service và dispatcher không phụ thuộc vòng.
 */
@Slf4j
@Component
public class ScanQualityDispatcher {

  static final int MAX_CONCURRENT = 4;

  private final Semaphore permits = new Semaphore(MAX_CONCURRENT);
  private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

  @PreDestroy
  void shutdown() {
    executor.shutdownNow();
  }

  /**
   * Giao một lô ảnh cho xử lý nền rồi trả về ngay. Ảnh đang được xử lý thì bỏ qua.
   *
   * @param worker chấm một ảnh
   * @param onBatchDone nhận kết quả của mọi ảnh được giao, gọi đúng một lần khi lô xong; không gọi
   *     nếu không có ảnh nào được giao
   * @return số ảnh được giao
   */
  public int dispatch(
      Collection<Long> scanFileIds,
      Function<Long, Outcome> worker,
      Consumer<List<Outcome>> onBatchDone) {
    List<CompletableFuture<Outcome>> tasks = new ArrayList<>();
    for (Long id : scanFileIds) {
      if (!inFlight.add(id)) {
        continue;
      }
      try {
        tasks.add(CompletableFuture.supplyAsync(() -> runGuarded(id, worker), executor));
      } catch (RejectedExecutionException ex) {
        inFlight.remove(id);
        log.warn("Scan quality of scan file {} not dispatched: executor is shut down", id);
      }
    }
    if (!tasks.isEmpty()) {
      CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new))
          .thenRun(() -> onBatchDone.accept(tasks.stream().map(CompletableFuture::join).toList()))
          .exceptionally(
              ex -> {
                log.error("Could not finish a scan quality batch of {} previews", tasks.size(), ex);
                return null;
              });
    }
    return tasks.size();
  }

  private Outcome runGuarded(Long scanFileId, Function<Long, Outcome> worker) {
    boolean acquired = false;
    try {
      permits.acquire();
      acquired = true;
      return worker.apply(scanFileId);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return Outcome.FAILED;
    } catch (RuntimeException ex) {
      log.error("Scan quality assessment of scan file {} crashed", scanFileId, ex);
      return Outcome.FAILED;
    } finally {
      if (acquired) {
        permits.release();
      }
      inFlight.remove(scanFileId);
    }
  }
}
