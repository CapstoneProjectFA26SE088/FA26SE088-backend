package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.entity.order.enums.SystemCancellationReason;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.scheduler.ScheduleChangeAutoWaitJob;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.machine.CapacitySchedulingService;
import com.fa26se088.filmlink.service.machine.ScheduleChangeService;
import com.fa26se088.filmlink.service.machine.event.PromisedDateChangedEvent;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.fa26se088.filmlink.service.payment.event.PaymentSucceededEvent;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * H02 trên DB thật (schema test): {@link ScheduleChangeAutoWaitJob} tự ghi WAIT khi khách không trả
 * lời đổi lịch đúng hạn (UC72, BR-62), khách huỷ sau khi tự chấp nhận (UH-53) và báo Admin ở lần
 * đổi lịch thứ 3 (UC72).
 *
 * <p>Đơn ONLINE đã trả được dựng qua API như {@code CancelBySystemIntegrationTest}; sự cố máy, lượt
 * đổi lịch và công đoạn tráng được chèn bằng SQL.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ScheduleChangeAutoWaitIntegrationTest {

  private static final String ORDERS_PATH = "/api/v1/orders";
  private static final String LAB_ORDERS_PATH = "/api/v1/lab/orders";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private ScheduleChangeAutoWaitJob job;

  @MockitoBean private NotificationService notificationService;

  // Cùng bộ bean override với CancelBySystemIntegrationTest để dùng lại ApplicationContext.
  @MockitoBean private FullResolutionLinkVerifier fullResolutionLinkVerifier;
  @MockitoSpyBean private CapacitySchedulingService capacitySchedulingService;
  @MockitoSpyBean private ScheduleChangeService scheduleChangeService;

  private FilmLabFixture fixture;
  private final List<Long> labIds = new ArrayList<>();
  private UserAccount owner;
  private UserAccount photographer;
  private long labId;
  private long package135Id;
  private long format135Id;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    format135Id = fixture.catalogId("film_formats", "135");
    labId = fixture.createLab(owner, "Lab Tự Chấp Nhận Đổi Lịch");
    labIds.add(labId);
    fixture.insertReadyMachines(labId);
    package135Id =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 80_000, "ON_SALE");
    fixture.insertScanOption(package135Id, "M", 30_000);
    fixture.setAcceptingOrders(labId, true);
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + id;
      jdbcTemplate
          .queryForList(
              "SELECT p.blob_key FROM film_handover_photos p"
                  + " JOIN film_handovers h ON h.id = p.film_handover_id"
                  + " WHERE h.service_order_id IN ("
                  + orderIds
                  + ")",
              String.class)
          .forEach(storageClient::delete);
      transactionTemplate.executeWithoutResult(
          tx -> {
            jdbcTemplate.execute(
                "ALTER TABLE processing_stage_records"
                    + " DISABLE TRIGGER processing_stage_records_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE film_handover_photos DISABLE TRIGGER film_handover_photos_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE film_handovers DISABLE TRIGGER film_handovers_append_only");
            jdbcTemplate.update(
                "DELETE FROM processing_stage_records WHERE service_order_id IN ("
                    + orderIds
                    + ")");
            jdbcTemplate.update(
                "DELETE FROM film_handover_photos WHERE film_handover_id IN"
                    + " (SELECT id FROM film_handovers WHERE service_order_id IN ("
                    + orderIds
                    + "))");
            jdbcTemplate.update(
                "DELETE FROM film_handovers WHERE service_order_id IN (" + orderIds + ")");
            jdbcTemplate.execute(
                "ALTER TABLE film_handovers ENABLE TRIGGER film_handovers_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE film_handover_photos ENABLE TRIGGER film_handover_photos_append_only");
            jdbcTemplate.execute(
                "ALTER TABLE processing_stage_records"
                    + " ENABLE TRIGGER processing_stage_records_append_only");
          });
      jdbcTemplate.update(
          "DELETE FROM schedule_changes WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update(
          "DELETE FROM machine_incidents WHERE machine_id IN"
              + " (SELECT id FROM machines WHERE film_lab_id = ?)",
          id);
      jdbcTemplate.update(
          "DELETE FROM order_capacity_allocations WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM payments WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  // --- BR-62: job tự ghi WAIT ---

  @Test
  @DisplayName("BR-62 UC72: quá hạn trả lời → WAIT, audit SCHEDULE_CHANGE_AUTO_ACCEPTED, báo khách và lab")
  void job_overdue_autoAcceptsAuditsAndNotifies() throws Exception {
    long orderId = createPaidOrderInProcessing();
    long changeId = insertScheduleChange(orderId, "now() - interval '1 minute'", null);
    clearInvocations(notificationService);

    job.run();

    Map<String, Object> change = changeRow(changeId);
    assertThat(change.get("customer_choice")).isEqualTo("WAIT");
    assertThat(change.get("responded_at")).isNotNull();
    assertThat(change.get("customer_note")).isNull();

    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT actor_account_id, outcome, target_type,"
                + " after_data ->> 'autoAccepted' AS auto_accepted,"
                + " after_data ->> 'customerChoice' AS choice"
                + " FROM audit_logs WHERE action = 'SCHEDULE_CHANGE_AUTO_ACCEPTED'"
                + " AND target_id = ?",
            changeId);
    assertThat(audit.get("actor_account_id")).isNull();
    assertThat(audit.get("outcome")).isEqualTo("SUCCESS");
    assertThat(audit.get("target_type")).isEqualTo("SCHEDULE_CHANGE");
    assertThat(audit.get("auto_accepted")).isEqualTo("true");
    assertThat(audit.get("choice")).isEqualTo("WAIT");

    String code = orderCode(orderId);
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + code + ": lịch mới đã được tự chấp nhận"),
            contains("Lịch mới đã được tự chấp nhận"),
            eq("/orders/" + orderId));
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + code + ": khách chờ theo lịch mới"),
            contains("tự ghi nhận Chờ"),
            eq("/lab/orders/" + orderId));
    // Đơn không bị huỷ, vẫn đang xử lý.
    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
  }

  @Test
  @DisplayName("BR-62: chưa tới hạn trả lời → job không đổi gì")
  void job_notYetDue_leavesChangeUntouched() throws Exception {
    long orderId = createPaidOrderInProcessing();
    long changeId = insertScheduleChange(orderId, "now() + interval '47 hours'", null);
    clearInvocations(notificationService);

    job.run();

    assertThat(changeRow(changeId).get("customer_choice")).isNull();
    assertThat(changeRow(changeId).get("responded_at")).isNull();
    assertThat(autoAcceptedAuditCount(changeId)).isZero();
    verify(notificationService, never()).notify(eq(photographer.getId()), any(), any(), any(), any());
  }

  @Test
  @DisplayName("BR-62: khách đã trả lời (dù đã quá hạn) → job không ghi đè")
  void job_alreadyAnswered_leavesChoiceUntouched() throws Exception {
    long orderId = createPaidOrderInProcessing();
    long changeId = insertScheduleChange(orderId, "now() - interval '1 hour'", "WAIT");
    Object respondedAt = changeRow(changeId).get("responded_at");

    job.run();

    assertThat(changeRow(changeId).get("customer_choice")).isEqualTo("WAIT");
    assertThat(changeRow(changeId).get("responded_at")).isEqualTo(respondedAt);
    assertThat(autoAcceptedAuditCount(changeId)).isZero();
  }

  @Test
  @DisplayName("BR-62: job chạy 2 lần → chỉ ghi 1 lần (1 audit, 1 thông báo mỗi bên)")
  void job_runTwice_isIdempotent() throws Exception {
    long orderId = createPaidOrderInProcessing();
    long changeId = insertScheduleChange(orderId, "now() - interval '5 minutes'", null);
    clearInvocations(notificationService);

    job.run();
    Object respondedAt = changeRow(changeId).get("responded_at");
    job.run();

    assertThat(changeRow(changeId).get("responded_at")).isEqualTo(respondedAt);
    assertThat(autoAcceptedAuditCount(changeId)).isEqualTo(1);
    verify(notificationService, times(1))
        .notify(eq(photographer.getId()), any(), any(), any(), any());
    verify(notificationService, times(1)).notify(eq(owner.getId()), any(), any(), any(), any());
  }

  // --- UH-53: huỷ sau khi tự chấp nhận ---

  @Test
  @DisplayName("UH-53: sau khi tự chấp nhận, chọn CANCEL trước khi tráng → huỷ đơn, hoàn 100%")
  void cancelAfterAutoAccept_beforeDeveloping_cancelsAndRefunds() throws Exception {
    long orderId = createPaidOrderInProcessing();
    long changeId = insertScheduleChange(orderId, "now() - interval '1 minute'", null);
    job.run();
    long netPaid = netPaid(orderId);
    assertThat(netPaid).isPositive();

    answer(orderId, changeId, "{\"choice\":\"CANCEL\",\"note\":\"Đổi ý, không chờ\"}")
        .andExpect(status().isNoContent());

    assertThat(statusOf(orderId)).isEqualTo("CANCELLED");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT cancellation_reason FROM service_orders WHERE id = ?",
                String.class,
                orderId))
        .isEqualTo(
            SystemCancellationReason.SCHEDULE_CHANGE_DECLINED.label()
                + " — Thay đổi lịch #"
                + changeId);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT cancellation_fee_vnd FROM service_orders WHERE id = ?", Long.class, orderId))
        .isZero();
    assertThat(refundAmounts(orderId)).containsExactly(netPaid);
    Map<String, Object> change = changeRow(changeId);
    assertThat(change.get("customer_choice")).isEqualTo("CANCEL");
    assertThat(change.get("customer_note")).isEqualTo("Đổi ý, không chờ");
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT before_data ->> 'customerChoice' FROM audit_logs"
                    + " WHERE action = 'SCHEDULE_CHANGE_ANSWERED' AND target_id = ?",
                String.class,
                changeId))
        .isEqualTo("WAIT");
  }

  @Test
  @DisplayName("UH-53: sau khi tự chấp nhận, lab đã tráng → 409 SCHEDULE_CHANGE_RESPONSE_CLOSED")
  void cancelAfterAutoAccept_afterDeveloping_returns409() throws Exception {
    long orderId = createPaidOrderInProcessing();
    long changeId = insertScheduleChange(orderId, "now() - interval '1 minute'", null);
    job.run();
    insertStage(orderId, "DEVELOPING");

    answer(orderId, changeId, "{\"choice\":\"CANCEL\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("SCHEDULE_CHANGE_RESPONSE_CLOSED"));

    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
    assertThat(refundAmounts(orderId)).isEmpty();
    assertThat(changeRow(changeId).get("customer_choice")).isEqualTo("WAIT");
  }

  @Test
  @DisplayName("UH-53: khách tự chọn WAIT (không phải hệ thống) rồi đổi sang CANCEL → 409 ORDER_STATUS_CONFLICT như cũ")
  void cancelAfterManualWait_stillConflict() throws Exception {
    long orderId = createPaidOrderInProcessing();
    long changeId = insertScheduleChange(orderId, "now() + interval '40 hours'", null);
    answer(orderId, changeId, "{\"choice\":\"WAIT\"}").andExpect(status().isNoContent());

    answer(orderId, changeId, "{\"choice\":\"CANCEL\"}")
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ORDER_STATUS_CONFLICT"));

    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
  }

  // --- UC72: đổi lịch nhiều lần ---

  @Test
  @DisplayName("UC72: lần đổi lịch thứ 3 của cùng đơn → báo mọi Admin ACTIVE đúng 1 lần")
  void thirdScheduleChange_notifiesActiveAdminsOnce() throws Exception {
    UserAccount admin = fixture.createAccount(UserAccountRole.ADMIN);
    long orderId = createPaidOrderInProcessing();
    clearInvocations(notificationService);

    for (int i = 1; i <= 4; i++) {
      recordScheduleChange(orderId, i);
      if (i == 2) {
        verify(notificationService, never()).notify(eq(admin.getId()), any(), any(), any(), any());
      }
    }

    String code = orderCode(orderId);
    verify(notificationService, times(1))
        .notify(
            eq(admin.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + code + " bị đổi lịch 3 lần"),
            contains("3 lần"),
            any());
    verify(notificationService, times(1)).notify(eq(admin.getId()), any(), any(), any(), any());
    // Thông báo này chỉ gửi Admin, không gửi Photographer.
    verify(notificationService, never())
        .notify(eq(photographer.getId()), any(), eq("Đơn " + code + " bị đổi lịch 3 lần"), any(), any());
  }

  // --- helpers ---

  /**
   * Như {@code MachineServiceImpl#rescheduleSingleOrder}: lưu lượt đổi lịch rồi phát {@link
   * PromisedDateChangedEvent} trong cùng transaction.
   */
  private void recordScheduleChange(long orderId, int days) {
    transactionTemplate.executeWithoutResult(
        tx -> {
          Instant oldPromised =
              jdbcTemplate
                  .queryForObject(
                      "SELECT promised_return_at FROM service_orders WHERE id = ?",
                      Timestamp.class,
                      orderId)
                  .toInstant();
          Instant newPromised = oldPromised.plusSeconds(86_400L * days);
          long changeId = insertScheduleChange(orderId, "now() + interval '48 hours'", null);
          jdbcTemplate.update(
              "UPDATE schedule_changes SET old_promised_at = ?, new_promised_at = ?,"
                  + " requires_response = false, response_due_at = NULL WHERE id = ?",
              Timestamp.from(oldPromised),
              Timestamp.from(newPromised),
              changeId);
          long incidentId =
              jdbcTemplate.queryForObject(
                  "SELECT machine_incident_id FROM schedule_changes WHERE id = ?",
                  Long.class,
                  changeId);
          eventPublisher.publishEvent(
              new PromisedDateChangedEvent(orderId, incidentId, oldPromised, newPromised, false));
        });
  }

  /** Đơn ONLINE 1 cuộn đã thanh toán (giả lập IPN), lab nhận đơn, nhận phim, xác nhận ngày hẹn. */
  private long createPaidOrderInProcessing() throws Exception {
    long orderId = createOrder();
    markOrderPaid(orderId);
    assertThat(statusOf(orderId)).isEqualTo("AWAITING_LAB_CONFIRMATION");
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/accept")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    receiveAll(orderId).andExpect(status().isOk());
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/schedule-confirmation")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
    return orderId;
  }

  /** Như IPN thành công: payment PENDING → SUCCEEDED và phát event trong cùng transaction. */
  private void markOrderPaid(long orderId) {
    transactionTemplate.executeWithoutResult(
        tx -> {
          Map<String, Object> payment =
              jdbcTemplate.queryForMap(
                  "SELECT id, amount_vnd FROM payments WHERE service_order_id = ?"
                      + " AND purpose = 'ORDER_PAYMENT' AND status = 'PENDING'"
                      + " ORDER BY id DESC LIMIT 1",
                  orderId);
          long paymentId = ((Number) payment.get("id")).longValue();
          long amount = ((Number) payment.get("amount_vnd")).longValue();
          jdbcTemplate.update(
              "UPDATE payments SET status = 'SUCCEEDED', succeeded_at = now(),"
                  + " gateway_transaction_no = 'H02TEST' WHERE id = ?",
              paymentId);
          eventPublisher.publishEvent(
              new PaymentSucceededEvent(
                  paymentId, PaymentPurpose.ORDER_PAYMENT, orderId, null, amount, Instant.now()));
        });
  }

  /**
   * UC71: lượt đổi lịch vượt cam kết, cần khách trả lời trước {@code dueSql}; {@code choice} khác
   * null nghĩa là khách đã trả lời.
   */
  private long insertScheduleChange(long orderId, String dueSql, String choice) {
    long machineId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM machines WHERE film_lab_id = ? ORDER BY id LIMIT 1", Long.class, labId);
    long incidentId =
        jdbcTemplate.queryForObject(
            "INSERT INTO machine_incidents (machine_id, cause, unavailable_from,"
                + " machine_status_after, reported_by_account_id)"
                + " VALUES (?, 'MACHINE_FAILURE', now(), 'DOWN', ?) RETURNING id",
            Long.class,
            machineId,
            owner.getId());
    return jdbcTemplate.queryForObject(
        "INSERT INTO schedule_changes (service_order_id, machine_incident_id, step_applied,"
            + " old_promised_at, new_promised_at, requires_response, response_due_at,"
            + " customer_choice, responded_at)"
            + " VALUES (?, ?, 'RESCHEDULED', now(), now() + interval '10 days', true, "
            + dueSql
            + (choice == null ? ", NULL, NULL)" : ", '" + choice + "', now() - interval '2 hours')")
            + " RETURNING id",
        Long.class,
        orderId,
        incidentId);
  }

  /** UC24: lab ghi công đoạn (chèn thẳng, sau mọi dòng đã có). */
  private void insertStage(long orderId, String stage) {
    jdbcTemplate.update(
        "INSERT INTO processing_stage_records (service_order_id, stage, recorded_by_account_id,"
            + " recorded_at) VALUES (?, ?, ?, now() + interval '1 second')",
        orderId,
        stage,
        owner.getId());
  }

  /** Đơn SELF_DROP_OFF, Standard, 1 cuộn 135 C-41 Kodak Gold 200, scan M. */
  private long createOrder() throws Exception {
    long scanOptionId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM service_package_scan_options WHERE service_package_id = ?",
            Long.class,
            package135Id);
    long goldId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM film_stocks WHERE manufacturer = 'Kodak' AND stock_name = 'Gold 200'",
            Long.class);
    String body =
        """
        {"idempotencyKey":"%s","filmLabId":%d,"serviceTier":"STANDARD",
         "filmHandoverMethod":"SELF_DROP_OFF","paymentMethod":"ONLINE","rolls":[
         {"filmStockId":%d,"filmFormatId":%d,"exposureCount":36,
          "servicePackageId":%d,"servicePackageScanOptionId":%d,"pushPullStops":0}]}
        """
            .formatted(
                UUID.randomUUID(), labId, goldId, format135Id, package135Id, scanOptionId);
    String response =
        mockMvc
            .perform(
                post(ORDERS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    return ((Number) JsonPath.read(response, "$.id")).longValue();
  }

  /** Lab nhận đủ mọi cuộn, 1 ảnh bằng chứng (BR-25). */
  private ResultActions receiveAll(long orderId) throws Exception {
    String items =
        String.join(
            ",",
            jdbcTemplate
                .queryForList(
                    "SELECT id FROM film_rolls WHERE service_order_id = ? ORDER BY roll_sequence",
                    Long.class,
                    orderId)
                .stream()
                .map(id -> "{\"filmRollId\":" + id + ",\"received\":true}")
                .toList());
    return mockMvc.perform(
        multipart(LAB_ORDERS_PATH + "/" + orderId + "/receipt")
            .file(
                new MockMultipartFile(
                    "data",
                    "",
                    MediaType.APPLICATION_JSON_VALUE,
                    ("{\"rolls\":[" + items + "]}").getBytes(StandardCharsets.UTF_8)))
            .file(new MockMultipartFile("photos", "r0.jpg", "image/jpeg", jpeg()))
            .header(HttpHeaders.AUTHORIZATION, bearer(owner)));
  }

  private ResultActions answer(long orderId, long changeId, String body) throws Exception {
    return mockMvc.perform(
        post(ORDERS_PATH + "/" + orderId + "/schedule-changes/" + changeId + "/answer")
            .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private Map<String, Object> changeRow(long changeId) {
    return jdbcTemplate.queryForMap(
        "SELECT customer_choice, customer_note, responded_at FROM schedule_changes WHERE id = ?",
        changeId);
  }

  private int autoAcceptedAuditCount(long changeId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE action = 'SCHEDULE_CHANGE_AUTO_ACCEPTED'"
            + " AND target_id = ?",
        Integer.class,
        changeId);
  }

  private long netPaid(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT coalesce(sum(CASE WHEN direction = 'IN' THEN amount_vnd ELSE -amount_vnd END), 0)"
            + " FROM payments WHERE service_order_id = ? AND status = 'SUCCEEDED'",
        Long.class,
        orderId);
  }

  private List<Long> refundAmounts(long orderId) {
    return jdbcTemplate.queryForList(
        "SELECT amount_vnd FROM payments WHERE service_order_id = ? AND purpose = 'ORDER_REFUND'",
        Long.class,
        orderId);
  }

  private String statusOf(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM service_orders WHERE id = ?", String.class, orderId);
  }

  private String orderCode(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT order_code FROM service_orders WHERE id = ?", String.class, orderId);
  }

  /** JPEG 8×8 sinh bằng {@link BufferedImage}. */
  private static byte[] jpeg() throws IOException {
    BufferedImage image = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
    for (int x = 0; x < 8; x++) {
      image.setRGB(x, 0, 0x336699);
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "jpg", out);
    return out.toByteArray();
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
