package com.fa26se088.filmlink.controller.machine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.controller.order.SqlStatementCounter;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * H01, UC73 trên DB thật (schema test): lịch công suất và hàng đợi của lab.
 *
 * <p>Lab mở cửa 08:00–16:00 Thứ Hai đến Thứ Bảy, Express 25%. Máy:
 *
 * <ul>
 *   <li>P1 tráng C-41 khổ 135, 2 cuộn/giờ → 16 cuộn/ngày;
 *   <li>P2 tráng B&amp;W khổ 135 và 120, 1 cuộn/giờ → 8 cuộn/ngày;
 *   <li>S1 scan khổ 135 và 120, 90 khung/giờ → 20 cuộn/ngày.
 * </ul>
 *
 * Công suất ngày = min(16 + 8, 20) = 20 cuộn.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LabScheduleIntegrationTest {

  private static final String PATH = "/api/v1/film-labs/me/schedule";
  private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");

  /** Thứ Hai cách hôm nay ít nhất một tuần, để ngày hẹn trả trong test chưa sát hạn. */
  private static final LocalDate MONDAY =
      LocalDate.now(VIETNAM).plusWeeks(1).with(TemporalAdjusters.next(DayOfWeek.MONDAY));

  private static final LocalDate TUESDAY = MONDAY.plusDays(1);
  private static final LocalDate WEDNESDAY = MONDAY.plusDays(2);

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  private FilmLabFixture fixture;
  private UserAccount owner;
  private UserAccount photographer;
  private long labId;
  private long p1Id;
  private long c41;
  private long bw;
  private long f135;
  private long f120;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate,
            userAccountRepository,
            eventPublisher,
            transactionTemplate,
            storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    labId = fixture.createLab(owner, "Lab Lịch Công Suất");
    c41 = fixture.catalogId("film_processes", "C41");
    bw = fixture.catalogId("film_processes", "BW");
    f135 = fixture.catalogId("film_formats", "135");
    f120 = fixture.catalogId("film_formats", "120");
    jdbcTemplate.update("UPDATE film_labs SET express_daily_cap_percent = 25 WHERE id = ?", labId);
    jdbcTemplate.update(
        "INSERT INTO film_lab_opening_hours (film_lab_id, day_of_week, is_closed, opens_at,"
            + " closes_at) SELECT ?, d, d = 7, CASE WHEN d < 7 THEN time '08:00' END,"
            + " CASE WHEN d < 7 THEN time '16:00' END FROM generate_series(1, 7) d",
        labId);
    p1Id = insertMachine(labId, "PROCESSOR", 2, List.of(c41), List.of(f135));
    insertMachine(labId, "PROCESSOR", 1, List.of(bw), List.of(f135, f120));
    insertMachine(labId, "SCANNER", 90, List.of(), List.of(f135, f120));
  }

  @AfterEach
  void cleanUp() {
    String photographerOrders =
        "SELECT id FROM service_orders WHERE photographer_account_id = " + photographer.getId();
    jdbcTemplate.update(
        "DELETE FROM order_capacity_allocations WHERE service_order_id IN ("
            + photographerOrders
            + ")");
    jdbcTemplate.update(
        "DELETE FROM service_orders WHERE photographer_account_id = ?", photographer.getId());
    jdbcTemplate.update(
        "DELETE FROM machine_incidents WHERE reported_by_account_id = ?", owner.getId());
    fixture.cleanUp();
  }

  // --- GET /schedule ---

  @Test
  @DisplayName("UC73, BR-59: lịch 14 ngày đúng công suất, có ngày nghỉ và ngày giảm do sự cố máy")
  void schedule_fourteenDays_holidayAndIncident() throws Exception {
    insertIncident(p1Id, at(WEDNESDAY, 8), at(WEDNESDAY, 12));

    schedule("from=" + MONDAY)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.from").value(MONDAY.toString()))
        .andExpect(jsonPath("$.days").value(14))
        .andExpect(jsonPath("$.expressDailyCapPercent").value(25))
        .andExpect(jsonPath("$.items", hasSize(14)))
        // Thứ Tư: P1 mất 4 giờ → min(8 + 8, 20) = 16.
        .andExpect(
            jsonPath("$.items[*].capacityRolls")
                .value(contains(20, 20, 16, 20, 20, 20, 0, 20, 20, 20, 20, 20, 20, 0)))
        .andExpect(
            jsonPath("$.items[?(@.workingDay == false)].date")
                .value(contains(MONDAY.plusDays(6).toString(), MONDAY.plusDays(13).toString())))
        .andExpect(
            jsonPath("$.items[?(@.reducedByIncident == true)].date")
                .value(contains(WEDNESDAY.toString())))
        .andExpect(jsonPath("$.items[2].expressCapacityRolls").value(4))
        .andExpect(jsonPath("$.items[2].byProcessFormat[*].capacityRolls").value(contains(8, 8, 8)))
        .andExpect(jsonPath("$.items[6].expressCapacityRolls").value(0));
  }

  @Test
  @DisplayName("UC73: không truyền from, days → 14 ngày kể từ hôm nay theo giờ Việt Nam")
  void schedule_defaults() throws Exception {
    LocalDate before = LocalDate.now(VIETNAM);
    String body =
        schedule("")
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    LocalDate from = LocalDate.parse(JsonPath.read(body, "$.from"));
    assertThat(from).isBetween(before, LocalDate.now(VIETNAM));
    assertThat((List<?>) JsonPath.read(body, "$.items")).hasSize(14);
  }

  @Test
  @DisplayName("UC73: lọc theo quy trình và khổ phim → công suất và số cuộn chỉ của phần đó")
  void schedule_filterByProcessAndFormat() throws Exception {
    long orderId = insertOrder("STANDARD", at(MONDAY.plusDays(8), 12));
    allocate(orderId, labId, TUESDAY, c41, f135, "STANDARD", 6);
    allocate(orderId, labId, TUESDAY, bw, f120, "STANDARD", 2);

    schedule("from=" + TUESDAY + "&days=1")
        .andExpect(jsonPath("$.items[0].capacityRolls").value(20))
        .andExpect(jsonPath("$.items[0].allocatedRolls").value(8))
        .andExpect(jsonPath("$.items[0].byProcessFormat", hasSize(3)))
        .andExpect(jsonPath(pair(c41, f135) + ".capacityRolls").value(contains(16)))
        .andExpect(jsonPath(pair(c41, f135) + ".allocatedRolls").value(contains(6)))
        .andExpect(
            jsonPath(pair(c41, f135) + ".filmProcessName")
                .value(contains(name("film_processes", c41))))
        .andExpect(
            jsonPath(pair(c41, f135) + ".filmFormatName")
                .value(contains(name("film_formats", f135))))
        .andExpect(jsonPath(pair(bw, f120) + ".capacityRolls").value(contains(8)))
        .andExpect(jsonPath(pair(bw, f120) + ".allocatedRolls").value(contains(2)));
    schedule("from=" + TUESDAY + "&days=1&filmProcessId=" + bw)
        .andExpect(jsonPath("$.items[0].capacityRolls").value(8))
        .andExpect(jsonPath("$.items[0].allocatedRolls").value(2))
        .andExpect(jsonPath("$.items[0].byProcessFormat", hasSize(2)));
    schedule("from=" + TUESDAY + "&days=1&filmProcessId=" + c41 + "&filmFormatId=" + f135)
        .andExpect(jsonPath("$.items[0].capacityRolls").value(16))
        .andExpect(jsonPath("$.items[0].allocatedRolls").value(6))
        .andExpect(jsonPath("$.items[0].byProcessFormat", hasSize(1)));
    schedule("from=" + TUESDAY + "&days=1&filmFormatId=" + f120)
        .andExpect(jsonPath("$.items[0].capacityRolls").value(8))
        .andExpect(jsonPath("$.items[0].allocatedRolls").value(2));
  }

  @Test
  @DisplayName("UC73, BR-59: lọc machineType → công suất và sự cố của riêng loại máy đó")
  void schedule_filterByMachineType() throws Exception {
    insertIncident(p1Id, at(TUESDAY, 8), at(TUESDAY, 16));

    schedule("from=" + MONDAY + "&days=2&machineType=PROCESSOR")
        .andExpect(jsonPath("$.items[*].capacityRolls").value(contains(24, 8)))
        .andExpect(jsonPath("$.items[*].reducedByIncident").value(contains(false, true)));
    schedule("from=" + MONDAY + "&days=2&machineType=SCANNER")
        .andExpect(jsonPath("$.items[*].capacityRolls").value(contains(20, 20)))
        .andExpect(jsonPath("$.items[*].reducedByIncident").value(contains(false, false)));
  }

  @Test
  @DisplayName("UC73, BR-61: phần Express và Standard của từng ngày")
  void schedule_expressAndStandardParts() throws Exception {
    long express = insertOrder("EXPRESS", at(MONDAY.plusDays(8), 12));
    allocate(express, labId, MONDAY, c41, f135, "EXPRESS", 3);
    long standard = insertOrder("STANDARD", at(MONDAY.plusDays(8), 12));
    allocate(standard, labId, MONDAY, c41, f135, "STANDARD", 7);
    allocate(standard, labId, TUESDAY, c41, f135, "STANDARD", 2);

    schedule("from=" + MONDAY + "&days=2")
        .andExpect(jsonPath("$.items[*].expressCapacityRolls").value(contains(5, 5)))
        .andExpect(jsonPath("$.items[*].expressAllocatedRolls").value(contains(3, 0)))
        .andExpect(jsonPath("$.items[*].standardAllocatedRolls").value(contains(7, 2)))
        .andExpect(jsonPath("$.items[*].allocatedRolls").value(contains(10, 2)));
  }

  // --- atRisk ---

  @Test
  @DisplayName("UC73, UH-14: atRisk = nguy cơ trễ như job nhắc hạn, hoặc đang xử lý và máy gặp sự cố")
  void atRisk_deadlineOrIncident() throws Exception {
    // Còn phân bổ sau ngày hẹn trả.
    long late = insertOrder("STANDARD", at(MONDAY, 12));
    allocate(late, labId, MONDAY, bw, f135, "STANDARD", 1);
    allocate(late, labId, TUESDAY, bw, f135, "STANDARD", 1);
    // Đúng hạn, nhưng Thứ Ba máy P1 (C-41) gặp sự cố.
    long affected = insertOrder("STANDARD", at(MONDAY.plusDays(8), 12));
    allocate(affected, labId, MONDAY, c41, f135, "STANDARD", 1);
    allocate(affected, labId, TUESDAY, c41, f135, "STANDARD", 1);
    // Đúng hạn, dùng máy P2 không gặp sự cố.
    long fine = insertOrder("STANDARD", at(MONDAY.plusDays(8), 12));
    allocate(fine, labId, TUESDAY, bw, f120, "STANDARD", 1);
    // Đơn đã scan xong thì sự cố không còn ảnh hưởng.
    long scanned = insertOrder("STANDARD", at(MONDAY.plusDays(8), 12));
    allocate(scanned, labId, TUESDAY, c41, f135, "STANDARD", 1);
    jdbcTemplate.update(
        "UPDATE service_orders SET status = 'READY_FOR_HANDOVER' WHERE id = ?", scanned);
    insertIncident(p1Id, at(TUESDAY, 8), at(TUESDAY, 12));

    schedule("from=" + MONDAY + "&days=2")
        .andExpect(jsonPath("$.items[*].atRiskOrderCount").value(contains(1, 2)));
    scheduledOrders(MONDAY, "")
        .andExpect(jsonPath("$[?(@.atRisk == true)].orderId").value(contains((int) late)))
        .andExpect(jsonPath("$[?(@.atRisk == false)].orderId").value(contains((int) affected)));
    scheduledOrders(TUESDAY, "")
        .andExpect(
            jsonPath("$[?(@.atRisk == false)].orderId").value(contains((int) fine, (int) scanned)));
    // Xem riêng máy scan: đơn vẫn bị ảnh hưởng vì máy tráng của nó gặp sự cố.
    scheduledOrders(TUESDAY, "machineType=SCANNER")
        .andExpect(
            jsonPath("$[?(@.atRisk == true)].orderId").value(contains((int) late, (int) affected)));
  }

  // --- GET /schedule/{date} ---

  @Test
  @DisplayName("UC73, BR-61: đơn trong ngày, Express trước rồi theo ngày nhận phim; ngày trống trả []")
  void scheduledOrders_queueOrderAndFields() throws Exception {
    Instant promised = at(MONDAY.plusDays(8), 12);
    long second = insertOrder("STANDARD", promised);
    long first = insertOrder("STANDARD", promised);
    long express = insertOrder("EXPRESS", promised);
    allocate(second, labId, MONDAY, c41, f135, "STANDARD", 2, 1);
    allocate(first, labId, MONDAY, bw, f120, "STANDARD", 4, 5);
    allocate(express, labId, MONDAY, c41, f135, "EXPRESS", 3, 0);

    scheduledOrders(MONDAY, "")
        .andExpect(status().isOk())
        .andExpect(
            jsonPath("$[*].orderId").value(contains((int) express, (int) first, (int) second)))
        .andExpect(jsonPath("$[1].orderCode").value(orderCode(first)))
        .andExpect(jsonPath("$[1].serviceTier").value("STANDARD"))
        .andExpect(jsonPath("$[1].rollCount").value(4))
        .andExpect(jsonPath("$[1].filmProcessName").value(name("film_processes", bw)))
        .andExpect(jsonPath("$[1].filmFormatName").value(name("film_formats", f120)))
        .andExpect(jsonPath("$[1].promisedReturnAt").value(promised.toString()))
        .andExpect(jsonPath("$[1].atRisk").value(false));
    scheduledOrders(MONDAY, "filmProcessId=" + c41)
        .andExpect(jsonPath("$[*].orderId").value(contains((int) express, (int) second)));
    scheduledOrders(TUESDAY, "").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
  }

  // --- quyền ---

  @Test
  @DisplayName("UC73, CR-14: chủ lab khác không thấy đơn của lab này; chủ lab chưa có lab → 404")
  void otherOwners() throws Exception {
    long orderId = insertOrder("STANDARD", at(MONDAY.plusDays(8), 12));
    allocate(orderId, labId, MONDAY, c41, f135, "STANDARD", 5);
    UserAccount otherOwner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    long otherLabId = fixture.createLab(otherOwner, "Lab Khác");
    insertMachine(otherLabId, "PROCESSOR", 1, List.of(c41), List.of(f135));
    insertMachine(otherLabId, "SCANNER", 90, List.of(), List.of(f135));
    UserAccount ownerWithoutLab = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);

    call(PATH + "?days=1&from=" + MONDAY, otherOwner)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.items[0].capacityRolls").value(8))
        .andExpect(jsonPath("$.items[0].allocatedRolls").value(0));
    call(PATH + "/" + MONDAY, otherOwner).andExpect(jsonPath("$", hasSize(0)));
    for (String path : List.of(PATH, PATH + "/" + MONDAY)) {
      call(path, ownerWithoutLab)
          .andExpect(status().isNotFound())
          .andExpect(jsonPath("$.errorCode").value("LAB_NOT_FOUND"));
      call(path, photographer).andExpect(status().isForbidden());
      mockMvc.perform(get(path)).andExpect(status().isUnauthorized());
    }
  }

  // --- lỗi ---

  @Test
  @DisplayName("UC73, MSG32: lab không có máy ACTIVE → 422 LAB_MACHINES_NOT_READY")
  void noActiveMachine_returns422() throws Exception {
    jdbcTemplate.update(
        "UPDATE machines SET status = 'MAINTENANCE' WHERE film_lab_id = ?", labId);

    for (String path : List.of(PATH, PATH + "/" + MONDAY)) {
      call(path, owner)
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.errorCode").value("LAB_MACHINES_NOT_READY"))
          .andExpect(jsonPath("$.messageCode").value("MSG32"));
    }
  }

  @ParameterizedTest(name = "{0}")
  @ValueSource(
      strings = {
        "?days=15",
        "?days=0",
        "?days=abc",
        "?from=27-12-2026",
        "?from=2026-02-30",
        "?machineType=PRINTER",
        "/2026-13-01"
      })
  @DisplayName("UC73: days ngoài 1–14, ngày hoặc loại máy sai → 400 VALIDATION_ERROR")
  void invalidInput_returns400(String suffix) throws Exception {
    call(PATH + suffix, owner)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
  }

  // --- số câu truy vấn ---

  @Test
  @DisplayName("UC73: số câu truy vấn của 14 ngày bằng 1 ngày, không tăng theo số đơn hay số máy")
  void queryCount_doesNotGrow() throws Exception {
    long seed = insertOrder("STANDARD", at(MONDAY.plusDays(20), 12));
    allocate(seed, labId, MONDAY, c41, f135, "STANDARD", 1);
    long oneDay = SqlStatementCounter.count(() -> schedule("days=1&from=" + MONDAY));
    long oneOrder = SqlStatementCounter.count(() -> scheduledOrders(MONDAY, ""));

    for (int day = 0; day < 14; day++) {
      long orderId = insertOrder("STANDARD", at(MONDAY.plusDays(20), 12));
      allocate(orderId, labId, MONDAY.plusDays(day), c41, f135, "STANDARD", 1);
      allocate(orderId, labId, MONDAY.plusDays(day), bw, f120, "STANDARD", 1);
    }
    insertMachine(labId, "PROCESSOR", 1, List.of(c41, bw), List.of(f135, f120));
    insertMachine(labId, "SCANNER", 90, List.of(), List.of(f135));

    assertThat(oneDay).isPositive();
    assertThat(SqlStatementCounter.count(() -> schedule("days=14&from=" + MONDAY)))
        .isEqualTo(oneDay);
    assertThat(SqlStatementCounter.count(() -> scheduledOrders(MONDAY, ""))).isEqualTo(oneOrder);
  }

  // --- helpers ---

  private ResultActions schedule(String query) throws Exception {
    return call(PATH + "?" + query, owner);
  }

  private ResultActions scheduledOrders(LocalDate date, String query) throws Exception {
    return call(PATH + "/" + date + "?" + query, owner);
  }

  private ResultActions call(String path, UserAccount account) throws Exception {
    return mockMvc.perform(
        get(path)
            .header(
                HttpHeaders.AUTHORIZATION,
                "Bearer "
                    + jwtTokenProvider.generateAccessToken(
                        account.getId(), account.getEmail(), account.getRole())));
  }

  /** Dòng của một cặp quy trình và khổ phim trong ngày đầu tiên. */
  private static String pair(long processId, long formatId) {
    return "$.items[0].byProcessFormat[?(@.filmProcessId == "
        + processId
        + " && @.filmFormatId == "
        + formatId
        + ")]";
  }

  private static Instant at(LocalDate date, int hour) {
    return date.atTime(LocalTime.of(hour, 0)).atZone(VIETNAM).toInstant();
  }

  /** Máy ACTIVE chạy 08:00–16:00 mọi ngày trong tuần. */
  private long insertMachine(
      long filmLabId, String type, int capacityPerHour, List<Long> processes, List<Long> formats) {
    long machineId =
        jdbcTemplate.queryForObject(
            "INSERT INTO machines (film_lab_id, machine_code, machine_type, capacity_per_hour,"
                + " status) VALUES (?, ?, ?, ?, 'ACTIVE') RETURNING id",
            Long.class,
            filmLabId,
            "H01-" + UUID.randomUUID().toString().substring(0, 8),
            type,
            capacityPerHour);
    processes.forEach(
        id ->
            jdbcTemplate.update(
                "INSERT INTO machine_film_processes (machine_id, film_process_id) VALUES (?, ?)",
                machineId,
                id));
    formats.forEach(
        id ->
            jdbcTemplate.update(
                "INSERT INTO machine_film_formats (machine_id, film_format_id) VALUES (?, ?)",
                machineId,
                id));
    jdbcTemplate.update(
        "INSERT INTO machine_working_hours (machine_id, day_of_week, is_closed, opens_at,"
            + " closes_at) SELECT ?, d, false, time '08:00', time '16:00'"
            + " FROM generate_series(1, 7) d",
        machineId);
    return machineId;
  }

  /** Như khi chủ lab khai báo sự cố: máy chuyển MAINTENANCE, có thời điểm dự kiến sửa xong. */
  private void insertIncident(long machineId, Instant from, Instant until) {
    jdbcTemplate.update("UPDATE machines SET status = 'MAINTENANCE' WHERE id = ?", machineId);
    jdbcTemplate.update(
        "INSERT INTO machine_incidents (machine_id, cause, unavailable_from, expected_available_at,"
            + " machine_status_after, reported_by_account_id)"
            + " VALUES (?, 'MACHINE_FAILURE', ?, ?, 'MAINTENANCE', ?)",
        machineId,
        Timestamp.from(from),
        Timestamp.from(until),
        owner.getId());
  }

  private long insertOrder(String tier, Instant promisedReturnAt) {
    return jdbcTemplate.queryForObject(
        "INSERT INTO service_orders (order_code, idempotency_key, photographer_account_id,"
            + " film_lab_id, status, service_tier, film_handover_method, payment_method,"
            + " estimated_total_vnd, expected_return_at, promised_return_at,"
            + " machine_assignment_confirmed_at)"
            + " VALUES (?, ?, ?, ?, 'IN_PROCESSING', ?, 'SELF_DROP_OFF', 'PAY_AT_LAB', 100000, ?,"
            + " ?, now()) RETURNING id",
        Long.class,
        "H01" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
        UUID.randomUUID(),
        photographer.getId(),
        labId,
        tier,
        Timestamp.from(promisedReturnAt),
        Timestamp.from(promisedReturnAt));
  }

  private void allocate(
      long orderId,
      long filmLabId,
      LocalDate date,
      long process,
      long format,
      String tier,
      int rolls) {
    allocate(orderId, filmLabId, date, process, format, tier, rolls, 1);
  }

  /** {@code receivedDaysAgo}: lab nhận phim cách đây mấy ngày, quyết định thứ tự hàng đợi. */
  private void allocate(
      long orderId,
      long filmLabId,
      LocalDate date,
      long process,
      long format,
      String tier,
      int rolls,
      int receivedDaysAgo) {
    jdbcTemplate.update(
        "INSERT INTO order_capacity_allocations (service_order_id, film_lab_id, work_date,"
            + " film_process_id, film_format_id, service_tier, roll_count, order_received_at)"
            + " VALUES (?, ?, ?, ?, ?, ?, ?, now() - make_interval(days => ?))",
        orderId,
        filmLabId,
        date,
        process,
        format,
        tier,
        rolls,
        receivedDaysAgo);
  }

  private String name(String table, long id) {
    return jdbcTemplate.queryForObject(
        "SELECT display_name FROM " + table + " WHERE id = ?", String.class, id);
  }

  private String orderCode(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT order_code FROM service_orders WHERE id = ?", String.class, orderId);
  }
}
