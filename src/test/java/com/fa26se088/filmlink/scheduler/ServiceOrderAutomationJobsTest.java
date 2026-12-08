package com.fa26se088.filmlink.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.fa26se088.filmlink.service.order.ServiceOrderService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * B1-16 / B1-18 / B1-19 / UH-18: mỗi job gọi đúng một method của {@link ServiceOrderService}; chỉ
 * log info khi số đơn xử lý > 0.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class ServiceOrderAutomationJobsTest {

  @Mock private ServiceOrderService serviceOrderService;

  @Test
  @DisplayName("UH-18 UnpaidOrderAutoCancelJob gọi cancelUnpaidOverdueOrders, log khi có đơn")
  void unpaidJob_callsServiceAndLogsWhenProcessed(CapturedOutput output) {
    when(serviceOrderService.cancelUnpaidOverdueOrders()).thenReturn(2);

    new UnpaidOrderAutoCancelJob(serviceOrderService).run();

    verify(serviceOrderService).cancelUnpaidOverdueOrders();
    verifyNoMoreInteractions(serviceOrderService);
    assertThat(output).contains("[UnpaidOrderAutoCancelJob] Đã huỷ 2 đơn");
  }

  @Test
  @DisplayName("UH-18 UnpaidOrderAutoCancelJob không log khi 0 đơn")
  void unpaidJob_silentWhenNothingProcessed(CapturedOutput output) {
    new UnpaidOrderAutoCancelJob(serviceOrderService).run();

    verify(serviceOrderService).cancelUnpaidOverdueOrders();
    assertThat(output).doesNotContain("[UnpaidOrderAutoCancelJob]");
  }

  @Test
  @DisplayName("B1-18 LabResponseTimeoutJob gọi cancelLabNoResponseOrders, log khi có đơn")
  void labResponseJob_callsServiceAndLogsWhenProcessed(CapturedOutput output) {
    when(serviceOrderService.cancelLabNoResponseOrders()).thenReturn(1);

    new LabResponseTimeoutJob(serviceOrderService).run();

    verify(serviceOrderService).cancelLabNoResponseOrders();
    verifyNoMoreInteractions(serviceOrderService);
    assertThat(output).contains("[LabResponseTimeoutJob] Đã huỷ 1 đơn");
  }

  @Test
  @DisplayName("B1-18 LabResponseTimeoutJob không log khi 0 đơn")
  void labResponseJob_silentWhenNothingProcessed(CapturedOutput output) {
    new LabResponseTimeoutJob(serviceOrderService).run();

    verify(serviceOrderService).cancelLabNoResponseOrders();
    assertThat(output).doesNotContain("[LabResponseTimeoutJob]");
  }

  @Test
  @DisplayName("B1-19 FilmNotDeliveredTimeoutJob gọi cancelFilmNotDeliveredOrders, log khi có đơn")
  void filmNotDeliveredJob_callsServiceAndLogsWhenProcessed(CapturedOutput output) {
    when(serviceOrderService.cancelFilmNotDeliveredOrders()).thenReturn(3);

    new FilmNotDeliveredTimeoutJob(serviceOrderService).run();

    verify(serviceOrderService).cancelFilmNotDeliveredOrders();
    verifyNoMoreInteractions(serviceOrderService);
    assertThat(output).contains("[FilmNotDeliveredTimeoutJob] Đã huỷ 3 đơn");
  }

  @Test
  @DisplayName("B1-19 FilmNotDeliveredTimeoutJob không log khi 0 đơn")
  void filmNotDeliveredJob_silentWhenNothingProcessed(CapturedOutput output) {
    new FilmNotDeliveredTimeoutJob(serviceOrderService).run();

    verify(serviceOrderService).cancelFilmNotDeliveredOrders();
    assertThat(output).doesNotContain("[FilmNotDeliveredTimeoutJob]");
  }

  @Test
  @DisplayName("B1-16 OrderAutoCloseJob gọi autoCloseDeliveredOrders, log khi có đơn")
  void autoCloseJob_callsServiceAndLogsWhenProcessed(CapturedOutput output) {
    when(serviceOrderService.autoCloseDeliveredOrders()).thenReturn(4);

    new OrderAutoCloseJob(serviceOrderService).run();

    verify(serviceOrderService).autoCloseDeliveredOrders();
    verifyNoMoreInteractions(serviceOrderService);
    assertThat(output).contains("[OrderAutoCloseJob] Đã tự đóng 4 đơn");
  }

  @Test
  @DisplayName("B1-16 OrderAutoCloseJob không log khi 0 đơn")
  void autoCloseJob_silentWhenNothingProcessed(CapturedOutput output) {
    new OrderAutoCloseJob(serviceOrderService).run();

    verify(serviceOrderService).autoCloseDeliveredOrders();
    assertThat(output).doesNotContain("[OrderAutoCloseJob]");
  }
}
