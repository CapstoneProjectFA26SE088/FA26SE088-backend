package com.fa26se088.filmlink.controller.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StorageProperties;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.repository.ai.FilmStockSimulationProfileRepository;
import com.fa26se088.filmlink.scheduler.FilmSimulationCleanupJob;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.ai.image.FormatPreset;
import com.fa26se088.filmlink.service.ai.image.GrainOps;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.simulation.FilmSimulationRenderer;
import com.fa26se088.filmlink.service.ai.simulation.FilmStockProfile;
import com.fa26se088.filmlink.service.ai.simulation.FilmStockProfileParser;
import com.fa26se088.filmlink.service.ai.simulation.SimulationTestImages;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * B1-08 (UC76, F-25, BR-70, BR-67): giả lập kết quả film trên DB thật (schema test) và storage local
 * thư mục tạm. {@link Clock} là mock trả một thời điểm cố định để kiểm {@code expiresAt}. Ảnh mẫu
 * tự sinh (gradient + khối màu 3000×2000).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FilmSimulationIntegrationTest {

  private static final String PATH = "/api/v1/ai/simulations";
  private static final String SIMULATION_DIR = "ai-simulation";

  private static byte[] photoJpeg;

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private StorageProperties storageProperties;
  @Autowired private FilmStockSimulationProfileRepository profileRepository;
  @Autowired private FilmSimulationCleanupJob cleanupJob;

  @MockitoBean private Clock clock;

  private FilmLabFixture fixture;
  private UserAccount photographer;
  private UserAccount otherPhotographer;
  private Instant now;
  private long portraId;
  private long fomapanId;

  @BeforeAll
  static void createPhoto() {
    photoJpeg = SimulationTestImages.jpeg(SimulationTestImages.gradientWithBlocks(3000, 2000));
  }

  @BeforeEach
  void setUp() {
    now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    when(clock.instant()).thenReturn(now);
    when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    otherPhotographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    portraId = stockId("Portra 400", "Kodak");
    fomapanId = stockId("Fomapan 100", "Foma");
  }

  @AfterEach
  void cleanUp() {
    for (UserAccount account : new UserAccount[] {photographer, otherPhotographer}) {
      jdbcTemplate
          .queryForList(
              "SELECT preview_blob_key FROM film_simulations WHERE account_id = ?",
              String.class,
              account.getId())
          .forEach(storageClient::delete);
      jdbcTemplate.update("DELETE FROM film_simulations WHERE account_id = ?", account.getId());
    }
    fixture.cleanUp();
  }

  @Test
  @DisplayName(
      "TC-F25-01 giả lập Portra 400, 35mm, push +1: 201 trong 5 giây, ảnh ≤ 2048 px có nhãn,"
          + " hết hạn sau 24 giờ")
  void tcF2501_portraPushOne() throws Exception {
    long start = System.nanoTime();
    String body =
        create(photographer, photoJpeg, portraId, "35MM", 1)
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.filmStockId").value(portraId))
            .andExpect(jsonPath("$.filmStockName").value("Kodak Portra 400"))
            .andExpect(jsonPath("$.formatPreset").value("35MM"))
            .andExpect(jsonPath("$.pushPullStops").value(1))
            .andExpect(jsonPath("$.widthPx").value(2048))
            .andExpect(jsonPath("$.heightPx").value(1365))
            .andExpect(
                jsonPath("$.notice")
                    .value(
                        "Ảnh giả lập Kodak Portra 400. Kết quả thật của lab có thể khác. Ảnh xem"
                            + " trước sẽ bị xoá sau 24 giờ."))
            .andReturn()
            .getResponse()
            .getContentAsString();
    long elapsedMs = Duration.ofNanos(System.nanoTime() - start).toMillis();

    assertThat(elapsedMs).isLessThan(5_000);
    assertThat(Instant.parse(JsonPath.read(body, "$.expiresAt")))
        .isEqualTo(now.plus(Duration.ofHours(24)));
    assertThat((String) JsonPath.read(body, "$.previewUrl")).contains("signature=");
    long id = ((Number) JsonPath.read(body, "$.id")).longValue();
    Path stored = storedFile(id);
    assertThat(stored).exists();
    byte[] bytes = Files.readAllBytes(stored);
    assertThat(ImageCodec.sha256Hex(bytes)).isEqualTo(JsonPath.read(body, "$.outputSha256"));

    // Nhãn: góc dưới trái khác hẳn ảnh cùng tham số nhưng không nhãn; góc trên phải giống.
    BufferedImage labelled = ImageCodec.decode(bytes);
    BufferedImage plain = ImageCodec.decode(ImageCodec.encodeJpeg(renderWithoutLabel(1), 0.9));
    int height = labelled.getHeight();
    assertThat(SimulationTestImages.meanAbsDiff(labelled, plain, 0, height - 80, 300, height))
        .isGreaterThan(20.0);
    assertThat(SimulationTestImages.meanAbsDiff(labelled, plain, 1700, 0, 2048, 300))
        .isLessThan(1.0);
  }

  @Test
  @DisplayName("TC-F25-02 cùng request hai lần cho hai ảnh giống hệt từng byte")
  void tcF2502_sameRequestSameBytes() throws Exception {
    String first =
        create(photographer, photoJpeg, portraId, "35MM", 1)
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String second =
        create(photographer, photoJpeg, portraId, "35MM", 1)
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

    long firstId = ((Number) JsonPath.read(first, "$.id")).longValue();
    long secondId = ((Number) JsonPath.read(second, "$.id")).longValue();
    assertThat(secondId).isNotEqualTo(firstId);
    String sha = JsonPath.read(first, "$.outputSha256");
    assertThat((String) JsonPath.read(second, "$.outputSha256")).isEqualTo(sha);
    byte[] firstBytes = Files.readAllBytes(storedFile(firstId));
    byte[] secondBytes = Files.readAllBytes(storedFile(secondId));
    assertThat(secondBytes).isEqualTo(firstBytes);
    assertThat(ImageCodec.sha256Hex(firstBytes)).isEqualTo(sha);
  }

  @Test
  @DisplayName(
      "TC-F25-03 dòng phim không có hồ sơ và push +3 đều bị từ chối MSG41 (422), không lưu file")
  void tcF2503_rejectedWithoutStoringFiles() throws Exception {
    long filesBefore = countSimulationFiles();
    long rowsBefore = countRows();

    create(photographer, photoJpeg, fomapanId, "35MM", 0)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("AI_SIMULATION_NOT_AVAILABLE"))
        .andExpect(jsonPath("$.messageCode").value("MSG41"))
        .andExpect(
            jsonPath("$.detail")
                .value(
                    "Foma Fomapan 100 chưa giả lập được, hoặc push/pull nằm ngoài −1 đến +2"
                        + " stop."));
    create(photographer, photoJpeg, portraId, "35MM", 3)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("AI_SIMULATION_NOT_AVAILABLE"))
        .andExpect(jsonPath("$.messageCode").value("MSG41"));
    create(photographer, photoJpeg, portraId, "35MM", -2)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.messageCode").value("MSG41"));

    assertThat(countSimulationFiles()).isEqualTo(filesBefore);
    assertThat(countRows()).isEqualTo(rowsBefore);
  }

  @Test
  @DisplayName("B1-08 file không phải ảnh hoặc > 10 MB → 400 MSG08")
  void invalidFileRejectedWithMsg08() throws Exception {
    long filesBefore = countSimulationFiles();
    byte[] tooLarge = new byte[10 * 1024 * 1024 + 1];
    tooLarge[0] = (byte) 0xFF;
    tooLarge[1] = (byte) 0xD8;
    tooLarge[2] = (byte) 0xFF;

    create(photographer, "plain text".getBytes(StandardCharsets.UTF_8), portraId, "35MM", 0)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.messageCode").value("MSG08"))
        .andExpect(jsonPath("$.field").value("file"));
    create(photographer, tooLarge, portraId, "35MM", 0)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.messageCode").value("MSG08"));
    create(photographer, photoJpeg, portraId, "110", 0)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.field").value("formatPreset"));

    assertThat(countSimulationFiles()).isEqualTo(filesBefore);
  }

  @Test
  @DisplayName("B1-08 xem giả lập của người khác → 404")
  void otherUsersSimulationIsNotFound() throws Exception {
    long id = createdId(photographer, photoJpeg, portraId, "120_66", 0);

    mockMvc
        .perform(get(PATH + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.formatPreset").value("120_66"))
        .andExpect(jsonPath("$.widthPx").value(1365))
        .andExpect(jsonPath("$.heightPx").value(1365));
    mockMvc
        .perform(get(PATH + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(otherPhotographer)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("AI_SIMULATION_NOT_FOUND"));
  }

  @Test
  @DisplayName("B1-08 giả lập quá 24 giờ → 410")
  void expiredSimulationIsGone() throws Exception {
    long id = createdId(photographer, photoJpeg, portraId, "35MM", 0);
    when(clock.instant()).thenReturn(now.plus(Duration.ofHours(24)).plusSeconds(1));

    mockMvc
        .perform(get(PATH + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isGone())
        .andExpect(jsonPath("$.errorCode").value("AI_SIMULATION_EXPIRED"))
        .andExpect(jsonPath("$.detail").value("Ảnh giả lập đã hết hạn sau 24 giờ. Hãy tạo lại."));
  }

  @Test
  @DisplayName("B1-08 job dọn xoá blob và dòng quá hạn, không đụng bản còn hạn")
  void cleanupJobDeletesOnlyExpired() throws Exception {
    byte[] png = SimulationTestImages.png(SimulationTestImages.gradientWithBlocks(1200, 800));
    long expiredId = createdId(photographer, png, portraId, "35MM", 0);
    when(clock.instant()).thenReturn(now.plus(Duration.ofHours(2)));
    long freshId = createdId(photographer, photoJpeg, portraId, "120_67", -1);
    Path expiredFile = storedFile(expiredId);
    Path freshFile = storedFile(freshId);

    when(clock.instant()).thenReturn(now.plus(Duration.ofHours(25)));
    cleanupJob.run();
    cleanupJob.run();

    assertThat(expiredFile).doesNotExist();
    assertThat(countRows("WHERE id = " + expiredId)).isZero();
    assertThat(freshFile).exists();
    assertThat(countRows("WHERE id = " + freshId)).isOne();
  }

  @Test
  @DisplayName("B1-08 GET film-stocks trả đúng 10 dòng phim có hồ sơ, không có Fomapan 100")
  void filmStocksListsTenProfiles() throws Exception {
    mockMvc
        .perform(
            get(PATH + "/film-stocks").header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(10)))
        .andExpect(jsonPath("$[*].stockName", hasItem("Portra 400")))
        .andExpect(jsonPath("$[*].stockName", hasItem("Tri-X 400")))
        .andExpect(jsonPath("$[*].stockName", not(hasItem("Fomapan 100"))))
        .andExpect(jsonPath("$[?(@.stockName == 'Tri-X 400')].monochrome", hasItem(true)))
        .andExpect(jsonPath("$[?(@.stockName == 'Portra 400')].monochrome", hasItem(false)));
  }

  private BufferedImage renderWithoutLabel(int stops) {
    FilmStockProfile profile =
        FilmStockProfileParser.parse(
                profileRepository.findByFilmStockId(portraId).orElseThrow().getProfile())
            .orElseThrow();
    long seed =
        GrainOps.seed(ImageCodec.sha256Hex(photoJpeg), portraId, 1, FormatPreset.F35MM.code(), stops);
    return FilmSimulationRenderer.render(
        ImageCodec.decode(photoJpeg), profile, FormatPreset.F35MM, stops, seed, null);
  }

  private ResultActions create(
      UserAccount account, byte[] content, long filmStockId, String preset, int stops)
      throws Exception {
    return mockMvc.perform(
        multipart(PATH)
            .file(new MockMultipartFile("file", "photo.jpg", "image/jpeg", content))
            .param("filmStockId", String.valueOf(filmStockId))
            .param("formatPreset", preset)
            .param("pushPullStops", String.valueOf(stops))
            .header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  private long createdId(
      UserAccount account, byte[] content, long filmStockId, String preset, int stops)
      throws Exception {
    String body =
        create(account, content, filmStockId, preset, stops)
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    return ((Number) JsonPath.read(body, "$.id")).longValue();
  }

  private Path storageRoot() {
    return Path.of(storageProperties.local().rootDir()).toAbsolutePath().normalize();
  }

  private Path storedFile(long simulationId) {
    String blobKey =
        jdbcTemplate.queryForObject(
            "SELECT preview_blob_key FROM film_simulations WHERE id = ?", String.class, simulationId);
    return storageRoot().resolve(blobKey);
  }

  private long countSimulationFiles() throws IOException {
    Path dir = storageRoot().resolve(SIMULATION_DIR);
    if (!Files.exists(dir)) {
      return 0;
    }
    try (Stream<Path> files = Files.walk(dir)) {
      return files.filter(Files::isRegularFile).count();
    }
  }

  private long countRows() {
    return countRows("");
  }

  private long countRows(String where) {
    return jdbcTemplate.queryForObject("SELECT count(*) FROM film_simulations " + where, Long.class);
  }

  private long stockId(String stockName, String manufacturer) {
    return jdbcTemplate.queryForObject(
        "SELECT id FROM film_stocks WHERE stock_name = ? AND manufacturer = ?",
        Long.class,
        stockName,
        manufacturer);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
