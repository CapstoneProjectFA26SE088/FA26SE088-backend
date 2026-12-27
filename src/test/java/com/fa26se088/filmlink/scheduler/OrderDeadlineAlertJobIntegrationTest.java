package com.fa26se088.filmlink.scheduler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.notification.NotificationService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * H03 trên DB thật (schema test): {@link OrderDeadlineAlertJob} nhắc đơn quá hạn và đơn có nguy cơ
 * trễ ngày hẹn trả (UH-14, BR-60).
 *
 * <p>Đơn, công đoạn và phân bổ máy được chèn bằng SQL. "Ngày hôm sau" được giả lập bằng cách lùi
 * {@code last_alerted_at} một ngày.
 */
@SpringBootTest
@ActiveProfiles("test")
class OrderDeadlineAlertJobIntegrationTest {

  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private OrderDeadlineAlertJob job;

  @MockitoBean private NotificationService notificationService;

  private FilmLabFixture fixture;
  private UserAccount owner;
  private UserAccount photographer;
  private UserAccount admin;
  private long labId;
  private long lastAlertId;
  private long lastAuditId;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    admin = fixture.createAccount(UserAccountRole.ADMIN);
    labId = fixture.createLab(owner, "Lab Nhắc Hạn Trả");
    lastAlertId = maxId("order_deadline_alerts");
    lastAuditId = maxId("audit_logs");
  }

  @AfterEach
  void cleanUp() {
    // Job quét mọi đơn trong schema test: xoá cả dòng nhắc của đơn do test khác để lại.
    jdbcTemplate.update("DELETE FROM order_deadline_alerts WHERE id > ?", lastAlertId);
    String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + labId;
    transactionTemplate.executeWithoutResult(
        tx -> {
          jdbcTemplate.execute(
              "ALTER TABLE processing_stage_records"
                  + " DISABLE TRIGGER processing_stage_records_append_only");
          jdbcTemplate.update(
              "DELETE FROM processing_stage_records WHERE service_order_id IN (" + orderIds + ")");
          jdbcTemplate.execute(
              "ALTER TABLE processing_stage_records"
                  + " ENABLE TRIGGER processing_stage_records_append_only");
        });
    jdbcTemplate.update(
        "DELETE FROM order_capacity_allocations WHERE service_order_id IN (" + orderIds + ")");
    jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", labId);
    fixture.cleanUp();
  }

  // --- OVERDUE ---

  @ParameterizedTest(name = "đơn {0}")
  @ValueSource(strings = {"AWAITING_MACHINE_ASSIGNMENT", "IN_PROCESSING"})
  @DisplayName("UH-14: đơn quá ngày hẹn → nhắc lab và báo Admin ACTIVE lần đầu")
  void overdue_firstRun_remindsLabAndFlagsAdmins(String status) {
    UserAccount inactiveAdmin = fixture.createAccount(UserAccountRole.ADMIN);
    jdbcTemplate.update(
        "UPDATE user_accounts SET status = 'PENDING_VERIFICATION' WHERE id = ?",
        inactiveAdmin.getId());
    long orderId = insertOrder(status, "now() - interval '5 hours 10 minutes'");
    String code = orderCode(orderId);

    job.run();

    Map<String, Object> alert = alertRow(orderId);
    assertThat(alert.get("alert_type")).isEqualTo("OVERDUE");
    assertThat(((Number) alert.get("alert_count")).intValue()).isEqualTo(1);
    assertThat(alert.get("admin_flagged_at")).isNotNull();
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + code + " đã quá ngày hẹn trả"),
            contains("đã trễ 5 giờ"),
            eq("/lab/orders/" + orderId));
    verify(notificationService)
        .notify(
            eq(admin.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + code + " quá ngày hẹn trả"),
            contains("đã trễ 5 giờ"),
            eq("/admin/orders/" + orderId));
    verifyNotNotified(inactiveAdmin);
    verifyNotNotified(photographer);
  }

  @Test
  @DisplayName("UH-14: chạy job 2 lần cùng ngày → không gửi trùng")
  void overdue_runTwiceSameDay_doesNotRepeat() {
    long orderId = insertOrder("IN_PROCESSING", "now() - interval '1 hour'");

    job.run();
    job.run();

    assertThat(((Number) alertRow(orderId).get("alert_count")).intValue()).isEqualTo(1);
    verifyLabReminded(1);
    verifyAdminFlaggedAbout(orderId, 1);
  }

  @Test
  @DisplayName("UH-14: các ngày sau chỉ nhắc lab, mỗi ngày một lần, tối đa 3 lần")
  void overdue_followingDays_remindsLabUpToThreeTimes() {
    long orderId = insertOrder("IN_PROCESSING", "now() - interval '1 hour'");

    job.run();
    verifyLabReminded(1);
    nextDay(orderId);
    job.run();
    job.run();
    verifyLabReminded(2);
    nextDay(orderId);
    job.run();
    verifyLabReminded(3);
    nextDay(orderId);
    job.run();

    verifyLabReminded(3);
    assertThat(((Number) alertRow(orderId).get("alert_count")).intValue()).isEqualTo(3);
    verifyAdminFlaggedAbout(orderId, 1);
  }

  // --- AT_RISK ---

  @Test
  @DisplayName("UH-14: còn không quá 24 giờ mà vẫn ở DEVELOPING → AT_RISK, chỉ nhắc lab một lần")
  void atRisk_dueSoonStillDeveloping_remindsLabOnce() {
    long orderId = insertOrder("IN_PROCESSING", "now() + interval '20 hours 30 minutes'");
    insertStage(orderId, "RECEIVED");
    insertStage(orderId, "DEVELOPING");

    job.run();
    nextDay(orderId);
    job.run();

    Map<String, Object> alert = alertRow(orderId);
    assertThat(alert.get("alert_type")).isEqualTo("AT_RISK");
    assertThat(((Number) alert.get("alert_count")).intValue()).isEqualTo(1);
    assertThat(alert.get("admin_flagged_at")).isNull();
    verify(notificationService, times(1))
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + orderCode(orderId) + " có nguy cơ trễ hẹn"),
            contains("còn 20 giờ"),
            eq("/lab/orders/" + orderId));
    verifyLabReminded(1);
    verifyAdminFlaggedAbout(orderId, 0);
  }

  @Test
  @DisplayName("UH-14: đã tới SCANNING, hoặc còn hơn 24 giờ → không AT_RISK")
  void notAtRisk_scanningOrMoreThanADayLeft() {
    long scanning = insertOrder("IN_PROCESSING", "now() + interval '20 hours'");
    insertStage(scanning, "RECEIVED");
    insertStage(scanning, "SCANNING");
    long early = insertOrder("IN_PROCESSING", "now() + interval '25 hours'");
    insertStage(early, "DEVELOPING");

    job.run();

    assertThat(alertCount(scanning)).isZero();
    assertThat(alertCount(early)).isZero();
    verifyNotNotified(owner);
  }

  @Test
  @DisplayName("UH-14, BR-60: có ngày phân bổ máy sau ngày hẹn (giờ Việt Nam) → AT_RISK")
  void atRisk_allocatedAfterPromisedDate() {
    // 00:30 giờ Việt Nam: theo UTC vẫn là ngày hôm trước, nên so ngày theo UTC sẽ ra sai.
    String promised =
        "((now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date + 5 + time '00:30')"
            + " AT TIME ZONE 'Asia/Ho_Chi_Minh'";
    long late = insertOrder("IN_PROCESSING", promised);
    insertAllocation(late, 6);
    long onTime = insertOrder("IN_PROCESSING", promised);
    insertAllocation(onTime, 5);

    job.run();

    assertThat(alertRow(late).get("alert_type")).isEqualTo("AT_RISK");
    assertThat(alertCount(onTime)).isZero();
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            any(),
            eq("Đơn " + orderCode(late) + " có nguy cơ trễ hẹn"),
            contains("được xếp máy sau ngày hẹn trả"),
            any());
    verifyLabReminded(1);
  }

  @Test
  @DisplayName("UH-14: đơn đã nhắc AT_RISK rồi quá hạn → vẫn nhắc OVERDUE và báo Admin")
  void atRiskThenOverdue_alertsBoth() {
    long orderId = insertOrder("IN_PROCESSING", "now() + interval '2 hours'");
    job.run();
    jdbcTemplate.update(
        "UPDATE service_orders SET promised_return_at = now() - interval '1 hour' WHERE id = ?",
        orderId);

    job.run();

    assertThat(alertCount(orderId)).isEqualTo(2);
    verifyLabReminded(2);
    verifyAdminFlaggedAbout(orderId, 1);
  }

  // --- không nhắc ---

  @ParameterizedTest(name = "đơn {0}")
  @ValueSource(
      strings = {"READY_FOR_HANDOVER", "DELIVERED", "CLOSED", "CANCELLED", "SUSPENDED"})
  @DisplayName("UH-14: đơn đã giao, đã huỷ hoặc tạm dừng → không nhắc")
  void finishedCancelledOrSuspended_isNeverReminded(String status) {
    long overdue = insertOrder(status, "now() - interval '3 days'");
    long dueSoon = insertOrder(status, "now() + interval '3 hours'");

    job.run();

    assertThat(alertCount(overdue)).isZero();
    assertThat(alertCount(dueSoon)).isZero();
    verifyNotNotified(owner);
  }

  // --- audit ---

  @Test
  @DisplayName("UH-14, BR-32: mỗi lần chạy ghi đúng một audit tóm tắt, không audit từng thông báo")
  void eachRun_writesOneSummaryAudit() {
    insertOrder("IN_PROCESSING", "now() - interval '1 hour'");
    insertOrder("IN_PROCESSING", "now() - interval '2 hours'");
    insertOrder("IN_PROCESSING", "now() + interval '3 hours'");

    job.run();
    job.run();

    List<Map<String, Object>> audits =
        jdbcTemplate.queryForList(
            "SELECT action, actor_account_id, target_type, target_id,"
                + " (after_data ->> 'atRiskOrders')::int AS at_risk,"
                + " (after_data ->> 'overdueOrders')::int AS overdue,"
                + " (after_data ->> 'atRiskReminded')::int AS at_risk_reminded,"
                + " (after_data ->> 'overdueReminded')::int AS overdue_reminded,"
                + " (after_data ->> 'adminFlagged')::int AS admin_flagged"
                + " FROM audit_logs WHERE id > ? ORDER BY id",
            lastAuditId);
    assertThat(audits).hasSize(2);
    assertThat(audits)
        .allSatisfy(
            audit -> {
              assertThat(audit.get("action")).isEqualTo("ORDER_DEADLINE_ALERTS_SENT");
              assertThat(audit.get("actor_account_id")).isNull();
              assertThat(audit.get("target_type")).isEqualTo("SERVICE_ORDER");
              assertThat(audit.get("target_id")).isNull();
              // Schema test có thể còn đơn của test khác nên chỉ so cận dưới.
              assertThat((Integer) audit.get("at_risk")).isGreaterThanOrEqualTo(1);
              assertThat((Integer) audit.get("overdue")).isGreaterThanOrEqualTo(2);
            });
    assertThat((Integer) audits.get(0).get("at_risk_reminded")).isGreaterThanOrEqualTo(1);
    assertThat((Integer) audits.get(0).get("admin_flagged")).isGreaterThanOrEqualTo(2);
    assertThat(audits.get(1).get("at_risk_reminded")).isEqualTo(0);
    assertThat(audits.get(1).get("overdue_reminded")).isEqualTo(0);
    assertThat(audits.get(1).get("admin_flagged")).isEqualTo(0);
  }

  // --- helpers ---

  private long insertOrder(String status, String promisedSql) {
    return jdbcTemplate.queryForObject(
        "INSERT INTO service_orders (order_code, idempotency_key, photographer_account_id,"
            + " film_lab_id, status, status_before_suspension, service_tier, film_handover_method,"
            + " payment_method, estimated_total_vnd, expected_return_at, promised_return_at,"
            + " machine_assignment_confirmed_at, cancelled_at, cancellation_reason)"
            + " VALUES (?, ?, ?, ?, ?, ?, 'STANDARD', 'SELF_DROP_OFF', 'PAY_AT_LAB', 100000, now(), "
            + promisedSql
            + ", now() - interval '5 days', "
            + ("CANCELLED".equals(status) ? "now(), 'Khách huỷ đơn'" : "NULL, NULL")
            + ") RETURNING id",
        Long.class,
        "H03" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
        UUID.randomUUID(),
        photographer.getId(),
        labId,
        status,
        "SUSPENDED".equals(status) ? "IN_PROCESSING" : null);
  }

  private void insertStage(long orderId, String stage) {
    jdbcTemplate.update(
        "INSERT INTO processing_stage_records (service_order_id, stage, recorded_by_account_id)"
            + " VALUES (?, ?, ?)",
        orderId,
        stage,
        owner.getId());
  }

  /** Phân bổ máy vào ngày hôm nay (giờ Việt Nam) cộng {@code days}. */
  private void insertAllocation(long orderId, int days) {
    jdbcTemplate.update(
        "INSERT INTO order_capacity_allocations (service_order_id, film_lab_id, work_date,"
            + " film_process_id, film_format_id, service_tier, roll_count, order_received_at)"
            + " VALUES (?, ?, (now() AT TIME ZONE 'Asia/Ho_Chi_Minh')::date + ?, ?, ?,"
            + " 'STANDARD', 1, now())",
        orderId,
        labId,
        days,
        fixture.catalogId("film_processes", "C41"),
        fixture.catalogId("film_formats", "135"));
  }

  private void nextDay(long orderId) {
    jdbcTemplate.update(
        "UPDATE order_deadline_alerts SET last_alerted_at = last_alerted_at - interval '1 day'"
            + " WHERE service_order_id = ?",
        orderId);
  }

  private void verifyLabReminded(int times) {
    verify(notificationService, times(times)).notify(eq(owner.getId()), any(), any(), any(), any());
  }

  /** Admin cũng nhận báo về đơn quá hạn của test khác, nên lọc theo mã đơn. */
  private void verifyAdminFlaggedAbout(long orderId, int times) {
    verify(notificationService, times(times))
        .notify(eq(admin.getId()), any(), contains(orderCode(orderId)), any(), any());
  }

  private void verifyNotNotified(UserAccount account) {
    verify(notificationService, never()).notify(eq(account.getId()), any(), any(), any(), any());
  }

  private Map<String, Object> alertRow(long orderId) {
    return jdbcTemplate.queryForMap(
        "SELECT alert_type, alert_count, admin_flagged_at FROM order_deadline_alerts"
            + " WHERE service_order_id = ?",
        orderId);
  }

  private int alertCount(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM order_deadline_alerts WHERE service_order_id = ?",
        Integer.class,
        orderId);
  }

  private long maxId(String table) {
    return jdbcTemplate.queryForObject("SELECT coalesce(max(id), 0) FROM " + table, Long.class);
  }

  private String orderCode(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT order_code FROM service_orders WHERE id = ?", String.class, orderId);
  }
}
