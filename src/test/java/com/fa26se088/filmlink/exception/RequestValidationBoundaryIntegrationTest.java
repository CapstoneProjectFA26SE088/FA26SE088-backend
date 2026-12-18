package com.fa26se088.filmlink.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.utils.TestImages;
import com.jayway.jsonpath.JsonPath;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * HD-02: giá trị biên của từng trường trong bảy domain lab, machine, order, archive, ai, community,
 * moderation, gửi qua HTTP trên DB thật (schema test). Mỗi ca sai phải ra 400 {@code
 * VALIDATION_ERROR} và nêu đúng tên field JSON trong {@code errors[].field}.
 *
 * <p>Các ca trong một test được gom lại rồi mới assert để một lần chạy thấy hết ca hỏng.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RequestValidationBoundaryIntegrationTest {

  private static final String LAB = "/api/v1/film-labs/me";
  private static final String FAR_FUTURE = "+999999999-12-31T23:59:59Z";
  private static final String FAR_PAST = "-999999999-01-01T00:00:00Z";
  private static final String NUL = "\\u0000";
  private static final String HUGE_PAGE = "page=2147483647&size=100";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private LlmClient llmClient;

  private final List<String> failures = new ArrayList<>();
  private FilmLabFixture fixture;
  private UserAccount owner;
  private UserAccount photographer;
  private UserAccount expert;
  private UserAccount moderator;
  private UserAccount admin;
  private long labId;
  private long packageId;
  private long formatId;
  private long processId;
  private long machineId;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    expert = fixture.createAccount(UserAccountRole.PHOTOGRAPHY_EXPERT);
    moderator = fixture.createAccount(UserAccountRole.MODERATOR);
    admin = fixture.createAccount(UserAccountRole.ADMIN);
    labId = fixture.createLab(owner, "Lab Kiểm Biên");
    fixture.insertReadyMachines(labId);
    packageId =
        fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 60_000, "ON_SALE");
    fixture.insertScanOption(packageId, "M", 30_000);
    fixture.setAcceptingOrders(labId, true);
    formatId = fixture.catalogId("film_formats", "135");
    processId = fixture.catalogId("film_processes", "C41");
    machineId =
        jdbcTemplate.queryForObject(
            "SELECT min(id) FROM machines WHERE film_lab_id = ?", Long.class, labId);
  }

  @AfterEach
  void cleanUp() {
    jdbcTemplate.update(
        "DELETE FROM machine_incidents WHERE machine_id IN"
            + " (SELECT id FROM machines WHERE film_lab_id = ?)",
        labId);
    String orderIds = "(SELECT id FROM service_orders WHERE film_lab_id = " + labId + ")";
    jdbcTemplate.update("DELETE FROM payments WHERE service_order_id IN " + orderIds);
    jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN " + orderIds);
    jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", labId);
    for (UserAccount account : List.of(owner, photographer, expert, moderator, admin)) {
      for (String table : List.of("photo_feed_comments", "photo_feed_posts", "expert_articles")) {
        jdbcTemplate.update(
            "DELETE FROM " + table + " WHERE author_account_id = ?", account.getId());
      }
      for (String table : List.of("notifications", "ai_interactions")) {
        jdbcTemplate.update("DELETE FROM " + table + " WHERE user_account_id = ?", account.getId());
      }
    }
    fixture.cleanUp();
  }

  // ---------------------------------------------------------------- lab

  @Test
  @DisplayName("HD-02 UC12–UC14 lab: hồ sơ, giờ mở cửa, gói dịch vụ, bảng giá in, profile mặc định")
  void lab_boundaries() throws Exception {
    invalid("labName", owner, put(LAB), profileJson("Lab" + NUL + "A", "10.5", "106.5"));
    invalid("labName", owner, put(LAB), profileJson("   A   ", "10.5", "106.5"));
    invalid("longitude", owner, put(LAB), profileJson("Lab A", "10.5", "null"));
    invalid("latitude", owner, put(LAB), profileJson("Lab A", "90.1", "106.5"));
    invalid(
        "acceptingOrders", owner, patch(LAB + "/accepting-orders"), "{\"acceptingOrders\":\"x\"}");
    String hours = LAB + "/opening-hours";
    invalid("openingHours", owner, put(hours), "{\"openingHours\":[]}");
    invalid("openingHours[0]", owner, put(hours), "{\"openingHours\":[null]}");
    invalid(
        "openingHours[0].opensAt",
        owner,
        put(hours),
        "{\"openingHours\":[{\"dayOfWeek\":1,\"closed\":false,\"opensAt\":\"25:00\"}]}");

    String packages = LAB + "/packages";
    String option = "{\"resolutionLabel\":\"%s\",\"priceVnd\":%d}";
    invalid(
        "pushPullSurchargePerStopVnd", owner, post(packages), packageJson("50000001", "[]"));
    invalid(
        "scanOptions[0].priceVnd",
        owner,
        post(packages),
        packageJson("null", "[" + option.formatted("L", 50_000_001) + "]"));
    invalid("scanOptions[0]", owner, post(packages), packageJson("null", "[null]"));
    invalid(
        "scanOptions",
        owner,
        post(packages),
        packageJson(
            "null", "[" + String.join(",", Collections.nCopies(21, option.formatted("L", 1))) + "]"));
    invalid(
        "scanOptions[0].resolutionLabel",
        owner,
        put(packages + "/" + packageId),
        packageJson("null", "[" + option.formatted("L" + NUL, 1000) + "]"));
    invalid("status", owner, patch(packages + "/" + packageId + "/status"), "{\"status\":\"ABC\"}");
    invalid("sizes[0]", owner, put(LAB + "/print-prices"), "{\"sizes\":[null]}");
    invalid(
        "scan.temperature",
        owner,
        put(LAB + "/default-profile"),
        "{\"scan\":{\"temperature\":\"nóng\"}}");
    invalid("scan", owner, put(LAB + "/default-profile"), "{}");
    assertNoFailure();
  }

  @Test
  @DisplayName("HD-02 UC17 lab công khai: toạ độ ngoài khoảng / NaN, page quá lớn, sai kiểu -> 400")
  void publicLab_boundaries() throws Exception {
    String compare = "/api/v1/public/film-labs/compare?ids=" + labId + "," + (labId + 1);
    for (String bad : List.of("90.1", "-90.1", "NaN", "Infinity")) {
      invalidGet("lat", null, compare + "&lng=106.5&lat=" + bad);
    }
    for (String bad : List.of("180.1", "-180.1", "NaN")) {
      invalidGet("lng", null, compare + "&lat=10.5&lng=" + bad);
    }
    invalidGet("lng", null, compare + "&lat=10.5");
    invalidGet("ids", null, "/api/v1/public/film-labs/compare?ids=abc,1");
    invalidGet("ids", null, "/api/v1/public/film-labs/compare");
    String search = "/api/v1/public/film-labs?";
    invalidGet("lat", null, search + "lat=abc&lng=106");
    invalidGet("lat", null, search + "lat=NaN&lng=106");
    invalidGet("filmProcessId", null, search + "filmProcessId=0");
    invalidGet("sort", null, search + "sort=id");
    invalidGet("page", null, search + "page=-1");
    invalidGet("page", null, search + HUGE_PAGE);
    invalidGet("id", null, "/api/v1/public/film-labs/abc");
    assertNoFailure();
  }

  // ---------------------------------------------------------------- machine

  @Test
  @DisplayName("HD-02 UC68 máy: công suất, danh sách có phần tử null, giờ hoạt động, enum -> 400")
  void machine_boundaries() throws Exception {
    String formats = "[" + formatId + "]";
    String processes = "[" + processId + "]";
    String day =
        "{\"dayOfWeek\":1,\"closed\":false,\"opensAt\":\"08:00\",\"closesAt\":\"17:00\"}";
    String hours = "[" + day + "]";
    for (String capacity : List.of("0", "10001", "2147483647")) {
      invalidMachine("capacityPerHour", "P1", "PROCESSOR", capacity, processes, formats, hours);
    }
    invalidMachine("machineType", "P1", "ABC", "26", processes, formats, hours);
    invalidMachine("filmFormatIds", "P1", "PROCESSOR", "26", processes, "[null]", hours);
    invalidMachine("filmProcessIds", "P1", "PROCESSOR", "26", "[null]", formats, hours);
    invalidMachine("workingHours[0]", "P1", "PROCESSOR", "26", processes, formats, "[null]");
    invalidMachine(
        "workingHours[0].opensAt",
        "P1",
        "PROCESSOR",
        "26",
        processes,
        formats,
        hours.replace("08:00", "25:00"));
    invalidMachine(
        "workingHours",
        "P1",
        "PROCESSOR",
        "26",
        processes,
        formats,
        "[" + day + "," + day + "]");
    invalidMachine("machineCode", "P9" + NUL + "1", "PROCESSOR", "26", processes, formats, hours);
    invalidMachine("machineCode", "  P  ", "PROCESSOR", "26", processes, formats, hours);
    invalid(
        "filmFormatIds",
        owner,
        put(LAB + "/machines/" + machineId),
        machineJson("P1", "PROCESSOR", "26", processes, "[null]", hours));
    invalid(
        "capacityPerHour",
        owner,
        put(LAB + "/machines/" + machineId),
        machineJson("P1", "PROCESSOR", "10001", processes, formats, hours));
    invalidGet("id", owner, LAB + "/machines/abc/incidents");
    assertNoFailure();

    assertThat(
            perform(
                    owner,
                    post(LAB + "/machines"),
                    machineJson("BIEN-10000", "PROCESSOR", "10000", processes, formats, hours))
                .getStatus())
        .isEqualTo(201);
  }

  @Test
  @DisplayName("HD-02 UC70 sự cố máy: thời điểm ngoài khoảng hợp lý -> 400, không phải 500")
  void machineIncident_boundaries() throws Exception {
    String path = LAB + "/machines/" + machineId + "/incidents";
    String now = Instant.now().toString();
    String tooFar = daysFromNow(366);
    for (String bad : List.of(FAR_FUTURE, FAR_PAST, tooFar, "2019-12-31T23:59:59Z", "hôm qua")) {
      invalid("unavailableFrom", owner, post(path), incidentJson("POWER_OUTAGE", bad, null));
    }
    for (String bad : List.of(FAR_FUTURE, tooFar, now)) {
      invalid("expectedAvailableAt", owner, post(path), incidentJson("POWER_OUTAGE", now, bad));
    }
    invalid("description", owner, post(path), incidentJson("OTHER", now, null));
    invalid("cause", owner, post(path), incidentJson("ABC", now, null));
    assertNoFailure();
  }

  // ---------------------------------------------------------------- order, archive

  @Test
  @DisplayName("HD-02 UC20 tạo đơn / báo giá: SĐT, khung giờ lấy phim, ký tự NUL, profile -> 400")
  void createOrder_boundaries() throws Exception {
    String start = daysFromNow(1);
    String end = daysFromNow(2);
    for (String path : List.of("/api/v1/orders", "/api/v1/orders/quote")) {
      for (String phone : List.of(
              "abcdefghi", "         ", "12345678", "0901 abc 567", "+1 202 555 0123", "0901 234 56")) {
        invalid("customerPhone", photographer, post(path), pickupJson(phone, start, end));
      }
      String phone = "0901234567";
      invalid("pickupWindowStartAt", photographer, post(path), pickupJson(phone, FAR_PAST, end));
      invalid("pickupWindowEndAt", photographer, post(path), pickupJson(phone, start, FAR_FUTURE));
      invalid("pickupWindowEndAt", photographer, post(path), pickupJson(phone, end, start));
      invalid(
          "pickupWindowEndAt",
          photographer,
          post(path),
          pickupJson(phone, daysFromNow(-2), daysFromNow(-1)));
      invalid("serviceTier", photographer, post(path), orderJson("ABC", "null", roll(36)));
      invalid(
          "specialRequest",
          photographer,
          post(path),
          orderJson("STANDARD", "\"a" + NUL + "\"", roll(36)));
      for (int exposures : List.of(0, 41, 99_999)) {
        invalid(
            "rolls[0].exposureCount",
            photographer,
            post(path),
            orderJson("STANDARD", "null", roll(exposures)));
      }
      invalid("rolls[0]", photographer, post(path), orderJson("STANDARD", "null", "null"));
      invalid(
          "profile.profile",
          photographer,
          post(path),
          orderJson("STANDARD", "null,\"profile\":{\"source\":\"AI\"}", roll(36)));
    }
    invalidGet("status", photographer, "/api/v1/orders?status=ABC");
    invalidGet("page", photographer, "/api/v1/orders?" + HUGE_PAGE);
    invalidGet("page", photographer, "/api/v1/me/archive?" + HUGE_PAGE);
    invalid("reason", photographer, post("/api/v1/orders/1/cancel"), "{\"reason\":\"ngắn\"}");
    invalid("choice", photographer, post("/api/v1/orders/1/schedule-changes/1/answer"), "{}");
    assertNoFailure();

    assertThat(
            perform(photographer, post("/api/v1/orders"), pickupJson("0901234567", start, end))
                .getStatus())
        .isEqualTo(201);
  }

  @Test
  @DisplayName("HD-02 UC20 SĐT có dấu phân cách hoặc +84: báo giá được, tạo đơn lưu 0901234567")
  void customerPhone_isNormalizedBeforeSave() throws Exception {
    for (String phone :
        List.of("0901 234 567", "0901.234.567", "+84 901 234 567", "(0901) 234-567")) {
      String body = pickupJson(phone, daysFromNow(1), daysFromNow(2));
      assertThat(perform(photographer, post("/api/v1/orders/quote"), body).getStatus())
          .as(phone)
          .isEqualTo(200);
      MockHttpServletResponse created = perform(photographer, post("/api/v1/orders"), body);
      assertThat(created.getStatus()).as(phone).isEqualTo(201);
      assertThat(JsonPath.<String>read(text(created), "$.customerPhone")).isEqualTo("0901234567");
    }
    assertThat(
            jdbcTemplate.queryForList(
                "SELECT customer_phone FROM service_orders WHERE film_lab_id = ?",
                String.class,
                labId))
        .hasSize(4)
        .containsOnly("0901234567");
  }

  @Test
  @DisplayName("HD-02 UC23–UC26 lab xử lý đơn: đếm cuộn, ngày hẹn, công đoạn, link scan -> 400")
  void labOrder_boundaries() throws Exception {
    String order = "/api/v1/lab/orders/" + acceptedOrder();
    String receipt = order + "/receipt";
    String roll = "{\"filmRollId\":1,\"received\":true}";
    invalidPart("rolls[0]", receipt, "{\"rolls\":[null]}");
    invalidPart("addedRolls[0]", receipt, "{\"rolls\":[" + roll + "],\"addedRolls\":[null]}");
    String tooMany = String.join(",", Collections.nCopies(26, roll));
    invalidPart("rolls", receipt, "{\"rolls\":[" + tooMany + "]}");
    invalidPart("rolls", receipt, "{\"rolls\":[" + roll + "]}");
    invalidPart("note", receipt, "{\"rolls\":[" + roll + "],\"note\":\"a" + NUL + "\"}");
    invalidPart("data", receipt, null);
    for (String bad : List.of(FAR_FUTURE, daysFromNow(366), "mai")) {
      invalid(
          "promisedReturnAt",
          owner,
          post(order + "/schedule-confirmation"),
          "{\"promisedReturnAt\":\"" + bad + "\"}");
    }
    invalid("stage", owner, post(order + "/stages"), "{\"stage\":\"ABC\"}");
    invalid(
        "note",
        owner,
        post(order + "/stages"),
        "{\"stage\":\"DEVELOPING\",\"note\":\"" + "a".repeat(301) + "\"}");
    invalid("reason", owner, post(order + "/reject"), "{\"reason\":\"     ngắn     \"}");
    invalid(
        "url",
        owner,
        put(order + "/rolls/1/full-resolution-link"),
        "{\"url\":\"https://a.vn/" + NUL + "\"}");
    invalidPart("keepNegativesAtLab", order + "/film-return", "{}");
    invalidPart("damageNote", order + "/rolls/1/damage", "{\"damageNote\":\"  \"}");
    invalidGet("status", owner, "/api/v1/lab/orders?status=ABC");
    invalidGet("page", owner, "/api/v1/lab/orders?" + HUGE_PAGE);
    invalid(
        "note",
        admin,
        post("/api/v1/admin/orders/1/stages/revert"),
        "{\"stage\":\"RECEIVED\",\"note\":\"a" + NUL + "\"}");
    assertNoFailure();
  }

  // ---------------------------------------------------------------- ai

  @Test
  @DisplayName("HD-02 UC18, UC19, UC40, UC76–UC78 AI: toạ độ, câu hỏi, tag, tham số thiếu -> 400")
  void ai_boundaries() throws Exception {
    String questions = "/api/v1/chatbot/questions";
    invalid("question", photographer, post(questions), "{\"question\":\"    a    \"}");
    invalid("question", photographer, post(questions), "{\"question\":\"push " + NUL + "film\"}");
    invalid(
        "sessionId",
        photographer,
        post(questions),
        "{\"question\":\"push film?\",\"sessionId\":0}");
    String recommendations = "/api/v1/ai/lab-recommendations?";
    invalidGet("lat", photographer, recommendations + "lat=NaN&lng=106");
    invalidGet("lng", photographer, recommendations + "lat=10&lng=181");
    invalidGet("radiusKm", photographer, recommendations + "lat=10&lng=106&radiusKm=51");
    String analyses = "/api/v1/ai/image-analyses";
    invalid("archiveRollId", photographer, post(analyses), "{\"archiveRollId\":0}");
    invalidGet("archiveRollId", photographer, analyses);
    invalidGet("limit", photographer, analyses + "/1/similar?limit=21");
    invalid(
        "styleTags[0]",
        photographer,
        put(analyses + "/1/confirmation"),
        "{\"styleTags\":[null]}");
    invalid(
        "description",
        photographer,
        post("/api/v1/ai/scan-print-profiles"),
        "{\"filmLabId\":" + labId + ",\"description\":\"ấm" + NUL + "\"}");
    String conversions = "/api/v1/ai/negative-conversions";
    invalid(
        "temperature",
        photographer,
        post(conversions + "/1/save"),
        "{\"temperature\":\"x\",\"tint\":0}");
    invalidGet("page", photographer, conversions + "?" + HUGE_PAGE);
    String simulations = "/api/v1/ai/simulations";
    invalidForm(
        "formatPreset", simulations, "filmStockId=2", "formatPreset=ABC", "pushPullStops=0");
    invalidForm(
        "pushPullStops", simulations, "filmStockId=2", "formatPreset=35MM", "pushPullStops=x");
    invalidForm("filmType", conversions, "filmType=E6");
    assertNoFailure();
  }

  // ---------------------------------------------------------------- community

  @Test
  @DisplayName("HD-02 UC37–UC43 community: bài feed, bình luận, đánh giá, bài Expert -> 400")
  void community_boundaries() throws Exception {
    String publicFeed = "/api/v1/public/feed/posts";
    invalidGet("page", null, publicFeed + "?" + HUGE_PAGE);
    invalidGet("type", null, publicFeed + "?type=ABC");
    String labReviews = "/api/v1/public/film-labs/" + labId + "/reviews";
    invalidGet("rating", null, labReviews + "?rating=6");
    invalidGet("page", null, labReviews + "?" + HUGE_PAGE);
    String articles = "/api/v1/public/expert-articles";
    invalidGet("q", null, articles + "?q=a%00b");
    invalidGet("q", null, articles + "?q=" + "a".repeat(201));
    invalidGet("category", null, articles + "?category=ABC");
    invalidGet("page", null, articles + "?" + HUGE_PAGE);
    for (String path : List.of("me/expert-articles", "me/content-reports", "me/reviews")) {
      invalidGet("page", expert, "/api/v1/" + path + "?" + HUGE_PAGE);
    }
    invalidGet("page", owner, "/api/v1/lab/reviews?" + HUGE_PAGE);

    long postId =
        jdbcTemplate.queryForObject(
            "INSERT INTO photo_feed_posts (author_account_id, caption) VALUES (?, 'Ảnh')"
                + " RETURNING id",
            Long.class,
            photographer.getId());
    String comments = "/api/v1/feed/posts/" + postId + "/comments";
    invalidGet("page", null, publicFeed + "/" + postId + "/comments?" + HUGE_PAGE);
    invalid("content", photographer, post(comments), "{\"content\":\"a" + NUL + "b\"}");
    invalid("content", photographer, post(comments), "{\"content\":\"   \"}");
    String feed = "/api/v1/feed/posts";
    invalidMultipart(
        "caption",
        photographer,
        HttpMethod.POST,
        feed,
        "images",
        "{\"caption\":\"a" + NUL + "\"}");
    invalidMultipart(
        "camera",
        photographer,
        HttpMethod.POST,
        feed,
        "images",
        "{\"camera\":\"" + "a".repeat(101) + "\"}");
    String review =
        "{\"rating\":5,\"content\":\"Nội dung đánh giá đủ hai mươi ký tự.\",\"keepPhotoIds\":%s}";
    invalidMultipart(
        "keepPhotoIds[0]",
        photographer,
        HttpMethod.PUT,
        "/api/v1/reviews/1",
        "photos",
        review.formatted("[null]"));
    invalidMultipart(
        "keepPhotoIds",
        photographer,
        HttpMethod.PUT,
        "/api/v1/reviews/1",
        "photos",
        review.formatted("[1,2,3,4,5,6]"));
    String article = "{\"title\":\"%s\",\"category\":%s,\"content\":\"" + "a".repeat(100) + "\"}";
    String write = "/api/v1/expert-articles";
    invalid("category", expert, post(write), article.formatted("Tiêu đề đủ dài", "\"ABC\""));
    invalid(
        "title", expert, post(write), article.formatted("Tiêu đề " + NUL + " đủ dài", "null"));
    assertNoFailure();
  }

  // ---------------------------------------------------------------- moderation

  @Test
  @DisplayName("HD-02 UC49–UC50 moderation: hàng đợi, quyết định, bác hàng loạt, báo cáo -> 400")
  void moderation_boundaries() throws Exception {
    String base = "/api/v1/moderation";
    invalidGet("page", moderator, base + "/reports/queue?" + HUGE_PAGE);
    invalidGet("minReports", moderator, base + "/reports/queue?minReports=0");
    invalidGet("violationType", moderator, base + "/reports/queue?violationType=ABC");
    invalidGet("targetType", moderator, base + "/targets/ABC/1");
    invalidGet("status", moderator, base + "/reporters/1/reports?status=ABC");
    invalidGet("page", moderator, base + "/reporters/1/reports?" + HUGE_PAGE);
    invalidGet("kbStatus", moderator, base + "/knowledge-base/articles?kbStatus=ABC");
    String decisions = base + "/targets/PHOTO_FEED_POST/1/decisions";
    invalid("decision", moderator, post(decisions), "{\"decision\":\"ABC\"}");
    invalid(
        "contentRevision",
        moderator,
        post(decisions),
        "{\"decision\":\"KEEP\",\"contentRevision\":\"" + "a".repeat(101) + "\"}");
    String dismiss = base + "/reports/bulk-dismiss";
    String now = Instant.now().toString();
    for (String bad : List.of(FAR_PAST, "2019-12-31T23:59:59Z", "x")) {
      invalid("from", moderator, post(dismiss), dismissJson(bad, now));
    }
    for (String bad : List.of(FAR_FUTURE, daysFromNow(366))) {
      invalid("to", moderator, post(dismiss), dismissJson(now, bad));
    }
    invalid(
        "reason",
        moderator,
        post(base + "/actions/1/restore"),
        "{\"reason\":\"Lý do đủ dài " + NUL + "\"}");
    String report =
        "{\"targetType\":\"%s\",\"targetId\":1,\"violationType\":\"SPAM\",\"description\":\"%s\"}";
    String reports = "/api/v1/content-reports";
    invalid("targetType", photographer, post(reports), report.formatted("ABC", "a"));
    invalid("description", photographer, post(reports), report.formatted("PHOTO_FEED_POST", NUL));
    assertNoFailure();
  }

  // ---------------------------------------------------------------- định dạng lỗi chung

  @Test
  @DisplayName("HD-02 lỗi luôn là ProblemDetail tiếng Việt: thiếu trường, enum lạ, JSON hỏng")
  void errorFormat_isVietnameseProblemDetail() throws Exception {
    String missing = text(perform(photographer, post("/api/v1/orders"), "{}"));
    assertThat(JsonPath.<List<String>>read(missing, "$.errors[?(@.field == 'rolls')].message"))
        .containsExactly("Trường này là bắt buộc.");

    String unknownEnum =
        text(perform(photographer, post("/api/v1/orders"), "{\"serviceTier\":\"ABC\"}"));
    assertThat(JsonPath.<String>read(unknownEnum, "$.errors[0].message"))
        .isEqualTo("Giá trị không hợp lệ. Chấp nhận: STANDARD, EXPRESS.");

    String broken = text(perform(photographer, post("/api/v1/orders"), "{\"serviceTier\": "));
    assertThat(JsonPath.<String>read(broken, "$.detail"))
        .isEqualTo("Nội dung JSON không đúng định dạng.");
    assertThat(broken).doesNotContain("tools.jackson");
  }

  // ---------------------------------------------------------------- body mẫu

  private static String daysFromNow(int days) {
    return Instant.now().plus(days, ChronoUnit.DAYS).toString();
  }

  private static String profileJson(String name, String latitude, String longitude) {
    return """
        {"labName":"%s","description":"%s","addressLine":"12 Lê Lợi","district":"Quận 1",
         "province":"TP. Hồ Chí Minh","latitude":%s,"longitude":%s,"qcBufferHours":2}
        """
        .formatted(name, "Mô tả lab đủ dài. ".repeat(5), latitude, longitude);
  }

  private String packageJson(String surcharge, String options) {
    return """
        {"packageName":"Gói Biên %s","serviceTypeId":%d,"filmProcessId":%d,"filmFormatId":%d,
         "priceVnd":60000,"turnaroundDays":3,"pushPullAvailable":%s,
         "pushPullSurchargePerStopVnd":%s,"scanOptions":%s}
        """
        .formatted(
            UUID.randomUUID(),
            fixture.catalogId("service_types", "DEVELOPING"),
            processId,
            formatId,
            !"null".equals(surcharge),
            surcharge,
            options);
  }

  private void invalidMachine(
      String field,
      String code,
      String type,
      String capacity,
      String processes,
      String formats,
      String hours)
      throws Exception {
    invalid(
        field,
        owner,
        post(LAB + "/machines"),
        machineJson(code, type, capacity, processes, formats, hours));
  }

  private static String machineJson(
      String code, String type, String capacity, String processes, String formats, String hours) {
    return """
        {"machineCode":"%s","machineType":"%s","capacityPerHour":%s,"filmProcessIds":%s,
         "filmFormatIds":%s,"workingHours":%s}
        """
        .formatted(code, type, capacity, processes, formats, hours);
  }

  private static String incidentJson(String cause, String from, String expected) {
    return "{\"cause\":\"%s\",\"unavailableFrom\":\"%s\",\"expectedAvailableAt\":%s}"
        .formatted(cause, from, expected == null ? "null" : "\"" + expected + "\"");
  }

  private String roll(int exposures) {
    return """
        {"filmStockNameText":"Kodak Gold 200","filmFormatId":%d,"exposureCount":%d,
         "servicePackageId":%d}
        """
        .formatted(formatId, exposures, packageId);
  }

  /** Đơn tự mang phim, trả tại lab; {@code specialRequest} và {@code roll} là JSON thô. */
  private String orderJson(String tier, String specialRequest, String roll) {
    return """
        {"idempotencyKey":"%s","filmLabId":%d,"serviceTier":"%s",
         "filmHandoverMethod":"SELF_DROP_OFF","paymentMethod":"PAY_AT_LAB",
         "specialRequest":%s,"rolls":[%s]}
        """
        .formatted(UUID.randomUUID(), labId, tier, specialRequest, roll);
  }

  private String pickupJson(String phone, String start, String end) {
    return """
        {"idempotencyKey":"%s","filmLabId":%d,"serviceTier":"STANDARD",
         "filmHandoverMethod":"PICKUP","paymentMethod":"ONLINE",
         "customerAddressLine":"12 Lê Lợi","customerDistrict":"Quận 1",
         "customerProvince":"TP. Hồ Chí Minh","customerPhone":"%s",
         "pickupWindowStartAt":"%s","pickupWindowEndAt":"%s","rolls":[%s]}
        """
        .formatted(UUID.randomUUID(), labId, phone, start, end, roll(36));
  }

  private String dismissJson(String from, String to) {
    return """
        {"reporterAccountId":%d,"from":"%s","to":"%s","reason":"Báo cáo rác hàng loạt"}
        """
        .formatted(photographer.getId(), from, to);
  }

  /** Đơn PAY_AT_LAB đã được lab nhận ({@code AWAITING_FILM}). */
  private long acceptedOrder() throws Exception {
    MockHttpServletResponse created =
        perform(photographer, post("/api/v1/orders"), orderJson("STANDARD", "null", roll(36)));
    assertThat(created.getStatus()).isEqualTo(201);
    long id = ((Number) JsonPath.read(text(created), "$.id")).longValue();
    assertThat(perform(owner, post("/api/v1/lab/orders/" + id + "/accept"), null).getStatus())
        .isEqualTo(200);
    return id;
  }

  // ---------------------------------------------------------------- gửi và kiểm

  private void invalid(
      String field, UserAccount caller, MockHttpServletRequestBuilder request, String body)
      throws Exception {
    check(field, body, perform(caller, request, body));
  }

  private void invalidGet(String field, UserAccount caller, String url) throws Exception {
    check(field, url, perform(caller, get(URI.create(url))));
  }

  /** Part {@code data} (null = không gửi) + một ảnh {@code photos}, chủ lab gửi. */
  private void invalidPart(String field, String path, String data) throws Exception {
    invalidMultipart(field, owner, HttpMethod.POST, path, "photos", data);
  }

  private void invalidMultipart(
      String field, UserAccount caller, HttpMethod method, String path, String part, String data)
      throws Exception {
    MockMultipartHttpServletRequestBuilder request = multipart(method, path);
    request.file(image(part));
    if (data != null) {
      request.file(
          new MockMultipartFile(
              "data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes(StandardCharsets.UTF_8)));
    }
    check(field, path + " " + data, perform(caller, request));
  }

  /** Form multipart của domain ai: tham số {@code tên=giá trị} + file ảnh {@code file}. */
  private void invalidForm(String field, String path, String... params) throws Exception {
    MockMultipartHttpServletRequestBuilder request = multipart(path);
    request.file(image("file"));
    for (String param : params) {
      String[] pair = param.split("=", 2);
      request.param(pair[0], pair[1]);
    }
    check(field, path + " " + List.of(params), perform(photographer, request));
  }

  private static MockMultipartFile image(String part) throws Exception {
    return new MockMultipartFile(
        part, "anh.png", "image/png", TestImages.encode(TestImages.corners(), "png"));
  }

  private MockHttpServletResponse perform(
      UserAccount caller, MockHttpServletRequestBuilder request, String body) throws Exception {
    if (body != null) {
      request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
    return perform(caller, request);
  }

  private MockHttpServletResponse perform(
      UserAccount caller, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
    if (caller != null) {
      request.header(
          HttpHeaders.AUTHORIZATION,
          "Bearer "
              + jwtTokenProvider.generateAccessToken(
                  caller.getId(), caller.getEmail(), caller.getRole()));
    }
    return mockMvc.perform(request).andReturn().getResponse();
  }

  private void check(String field, String request, MockHttpServletResponse response)
      throws Exception {
    String body = text(response);
    boolean ok =
        response.getStatus() == 400
            && body.contains("\"errors\"")
            && "VALIDATION_ERROR".equals(JsonPath.read(body, "$.errorCode"))
            && JsonPath.<List<String>>read(body, "$.errors[*].field").contains(field);
    if (!ok) {
      failures.add(
          "CASE %s <- %s%n     => %d %s"
              .formatted(field, request.replace('\n', ' '), response.getStatus(), body));
    }
  }

  private void assertNoFailure() {
    assertThat(failures).as(String.join("\n", failures)).isEmpty();
  }

  private static String text(MockHttpServletResponse response) throws Exception {
    return response.getContentAsString(StandardCharsets.UTF_8);
  }
}
