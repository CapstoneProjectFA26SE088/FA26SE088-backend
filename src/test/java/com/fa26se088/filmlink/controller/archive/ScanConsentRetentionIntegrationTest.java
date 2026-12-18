package com.fa26se088.filmlink.controller.archive;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.scheduler.ScanRetentionReminderJob;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * UC74 (BR-66) và UC75 (BR-65) trên DB thật (schema test). Đơn, cuộn, ảnh chèn thẳng bằng SQL; hạn
 * xoá được dời bằng SQL thay vì đổi đồng hồ. Mỗi ca đọc lại trạng thái qua API hoặc DB.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class ScanConsentRetentionIntegrationTest {

  private static final String CONSENTS = "/api/v1/me/archive/sample-consents";
  private static final String LAB_DELETIONS = "/api/v1/lab/scan-copy-deletions";
  private static final String ADMIN_DELETIONS = "/api/v1/admin/scan-copy-deletions";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private ScanRetentionReminderJob job;

  @MockitoBean private NotificationService notificationService;

  private FilmLabFixture fixture;
  private final List<Long> labIds = new ArrayList<>();
  private long lastDeletionId;
  private UserAccount photographer;
  private UserAccount owner;
  private UserAccount admin;
  private long labId;
  private long packageId;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    admin = fixture.createAccount(UserAccountRole.ADMIN);
    labId = lab(owner, "Lab Ảnh Mẫu");
    packageId =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 60_000, "ON_SALE");
    lastDeletionId =
        jdbcTemplate.queryForObject(
            "SELECT coalesce(max(id), 0) FROM scan_copy_deletions", Long.class);
  }

  @AfterEach
  void cleanUp() {
    // Job quét mọi đơn trong schema test nên có thể tạo dòng cho đơn của test khác.
    jdbcTemplate.update("DELETE FROM scan_copy_deletions WHERE id > ?", lastDeletionId);
    for (Long id : labIds) {
      String orders = "(SELECT id FROM service_orders WHERE film_lab_id = " + id + ")";
      String rolls = "(SELECT id FROM film_rolls WHERE service_order_id IN " + orders + ")";
      jdbcTemplate.update("DELETE FROM complaints WHERE service_order_id IN " + orders);
      jdbcTemplate.update("DELETE FROM scan_usage_consents WHERE film_lab_id = ?", id);
      jdbcTemplate.update("DELETE FROM scan_files WHERE film_roll_id IN " + rolls);
      jdbcTemplate.update("DELETE FROM archive_rolls WHERE film_roll_id IN " + rolls);
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN " + orders);
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    transactionTemplate.executeWithoutResult(
        tx -> {
          jdbcTemplate.update(
              "DELETE FROM account_suspensions WHERE user_account_id = ?", photographer.getId());
          jdbcTemplate.execute(
              "ALTER TABLE moderation_actions DISABLE TRIGGER moderation_actions_append_only");
          jdbcTemplate.update(
              "DELETE FROM moderation_actions WHERE content_author_account_id = ?",
              photographer.getId());
          jdbcTemplate.execute(
              "ALTER TABLE moderation_actions ENABLE TRIGGER moderation_actions_append_only");
        });
    labIds.clear();
    fixture.cleanUp();
  }

  // ---------------------------------------------------------------- UC74

  @Test
  @DisplayName("UC74 BR-66 BR-32 cấp → thu hồi → cấp lại: dòng mới, idempotent, audit, báo lab")
  void consent_grantRevokeGrantAgain() throws Exception {
    Order order = order(photographer, labId, "DELIVERED", 2);
    long frame = order.frames().get(0);

    String roll =
        body(
            call(get(rollPath(order)), photographer)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.archiveRollId").value(order.archiveRollId()))
                .andExpect(jsonPath("$.lab.id").value(labId))
                .andExpect(jsonPath("$.lab.name").value("Lab Ảnh Mẫu"))
                .andExpect(jsonPath("$.frames.length()").value(2))
                .andExpect(jsonPath("$.frames[0].scanFileId").value(frame))
                .andExpect(jsonPath("$.frames[0].frameNumber").value(1))
                .andExpect(jsonPath("$.frames[0].consent").value("NONE"))
                .andExpect(jsonPath("$.frames[0].grantedAt").isEmpty()));
    assertThat(JsonPath.<String>read(roll, "$.frames[0].previewUrl")).contains("/api/v1/files");

    update(photographer, List.of(frame), List.of())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.frames.length()").value(1))
        .andExpect(jsonPath("$.frames[0].consent").value("GRANTED"))
        .andExpect(jsonPath("$.frames[0].grantedAt").isNotEmpty());
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            contains(order.code()),
            contains("1 khung ảnh"),
            any());

    // Cấp lại khi đang có: không thêm dòng, không báo lab lần nữa.
    update(photographer, List.of(frame), List.of()).andExpect(status().isOk());
    assertThat(consentRows(frame)).isEqualTo(1);
    verify(notificationService, times(1)).notify(any(), any(), any(), any(), any());

    update(photographer, List.of(), List.of(frame))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.frames[0].consent").value("NONE"));
    // Thu hồi khi chưa cấp: trả trạng thái hiện tại.
    update(photographer, List.of(), List.of(frame))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.frames[0].consent").value("NONE"));

    update(photographer, List.of(frame), List.of())
        .andExpect(jsonPath("$.frames[0].consent").value("GRANTED"));
    assertThat(consentRows(frame)).isEqualTo(2);
    assertThat(
            count(
                "SELECT count(*) FROM scan_usage_consents WHERE scan_file_id = ?"
                    + " AND revoked_at IS NULL",
                frame))
        .isEqualTo(1);
    assertThat(audits("SCAN_CONSENT_GRANTED", "SCAN_FILE", frame)).isEqualTo(2);
    assertThat(audits("SCAN_CONSENT_REVOKED", "SCAN_FILE", frame)).isEqualTo(1);
  }

  @Test
  @DisplayName("UC74 BR-66 khung của người khác → 404; đơn chưa giao → 409; không ghi gì")
  void consent_refusals() throws Exception {
    Order mine = order(photographer, labId, "CLOSED", 1);
    Order ready = order(photographer, labId, "READY_FOR_HANDOVER", 1);
    Order foreign =
        order(fixture.createAccount(UserAccountRole.PHOTOGRAPHER), labId, "CLOSED", 1);

    call(get(rollPath(foreign)), photographer)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ARCHIVE_ROLL_NOT_FOUND"));
    call(get(rollPath(ready)), photographer)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("SCAN_CONSENT_NOT_ALLOWED"));

    // Một id sai thì id đúng cũng không được ghi.
    update(photographer, List.of(mine.frames().get(0), foreign.frames().get(0)), List.of())
        .andExpect(status().isNotFound());
    update(photographer, List.of(mine.frames().get(0), 999_999_999L), List.of())
        .andExpect(status().isNotFound());
    update(photographer, List.of(mine.frames().get(0), ready.frames().get(0)), List.of())
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("SCAN_CONSENT_NOT_ALLOWED"))
        .andExpect(jsonPath("$.scanFileIds[0]").value(ready.frames().get(0)));
    assertThat(consentRows(mine.frames().get(0))).isZero();
    verify(notificationService, never()).notify(any(), any(), any(), any(), any());
  }

  @Test
  @DisplayName("UC74 id trùng giữa grant và revoke, quá 50 id, không có id nào → 400")
  void consent_validation() throws Exception {
    long frame = order(photographer, labId, "CLOSED", 1).frames().get(0);
    List<Long> thirty = LongStream.rangeClosed(1, 30).boxed().toList();
    List<Long> nextThirty = LongStream.rangeClosed(31, 60).boxed().toList();

    expectValidationError(update(photographer, List.of(frame), List.of(frame)));
    expectValidationError(update(photographer, thirty, nextThirty));
    expectValidationError(
        update(photographer, LongStream.rangeClosed(1, 51).boxed().toList(), List.of()));
    expectValidationError(update(photographer, List.of(), List.of()));
    expectValidationError(json(put(CONSENTS), photographer, "{\"grant\": [null]}"));
    assertThat(consentRows(frame)).isZero();
  }

  @Test
  @DisplayName("UC74 BR-66 đơn bị tạm dừng sau khi giao: vẫn thu hồi được, không cấp mới được")
  void consent_revokableWhileOrderSuspended() throws Exception {
    Order order = order(photographer, labId, "DELIVERED", 2);
    update(photographer, List.of(order.frames().get(0)), List.of()).andExpect(status().isOk());
    jdbcTemplate.update(
        "UPDATE service_orders SET status = 'SUSPENDED', status_before_suspension = 'DELIVERED'"
            + " WHERE id = ?",
        order.id());

    update(photographer, List.of(order.frames().get(1)), List.of())
        .andExpect(status().isConflict());
    update(photographer, List.of(), List.of(order.frames().get(0)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.frames[0].consent").value("NONE"));
  }

  @Test
  @DisplayName("UC74 BR-66 BR-69 ảnh mẫu công khai không cần đăng nhập, thu hồi là biến mất ngay")
  void samples_followConsent() throws Exception {
    Order order = order(photographer, labId, "CLOSED", 3);
    update(photographer, order.frames().subList(0, 1), List.of()).andExpect(status().isOk());
    update(photographer, order.frames().subList(1, 2), List.of()).andExpect(status().isOk());

    String samples =
        body(
            call(get(samplesPath(labId)), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                // Mới nhất trước.
                .andExpect(jsonPath("$.content[0].frameNumber").value(2))
                .andExpect(jsonPath("$.content[1].frameNumber").value(1))
                .andExpect(jsonPath("$.content[0].authorDisplayName").value("Lab Tester"))
                .andExpect(jsonPath("$.content[0].grantedAt").isNotEmpty()));
    assertThat(JsonPath.<String>read(samples, "$.content[0].previewUrl")).contains("/api/v1/files");
    assertThat(samples).doesNotContain("drive.example.com", photographer.getEmail());
    call(get(samplesPath(labId)).param("size", "1").param("page", "1"), null)
        .andExpect(jsonPath("$.content.length()").value(1))
        .andExpect(jsonPath("$.content[0].frameNumber").value(1))
        .andExpect(jsonPath("$.hasNext").value(false));

    update(photographer, List.of(), order.frames().subList(1, 2)).andExpect(status().isOk());
    call(get(samplesPath(labId)), null)
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].frameNumber").value(1));

    call(get(samplesPath(999_999_999L)), null)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("LAB_NOT_FOUND"));
  }

  @Test
  @DisplayName("UC74 BR-36 Photographer bị Admin khoá hoặc khoá tạm: ảnh không hiện, consent vẫn giữ")
  void samples_hiddenWhileAuthorLocked() throws Exception {
    Order order = order(photographer, labId, "CLOSED", 1);
    update(photographer, order.frames(), List.of()).andExpect(status().isOk());

    jdbcTemplate.update(
        "UPDATE user_accounts SET status = 'LOCKED', lock_reason = 'Vi phạm điều khoản sử dụng'"
            + " WHERE id = ?",
        photographer.getId());
    assertSampleCount(0);
    jdbcTemplate.update(
        "UPDATE user_accounts SET status = 'ACTIVE', lock_reason = NULL WHERE id = ?",
        photographer.getId());
    assertSampleCount(1);

    UserAccount moderator = fixture.createAccount(UserAccountRole.MODERATOR);
    jdbcTemplate.update(
        """
        WITH action AS (
          INSERT INTO moderation_actions (target_type, target_id, decision, reason,
              content_author_account_id, author_sanction, moderator_account_id)
          VALUES ('PHOTO_FEED_POST', 1, 'REMOVE', 'Nội dung vi phạm.', ?, 'LOCK_7_DAYS', ?)
          RETURNING id)
        INSERT INTO account_suspensions (user_account_id, moderation_action_id, reason, ends_at)
        SELECT ?, id, 'Nội dung vi phạm.', now() + interval '7 days' FROM action
        """,
        photographer.getId(),
        moderator.getId(),
        photographer.getId());
    assertSampleCount(0);
    jdbcTemplate.update(
        "UPDATE account_suspensions SET starts_at = now() - interval '8 days',"
            + " ends_at = now() - interval '1 day' WHERE user_account_id = ?",
        photographer.getId());
    assertSampleCount(1);
    assertThat(consentRows(order.frames().get(0))).isEqualTo(1);
  }

  // ---------------------------------------------------------------- UC75: job

  @Test
  @DisplayName("UC75 BR-65 job tạo nghĩa vụ đúng due_at cho đơn đã giao scan; chạy lại không trùng")
  void job_createsObligationsOnce(CapturedOutput output) throws Exception {
    Order closed = order(photographer, labId, "CLOSED", 1);
    Instant earliest = Instant.parse("2026-10-01T03:00:00Z");
    deliveredAt(closed, earliest);
    addRoll(closed.id(), 2, "RECEIVED", earliest.plus(Duration.ofDays(3)));
    // Cuộn hỏng có delivered_at tạm từ lúc gửi link, không phải lúc giao scan.
    addRoll(closed.id(), 3, "DAMAGED", earliest.minus(Duration.ofDays(5)));
    Order ready = order(photographer, labId, "READY_FOR_HANDOVER", 1);
    Order topUp = order(photographer, labId, "AWAITING_TOP_UP", 1);
    Order suspended = order(photographer, labId, "DELIVERED", 1);
    jdbcTemplate.update(
        "UPDATE service_orders SET status = 'SUSPENDED', status_before_suspension = 'DELIVERED'"
            + " WHERE id = ?",
        suspended.id());
    // Lab đã gửi link nhưng chưa bấm giao scan.
    Order processing = order(photographer, labId, "IN_PROCESSING", 1);

    job.run();
    job.run();

    assertThat(dueAt(closed.id())).isEqualTo(earliest.plus(Duration.ofDays(30)));
    for (Order order : List.of(closed, ready, topUp, suspended)) {
      assertThat(deletionRows(order.id())).isEqualTo(1);
    }
    assertThat(deletionRows(processing.id())).isZero();
    assertThat(output).contains("[ScanRetentionReminderJob] Đã tạo");

    call(get(LAB_DELETIONS).param("state", "OVERDUE"), owner)
        .andExpect(jsonPath("$.content[0].orderId").value(closed.id()))
        .andExpect(jsonPath("$.content[0].deliveredAt").value("2026-10-01T03:00:00Z"))
        .andExpect(jsonPath("$.content[0].dueAt").value("2026-10-31T03:00:00Z"));
  }

  @Test
  @DisplayName("UC75 BR-65 MSG44 gửi chủ lab khi quá hạn, mỗi đơn tối đa 1 lần mỗi ngày")
  void job_remindsOncePerDay() {
    Order due = dueOrder(Duration.ofDays(1));
    Order notDue = dueOrder(Duration.ofDays(-1));

    job.run();
    job.run();

    String dueDate =
        DateTimeFormatter.ofPattern("dd/MM/yyyy")
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"))
            .format(dueAt(due.id()));
    verify(notificationService)
        .notify(
            eq(owner.getId()),
            eq(NotificationType.ORDER_STATUS),
            contains(due.code()),
            contains(dueDate),
            any());
    assertThat(reminderCount(due.id())).isEqualTo(1);
    assertThat(reminderCount(notDue.id())).isZero();

    // Hôm sau nhắc lại.
    jdbcTemplate.update(
        "UPDATE scan_copy_deletions SET last_reminded_at = last_reminded_at - interval '1 day'"
            + " WHERE service_order_id = ?",
        due.id());
    job.run();
    assertThat(reminderCount(due.id())).isEqualTo(2);
    verify(notificationService, times(2))
        .notify(eq(owner.getId()), any(), contains(due.code()), anyString(), any());
  }

  @Test
  @DisplayName("UC75 BR-25 đơn có khiếu nại đang mở: không nhắc, không xác nhận được; đóng rồi thì được")
  void openComplaint_postpones() throws Exception {
    Order order = dueOrder(Duration.ofDays(8));
    jdbcTemplate.update(
        "INSERT INTO complaints (complaint_code, raised_by_account_id, service_order_id,"
            + " complaint_type, description) VALUES (?, ?, ?, 'SCAN_QUALITY',"
            + " 'Ảnh scan bị sọc ngang trên cả cuộn phim.')",
        "IT" + UUID.randomUUID().toString().substring(0, 12),
        photographer.getId(),
        order.id());

    for (String status : List.of("OPEN", "AWAITING_INFORMATION")) {
      jdbcTemplate.update(
          "UPDATE complaints SET status = ?, information_requested_at = now(),"
              + " information_due_at = now() WHERE service_order_id = ?",
          status,
          order.id());
      job.run();
      assertThat(reminderCount(order.id())).isZero();
      confirm(owner, List.of(order.id()), null)
          .andExpect(status().isConflict())
          .andExpect(jsonPath("$.orders[0].reason").value("OPEN_COMPLAINT"));
    }
    call(get(ADMIN_DELETIONS).param("labId", String.valueOf(labId)), admin)
        .andExpect(jsonPath("$.content[0].openComplaint").value(true));

    jdbcTemplate.update(
        "UPDATE complaints SET status = 'RESOLVED', conclusion = 'DISMISSED', resolved_at = now(),"
            + " resolution_reason = 'Ảnh đạt chất lượng như cam kết.' WHERE service_order_id = ?",
        order.id());
    job.run();
    assertThat(reminderCount(order.id())).isEqualTo(1);
    confirm(owner, List.of(order.id()), null).andExpect(status().isOk());
  }

  // ---------------------------------------------------------------- UC75: lab, Admin

  @Test
  @DisplayName("UC75 BR-65 BR-32 xác nhận nhiều đơn, lọc theo state, audit từng đơn, không rút lại")
  void confirm_manyOrders() throws Exception {
    Order overdue = dueOrder(Duration.ofDays(10));
    Order due = dueOrder(Duration.ofDays(2));
    Order notDue = dueOrder(Duration.ofDays(-5));

    assertOrders("DUE", due);
    assertOrders("OVERDUE", overdue);
    assertOrders("CONFIRMED");
    assertOrders("ALL", overdue, due, notDue);
    assertOrders(null, overdue, due, notDue);
    call(get(LAB_DELETIONS).param("state", "OVERDUE"), owner)
        .andExpect(jsonPath("$.content[0].overdueDays").value(10));

    // Đơn chưa tới hạn làm cả lượt bị từ chối.
    confirm(owner, List.of(overdue.id(), notDue.id()), null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("SCAN_DELETION_NOT_CONFIRMABLE"))
        .andExpect(jsonPath("$.orders.length()").value(1))
        .andExpect(jsonPath("$.orders[0].orderId").value(notDue.id()))
        .andExpect(jsonPath("$.orders[0].orderCode").value(notDue.code()))
        .andExpect(jsonPath("$.orders[0].reason").value("NOT_DUE"));
    assertOrders("CONFIRMED");

    confirm(owner, List.of(due.id(), overdue.id(), due.id()), "Đã xoá cả ổ sao lưu.")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(2))
        .andExpect(jsonPath("$[0].orderId").value(overdue.id()))
        .andExpect(jsonPath("$[0].overdueDays").value(0))
        .andExpect(jsonPath("$[0].confirmedAt").isNotEmpty());
    assertOrders("CONFIRMED", overdue, due);
    for (Order order : List.of(overdue, due)) {
      assertThat(
              count(
                  "SELECT count(*) FROM audit_logs WHERE action = 'SCAN_COPY_DELETION_CONFIRMED'"
                      + " AND target_type = 'SERVICE_ORDER' AND target_id = ?"
                      + " AND actor_account_id = ? AND reason = 'Đã xoá cả ổ sao lưu.'",
                  order.id(),
                  owner.getId()))
          .isEqualTo(1);
    }

    confirm(owner, List.of(due.id()), null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.orders[0].reason").value("ALREADY_CONFIRMED"));
    clearInvocations(notificationService);
    job.run();
    verify(notificationService, never())
        .notify(eq(owner.getId()), any(), any(), any(), any());
  }

  @Test
  @DisplayName("UC75 BR-65 quá hạn hơn 7 ngày: hiện với Admin và tính vào KPI labsOverdueScanDeletion")
  void admin_seesFlaggedLabs() throws Exception {
    int before = labsOverdue();
    Order flagged = dueOrder(Duration.ofDays(7).plusHours(1));
    dueOrder(Duration.ofDays(7).minusHours(1));

    call(
            get(ADMIN_DELETIONS).param("overdueOnly", "true").param("labId", String.valueOf(labId)),
            admin)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].orderId").value(flagged.id()))
        .andExpect(jsonPath("$.content[0].overdueDays").value(7))
        .andExpect(jsonPath("$.content[0].lab.id").value(labId))
        .andExpect(jsonPath("$.content[0].lab.name").value("Lab Ảnh Mẫu"))
        .andExpect(jsonPath("$.content[0].openComplaint").value(false));
    call(get(ADMIN_DELETIONS).param("labId", String.valueOf(labId)), admin)
        .andExpect(jsonPath("$.totalElements").value(2));
    assertThat(labsOverdue() - before).isEqualTo(1);

    confirm(owner, List.of(flagged.id()), null).andExpect(status().isOk());
    assertThat(labsOverdue() - before).isZero();
  }

  @Test
  @DisplayName("UC75 UC74 excludedSampleFrames = số khung đang có consent của đơn")
  void excludedSampleFrames() throws Exception {
    Order order = dueOrder(Duration.ofDays(1));
    Order other = order(photographer, labId, "CLOSED", 1);
    update(
            photographer,
            List.of(order.frames().get(0), order.frames().get(1), other.frames().get(0)),
            List.of())
        .andExpect(status().isOk());
    call(get(LAB_DELETIONS), owner)
        .andExpect(jsonPath("$.content[0].excludedSampleFrames").value(2));
    update(photographer, List.of(), order.frames().subList(0, 1)).andExpect(status().isOk());
    call(get(LAB_DELETIONS), owner)
        .andExpect(jsonPath("$.content[0].excludedSampleFrames").value(1));
  }

  @Test
  @DisplayName("UC75 confirm sai định dạng → 400")
  void confirm_validation() throws Exception {
    expectValidationError(confirm(owner, List.of(), null));
    expectValidationError(
        confirm(owner, LongStream.rangeClosed(1, 51).boxed().toList(), null));
    expectValidationError(confirm(owner, List.of(1L), "x".repeat(501)));
    expectValidationError(confirm(owner, List.of(1L), "a\\u0000b"));
    call(get(LAB_DELETIONS).param("state", "ABC"), owner).andExpect(status().isBadRequest());
  }

  // ---------------------------------------------------------------- phân quyền

  @ParameterizedTest
  @DisplayName("UC74 UC75 CR-14 sai role → 403, chưa đăng nhập → 401")
  @ValueSource(
      strings = {LAB_DELETIONS, ADMIN_DELETIONS, "/api/v1/me/archive/rolls/1/sample-consents"})
  void wrongRole(String path) throws Exception {
    UserAccount wrong =
        path.startsWith("/api/v1/me") ? owner : path.equals(LAB_DELETIONS) ? photographer : owner;
    call(get(path), wrong).andExpect(status().isForbidden());
    call(get(path), null).andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("UC75 CR-14 đơn của lab khác: không thấy, xác nhận bị từ chối như đơn không tồn tại")
  void otherLab() throws Exception {
    Order order = dueOrder(Duration.ofDays(1));
    UserAccount otherOwner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    call(get(LAB_DELETIONS), otherOwner)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("LAB_NOT_FOUND"));

    lab(otherOwner, "Lab Khác");
    call(get(LAB_DELETIONS), otherOwner).andExpect(jsonPath("$.totalElements").value(0));
    confirm(otherOwner, List.of(order.id(), 999_999_999L), null)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.orders[0].reason").value("NOT_FOUND"))
        .andExpect(jsonPath("$.orders[0].orderCode").isEmpty())
        .andExpect(jsonPath("$.orders[1].reason").value("NOT_FOUND"));
    confirm(photographer, List.of(order.id()), null).andExpect(status().isForbidden());
    assertOrders("CONFIRMED");
  }

  // ---------------------------------------------------------------- dữ liệu

  private record Order(long id, String code, long archiveRollId, List<Long> frames) {}

  private long lab(UserAccount labOwner, String name) {
    long id = fixture.createLab(labOwner, name);
    labIds.add(id);
    return id;
  }

  /** Đơn một cuộn {@code RECEIVED} có {@code frameCount} khung. */
  private Order order(UserAccount customer, long filmLabId, String status, int frameCount) {
    String code = "IT" + UUID.randomUUID().toString().substring(0, 12);
    long orderId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO service_orders
                (order_code, idempotency_key, photographer_account_id, film_lab_id, status,
                 service_tier, film_handover_method, payment_method, estimated_total_vnd,
                 expected_return_at, promised_return_at, machine_assignment_confirmed_at,
                 delivered_at, closed_at)
            VALUES (?, ?, ?, ?, ?, 'STANDARD', 'SELF_DROP_OFF', 'PAY_AT_LAB', 100000,
                    now(), now(), now() - interval '5 days', now(), now())
            RETURNING id
            """,
            Long.class,
            code,
            UUID.randomUUID(),
            customer.getId(),
            filmLabId,
            status);
    long rollId = addRoll(orderId, 1, "RECEIVED", Instant.now());
    List<Long> frames = new ArrayList<>();
    for (int frame = 1; frame <= frameCount; frame++) {
      frames.add(
          jdbcTemplate.queryForObject(
              "INSERT INTO scan_files (film_roll_id, frame_number, blob_key, size_bytes, width_px,"
                  + " height_px, checksum_sha256) VALUES (?, ?, ?, 1000, 1200, 800, ?)"
                  + " RETURNING id",
              Long.class,
              rollId,
              frame,
              "preview-scan/2026/12/" + UUID.randomUUID() + ".jpg",
              "a".repeat(64)));
    }
    long archiveRollId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM archive_rolls WHERE film_roll_id = ?", Long.class, rollId);
    return new Order(orderId, code, archiveRollId, frames);
  }

  private long addRoll(long orderId, int sequence, String status, Instant deliveredAt) {
    long rollId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO film_rolls
                (service_order_id, roll_sequence, film_stock_name_text, film_format_id,
                 film_process_id, service_package_id, exposure_count, unit_price_vnd, status,
                 damage_note)
            VALUES (?, ?, 'Kodak Gold 200', ?, ?, ?, 36, 60000, ?, ?)
            RETURNING id
            """,
            Long.class,
            orderId,
            sequence,
            fixture.catalogId("film_formats", "135"),
            fixture.catalogId("film_processes", "C41"),
            packageId,
            status,
            status.equals("DAMAGED") ? "Phim bị rách" : null);
    jdbcTemplate.update(
        "INSERT INTO archive_rolls (film_roll_id, full_resolution_link, link_verified_at,"
            + " delivered_at) VALUES (?, 'https://drive.example.com/goc', now(), ?)",
        rollId,
        Timestamp.from(deliveredAt));
    return rollId;
  }

  private void deliveredAt(Order order, Instant at) {
    jdbcTemplate.update(
        "UPDATE archive_rolls SET delivered_at = ? WHERE id = ?",
        Timestamp.from(at),
        order.archiveRollId());
  }

  /** Đơn CLOSED hai khung, đã có nghĩa vụ xoá tới hạn cách đây {@code ago} (âm = chưa tới hạn). */
  private Order dueOrder(Duration ago) {
    Order order = order(photographer, labId, "CLOSED", 2);
    Instant due = Instant.now().minus(ago);
    deliveredAt(order, due.minus(Duration.ofDays(30)));
    jdbcTemplate.update(
        "INSERT INTO scan_copy_deletions (service_order_id, film_lab_id, due_at) VALUES (?, ?, ?)",
        order.id(),
        labId,
        Timestamp.from(due));
    return order;
  }

  // ---------------------------------------------------------------- request

  private static String rollPath(Order order) {
    return "/api/v1/me/archive/rolls/" + order.archiveRollId() + "/sample-consents";
  }

  private static String samplesPath(long id) {
    return "/api/v1/public/film-labs/" + id + "/samples";
  }

  private ResultActions update(UserAccount caller, List<Long> grant, List<Long> revoke)
      throws Exception {
    return json(
        put(CONSENTS), caller, "{\"grant\": " + grant + ", \"revoke\": " + revoke + "}");
  }

  private ResultActions confirm(UserAccount caller, List<Long> orderIds, String note)
      throws Exception {
    return json(
        post(LAB_DELETIONS + "/confirm"),
        caller,
        "{\"orderIds\": "
            + orderIds
            + (note == null ? "" : ", \"note\": \"" + note + "\"")
            + "}");
  }

  private ResultActions json(MockHttpServletRequestBuilder request, UserAccount caller, String body)
      throws Exception {
    return call(request.contentType(MediaType.APPLICATION_JSON).content(body), caller);
  }

  private ResultActions call(MockHttpServletRequestBuilder request, UserAccount caller)
      throws Exception {
    if (caller != null) {
      request.header(
          HttpHeaders.AUTHORIZATION,
          "Bearer "
              + jwtTokenProvider.generateAccessToken(
                  caller.getId(), caller.getEmail(), caller.getRole()));
    }
    return mockMvc.perform(request);
  }

  private static String body(ResultActions result) throws Exception {
    return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
  }

  // ---------------------------------------------------------------- kiểm

  private static void expectValidationError(ResultActions result) throws Exception {
    result
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
  }

  private void assertSampleCount(int expected) throws Exception {
    call(get(samplesPath(labId)), null)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(expected));
  }

  private void assertOrders(String state, Order... expected) throws Exception {
    MockHttpServletRequestBuilder request = get(LAB_DELETIONS);
    if (state != null) {
      request.param("state", state);
    }
    List<Number> ids =
        JsonPath.read(
            body(call(request, owner).andExpect(status().isOk())), "$.content[*].orderId");
    assertThat(ids.stream().map(Number::longValue).collect(Collectors.toList()))
        .containsExactlyElementsOf(Arrays.stream(expected).map(Order::id).toList());
  }

  private int labsOverdue() throws Exception {
    return JsonPath.read(
        body(call(get("/api/v1/admin/dashboard/overview"), admin).andExpect(status().isOk())),
        "$.orders.labsOverdueScanDeletion");
  }

  private long count(String sql, Object... args) {
    return jdbcTemplate.queryForObject(sql, Long.class, args);
  }

  private long consentRows(long scanFileId) {
    return count("SELECT count(*) FROM scan_usage_consents WHERE scan_file_id = ?", scanFileId);
  }

  private long deletionRows(long orderId) {
    return count("SELECT count(*) FROM scan_copy_deletions WHERE service_order_id = ?", orderId);
  }

  private long reminderCount(long orderId) {
    return count(
        "SELECT reminder_count FROM scan_copy_deletions WHERE service_order_id = ?", orderId);
  }

  private Instant dueAt(long orderId) {
    return jdbcTemplate
        .queryForObject(
            "SELECT due_at FROM scan_copy_deletions WHERE service_order_id = ?",
            Timestamp.class,
            orderId)
        .toInstant();
  }

  private long audits(String action, String targetType, long targetId) {
    return count(
        "SELECT count(*) FROM audit_logs WHERE action = ? AND target_type = ? AND target_id = ?",
        action,
        targetType,
        targetId);
  }
}
