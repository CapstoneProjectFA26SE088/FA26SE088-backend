package com.fa26se088.filmlink.service.order.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.fa26se088.filmlink.dto.archive.response.RollScanStatusResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollCatalogItemResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollContextResponse;
import com.fa26se088.filmlink.dto.order.response.FilmRollWarningCode;
import com.fa26se088.filmlink.dto.order.response.FilmRollWarningResponse;
import com.fa26se088.filmlink.dto.order.response.FilmType;
import com.fa26se088.filmlink.dto.order.response.FilmTypeSource;
import com.fa26se088.filmlink.dto.order.response.LabOrderActionCode;
import com.fa26se088.filmlink.dto.order.response.LabOrderActionResponse;
import com.fa26se088.filmlink.dto.order.response.LabOrderProgressResponse;
import com.fa26se088.filmlink.dto.order.response.OrderProgressRollResponse;
import com.fa26se088.filmlink.dto.order.response.OrderProgressRollSummaryResponse;
import com.fa26se088.filmlink.dto.order.response.OrderProgressStageResponse;
import com.fa26se088.filmlink.dto.order.response.OrderProgressState;
import com.fa26se088.filmlink.dto.order.response.OrderProgressStepCode;
import com.fa26se088.filmlink.dto.order.response.OrderProgressStepResponse;
import com.fa26se088.filmlink.dto.order.response.PhotographerOrderProgressResponse;
import com.fa26se088.filmlink.dto.order.response.PhotographerOrderProgressRollResponse;
import com.fa26se088.filmlink.dto.payment.response.OrderPaymentSummaryResponse;
import com.fa26se088.filmlink.entity.order.FilmRoll;
import com.fa26se088.filmlink.entity.order.ProcessingStageRecord;
import com.fa26se088.filmlink.entity.order.ServiceOrder;
import com.fa26se088.filmlink.entity.order.enums.FilmRollStatus;
import com.fa26se088.filmlink.entity.order.enums.PaymentMethod;
import com.fa26se088.filmlink.entity.order.enums.ProcessingStage;
import com.fa26se088.filmlink.entity.order.enums.ServiceOrderStatus;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.entity.payment.enums.PaymentStatus;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

/** N-10: cây tiến trình đơn cho Film Lab Owner, từng trạng thái, không DB. */
class LabOrderProgressAssemblerTest {

  private static final Instant T0 = Instant.parse("2026-12-10T01:00:00Z");
  private static final Instant PAID = T0.plus(Duration.ofHours(1));
  private static final Instant ACCEPTED = T0.plus(Duration.ofHours(2));
  private static final Instant RECEIVED = T0.plus(Duration.ofHours(3));
  private static final Instant SCHEDULED = T0.plus(Duration.ofHours(4));
  private static final Instant LINKED = T0.plus(Duration.ofHours(20));
  private static final Instant DELIVERED_SCANS = T0.plus(Duration.ofHours(21));
  private static final Instant RETURNED = T0.plus(Duration.ofHours(30));
  private static final Instant CLOSED_AT = T0.plus(Duration.ofHours(40));
  private static final Instant NOW = T0.plus(Duration.ofHours(50));
  private static final Instant PROMISED = T0.plus(Duration.ofDays(5));
  private static final String PATH = "/api/v1/lab/orders/112";

  private final ServiceOrder order = new ServiceOrder();
  private final List<FilmRoll> rolls = new ArrayList<>();
  private final List<ProcessingStageRecord> timeline = new ArrayList<>();
  private final Map<Long, FilmRollContextResponse> films = new HashMap<>();
  private final Map<Long, RollScanStatusResponse> scans = new HashMap<>();
  private final Map<Long, Instant> archiveDeliveredAt = new HashMap<>();
  private OrderPaymentSummaryResponse payment;
  private Instant receiptHandoverAt;
  private boolean filmReturnPending;

  // --- Trước khi xử lý ---

  @Test
  @DisplayName("Func106-UTCID01 assemble AWAITING_PAYMENT: current step PAYMENT, no action")
  void awaitingPayment() {
    givenOrder(ServiceOrderStatus.AWAITING_PAYMENT, PaymentMethod.ONLINE);
    payment = pay(PaymentPurpose.ORDER_PAYMENT, PaymentStatus.PENDING, 0);

    LabOrderProgressResponse progress = assemble();

    assertThat(progress.currentStep()).isEqualTo(OrderProgressStepCode.PAYMENT);
    assertThat(states(progress)).isEqualTo("CURRENT" + " UPCOMING".repeat(8));
    assertThat(step(progress, OrderProgressStepCode.PAYMENT).note())
        .isEqualTo("Đang chờ khách thanh toán");
    assertThat(stageStates(progress)).containsOnly(OrderProgressState.UPCOMING);
    assertThat(progress.actions()).isEmpty();
    assertThat(progress.blocked()).isNull();
  }

  @Test
  @DisplayName(
      "Func106-UTCID02 assemble PAY_AT_LAB order: PAYMENT and TOP_UP are SKIPPED with note")
  void payAtLab() {
    givenOrder(ServiceOrderStatus.AWAITING_LAB_CONFIRMATION, PaymentMethod.PAY_AT_LAB);

    LabOrderProgressResponse progress = assemble();

    assertThat(states(progress))
        .isEqualTo(
            "SKIPPED CURRENT UPCOMING UPCOMING UPCOMING UPCOMING SKIPPED UPCOMING UPCOMING");
    assertThat(step(progress, OrderProgressStepCode.PAYMENT).note())
        .isEqualTo("Thanh toán tại lab");
    assertThat(step(progress, OrderProgressStepCode.TOP_UP).note()).isEqualTo("Không phát sinh");
  }

  @Test
  @DisplayName("Func106-UTCID03 assemble lab response overdue by 1s: overdue, ACCEPT and REJECT")
  void awaitingLabConfirmationOverdue() {
    givenOrder(ServiceOrderStatus.AWAITING_LAB_CONFIRMATION, PaymentMethod.ONLINE);
    order.setLabResponseDueAt(NOW.minusSeconds(1));

    LabOrderProgressResponse progress = assemble();

    OrderProgressStepResponse current = step(progress, OrderProgressStepCode.LAB_CONFIRMATION);
    assertThat(progress.currentStep()).isEqualTo(OrderProgressStepCode.LAB_CONFIRMATION);
    assertThat(current.dueAt()).isEqualTo(NOW.minusSeconds(1));
    assertThat(current.overdue()).isTrue();
    assertThat(step(progress, OrderProgressStepCode.PAYMENT).at()).isEqualTo(PAID);
    assertThat(progress.actions())
        .extracting(
            LabOrderActionResponse::code,
            LabOrderActionResponse::method,
            LabOrderActionResponse::path,
            LabOrderActionResponse::enabled)
        .containsExactly(
            tuple(LabOrderActionCode.ACCEPT, "POST", PATH + "/accept", true),
            tuple(LabOrderActionCode.REJECT, "POST", PATH + "/reject", true));

    order.setLabResponseDueAt(NOW);
    assertThat(step(assemble(), OrderProgressStepCode.LAB_CONFIRMATION).overdue()).isFalse();
  }

  @Test
  @DisplayName("Func106-UTCID04 assemble AWAITING_FILM: FILM_RECEIPT, CONFIRM_RECEIPT and REJECT")
  void awaitingFilm() {
    givenOrder(ServiceOrderStatus.AWAITING_FILM, PaymentMethod.ONLINE);

    LabOrderProgressResponse progress = assemble();

    assertThat(progress.currentStep()).isEqualTo(OrderProgressStepCode.FILM_RECEIPT);
    assertThat(states(progress))
        .isEqualTo("DONE DONE CURRENT UPCOMING UPCOMING UPCOMING UPCOMING UPCOMING UPCOMING");
    assertThat(step(progress, OrderProgressStepCode.LAB_CONFIRMATION).at()).isEqualTo(ACCEPTED);
    assertThat(progress.actions())
        .extracting(LabOrderActionResponse::code, LabOrderActionResponse::path)
        .containsExactly(
            tuple(LabOrderActionCode.CONFIRM_RECEIPT, PATH + "/receipt"),
            tuple(LabOrderActionCode.REJECT, PATH + "/reject"));
  }

  @Test
  @DisplayName("Func106-UTCID05 assemble AWAITING_MACHINE_ASSIGNMENT: view proposal and confirm")
  void awaitingMachineAssignment() {
    givenOrder(ServiceOrderStatus.AWAITING_MACHINE_ASSIGNMENT, PaymentMethod.ONLINE);

    LabOrderProgressResponse progress = assemble();

    assertThat(progress.currentStep()).isEqualTo(OrderProgressStepCode.MACHINE_ASSIGNMENT);
    assertThat(step(progress, OrderProgressStepCode.FILM_RECEIPT).at()).isEqualTo(RECEIVED);
    assertThat(stageStates(progress)).containsOnly(OrderProgressState.UPCOMING);
    assertThat(progress.actions())
        .extracting(
            LabOrderActionResponse::code,
            LabOrderActionResponse::method,
            LabOrderActionResponse::path)
        .containsExactly(
            tuple(LabOrderActionCode.VIEW_SCHEDULE_PROPOSAL, "GET", PATH + "/schedule-proposal"),
            tuple(LabOrderActionCode.CONFIRM_SCHEDULE, "POST", PATH + "/schedule-confirmation"));
  }

  @Test
  @DisplayName("Func106-UTCID06 assemble FILM_RECEIPT.at uses handover time, else price lock time")
  void filmReceiptAt() {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.ONLINE);
    Instant relockedAt = SCHEDULED.plusSeconds(60);
    order.setPriceLockedAt(relockedAt);
    assertThat(step(assemble(), OrderProgressStepCode.FILM_RECEIPT).at()).isEqualTo(RECEIVED);

    receiptHandoverAt = null;
    assertThat(step(assemble(), OrderProgressStepCode.FILM_RECEIPT).at()).isEqualTo(relockedAt);
  }

  @Test
  @DisplayName("Func106-UTCID07 assemble offers REJECT exactly in statuses the lab can reject")
  void rejectMatchesService() {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.ONLINE);
    cancel("Khách đổi ý");
    order.setStatusBeforeSuspension(ServiceOrderStatus.AWAITING_FILM);
    for (ServiceOrderStatus status : ServiceOrderStatus.values()) {
      order.setStatus(status);
      assertThat(assemble().actions().stream().anyMatch(a -> a.code() == LabOrderActionCode.REJECT))
          .as(status.name())
          .isEqualTo(LabServiceOrderServiceImpl.REJECTABLE_BY_LAB.contains(status));
    }
  }

  // --- Đang xử lý ---

  @Test
  @DisplayName("Func106-UTCID08 assemble IN_PROCESSING at WASHING: next DRYING, DELIVER_SCANS off")
  void inProcessingAtWashing() {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.ONLINE);
    stagesUpTo(ProcessingStage.WASHING);

    LabOrderProgressResponse progress = assemble();

    OrderProgressStepResponse processing = step(progress, OrderProgressStepCode.PROCESSING);
    assertThat(progress.currentStep()).isEqualTo(OrderProgressStepCode.PROCESSING);
    assertThat(states(progress))
        .isEqualTo("DONE DONE DONE DONE CURRENT UPCOMING SKIPPED UPCOMING UPCOMING");
    assertThat(processing.at()).isNull();
    assertThat(processing.dueAt()).isEqualTo(PROMISED);
    assertThat(processing.overdue()).isFalse();
    assertThat(processing.children())
        .extracting(OrderProgressStageResponse::code, OrderProgressStageResponse::state)
        .containsExactly(
            tuple(ProcessingStage.RECEIVED, OrderProgressState.DONE),
            tuple(ProcessingStage.DEVELOPING, OrderProgressState.DONE),
            tuple(ProcessingStage.WASHING, OrderProgressState.CURRENT),
            tuple(ProcessingStage.DRYING, OrderProgressState.UPCOMING),
            tuple(ProcessingStage.SCANNING, OrderProgressState.UPCOMING),
            tuple(ProcessingStage.QC, OrderProgressState.UPCOMING));
    assertThat(processing.children().get(2).at()).isEqualTo(stageTime(2));
    assertThat(processing.children().get(3).at()).isNull();

    LabOrderActionResponse next = action(progress, LabOrderActionCode.RECORD_NEXT_STAGE);
    assertThat(next.label()).isEqualTo("Chuyển sang: Sấy phim");
    assertThat(next.payloadHint().stage()).isEqualTo(ProcessingStage.DRYING);
    assertThat(next.path()).isEqualTo(PATH + "/stages");
    LabOrderActionResponse deliver = action(progress, LabOrderActionCode.DELIVER_SCANS);
    assertThat(deliver.enabled()).isFalse();
    assertThat(deliver.disabledReason()).isEqualTo("Chỉ giao scan được sau công đoạn QC.");
  }

  @Test
  @DisplayName("Func106-UTCID09 assemble at QC with roll #2 missing link: DELIVER_SCANS disabled")
  void atQcMissingLink() {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.ONLINE);
    stagesUpTo(ProcessingStage.QC);
    FilmRoll second = addRoll(502, 2, FilmRollStatus.RECEIVED);
    scan(rolls.getFirst(), 12, LINKED);
    scan(second, 3, null);

    LabOrderProgressResponse progress = assemble();

    assertThat(progress.currentStep()).isEqualTo(OrderProgressStepCode.PROCESSING);
    assertThat(step(progress, OrderProgressStepCode.SCAN_DELIVERY).state())
        .isEqualTo(OrderProgressState.UPCOMING);
    assertThat(progress.actions())
        .extracting(LabOrderActionResponse::code)
        .doesNotContain(LabOrderActionCode.RECORD_NEXT_STAGE);
    LabOrderActionResponse deliver = action(progress, LabOrderActionCode.DELIVER_SCANS);
    assertThat(deliver.enabled()).isFalse();
    assertThat(deliver.disabledReason())
        .isEqualTo("Chưa giao scan được đơn SO261210ABCDEF: cuộn #2 thiếu link file gốc.");
    assertThat(progress.rolls())
        .extracting(OrderProgressRollResponse::readyForDelivery)
        .containsExactly(true, false);
  }

  @Test
  @DisplayName(
      "Func106-UTCID10 assemble at QC ready: DELIVER_SCANS on, 3 actions per RECEIVED roll")
  void atQcReady() {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.ONLINE);
    stagesUpTo(ProcessingStage.QC);
    scan(rolls.getFirst(), 1, LINKED);
    // Cuộn không RECEIVED không cần scan và không có hành động.
    addRoll(502, 2, FilmRollStatus.DAMAGED);
    addRoll(503, 3, FilmRollStatus.NOT_RECEIVED);

    LabOrderProgressResponse progress = assemble();

    assertThat(progress.actions())
        .extracting(
            LabOrderActionResponse::code,
            LabOrderActionResponse::method,
            LabOrderActionResponse::path,
            LabOrderActionResponse::enabled,
            LabOrderActionResponse::disabledReason)
        .containsExactly(
            tuple(LabOrderActionCode.UPLOAD_SCANS, "POST", PATH + "/rolls/501/scans", true, null),
            tuple(
                LabOrderActionCode.SET_FULL_RESOLUTION_LINK,
                "PUT",
                PATH + "/rolls/501/full-resolution-link",
                true,
                null),
            tuple(LabOrderActionCode.RECORD_DAMAGE, "POST", PATH + "/rolls/501/damage", true, null),
            tuple(LabOrderActionCode.DELIVER_SCANS, "POST", PATH + "/scan-delivery", true, null));
    assertThat(progress.rollSummary())
        .isEqualTo(new OrderProgressRollSummaryResponse(3, 1, 1, 1, 1));
  }

  @Test
  @DisplayName(
      "Func106-UTCID11 assemble after Admin reverts DRYING to DEVELOPING: current DEVELOPING")
  void adminReversion() {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.ONLINE);
    stagesUpTo(ProcessingStage.DRYING);
    Instant revertedAt = stageTime(10);
    record(ProcessingStage.DEVELOPING, revertedAt);

    LabOrderProgressResponse progress = assemble();

    List<OrderProgressStageResponse> stages =
        step(progress, OrderProgressStepCode.PROCESSING).children();
    assertThat(stages)
        .extracting(OrderProgressStageResponse::state)
        .containsExactly(
            OrderProgressState.DONE,
            OrderProgressState.CURRENT,
            OrderProgressState.UPCOMING,
            OrderProgressState.UPCOMING,
            OrderProgressState.UPCOMING,
            OrderProgressState.UPCOMING);
    assertThat(stages.get(1).at()).isEqualTo(revertedAt);
    assertThat(stages.get(2).at()).isNull();
    assertThat(action(progress, LabOrderActionCode.RECORD_NEXT_STAGE).payloadHint().stage())
        .isEqualTo(ProcessingStage.WASHING);
  }

  @Test
  @DisplayName(
      "Func106-UTCID12 assemble IN_PROCESSING past promised return date: PROCESSING overdue")
  void processingOverdue() {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.ONLINE);
    order.setPromisedReturnAt(NOW.minusSeconds(60));
    stagesUpTo(ProcessingStage.RECEIVED);

    assertThat(step(assemble(), OrderProgressStepCode.PROCESSING).overdue()).isTrue();
  }

  @Test
  @DisplayName("Func106-UTCID13 assemble ONLINE order owing money: TOP_UP UPCOMING, DONE once paid")
  void topUpWhileProcessing() {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.ONLINE);
    stagesUpTo(ProcessingStage.RECEIVED);
    order.setFinalTotalVnd(150_000L);
    payment = pay(PaymentPurpose.ORDER_TOP_UP, PaymentStatus.PENDING, 100_000);
    assertThat(step(assemble(), OrderProgressStepCode.TOP_UP).state())
        .isEqualTo(OrderProgressState.UPCOMING);

    payment = pay(PaymentPurpose.ORDER_TOP_UP, PaymentStatus.SUCCEEDED, 150_000);
    OrderProgressStepResponse topUp = step(assemble(), OrderProgressStepCode.TOP_UP);
    assertThat(topUp.state()).isEqualTo(OrderProgressState.DONE);
    assertThat(topUp.at()).isEqualTo(PAID);
  }

  // --- Sau khi giao scan ---

  @Test
  @DisplayName("Func106-UTCID14 assemble AWAITING_TOP_UP: scans delivered, waiting, no action")
  void awaitingTopUp() {
    givenDelivered(ServiceOrderStatus.AWAITING_TOP_UP);
    order.setFinalTotalVnd(150_000L);
    payment = pay(PaymentPurpose.ORDER_TOP_UP, PaymentStatus.PENDING, 100_000);

    LabOrderProgressResponse progress = assemble();

    assertThat(progress.currentStep()).isEqualTo(OrderProgressStepCode.TOP_UP);
    assertThat(states(progress))
        .isEqualTo("DONE DONE DONE DONE DONE DONE CURRENT UPCOMING UPCOMING");
    assertThat(step(progress, OrderProgressStepCode.TOP_UP).note())
        .isEqualTo("Đang chờ khách trả thêm");
    assertThat(step(progress, OrderProgressStepCode.SCAN_DELIVERY).at()).isEqualTo(DELIVERED_SCANS);
    assertThat(step(progress, OrderProgressStepCode.PROCESSING).at()).isEqualTo(stageTime(5));
    assertThat(stageStates(progress)).containsOnly(OrderProgressState.DONE);
    // Khoản thu mới nhất là top-up nên không còn đọc được mốc của khoản đầu.
    assertThat(step(progress, OrderProgressStepCode.PAYMENT).at()).isNull();
    assertThat(progress.actions()).isEmpty();
  }

  @Test
  @DisplayName("Func106-UTCID15 assemble READY_FOR_HANDOVER: current FILM_RETURN, RETURN_FILM")
  void readyForHandover() {
    givenDelivered(ServiceOrderStatus.READY_FOR_HANDOVER);

    LabOrderProgressResponse progress = assemble();

    assertThat(progress.currentStep()).isEqualTo(OrderProgressStepCode.FILM_RETURN);
    assertThat(states(progress))
        .isEqualTo("DONE DONE DONE DONE DONE DONE SKIPPED CURRENT UPCOMING");
    assertThat(progress.rolls().getFirst().deliveredAt()).isEqualTo(DELIVERED_SCANS);
    assertThat(progress.actions())
        .extracting(LabOrderActionResponse::code, LabOrderActionResponse::path)
        .containsExactly(tuple(LabOrderActionCode.RETURN_FILM, PATH + "/film-return"));
  }

  @Test
  @DisplayName("Func106-UTCID16 assemble DELIVERED: current CLOSED, waiting customer, no action")
  void delivered() {
    givenDelivered(ServiceOrderStatus.DELIVERED);

    LabOrderProgressResponse progress = assemble();

    assertThat(progress.currentStep()).isEqualTo(OrderProgressStepCode.CLOSED);
    assertThat(step(progress, OrderProgressStepCode.FILM_RETURN).at()).isEqualTo(RETURNED);
    assertThat(step(progress, OrderProgressStepCode.CLOSED).note())
        .isEqualTo("Đang chờ khách xác nhận đã nhận");
    assertThat(progress.actions()).isEmpty();
  }

  @Test
  @DisplayName("Func106-UTCID17 assemble CLOSED: all steps DONE, TOP_UP SKIPPED, no current step")
  void closed() {
    givenDelivered(ServiceOrderStatus.CLOSED);

    LabOrderProgressResponse progress = assemble();

    assertThat(progress.currentStep()).isNull();
    assertThat(states(progress)).isEqualTo("DONE DONE DONE DONE DONE DONE SKIPPED DONE DONE");
    assertThat(step(progress, OrderProgressStepCode.CLOSED).at()).isEqualTo(CLOSED_AT);
    assertThat(progress.actions()).isEmpty();
  }

  // --- Huỷ, tạm dừng ---

  @Test
  @DisplayName("Func106-UTCID18 assemble rejected by lab: later steps CANCELLED, note has reason")
  void rejectedByLab() {
    givenOrder(ServiceOrderStatus.AWAITING_LAB_CONFIRMATION, PaymentMethod.ONLINE);
    cancel("Lab đang quá tải trong tuần này");
    order.setRejectionReason("Lab đang quá tải trong tuần này");

    LabOrderProgressResponse progress = assemble();

    assertThat(progress.currentStep()).isNull();
    assertThat(states(progress)).isEqualTo("DONE" + " CANCELLED".repeat(8));
    assertThat(step(progress, OrderProgressStepCode.LAB_CONFIRMATION).note())
        .isEqualTo("Lab từ chối: Lab đang quá tải trong tuần này (lúc 08:00 12/12/2026)");
    assertThat(step(progress, OrderProgressStepCode.FILM_RECEIPT).note()).isNull();
    assertThat(stageStates(progress)).containsOnly(OrderProgressState.CANCELLED);
    assertThat(progress.actions()).isEmpty();
  }

  @Test
  @DisplayName("Func106-UTCID19 assemble cancelled before payment and before film: last milestone")
  void cancelledBeforeReceipt() {
    givenOrder(ServiceOrderStatus.AWAITING_PAYMENT, PaymentMethod.ONLINE);
    cancel("Quá hạn thanh toán");
    assertThat(states(assemble())).isEqualTo("CANCELLED" + " CANCELLED".repeat(8));

    order.setLabResponseDueAt(ACCEPTED);
    order.setAcceptedAt(ACCEPTED);
    LabOrderProgressResponse progress = assemble();
    assertThat(states(progress)).isEqualTo("DONE DONE" + " CANCELLED".repeat(7));
    assertThat(step(progress, OrderProgressStepCode.FILM_RECEIPT).note())
        .startsWith("Đơn đã huỷ: Quá hạn thanh toán (lúc ");
  }

  @Test
  @DisplayName("Func106-UTCID20 assemble cancelled while processing with film at lab: RETURN_FILM")
  void cancelledWithFilmReturnPending() {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.ONLINE);
    stagesUpTo(ProcessingStage.DEVELOPING);
    cancel("Khách đổi ý");
    filmReturnPending = true;

    LabOrderProgressResponse progress = assemble();

    assertThat(progress.currentStep()).isEqualTo(OrderProgressStepCode.FILM_RETURN);
    assertThat(states(progress))
        .isEqualTo("DONE DONE DONE DONE CANCELLED CANCELLED CANCELLED CURRENT CANCELLED");
    assertThat(step(progress, OrderProgressStepCode.FILM_RETURN).note())
        .isEqualTo("Đơn đã huỷ sau khi nhận phim: cần trả phim cho khách (BR-25)");
    assertThat(stageStates(progress))
        .containsExactly(
            OrderProgressState.DONE,
            OrderProgressState.DONE,
            OrderProgressState.CANCELLED,
            OrderProgressState.CANCELLED,
            OrderProgressState.CANCELLED,
            OrderProgressState.CANCELLED);
    assertThat(progress.actions())
        .extracting(LabOrderActionResponse::code)
        .containsExactly(LabOrderActionCode.RETURN_FILM);

    filmReturnPending = false;
    LabOrderProgressResponse returned = assemble();
    assertThat(returned.currentStep()).isNull();
    assertThat(returned.actions()).isEmpty();
  }

  @Test
  @DisplayName("Func106-UTCID21 assemble cancelled at QC: TOP_UP vs PROCESSING by scan delivery")
  void cancelledAtQc() {
    givenDelivered(ServiceOrderStatus.AWAITING_TOP_UP);
    cancel("Khách không trả thêm");
    LabOrderProgressResponse afterDelivery = assemble();
    assertThat(states(afterDelivery))
        .isEqualTo("DONE DONE DONE DONE DONE DONE CANCELLED CANCELLED CANCELLED");
    assertThat(step(afterDelivery, OrderProgressStepCode.SCAN_DELIVERY).at())
        .isEqualTo(DELIVERED_SCANS);

    // archive_rolls.delivered_at được gán ngay khi gửi link, chưa phải giao scan.
    archiveDeliveredAt.put(501L, LINKED);
    LabOrderProgressResponse beforeDelivery = assemble();
    assertThat(states(beforeDelivery))
        .isEqualTo("DONE DONE DONE DONE CANCELLED CANCELLED CANCELLED CANCELLED CANCELLED");
    assertThat(beforeDelivery.rolls().getFirst().deliveredAt()).isNull();
  }

  @Test
  @DisplayName("Func106-UTCID22 assemble SUSPENDED while processing: blocked reason, no action")
  void suspended() {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.ONLINE);
    stagesUpTo(ProcessingStage.WASHING);
    order.setStatus(ServiceOrderStatus.SUSPENDED);
    order.setStatusBeforeSuspension(ServiceOrderStatus.IN_PROCESSING);

    LabOrderProgressResponse progress = assemble();

    assertThat(progress.status()).isEqualTo(ServiceOrderStatus.SUSPENDED);
    assertThat(progress.currentStep()).isEqualTo(OrderProgressStepCode.PROCESSING);
    assertThat(progress.blocked().reason()).isNotBlank();
    assertThat(progress.blocked().statusBeforeSuspension())
        .isEqualTo(ServiceOrderStatus.IN_PROCESSING);
    OrderProgressStepResponse processing = step(progress, OrderProgressStepCode.PROCESSING);
    assertThat(processing.state()).isEqualTo(OrderProgressState.CURRENT);
    assertThat(processing.note()).isEqualTo("Đơn đang bị tạm dừng");
    assertThat(processing.children().get(2).state()).isEqualTo(OrderProgressState.CURRENT);
    assertThat(progress.actions()).isEmpty();
  }

  // --- Cuộn phim ---

  @Test
  @DisplayName("Func106-UTCID23 assemble rolls: displayName drops normal push, warnings as codes")
  void rolls() {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.ONLINE);
    stagesUpTo(ProcessingStage.RECEIVED);
    scan(rolls.getFirst(), 12, LINKED);
    addRoll(502, 2, FilmRollStatus.RECEIVED);
    films.put(502L, film(0, "Tráng chuẩn", List.of()));

    List<OrderProgressRollResponse> result = assemble().rolls();

    assertThat(result.getFirst())
        .isEqualTo(
            new OrderProgressRollResponse(
                501L,
                (short) 1,
                "Kodak Portra 400 · 120 · C-41 · Push +1",
                FilmRollStatus.RECEIVED,
                12,
                true,
                true,
                null,
                List.of(FilmRollWarningCode.CROSS_PROCESS)));
    assertThat(result.get(1).displayName()).isEqualTo("Kodak Portra 400 · 120 · C-41");
  }

  // --- Admin và Photographer ---

  @ParameterizedTest(name = "Func106-UTCID24 [{index}] {0}")
  @EnumSource(ProcessingStage.class)
  @DisplayName("Func106-UTCID24 assemble for Admin: REVERT_STAGE only when stage is not RECEIVED")
  void adminRevertAction(ProcessingStage current) {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.PAY_AT_LAB);
    stagesUpTo(current);

    List<LabOrderActionResponse> actions = assembleForAdmin().actions();

    if (current == ProcessingStage.RECEIVED) {
      assertThat(actions).isEmpty();
    } else {
      assertThat(actions)
          .containsExactly(
              new LabOrderActionResponse(
                  LabOrderActionCode.REVERT_STAGE,
                  "Lùi công đoạn",
                  "POST",
                  "/api/v1/admin/orders/112/stages/revert",
                  null,
                  true,
                  null));
    }
  }

  @ParameterizedTest(name = "Func106-UTCID25 [{index}] {0}")
  @EnumSource(
      value = ServiceOrderStatus.class,
      mode = EnumSource.Mode.EXCLUDE,
      names = {"IN_PROCESSING", "CANCELLED", "SUSPENDED"})
  @DisplayName("Func106-UTCID25 assemble for Admin: no action outside IN_PROCESSING (8 statuses)")
  void adminHasNoActionOutsideProcessing(ServiceOrderStatus status) {
    givenOrder(status, PaymentMethod.PAY_AT_LAB);
    stagesUpTo(ProcessingStage.QC);

    assertThat(assembleForAdmin().actions()).isEmpty();
  }

  @Test
  @DisplayName("Func106-UTCID26 assemble SUSPENDED for Admin: no revert; customer sees own reason")
  void suspendedForOtherAudiences() {
    givenOrder(ServiceOrderStatus.IN_PROCESSING, PaymentMethod.PAY_AT_LAB);
    stagesUpTo(ProcessingStage.DRYING);
    order.setStatusBeforeSuspension(ServiceOrderStatus.IN_PROCESSING);
    order.setStatus(ServiceOrderStatus.SUSPENDED);

    assertThat(assembleForAdmin().actions()).isEmpty();
    assertThat(assembleForAdmin().blocked()).isEqualTo(assemble().blocked());
    assertThat(assembleForPhotographer().blocked().reason())
        .isEqualTo("Đơn đang tạm dừng vì tài khoản liên quan bị khoá. Quản trị viên sẽ xử lý.");
  }

  @Test
  @DisplayName("N-10 UC25 Photographer: ghi chú theo góc nhìn khách, không có hành động")
  void photographerNotes() {
    givenDelivered(ServiceOrderStatus.DELIVERED);
    PhotographerOrderProgressResponse delivered = assembleForPhotographer();
    assertThat(delivered.actions()).isEmpty();
    assertThat(delivered.steps().getLast().note()).isEqualTo("Đang chờ bạn xác nhận đã nhận");
    assertThat(delivered.rolls())
        .containsExactly(
            new PhotographerOrderProgressRollResponse(
                "Kodak Portra 400 · 120 · C-41 · Push +1", FilmRollStatus.RECEIVED, 12));

    order.setDeliveredAt(null);
    filmReturnPending = true;
    cancel("Tôi đổi ý.");
    assertThat(assembleForPhotographer().steps())
        .filteredOn(step -> step.code() == OrderProgressStepCode.FILM_RETURN)
        .extracting(OrderProgressStepResponse::note)
        .containsExactly("Đơn đã huỷ sau khi lab nhận phim: lab sẽ trả lại phim cho bạn");
  }

  // --- helpers ---

  private LabOrderProgressResponse assemble() {
    return LabOrderProgressAssembler.assemble(data());
  }

  private LabOrderProgressResponse assembleForAdmin() {
    return LabOrderProgressAssembler.assemble(data(), ProgressAudience.ADMIN);
  }

  private PhotographerOrderProgressResponse assembleForPhotographer() {
    return LabOrderProgressAssembler.assembleForPhotographer(data());
  }

  private OrderProgressData data() {
    return new OrderProgressData(
        order,
        rolls,
        films,
        timeline,
        scans,
        archiveDeliveredAt,
        payment,
        receiptHandoverAt,
        filmReturnPending,
        NOW);
  }

  /** Đơn 1 cuộn với đúng các mốc mà luồng thật đã ghi khi tới {@code status}. */
  private void givenOrder(ServiceOrderStatus status, PaymentMethod method) {
    ReflectionTestUtils.setField(order, "id", 112L);
    order.setOrderCode("SO261210ABCDEF");
    order.setStatus(status);
    order.setPaymentMethod(method);
    order.setEstimatedTotalVnd(100_000L);
    addRoll(501, 1, FilmRollStatus.RECEIVED);
    if (status == ServiceOrderStatus.AWAITING_PAYMENT) {
      return;
    }
    if (method == PaymentMethod.ONLINE) {
      payment = pay(PaymentPurpose.ORDER_PAYMENT, PaymentStatus.SUCCEEDED, 100_000);
    }
    order.setLabResponseDueAt(T0.plus(Duration.ofDays(3)));
    if (status == ServiceOrderStatus.AWAITING_LAB_CONFIRMATION) {
      return;
    }
    order.setAcceptedAt(ACCEPTED);
    if (status == ServiceOrderStatus.AWAITING_FILM) {
      return;
    }
    receiptHandoverAt = RECEIVED;
    order.setPriceLockedAt(RECEIVED.plusMillis(5));
    order.setFinalTotalVnd(100_000L);
    if (status == ServiceOrderStatus.AWAITING_MACHINE_ASSIGNMENT) {
      return;
    }
    order.setMachineAssignmentConfirmedAt(SCHEDULED);
    order.setPromisedReturnAt(PROMISED);
  }

  private void givenDelivered(ServiceOrderStatus status) {
    givenOrder(status, PaymentMethod.ONLINE);
    stagesUpTo(ProcessingStage.QC);
    scan(rolls.getFirst(), 12, LINKED);
    archiveDeliveredAt.put(501L, DELIVERED_SCANS);
    if (status == ServiceOrderStatus.DELIVERED || status == ServiceOrderStatus.CLOSED) {
      order.setDeliveredAt(RETURNED);
    }
    if (status == ServiceOrderStatus.CLOSED) {
      order.setClosedAt(CLOSED_AT);
    }
  }

  private void cancel(String reason) {
    order.setStatus(ServiceOrderStatus.CANCELLED);
    order.setCancelledAt(T0.plus(Duration.ofDays(2)));
    order.setCancellationReason(reason);
  }

  private FilmRoll addRoll(long id, int sequence, FilmRollStatus status) {
    FilmRoll roll = new FilmRoll();
    ReflectionTestUtils.setField(roll, "id", id);
    roll.setRollSequence((short) sequence);
    roll.setStatus(status);
    rolls.add(roll);
    films.put(
        id,
        film(
            1,
            "Push +1",
            List.of(new FilmRollWarningResponse(FilmRollWarningCode.CROSS_PROCESS, "..."))));
    scan(roll, 0, null);
    return roll;
  }

  private void scan(FilmRoll roll, long previews, Instant linkVerifiedAt) {
    scans.put(
        roll.getId(),
        new RollScanStatusResponse(
            roll.getId(),
            linkVerifiedAt == null ? null : roll.getId(),
            previews,
            linkVerifiedAt == null ? null : "https://drive.example.com/" + roll.getId(),
            linkVerifiedAt));
  }

  private void stagesUpTo(ProcessingStage last) {
    for (ProcessingStage stage : ProcessingStage.values()) {
      if (stage.compareTo(last) <= 0) {
        record(stage, stageTime(stage.ordinal()));
      }
    }
  }

  private void record(ProcessingStage stage, Instant at) {
    ProcessingStageRecord stageRecord = new ProcessingStageRecord();
    stageRecord.setStage(stage);
    stageRecord.setRecordedAt(at);
    timeline.add(stageRecord);
  }

  private static Instant stageTime(int index) {
    return SCHEDULED.plus(Duration.ofHours(index));
  }

  private static OrderPaymentSummaryResponse pay(
      PaymentPurpose purpose, PaymentStatus status, long netPaid) {
    return new OrderPaymentSummaryResponse(
        1L,
        "TXN",
        purpose,
        com.fa26se088.filmlink.entity.payment.enums.PaymentMethod.VNPAY,
        status,
        100_000L,
        netPaid,
        null,
        null,
        status == PaymentStatus.SUCCEEDED ? PAID : null);
  }

  private static FilmRollContextResponse film(
      int stops, String pushPullLabel, List<FilmRollWarningResponse> warnings) {
    return new FilmRollContextResponse(
        "Kodak Portra 400",
        null,
        null,
        new FilmRollCatalogItemResponse(2L, "120", "120"),
        new FilmRollCatalogItemResponse(1L, "C41", "C-41"),
        FilmType.COLOR_NEGATIVE,
        "Phim âm bản màu",
        FilmTypeSource.STOCK,
        (short) 400,
        (short) stops,
        pushPullLabel,
        BigDecimal.ZERO,
        false,
        warnings);
  }

  private static String states(LabOrderProgressResponse progress) {
    return String.join(" ", progress.steps().stream().map(step -> step.state().name()).toList());
  }

  private static OrderProgressStepResponse step(
      LabOrderProgressResponse progress, OrderProgressStepCode code) {
    return progress.steps().get(code.ordinal());
  }

  private static List<OrderProgressState> stageStates(LabOrderProgressResponse progress) {
    return step(progress, OrderProgressStepCode.PROCESSING).children().stream()
        .map(OrderProgressStageResponse::state)
        .toList();
  }

  private static LabOrderActionResponse action(
      LabOrderProgressResponse progress, LabOrderActionCode code) {
    return progress.actions().stream().filter(a -> a.code() == code).findFirst().orElseThrow();
  }
}
