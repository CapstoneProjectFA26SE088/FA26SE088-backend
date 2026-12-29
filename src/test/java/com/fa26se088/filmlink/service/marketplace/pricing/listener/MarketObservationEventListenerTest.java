package com.fa26se088.filmlink.service.marketplace.pricing.listener;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

import com.fa26se088.filmlink.service.marketplace.event.ConsignmentSaleCompletedEvent;
import com.fa26se088.filmlink.service.marketplace.event.ConsignmentSaleReturnedEvent;
import com.fa26se088.filmlink.service.marketplace.pricing.MarketObservationService;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Kiểm thử đơn vị cô lập lỗi cho {@link MarketObservationEventListener} (Wave 4 — Data Flywheel &
 * 7-Day Return Invalidation).
 *
 * <p>Xác nhận lớp {@code try-catch} ngoài proxy {@code REQUIRES_NEW} nuốt trọn mọi ngoại lệ
 * DB/runtime phát sinh khi nạp hoặc loại trừ quan sát thị trường để luồng bàn giao (UC63) và trả
 * hàng (BR-56) của khách không bao giờ bị lỗi theo.
 */
@ExtendWith(MockitoExtension.class)
class MarketObservationEventListenerTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-29T11:30:00Z");

  @Mock private MarketObservationService marketObservationService;

  private MarketObservationEventListener listener;

  @BeforeEach
  void setUp() {
    listener = new MarketObservationEventListener(marketObservationService);
  }

  @Test
  @DisplayName("TC-W4-L01 onConsignmentSaleCompleted delegates completed sale observation cleanly")
  void tcW4L01_onConsignmentSaleCompleted_delegatesToService() {
    ConsignmentSaleCompletedEvent event =
        new ConsignmentSaleCompletedEvent(9L, 22L, 1_000_010L, FIXED_NOW);

    assertThatCode(() -> listener.onConsignmentSaleCompleted(event)).doesNotThrowAnyException();

    verify(marketObservationService)
        .recordCompletedSaleObservation(9L, 22L, 1_000_010L, FIXED_NOW);
  }

  @Test
  @DisplayName(
      "TC-W4-L02 onConsignmentSaleCompleted swallows DataAccessException from REQUIRES_NEW proxy")
  void tcW4L02_onConsignmentSaleCompleted_swallowsDbFailure() {
    ConsignmentSaleCompletedEvent event =
        new ConsignmentSaleCompletedEvent(9L, 22L, 1_000_010L, FIXED_NOW);
    doThrow(new DataAccessResourceFailureException("Simulated Azure PostgreSQL transient failure"))
        .when(marketObservationService)
        .recordCompletedSaleObservation(9L, 22L, 1_000_010L, FIXED_NOW);

    assertThatCode(() -> listener.onConsignmentSaleCompleted(event)).doesNotThrowAnyException();

    verify(marketObservationService)
        .recordCompletedSaleObservation(9L, 22L, 1_000_010L, FIXED_NOW);
  }

  @Test
  @DisplayName(
      "TC-W4-L03 onConsignmentSaleCompleted swallows unexpected RuntimeException without rethrowing")
  void tcW4L03_onConsignmentSaleCompleted_swallowsUnexpectedRuntimeException() {
    ConsignmentSaleCompletedEvent event =
        new ConsignmentSaleCompletedEvent(10L, 23L, 2_500_000L, FIXED_NOW);
    doThrow(new IllegalStateException("Unexpected flywheel serialization error"))
        .when(marketObservationService)
        .recordCompletedSaleObservation(10L, 23L, 2_500_000L, FIXED_NOW);

    assertThatCode(() -> listener.onConsignmentSaleCompleted(event)).doesNotThrowAnyException();

    verify(marketObservationService)
        .recordCompletedSaleObservation(10L, 23L, 2_500_000L, FIXED_NOW);
  }

  @Test
  @DisplayName("TC-W4-L04 onConsignmentSaleReturned delegates return invalidation cleanly")
  void tcW4L04_onConsignmentSaleReturned_delegatesToService() {
    ConsignmentSaleReturnedEvent event = new ConsignmentSaleReturnedEvent(9L, 55L, FIXED_NOW);

    assertThatCode(() -> listener.onConsignmentSaleReturned(event)).doesNotThrowAnyException();

    verify(marketObservationService).excludeReturnedSaleObservation(9L, 55L, FIXED_NOW);
  }

  @Test
  @DisplayName(
      "TC-W4-L05 onConsignmentSaleReturned swallows DataIntegrityViolationException without failing return")
  void tcW4L05_onConsignmentSaleReturned_swallowsDbFailure() {
    ConsignmentSaleReturnedEvent event = new ConsignmentSaleReturnedEvent(9L, 55L, FIXED_NOW);
    doThrow(new DataIntegrityViolationException("Simulated REQUIRES_NEW commit failure"))
        .when(marketObservationService)
        .excludeReturnedSaleObservation(9L, 55L, FIXED_NOW);

    assertThatCode(() -> listener.onConsignmentSaleReturned(event)).doesNotThrowAnyException();

    verify(marketObservationService).excludeReturnedSaleObservation(9L, 55L, FIXED_NOW);
  }
}
