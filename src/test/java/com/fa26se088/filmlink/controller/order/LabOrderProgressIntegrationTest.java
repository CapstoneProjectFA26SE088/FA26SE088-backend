package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier;
import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier.LinkVerification;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.payment.enums.PaymentPurpose;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.machine.CapacitySchedulingService;
import com.fa26se088.filmlink.service.machine.ScheduleChangeService;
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
import org.slf4j.LoggerFactory;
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
 * N-10: {@code GET /api/v1/lab/orders/{id}/progress} trên DB thật (schema test). Đơn đi qua API như
 * luồng thật; quy tắc từng trạng thái ở {@code LabOrderProgressAssemblerTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LabOrderProgressIntegrationTest {

  private static final String ORDERS_PATH = "/api/v1/orders";
  private static final String LAB_ORDERS_PATH = "/api/v1/lab/orders";
  private static final String DELIVER = "$.actions[?(@.code == 'DELIVER_SCANS')]";
  private static final List<String> NEXT_STAGES =
      List.of("DEVELOPING", "WASHING", "DRYING", "SCANNING", "QC");

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  // Cùng bộ bean override với ScanDeliveryIntegrationTest để dùng lại ApplicationContext.
  @MockitoBean private NotificationService notificationService;
  @MockitoBean private FullResolutionLinkVerifier fullResolutionLinkVerifier;
  @MockitoSpyBean private CapacitySchedulingService capacitySchedulingService;
  @MockitoSpyBean private ScheduleChangeService scheduleChangeService;

  private FilmLabFixture fixture;
  private UserAccount owner;
  private UserAccount photographer;
  private long labId;
  private long packageId;
  private long format135Id;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    format135Id = fixture.catalogId("film_formats", "135");
    labId = fixture.createLab(owner, "Lab Tiến Trình");
    fixture.insertReadyMachines(labId);
    packageId =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 80_000, "ON_SALE");
    fixture.setAcceptingOrders(labId, true);
    when(fullResolutionLinkVerifier.verify(anyString())).thenReturn(LinkVerification.ok());
  }

  @AfterEach
  void cleanUp() {
    String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + labId;
    String rollIds = "SELECT id FROM film_rolls WHERE service_order_id IN (" + orderIds + ")";
    String handoverIds =
        "SELECT id FROM film_handovers WHERE service_order_id IN (" + orderIds + ")";
    jdbcTemplate
        .queryForList(
            "SELECT blob_key FROM scan_files WHERE film_roll_id IN ("
                + rollIds
                + ") UNION ALL SELECT blob_key FROM film_roll_damage_photos WHERE film_roll_id IN ("
                + rollIds
                + ") UNION ALL SELECT blob_key FROM film_handover_photos WHERE film_handover_id IN ("
                + handoverIds
                + ")",
            String.class)
        .forEach(storageClient::delete);
    jdbcTemplate.update(
        "DELETE FROM film_roll_damage_photos WHERE film_roll_id IN (" + rollIds + ")");
    jdbcTemplate.update("DELETE FROM scan_files WHERE film_roll_id IN (" + rollIds + ")");
    jdbcTemplate.update("DELETE FROM archive_rolls WHERE film_roll_id IN (" + rollIds + ")");
    transactionTemplate.executeWithoutResult(
        tx -> {
          toggleAppendOnly("DISABLE");
          jdbcTemplate.update(
              "DELETE FROM processing_stage_records WHERE service_order_id IN (" + orderIds + ")");
          jdbcTemplate.update(
              "DELETE FROM film_handover_photos WHERE film_handover_id IN (" + handoverIds + ")");
          jdbcTemplate.update(
              "DELETE FROM film_handovers WHERE service_order_id IN (" + orderIds + ")");
          toggleAppendOnly("ENABLE");
        });
    jdbcTemplate.update(
        "DELETE FROM order_capacity_allocations WHERE service_order_id IN (" + orderIds + ")");
    jdbcTemplate.update("DELETE FROM payments WHERE service_order_id IN (" + orderIds + ")");
    jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
    jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", labId);
    fixture.cleanUp();
  }

  private void toggleAppendOnly(String action) {
    for (String table :
        List.of("processing_stage_records", "film_handover_photos", "film_handovers")) {
      jdbcTemplate.execute(
          "ALTER TABLE " + table + " " + action + " TRIGGER " + table + "_append_only");
    }
  }

  // --- Cây tiến trình ---

  @Test
  @DisplayName("N-10 UC22 UC23 UC69 UC24 đơn ONLINE đi tới IN_PROCESSING: cây đúng ở từng bước, không ghi DB")
  void treeFollowsRealFlow() throws Exception {
    long orderId = createOrder("ONLINE", 2);
    expectCurrent(orderId, "PAYMENT").andExpect(jsonPath("$.actions", empty()));

    markPaid(orderId);
    expectCurrent(orderId, "LAB_CONFIRMATION")
        .andExpect(jsonPath("$.steps[0].state").value("DONE"))
        .andExpect(jsonPath("$.steps[0].at", notNullValue()))
        .andExpect(jsonPath("$.steps[1].dueAt", notNullValue()))
        .andExpect(jsonPath("$.actions[*].code", hasSize(2)));
    labPost(orderId, "accept").andExpect(status().isOk());
    expectCurrent(orderId, "FILM_RECEIPT")
        .andExpect(jsonPath("$.rollSummary.total").value(2))
        .andExpect(jsonPath("$.rollSummary.received").value(0));
    receiveAll(orderId, 0).andExpect(status().isOk());
    expectCurrent(orderId, "MACHINE_ASSIGNMENT");
    labPost(orderId, "schedule-confirmation").andExpect(status().isOk());
    recordStage(orderId, "DEVELOPING");

    Map<String, Object> before = orderRow(orderId);
    int auditsBefore = auditCount(orderId);
    expectCurrent(orderId, "PROCESSING")
        .andExpect(jsonPath("$.orderId").value(orderId))
        .andExpect(jsonPath("$.status").value("IN_PROCESSING"))
        .andExpect(jsonPath("$.blocked", nullValue()))
        .andExpect(jsonPath("$.steps", hasSize(9)))
        .andExpect(jsonPath("$.steps[1].at", notNullValue()))
        .andExpect(jsonPath("$.steps[2].at", notNullValue()))
        .andExpect(jsonPath("$.steps[3].at", notNullValue()))
        .andExpect(jsonPath("$.steps[3].children", empty()))
        .andExpect(jsonPath("$.steps[4].dueAt", notNullValue()))
        .andExpect(jsonPath("$.steps[4].overdue").value(false))
        .andExpect(jsonPath("$.steps[4].children", hasSize(6)))
        .andExpect(jsonPath("$.steps[4].children[0].state").value("DONE"))
        .andExpect(jsonPath("$.steps[4].children[1].code").value("DEVELOPING"))
        .andExpect(jsonPath("$.steps[4].children[1].state").value("CURRENT"))
        .andExpect(jsonPath("$.steps[4].children[1].at", notNullValue()))
        .andExpect(jsonPath("$.steps[4].children[2].state").value("UPCOMING"))
        .andExpect(jsonPath("$.steps[6].state").value("SKIPPED"))
        .andExpect(jsonPath("$.rolls[0].displayName").value("Kodak Gold 200 · 35mm · C-41"))
        .andExpect(jsonPath("$.rollSummary.received").value(2))
        .andExpect(jsonPath("$.actions[0].code").value("RECORD_NEXT_STAGE"))
        .andExpect(jsonPath("$.actions[0].payloadHint.stage").value("WASHING"))
        .andExpect(jsonPath("$.generatedAt", notNullValue()));
    assertThat(orderRow(orderId)).isEqualTo(before);
    assertThat(auditCount(orderId)).isEqualTo(auditsBefore);
  }

  @Test
  @DisplayName("N-10 UC23 UC24 ghi cuộn hỏng sau khi nhận phim: FILM_RECEIPT.at vẫn là lúc nhận phim")
  void filmReceiptAtSurvivesDamagedRoll() throws Exception {
    long orderId = createOrderInProcessing("PAY_AT_LAB", 2, 0);
    Instant receivedAt =
        instant(
            "SELECT occurred_at FROM film_handovers WHERE handover_point = 'RECEIVED_AT_LAB'"
                + " AND service_order_id = ?",
            orderId);
    mockMvc
        .perform(
            multipart(
                    LAB_ORDERS_PATH + "/" + orderId + "/rolls/" + rollIds(orderId).get(1) + "/damage")
                .file(json("{\"damageNote\":\"Cuộn bị cháy sáng toàn bộ.\"}"))
                .file(photo("photos"))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());

    String body = bodyOf(progress(orderId).andExpect(jsonPath("$.rollSummary.damaged").value(1)));
    Instant at = Instant.parse(JsonPath.read(body, "$.steps[2].at"));
    Instant assignedAt = Instant.parse(JsonPath.read(body, "$.steps[3].at"));
    assertThat(at).isEqualTo(receivedAt).isBeforeOrEqualTo(assignedAt);
    // Giá đã bị chốt lại sau bước xếp máy: lấy price_locked_at thì hai bước sai thứ tự.
    assertThat(instant("SELECT price_locked_at FROM service_orders WHERE id = ?", orderId))
        .isAfter(assignedAt);
  }

  // --- Từ chối đơn ---

  @Test
  @DisplayName("N-10 UC22 AWAITING_FILM có REJECT và POST /reject thành công ở trạng thái này")
  void rejectWhileAwaitingFilm() throws Exception {
    long orderId = createOrder("PAY_AT_LAB", 1);
    labPost(orderId, "accept").andExpect(status().isOk());
    String body = bodyOf(expectCurrent(orderId, "FILM_RECEIPT"));
    assertThat(JsonPath.<List<String>>read(body, "$.actions[*].code"))
        .containsExactly("CONFIRM_RECEIPT", "REJECT");
    assertThat(JsonPath.<Boolean>read(body, "$.actions[1].enabled")).isTrue();

    mockMvc
        .perform(
            post(JsonPath.<String>read(body, "$.actions[1].path"))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Lab hỏng máy tráng, không nhận phim được.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("CANCELLED"));
    progress(orderId)
        .andExpect(jsonPath("$.steps[1].state").value("DONE"))
        .andExpect(jsonPath("$.steps[2].state").value("CANCELLED"))
        .andExpect(jsonPath("$.steps[2].note", notNullValue()))
        .andExpect(jsonPath("$.actions", empty()));
  }

  // --- DELIVER_SCANS khớp với POST /scan-delivery ---

  @Test
  @DisplayName("N-10 UC26 DELIVER_SCANS enabled khớp kết quả POST /scan-delivery: chưa QC, thiếu link, đủ")
  void deliverActionMatchesApi() throws Exception {
    long orderId = createOrderInProcessing("PAY_AT_LAB", 2, 0);
    List<Long> rolls = rollIds(orderId);

    progress(orderId)
        .andExpect(jsonPath(DELIVER + ".enabled").value(false))
        .andExpect(
            jsonPath(DELIVER + ".disabledReason").value("Chỉ giao scan được sau công đoạn QC."));
    labPost(orderId, "scan-delivery")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ORDER_STAGE_OUT_OF_ORDER"));

    recordStagesToQc(orderId);
    uploadScan(orderId, rolls.get(0));
    setLink(orderId, rolls.get(0));
    uploadScan(orderId, rolls.get(1));
    String body = bodyOf(progress(orderId));
    assertThat(JsonPath.<List<Boolean>>read(body, DELIVER + ".enabled")).containsExactly(false);
    assertThat(JsonPath.<Boolean>read(body, "$.rolls[0].readyForDelivery")).isTrue();
    assertThat(JsonPath.<Boolean>read(body, "$.rolls[1].readyForDelivery")).isFalse();
    // Link đã gửi nhưng chưa giao: archive_rolls.delivered_at có giá trị, response vẫn null.
    assertThat(JsonPath.<Object>read(body, "$.rolls[0].deliveredAt")).isNull();
    String apiError =
        bodyOf(
            labPost(orderId, "scan-delivery")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errorCode").value("ARCHIVE_DELIVERY_INCOMPLETE")));
    assertThat(JsonPath.<List<String>>read(body, DELIVER + ".disabledReason"))
        .containsExactly(JsonPath.<String>read(apiError, "$.detail"))
        .first()
        .asString()
        .contains("cuộn #2 thiếu link file gốc");

    setLink(orderId, rolls.get(1));
    progress(orderId)
        .andExpect(jsonPath(DELIVER + ".enabled").value(true))
        .andExpect(jsonPath("$.rollSummary.readyForDelivery").value(2));
    labPost(orderId, "scan-delivery").andExpect(status().isOk());

    String delivered =
        bodyOf(
            expectCurrent(orderId, "FILM_RETURN")
                .andExpect(jsonPath("$.status").value("READY_FOR_HANDOVER"))
                .andExpect(jsonPath("$.steps[4].state").value("DONE"))
                .andExpect(jsonPath("$.steps[5].state").value("DONE"))
                .andExpect(jsonPath("$.actions", hasSize(1)))
                .andExpect(jsonPath("$.actions[0].code").value("RETURN_FILM")));
    Instant deliveredAt = firstDeliveredAt(orderId);
    assertThat(Instant.parse(JsonPath.read(delivered, "$.steps[5].at"))).isEqualTo(deliveredAt);
    assertThat(Instant.parse(JsonPath.read(delivered, "$.rolls[0].deliveredAt")))
        .isEqualTo(deliveredAt);
  }

  // --- Đơn huỷ ---

  @Test
  @DisplayName("N-10 UC60 UC27 khách huỷ khi đang xử lý: RETURN_FILM gọi được, trả xong hết hành động")
  void cancelledOrderNeedsFilmReturn() throws Exception {
    long orderId = createOrderInProcessing("ONLINE", 1, 0);
    cancel(orderId);

    expectCurrent(orderId, "FILM_RETURN")
        .andExpect(jsonPath("$.status").value("CANCELLED"))
        .andExpect(jsonPath("$.steps[4].state").value("CANCELLED"))
        .andExpect(jsonPath("$.steps[4].note", notNullValue()))
        .andExpect(jsonPath("$.steps[8].state").value("CANCELLED"))
        .andExpect(jsonPath("$.actions", hasSize(1)))
        .andExpect(jsonPath("$.actions[0].code").value("RETURN_FILM"));

    mockMvc
        .perform(
            multipart(LAB_ORDERS_PATH + "/" + orderId + "/film-return")
                .file(json("{\"keepNegativesAtLab\":false}"))
                .file(photo("photos"))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    progress(orderId)
        .andExpect(jsonPath("$.currentStep", nullValue()))
        .andExpect(jsonPath("$.actions", empty()));
  }

  @Test
  @DisplayName("N-10 UC60 UC26 huỷ khi AWAITING_TOP_UP: SCAN_DELIVERY vẫn DONE, dở ở TOP_UP")
  void cancelledWhileAwaitingTopUp() throws Exception {
    long orderId = createOrderInProcessing("ONLINE", 1, 1);
    recordStagesToQc(orderId);
    for (Long rollId : rollIds(orderId)) {
      uploadScan(orderId, rollId);
      setLink(orderId, rollId);
    }
    progress(orderId).andExpect(jsonPath("$.steps[6].state").value("UPCOMING"));
    labPost(orderId, "scan-delivery").andExpect(status().isOk());
    expectCurrent(orderId, "TOP_UP")
        .andExpect(jsonPath("$.status").value("AWAITING_TOP_UP"))
        .andExpect(jsonPath("$.actions", empty()));

    cancel(orderId);

    progress(orderId)
        .andExpect(jsonPath("$.steps[4].state").value("DONE"))
        .andExpect(jsonPath("$.steps[5].state").value("DONE"))
        .andExpect(jsonPath("$.steps[5].at", notNullValue()))
        .andExpect(jsonPath("$.steps[6].state").value("CANCELLED"))
        .andExpect(jsonPath("$.steps[6].note", notNullValue()));
  }

  @Test
  @DisplayName("N-10 UC60 UC26 huỷ ở QC khi mới gửi link, chưa giao scan: dở ở PROCESSING")
  void cancelledAtQcBeforeDelivery() throws Exception {
    long orderId = createOrderInProcessing("ONLINE", 1, 0);
    recordStagesToQc(orderId);
    long rollId = rollIds(orderId).getFirst();
    uploadScan(orderId, rollId);
    setLink(orderId, rollId);
    cancel(orderId);

    progress(orderId)
        .andExpect(jsonPath("$.steps[4].state").value("CANCELLED"))
        .andExpect(jsonPath("$.steps[5].state").value("CANCELLED"))
        .andExpect(jsonPath("$.rolls[0].deliveredAt", nullValue()));
  }

  // --- Quyền ---

  @Test
  @DisplayName("N-10 UC22 chủ lab khác → 404, Photographer → 403, chưa đăng nhập → 401")
  void access() throws Exception {
    long orderId = createOrder("PAY_AT_LAB", 1);
    UserAccount otherOwner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    fixture.createLab(otherOwner, "Lab Khác");

    getProgress(orderId, otherOwner)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
    getProgress(orderId, photographer).andExpect(status().isForbidden());
    mockMvc
        .perform(get(LAB_ORDERS_PATH + "/" + orderId + "/progress"))
        .andExpect(status().isUnauthorized());
  }

  // --- Admin (N-11) ---

  @Test
  @DisplayName("N-11 UC56 UC24 chi tiết Admin giống lab; REVERT_STAGE đúng điều kiện và gọi được theo path")
  void adminDetailAndRevert() throws Exception {
    UserAccount admin = fixture.createAccount(UserAccountRole.ADMIN);
    long orderId = createOrder("PAY_AT_LAB", 1);
    adminDetail(admin, orderId).andExpect(jsonPath("$.progress.actions", empty()));
    labPost(orderId, "accept").andExpect(status().isOk());
    receiveAll(orderId, 0).andExpect(status().isOk());
    labPost(orderId, "schedule-confirmation").andExpect(status().isOk());

    // Còn ở RECEIVED: không có nút, API cũng từ chối.
    adminDetail(admin, orderId)
        .andExpect(jsonPath("$.progress.status").value("IN_PROCESSING"))
        .andExpect(jsonPath("$.progress.actions", empty()));
    String revertPath = "/api/v1/admin/orders/" + orderId + "/stages/revert";
    revert(admin, revertPath, "RECEIVED").andExpect(status().isUnprocessableContent());

    recordStage(orderId, "DEVELOPING");
    int auditsBefore = auditCount(orderId);
    String body =
        bodyOf(
            adminDetail(admin, orderId)
                .andExpect(jsonPath("$.order.rolls[0].film.displayName").value("Kodak Gold 200"))
                .andExpect(jsonPath("$.order.stages", hasSize(2)))
                .andExpect(jsonPath("$.order.handovers", hasSize(1)))
                .andExpect(jsonPath("$.lab.id").value(labId))
                .andExpect(jsonPath("$.lab.name").value("Lab Tiến Trình"))
                .andExpect(jsonPath("$.lab.ownerAccountId").value(owner.getId()))
                .andExpect(jsonPath("$.lab.ownerEmail").value(owner.getEmail()))
                .andExpect(jsonPath("$.progress.steps", hasSize(9)))
                .andExpect(jsonPath("$.progress.steps[0].label").value("Khách thanh toán"))
                .andExpect(jsonPath("$.progress.steps[4].children", hasSize(6)))
                .andExpect(jsonPath("$.progress.actions", hasSize(1)))
                .andExpect(jsonPath("$.progress.actions[0].code").value("REVERT_STAGE"))
                .andExpect(jsonPath("$.progress.actions[0].enabled").value(true)));
    assertThat(auditCount(orderId)).isEqualTo(auditsBefore);
    String labBody =
        bodyOf(
            mockMvc
                .perform(
                    get(LAB_ORDERS_PATH + "/" + orderId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
                .andExpect(status().isOk()));
    // Link ảnh bàn giao được ký lại mỗi request nên bỏ ra khi so sánh.
    assertThat(withoutSignedUrls(JsonPath.read(body, "$.order")))
        .isEqualTo(withoutSignedUrls(JsonPath.read(labBody, "$")));

    revert(admin, JsonPath.read(body, "$.progress.actions[0].path"), "RECEIVED")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.currentStage").value("RECEIVED"));
    adminDetail(admin, orderId).andExpect(jsonPath("$.progress.actions", empty()));

    mockMvc
        .perform(
            get("/api/v1/admin/orders/999999999").header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
  }

  // --- Photographer ---

  @Test
  @DisplayName("N-10 UC25 BR-18 Photographer: nhãn khách, actions rỗng, AWAITING_TOP_UP không lộ link file gốc")
  void photographerProgress() throws Exception {
    long orderId = createOrderInProcessing("ONLINE", 1, 1);
    recordStagesToQc(orderId);
    for (Long rollId : rollIds(orderId)) {
      uploadScan(orderId, rollId);
      setLink(orderId, rollId);
    }
    labPost(orderId, "scan-delivery").andExpect(status().isOk());

    String body =
        bodyOf(
            photographerProgress(orderId, photographer)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AWAITING_TOP_UP"))
                .andExpect(jsonPath("$.currentStep").value("TOP_UP"))
                .andExpect(jsonPath("$.steps[4].children", hasSize(6)))
                .andExpect(jsonPath("$.steps[6].note").value("Đang chờ bạn trả thêm"))
                .andExpect(jsonPath("$.actions", empty()))
                .andExpect(jsonPath("$.rolls", hasSize(2))));
    assertThat(JsonPath.<List<String>>read(body, "$.steps[*].label"))
        .containsExactly(
            "Thanh toán",
            "Lab xác nhận",
            "Gửi phim tới lab",
            "Lab xếp lịch",
            "Đang xử lý",
            "Nhận scan",
            "Thanh toán thêm",
            "Nhận lại phim",
            "Hoàn tất");
    assertThat(JsonPath.<Map<String, Object>>read(body, "$.rolls[0]"))
        .containsExactlyInAnyOrderEntriesOf(
            Map.of(
                "displayName", "Kodak Gold 200 · 35mm · C-41",
                "status", "RECEIVED",
                "previewCount", 1));
    assertThat(body).doesNotContain("drive.example.com").doesNotContainIgnoringCase("resolution");
    // Mã bước và trạng thái giống hệt cây của lab.
    String labBody = bodyOf(progress(orderId));
    assertThat(JsonPath.<List<String>>read(body, "$.steps[*]['code','state']").toString())
        .isEqualTo(JsonPath.<List<String>>read(labBody, "$.steps[*]['code','state']").toString());

    photographerProgress(orderId, fixture.createAccount(UserAccountRole.PHOTOGRAPHER))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
    photographerProgress(orderId, owner).andExpect(status().isForbidden());
    mockMvc
        .perform(get(ORDERS_PATH + "/" + orderId + "/progress"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  @DisplayName("N-11 N-10 UC56 UC25 đơn 20 cuộn: số câu truy vấn bằng đơn 1 cuộn (Admin, Photographer)")
  void adminAndPhotographerQueriesDoNotGrowWithRolls() throws Exception {
    UserAccount admin = fixture.createAccount(UserAccountRole.ADMIN);
    long small = createOrderInProcessing("PAY_AT_LAB", 1, 0);
    long large = createOrderInProcessing("PAY_AT_LAB", 20, 0);

    long adminCount = SqlStatementCounter.count(() -> adminDetail(admin, small));
    assertThat(SqlStatementCounter.count(() -> adminDetail(admin, large))).isEqualTo(adminCount);
    long photographerCount =
        SqlStatementCounter.count(() -> photographerProgress(small, photographer));
    assertThat(SqlStatementCounter.count(() -> photographerProgress(large, photographer)))
        .isEqualTo(photographerCount);
    LoggerFactory.getLogger(getClass())
        .info("N-11 query count: admin {}, photographer {}", adminCount, photographerCount);
  }

  private ResultActions adminDetail(UserAccount admin, long orderId) throws Exception {
    return mockMvc
        .perform(
            get("/api/v1/admin/orders/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(admin)))
        .andExpect(status().isOk());
  }

  private ResultActions photographerProgress(long orderId, UserAccount account) throws Exception {
    return mockMvc.perform(
        get(ORDERS_PATH + "/" + orderId + "/progress")
            .header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  private ResultActions revert(UserAccount admin, String path, String stage) throws Exception {
    return mockMvc.perform(
        post(path)
            .header(HttpHeaders.AUTHORIZATION, bearer(admin))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"stage\":\"" + stage + "\",\"note\":\"Lab bấm nhầm công đoạn.\"}"));
  }

  private static String withoutSignedUrls(Object json) {
    return json.toString().replaceAll("http[^,}\\]]*", "<url>");
  }

  // --- Số câu truy vấn ---

  /** 20 cuộn dùng 20 dòng phim khác nhau để lộ N+1 nếu có. */
  @Test
  @DisplayName("N-10 UC22 đơn 20 cuộn: số câu truy vấn bằng đơn 1 cuộn, trước và sau khi giao scan")
  void queriesDoNotGrowWithRolls() throws Exception {
    long small = createOrderInProcessing("PAY_AT_LAB", 1, 0);
    long large = createOrderInProcessing("PAY_AT_LAB", 20, 0);
    assertThat(rollIds(large)).hasSize(20);
    for (long orderId : List.of(small, large)) {
      recordStagesToQc(orderId);
      for (Long rollId : rollIds(orderId)) {
        uploadScan(orderId, rollId);
        setLink(orderId, rollId);
      }
    }

    long inProcessing = countQueries(small);
    assertThat(countQueries(large)).isEqualTo(inProcessing);

    labPost(small, "scan-delivery").andExpect(status().isOk());
    labPost(large, "scan-delivery").andExpect(status().isOk());
    long afterDelivery = countQueries(small);
    assertThat(countQueries(large)).isEqualTo(afterDelivery);
    LoggerFactory.getLogger(getClass())
        .info("N-10 query count: in processing {}, delivered {}", inProcessing, afterDelivery);
  }

  /** Đếm câu SQL Hibernate ghi ở logger {@code org.hibernate.SQL} trong một request. */
  private long countQueries(long orderId) throws Exception {
    Logger sqlLogger = (Logger) LoggerFactory.getLogger("org.hibernate.SQL");
    Level level = sqlLogger.getLevel();
    boolean additive = sqlLogger.isAdditive();
    ListAppender<ILoggingEvent> statements = new ListAppender<>();
    statements.start();
    sqlLogger.setLevel(Level.DEBUG);
    sqlLogger.setAdditive(false);
    sqlLogger.addAppender(statements);
    try {
      progress(orderId);
    } finally {
      sqlLogger.detachAppender(statements);
      sqlLogger.setAdditive(additive);
      sqlLogger.setLevel(level);
    }
    assertThat(statements.list).isNotEmpty();
    return statements.list.size();
  }

  // --- helpers: API ---

  private ResultActions getProgress(long orderId, UserAccount account) throws Exception {
    return mockMvc.perform(
        get(LAB_ORDERS_PATH + "/" + orderId + "/progress")
            .header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  private ResultActions progress(long orderId) throws Exception {
    return getProgress(orderId, owner).andExpect(status().isOk());
  }

  private ResultActions expectCurrent(long orderId, String step) throws Exception {
    return progress(orderId)
        .andExpect(jsonPath("$.currentStep").value(step))
        .andExpect(jsonPath("$.steps[?(@.state == 'CURRENT')].code").value(step));
  }

  private ResultActions labPost(long orderId, String action) throws Exception {
    return mockMvc.perform(
        post(LAB_ORDERS_PATH + "/" + orderId + "/" + action)
            .header(HttpHeaders.AUTHORIZATION, bearer(owner)));
  }

  private void recordStage(long orderId, String stage) throws Exception {
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/stages")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"stage\":\"" + stage + "\"}"))
        .andExpect(status().isOk());
  }

  private void recordStagesToQc(long orderId) throws Exception {
    for (String stage : NEXT_STAGES) {
      recordStage(orderId, stage);
    }
  }

  private void uploadScan(long orderId, long rollId) throws Exception {
    mockMvc
        .perform(
            multipart(LAB_ORDERS_PATH + "/" + orderId + "/rolls/" + rollId + "/scans")
                .file(photo("files"))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
  }

  private void setLink(long orderId, long rollId) throws Exception {
    mockMvc
        .perform(
            put(LAB_ORDERS_PATH + "/" + orderId + "/rolls/" + rollId + "/full-resolution-link")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"url\":\"https://drive.example.com/roll-" + rollId + "\"}"))
        .andExpect(status().isOk());
  }

  private void cancel(long orderId) throws Exception {
    mockMvc
        .perform(
            post(ORDERS_PATH + "/" + orderId + "/cancel")
                .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Tôi đổi ý, không cần tráng cuộn này nữa.\"}"))
        .andExpect(status().isOk());
  }

  // --- helpers: dựng đơn ---

  /** Đơn đã nhận phim và xác nhận ngày hẹn; {@code addedRolls} cuộn nhận thêm (đơn ONLINE có nợ). */
  private long createOrderInProcessing(String paymentMethod, int rollCount, int addedRolls)
      throws Exception {
    long orderId = createOrder(paymentMethod, rollCount);
    if ("ONLINE".equals(paymentMethod)) {
      markPaid(orderId);
    }
    labPost(orderId, "accept").andExpect(status().isOk());
    receiveAll(orderId, addedRolls).andExpect(status().isOk());
    labPost(orderId, "schedule-confirmation").andExpect(status().isOk());
    return orderId;
  }

  /** Một cuộn: Kodak Gold 200. Nhiều cuộn: mỗi cuộn một dòng phim màu khác nhau, Gold 200 trước. */
  private long createOrder(String paymentMethod, int rollCount) throws Exception {
    List<Long> stockIds =
        jdbcTemplate.queryForList(
            "SELECT s.id FROM film_stocks s"
                + " JOIN film_processes p ON p.id = s.default_film_process_id"
                + " WHERE s.status = 'ACTIVE' AND p.code IN ('C41', 'E6')"
                + " ORDER BY (s.stock_name = 'Gold 200') DESC, s.id LIMIT ?",
            Long.class,
            rollCount);
    List<String> rolls = new ArrayList<>();
    for (Long stockId : stockIds) {
      rolls.add(
          """
          {"filmStockId":%d,"filmFormatId":%d,"exposureCount":36,"servicePackageId":%d,
           "pushPullStops":0,"crossProcessConfirmed":true}
          """
              .formatted(stockId, format135Id, packageId));
    }
    String body =
        """
        {"idempotencyKey":"%s","filmLabId":%d,"serviceTier":"STANDARD",
         "filmHandoverMethod":"SELF_DROP_OFF","paymentMethod":"%s","rolls":[%s]}
        """
            .formatted(UUID.randomUUID(), labId, paymentMethod, String.join(",", rolls));
    String response =
        bodyOf(
            mockMvc
                .perform(
                    post(ORDERS_PATH)
                        .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated()));
    return ((Number) JsonPath.read(response, "$.id")).longValue();
  }

  private ResultActions receiveAll(long orderId, int addedRolls) throws Exception {
    List<Long> rollIds = rollIds(orderId);
    List<String> received =
        rollIds.stream().map(id -> "{\"filmRollId\":" + id + ",\"received\":true}").toList();
    List<String> added = new ArrayList<>();
    for (int i = 0; i < addedRolls; i++) {
      added.add("{\"sameAsRollId\":" + rollIds.getFirst() + "}");
    }
    return mockMvc.perform(
        multipart(LAB_ORDERS_PATH + "/" + orderId + "/receipt")
            .file(
                json(
                    "{\"rolls\":["
                        + String.join(",", received)
                        + "],\"addedRolls\":["
                        + String.join(",", added)
                        + "]}"))
            .file(photo("photos"))
            .header(HttpHeaders.AUTHORIZATION, bearer(owner)));
  }

  /** Như IPN thành công: payment PENDING → SUCCEEDED và phát event trong cùng transaction. */
  private void markPaid(long orderId) {
    transactionTemplate.executeWithoutResult(
        tx -> {
          Map<String, Object> payment =
              jdbcTemplate.queryForMap(
                  "UPDATE payments SET status = 'SUCCEEDED', succeeded_at = now(),"
                      + " gateway_transaction_no = 'N10TEST'"
                      + " WHERE service_order_id = ? AND purpose = 'ORDER_PAYMENT'"
                      + " AND status = 'PENDING' RETURNING id, amount_vnd",
                  orderId);
          eventPublisher.publishEvent(
              new PaymentSucceededEvent(
                  ((Number) payment.get("id")).longValue(),
                  PaymentPurpose.ORDER_PAYMENT,
                  orderId,
                  null,
                  ((Number) payment.get("amount_vnd")).longValue(),
                  Instant.now()));
        });
  }

  // --- helpers: dữ liệu ---

  private List<Long> rollIds(long orderId) {
    return jdbcTemplate.queryForList(
        "SELECT id FROM film_rolls WHERE service_order_id = ? ORDER BY roll_sequence",
        Long.class,
        orderId);
  }

  private Map<String, Object> orderRow(long orderId) {
    return jdbcTemplate.queryForMap(
        "SELECT status, version, updated_at FROM service_orders WHERE id = ?", orderId);
  }

  private int auditCount(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE target_type = 'SERVICE_ORDER' AND target_id = ?",
        Integer.class,
        orderId);
  }

  private Instant firstDeliveredAt(long orderId) {
    return jdbcTemplate
        .queryForObject(
            "SELECT min(a.delivered_at) FROM archive_rolls a"
                + " JOIN film_rolls r ON r.id = a.film_roll_id WHERE r.service_order_id = ?",
            Timestamp.class,
            orderId)
        .toInstant();
  }

  private Instant instant(String sql, long orderId) {
    return jdbcTemplate.queryForObject(sql, Timestamp.class, orderId).toInstant();
  }

  private static String bodyOf(ResultActions result) throws Exception {
    return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
  }

  private static MockMultipartFile json(String content) {
    return new MockMultipartFile(
        "data", "", MediaType.APPLICATION_JSON_VALUE, content.getBytes(StandardCharsets.UTF_8));
  }

  private static MockMultipartFile photo(String part) throws IOException {
    BufferedImage image = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
    image.setRGB(0, 0, 0x336699);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "jpg", out);
    return new MockMultipartFile(part, "a.jpg", "image/jpeg", out.toByteArray());
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
