package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * UC20, UC22 (N-05): {@code film} trong báo giá, tạo đơn và chi tiết đơn; cuộn cross-process phải
 * được xác nhận khi tạo đơn. Chạy trên DB thật (schema test), danh mục lấy từ seed.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FilmRollContextIntegrationTest {

  private static final String PATH = "/api/v1/orders";
  private static final String LAB_PATH = "/api/v1/lab/orders";
  private static final Pattern CATALOG_QUERY =
      Pattern.compile("from\\s+(\\w+\\.)?film_(stocks|processes|formats)\\b");

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private NotificationService notificationService;

  private FilmLabFixture fixture;
  private UserAccount owner;
  private UserAccount photographer;
  private long labId;
  private long packageId;
  private long format120Id;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    labId = fixture.createLab(owner, "Lab Context Phim");
    fixture.insertReadyMachines(labId);
    packageId =
        fixture.insertPackage(labId, "C-41 120", "DEVELOPING", "C41", "120", 80_000, "ON_SALE");
    jdbcTemplate.update(
        "UPDATE service_packages SET is_push_pull_available = true,"
            + " push_pull_surcharge_per_stop_vnd = 15000 WHERE id = ?",
        packageId);
    fixture.setAcceptingOrders(labId, true);
    format120Id = fixture.catalogId("film_formats", "120");
  }

  @AfterEach
  void cleanUp() {
    jdbcTemplate.update(
        "DELETE FROM film_rolls WHERE service_order_id IN"
            + " (SELECT id FROM service_orders WHERE film_lab_id = ?)",
        labId);
    jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", labId);
    fixture.cleanUp();
  }

  @Test
  @DisplayName("UC20 UC22 N-05 tạo đơn, chi tiết của Photographer và của Film Lab Owner đều có film đầy đủ")
  void filmInCreateAndBothDetails() throws Exception {
    long stockId = stockId("Portra 400");
    ResultActions created =
        create(stockRoll(stockId, 800, 1, null), textRoll("Phim cuộn tay"))
            .andExpect(status().isCreated());
    long orderId = idOf(created);

    for (ResultActions result :
        List.of(created, photographerDetail(orderId), labDetail(orderId))) {
      result
          .andExpect(jsonPath("$.rolls", hasSize(2)))
          .andExpect(jsonPath("$.rolls[0].filmStockId").value(stockId))
          .andExpect(jsonPath("$.rolls[0].filmFormatId").value(format120Id))
          .andExpect(jsonPath("$.rolls[0].film.displayName").value("Kodak Portra 400"))
          .andExpect(jsonPath("$.rolls[0].film.filmStock.id").value(stockId))
          .andExpect(jsonPath("$.rolls[0].film.filmStock.manufacturer").value("Kodak"))
          .andExpect(jsonPath("$.rolls[0].film.filmStock.name").value("Portra 400"))
          .andExpect(jsonPath("$.rolls[0].film.filmStock.nominalIso").value(400))
          .andExpect(jsonPath("$.rolls[0].film.filmStockNameText", nullValue()))
          .andExpect(jsonPath("$.rolls[0].film.format.id").value(format120Id))
          .andExpect(jsonPath("$.rolls[0].film.format.code").value("120"))
          .andExpect(jsonPath("$.rolls[0].film.process.code").value("C41"))
          .andExpect(jsonPath("$.rolls[0].film.process.displayName").value("C-41"))
          .andExpect(jsonPath("$.rolls[0].film.filmType").value("COLOR_NEGATIVE"))
          .andExpect(jsonPath("$.rolls[0].film.filmTypeLabel").value("Phim âm bản màu"))
          .andExpect(jsonPath("$.rolls[0].film.filmTypeSource").value("STOCK"))
          .andExpect(jsonPath("$.rolls[0].film.shootingIso").value(800))
          .andExpect(jsonPath("$.rolls[0].film.pushPullStops").value(1))
          .andExpect(jsonPath("$.rolls[0].film.pushPullLabel").value("Push +1"))
          .andExpect(jsonPath("$.rolls[0].film.isoOffsetStops").value(1.0))
          .andExpect(jsonPath("$.rolls[0].film.crossProcess").value(false))
          .andExpect(jsonPath("$.rolls[0].film.warnings", empty()))
          .andExpect(jsonPath("$.rolls[1].film.displayName").value("Phim cuộn tay"))
          .andExpect(jsonPath("$.rolls[1].film.filmStock", nullValue()))
          .andExpect(jsonPath("$.rolls[1].film.filmStockNameText").value("Phim cuộn tay"))
          .andExpect(jsonPath("$.rolls[1].film.filmTypeSource").value("PROCESS"))
          .andExpect(jsonPath("$.rolls[1].film.pushPullLabel").value("Tráng chuẩn"))
          .andExpect(jsonPath("$.rolls[1].film.isoOffsetStops", nullValue()))
          .andExpect(jsonPath("$.rolls[1].film.warnings[0].code").value("FREE_TEXT_STOCK"));
    }
  }

  @Test
  @DisplayName("UC22 N-05 dòng phim, khổ, quy trình DISCONTINUED sau khi tạo đơn vẫn hiện đúng tên")
  void discontinuedCatalogStillNamed() throws Exception {
    long stockId = stockId("Portra 400");
    long orderId =
        idOf(create(stockRoll(stockId, 400, 0, null)).andExpect(status().isCreated()));
    try {
      setCatalogStatus("DISCONTINUED", stockId);

      for (ResultActions result : List.of(photographerDetail(orderId), labDetail(orderId))) {
        result
            .andExpect(jsonPath("$.rolls[0].film.displayName").value("Kodak Portra 400"))
            .andExpect(jsonPath("$.rolls[0].film.format.displayName").value("120"))
            .andExpect(jsonPath("$.rolls[0].film.process.displayName").value("C-41"))
            .andExpect(jsonPath("$.rolls[0].film.filmType").value("COLOR_NEGATIVE"));
      }
    } finally {
      setCatalogStatus("ACTIVE", stockId);
    }
  }

  @Test
  @DisplayName("UC20 N-05 báo giá có film và cảnh báo CROSS_PROCESS, không chặn (200)")
  void quoteWarnsCrossProcess() throws Exception {
    quote(stockRoll(stockId("Ektachrome E100"), 100, 0, null), textRoll("Phim cuộn tay"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.estimatedTotalVnd").value(160_000))
        .andExpect(jsonPath("$.rolls[0].film.displayName").value("Kodak Ektachrome E100"))
        .andExpect(jsonPath("$.rolls[0].film.filmType").value("COLOR_REVERSAL"))
        .andExpect(jsonPath("$.rolls[0].film.process.code").value("C41"))
        .andExpect(jsonPath("$.rolls[0].film.crossProcess").value(true))
        .andExpect(jsonPath("$.rolls[0].film.warnings", hasSize(1)))
        .andExpect(jsonPath("$.rolls[0].film.warnings[0].code").value("CROSS_PROCESS"))
        .andExpect(jsonPath("$.rolls[1].film.crossProcess").value(false))
        .andExpect(jsonPath("$.rolls[1].film.warnings[0].code").value("FREE_TEXT_STOCK"));
  }

  @Test
  @DisplayName("UC20 N-05 tạo đơn cross-process chưa xác nhận → 422 đúng field, không tạo đơn")
  void createUnconfirmedCrossProcess_returns422() throws Exception {
    long portra = stockId("Portra 400");
    long e100 = stockId("Ektachrome E100");

    create(stockRoll(portra, 400, 0, null), stockRoll(e100, 100, 0, null))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ORDER_CROSS_PROCESS_UNCONFIRMED"))
        .andExpect(jsonPath("$.errors", hasSize(1)))
        .andExpect(jsonPath("$.errors[0].field").value("rolls[1].crossProcessConfirmed"));
    create(stockRoll(e100, 100, 0, false), stockRoll(e100, 100, 0, true))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errors", hasSize(1)))
        .andExpect(jsonPath("$.errors[0].field").value("rolls[0].crossProcessConfirmed"));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM service_orders WHERE film_lab_id = ?", Integer.class, labId))
        .isZero();
  }

  @Test
  @DisplayName("UC20 N-05 tạo đơn cross-process có crossProcessConfirmed = true → 201")
  void createConfirmedCrossProcess_returns201() throws Exception {
    create(stockRoll(stockId("Ektachrome E100"), 100, 0, true))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.rolls[0].film.crossProcess").value(true))
        .andExpect(jsonPath("$.rolls[0].film.warnings[0].code").value("CROSS_PROCESS"));
  }

  @Test
  @DisplayName("UC20 N-05 HP5 ở gói C-41: báo giá 200 có INCOMPATIBLE_PROCESS, không kèm CROSS_PROCESS")
  void quoteIncompatibleProcess_returns200WithWarning() throws Exception {
    quote(stockRoll(stockId("HP5 Plus"), 400, 0, null))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rolls[0].film.filmType").value("BW_NEGATIVE"))
        .andExpect(jsonPath("$.rolls[0].film.crossProcess").value(true))
        .andExpect(jsonPath("$.rolls[0].film.warnings", hasSize(1)))
        .andExpect(jsonPath("$.rolls[0].film.warnings[0].code").value("INCOMPATIBLE_PROCESS"));
  }

  /** Cuộn 2 (E100 chưa xác nhận) không được báo: lỗi bị chặn kiểm trước lỗi chưa xác nhận. */
  @Test
  @DisplayName("UC20 N-05 HP5 và phim ECN-2 ở gói C-41: 422 ORDER_FILM_PROCESS_INCOMPATIBLE dù đã xác nhận")
  void createIncompatibleProcess_returns422EvenWhenConfirmed() throws Exception {
    create(
            stockRoll(stockId("HP5 Plus"), 400, 0, true),
            stockRoll(stockId("Ektachrome E100"), 100, 0, null),
            stockRoll(stockId("Vision3 250D"), 250, 0, true))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ORDER_FILM_PROCESS_INCOMPATIBLE"))
        .andExpect(jsonPath("$.errors", hasSize(2)))
        .andExpect(jsonPath("$.errors[0].field").value("rolls[0].servicePackageId"))
        .andExpect(jsonPath("$.errors[1].field").value("rolls[2].servicePackageId"));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM service_orders WHERE film_lab_id = ?", Integer.class, labId))
        .isZero();
  }

  /** Cuộn 1 gửi cờ xác nhận nhưng không cross-process nên không được ghi. */
  @Test
  @DisplayName("UC20 N-05 audit ORDER_CREATED ghi rollSequence đã xác nhận; không có thì bỏ trường")
  void auditRecordsConfirmedCrossProcessRolls() throws Exception {
    long portra = stockId("Portra 400");
    long e100 = stockId("Ektachrome E100");
    long confirmed =
        idOf(
            create(
                    stockRoll(portra, 400, 0, true),
                    stockRoll(e100, 100, 0, true),
                    stockRoll(portra, 400, 0, null),
                    stockRoll(e100, 100, 0, true))
                .andExpect(status().isCreated()));
    long normal = idOf(create(stockRoll(portra, 400, 0, null)).andExpect(status().isCreated()));

    assertThat(auditConfirmedRolls(confirmed)).isEqualTo("[2, 4]");
    assertThat(auditConfirmedRolls(normal)).isNull();
  }

  /** 20 cuộn dùng 20 dòng phim màu khác nhau (C-41 và E-6) để lộ N+1 nếu có. */
  @Test
  @DisplayName("UC20 UC22 N-05 đơn 20 cuộn: số câu truy vấn bằng đơn 1 cuộn, danh mục đúng 3 câu")
  void catalogQueriesDoNotGrowWithRolls() throws Exception {
    List<Long> stockIds =
        jdbcTemplate.queryForList(
            "SELECT s.id FROM film_stocks s"
                + " JOIN film_processes p ON p.id = s.default_film_process_id"
                + " WHERE s.status = 'ACTIVE' AND p.code IN ('C41', 'E6') ORDER BY s.id LIMIT 20",
            Long.class);
    String[] twentyRolls =
        stockIds.stream().map(id -> stockRoll(id, 400, 0, true)).toArray(String[]::new);
    assertThat(twentyRolls).hasSize(20);
    String oneRoll = stockRoll(stockIds.getFirst(), 400, 0, true);
    long small = idOf(create(oneRoll).andExpect(status().isCreated()));
    long large = idOf(create(twentyRolls).andExpect(status().isCreated()));

    QueryCount photographerSmall = count(() -> photographerDetail(small));
    QueryCount photographerLarge = count(() -> photographerDetail(large));
    QueryCount labSmall = count(() -> labDetail(small));
    QueryCount labLarge = count(() -> labDetail(large));
    QueryCount quoteSmall = count(() -> quote(oneRoll).andExpect(status().isOk()));
    QueryCount quoteLarge = count(() -> quote(twentyRolls).andExpect(status().isOk()));

    assertThat(photographerSmall.catalog()).isEqualTo(3);
    assertThat(photographerLarge).isEqualTo(photographerSmall);
    assertThat(labSmall.catalog()).isEqualTo(3);
    assertThat(labLarge).isEqualTo(labSmall);
    assertThat(quoteSmall.catalog()).isEqualTo(3);
    assertThat(quoteLarge).isEqualTo(quoteSmall);
  }

  // --- helpers ---

  private interface Call {
    void run() throws Exception;
  }

  /**
   * @param total mọi câu SQL Hibernate gửi đi trong request
   * @param catalog số câu đọc danh mục dòng phim, quy trình, khổ
   */
  private record QueryCount(long total, long catalog) {}

  /** Đếm trên câu SQL thật mà Hibernate ghi ở logger {@code org.hibernate.SQL}. */
  private static QueryCount count(Call call) throws Exception {
    Logger sqlLogger = (Logger) LoggerFactory.getLogger("org.hibernate.SQL");
    Level level = sqlLogger.getLevel();
    boolean additive = sqlLogger.isAdditive();
    ListAppender<ILoggingEvent> statements = new ListAppender<>();
    statements.start();
    sqlLogger.setLevel(Level.DEBUG);
    sqlLogger.setAdditive(false);
    sqlLogger.addAppender(statements);
    try {
      call.run();
    } finally {
      sqlLogger.detachAppender(statements);
      sqlLogger.setAdditive(additive);
      sqlLogger.setLevel(level);
    }
    long catalog =
        statements.list.stream()
            .map(ILoggingEvent::getFormattedMessage)
            .filter(sql -> CATALOG_QUERY.matcher(sql).find())
            .count();
    return new QueryCount(statements.list.size(), catalog);
  }

  private void setCatalogStatus(String status, long stockId) {
    jdbcTemplate.update("UPDATE film_stocks SET status = ? WHERE id = ?", status, stockId);
    jdbcTemplate.update("UPDATE film_formats SET status = ? WHERE code = '120'", status);
    jdbcTemplate.update("UPDATE film_processes SET status = ? WHERE code = 'C41'", status);
  }

  private long stockId(String stockName) {
    return jdbcTemplate.queryForObject(
        "SELECT id FROM film_stocks WHERE stock_name = ?", Long.class, stockName);
  }

  private String auditConfirmedRolls(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT after_data ->> 'crossProcessConfirmedRolls' FROM audit_logs"
            + " WHERE action = 'ORDER_CREATED' AND target_type = 'SERVICE_ORDER' AND target_id = ?",
        String.class,
        orderId);
  }

  private String stockRoll(long stockId, int shootingIso, int stops, Boolean confirmed) {
    return """
        {"filmStockId":%d,"filmFormatId":%d,"exposureCount":12,"shootingIso":%d,
         "servicePackageId":%d,"pushPullStops":%d,"crossProcessConfirmed":%s}
        """
        .formatted(stockId, format120Id, shootingIso, packageId, stops, confirmed);
  }

  /** Client cũ: không gửi {@code crossProcessConfirmed}. */
  private String textRoll(String name) {
    return """
        {"filmStockNameText":"%s","filmFormatId":%d,"exposureCount":12,"shootingIso":400,
         "servicePackageId":%d}
        """
        .formatted(name, format120Id, packageId);
  }

  private ResultActions create(String... rolls) throws Exception {
    return postOrder(PATH, rolls);
  }

  private ResultActions quote(String... rolls) throws Exception {
    return postOrder(PATH + "/quote", rolls);
  }

  private ResultActions postOrder(String path, String... rolls) throws Exception {
    String body =
        """
        {"idempotencyKey":"%s","filmLabId":%d,"serviceTier":"STANDARD",
         "filmHandoverMethod":"SELF_DROP_OFF","paymentMethod":"PAY_AT_LAB","rolls":[%s]}
        """
            .formatted(UUID.randomUUID(), labId, String.join(",", rolls));
    return mockMvc.perform(
        post(path)
            .header(HttpHeaders.AUTHORIZATION, bearer(photographer))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions photographerDetail(long orderId) throws Exception {
    return mockMvc
        .perform(get(PATH + "/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk());
  }

  private ResultActions labDetail(long orderId) throws Exception {
    return mockMvc
        .perform(get(LAB_PATH + "/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
  }

  private static long idOf(ResultActions result) throws Exception {
    String body = result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    return ((Number) JsonPath.read(body, "$.id")).longValue();
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
