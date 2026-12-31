package com.fa26se088.filmlink.service.ai.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.fa26se088.filmlink.service.ai.ScanQualityAssessmentService.Outcome;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** UC57: giới hạn đồng thời, chống chạy trùng và báo kết thúc lô của {@link ScanQualityDispatcher}. */
class ScanQualityDispatcherTest {

  private final ScanQualityDispatcher dispatcher = new ScanQualityDispatcher();

  @AfterEach
  void tearDown() {
    dispatcher.shutdown();
  }

  @Test
  @DisplayName("UC57: ảnh đang được chấm thì lần giao sau bỏ qua; xong rồi giao lại được")
  void dispatch_skipsInFlight() throws Exception {
    CountDownLatch release = new CountDownLatch(1);
    CompletableFuture<List<Outcome>> first = new CompletableFuture<>();

    assertThat(
            dispatcher.dispatch(
                List.of(1L),
                id -> {
                  awaitQuietly(release);
                  return Outcome.ASSESSED;
                },
                first::complete))
        .isEqualTo(1);
    assertThat(dispatcher.dispatch(List.of(1L), id -> Outcome.ASSESSED, first::complete)).isZero();

    release.countDown();
    assertThat(first.get(5, TimeUnit.SECONDS)).containsExactly(Outcome.ASSESSED);
    CompletableFuture<List<Outcome>> again = new CompletableFuture<>();
    assertThat(dispatcher.dispatch(List.of(1L), id -> Outcome.SKIPPED, again::complete))
        .isEqualTo(1);
    assertThat(again.get(5, TimeUnit.SECONDS)).containsExactly(Outcome.SKIPPED);
  }

  @Test
  @DisplayName("UC57: tối đa 4 ảnh chạy cùng lúc; ảnh ném lỗi tính FAILED, không chặn ảnh khác")
  void dispatch_limitsConcurrency() throws Exception {
    AtomicInteger running = new AtomicInteger();
    AtomicInteger peak = new AtomicInteger();
    CountDownLatch full = new CountDownLatch(ScanQualityDispatcher.MAX_CONCURRENT);
    CompletableFuture<List<Outcome>> done = new CompletableFuture<>();

    dispatcher.dispatch(
        LongStream.rangeClosed(1, 12).boxed().toList(),
        id -> {
          peak.accumulateAndGet(running.incrementAndGet(), Math::max);
          full.countDown();
          awaitQuietly(full);
          running.decrementAndGet();
          if (id == 12L) {
            throw new IllegalStateException("boom");
          }
          return Outcome.ASSESSED;
        },
        done::complete);

    List<Outcome> outcomes = done.get(10, TimeUnit.SECONDS);
    assertThat(peak.get()).isEqualTo(ScanQualityDispatcher.MAX_CONCURRENT);
    assertThat(outcomes).hasSize(12).containsOnlyOnce(Outcome.FAILED);
  }

  private static void awaitQuietly(CountDownLatch latch) {
    try {
      latch.await(5, TimeUnit.SECONDS);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }
}
