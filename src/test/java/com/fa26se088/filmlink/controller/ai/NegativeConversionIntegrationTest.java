package com.fa26se088.filmlink.controller.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatMessage;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatOptions;
import com.fa26se088.filmlink.client.llm.LlmClient.ChatResult;
import com.fa26se088.filmlink.client.llm.LlmClientException;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.client.storage.StorageProperties;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.scheduler.FilmSimulationCleanupJob;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.ai.image.ImageCodec;
import com.fa26se088.filmlink.service.ai.negative.ColorBalance;
import com.fa26se088.filmlink.service.ai.negative.NegativeTestImages;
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
import java.time.Year;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Stream;
import org.apache.commons.imaging.Imaging;
import org.apache.commons.imaging.formats.jpeg.JpegImageMetadata;
import org.apache.commons.imaging.formats.tiff.constants.TiffTagConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * B1-10 (UC78, F-27, BR-72, BR-69, BR-70): chuyển âm bản → dương bản trên DB thật (schema test) và
 * storage local thư mục tạm. {@link LlmClient} được stub (không gọi Internet); {@link Clock} là mock
 * trả một thời điểm cố định để kiểm {@code expiresAt} và job dọn. Ảnh mẫu tự sinh.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NegativeConversionIntegrationTest {

  private static final String PATH = "/api/v1/ai/negative-conversions";
  private static final String DIR = "ai-negative-conversion";
  private static final String AI_JSON =
      "{\"temperature\":12,\"tint\":-4,\"explanation\":\"Giảm ám xanh lá, ấm nhẹ cho da.\"}";

  private static byte[] negC41Jpeg;
  private static byte[] negBwJpeg;
  private static byte[] positiveJpeg;
  private static byte[] slideJpeg;

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;
  @Autowired private StorageProperties storageProperties;
  @Autowired private FilmSimulationCleanupJob cleanupJob;

  @MockitoBean private Clock clock;
  @MockitoBean private LlmClient llmClient;

  private FilmLabFixture fixture;
  private UserAccount photographer;
  private UserAccount other;
  private volatile Instant now;

  @BeforeAll
  static void createImages() {
    BufferedImage positive = NegativeTestImages.positive(1200, 800);
    negC41Jpeg = NegativeTestImages.jpeg(NegativeTestImages.negC41(positive));
    negBwJpeg = NegativeTestImages.jpeg(NegativeTestImages.negBw(positive));
    positiveJpeg = NegativeTestImages.jpeg(positive);
    slideJpeg = NegativeTestImages.jpeg(NegativeTestImages.slideE6(positive));
  }

  @BeforeEach
  void setUp() {
    setNow(Instant.now().truncatedTo(ChronoUnit.SECONDS));
    when(clock.instant()).thenAnswer(invocation -> now);
    when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    when(clock.withZone(any())).thenAnswer(invocation -> Clock.fixed(now, invocation.getArgument(0)));
    when(llmClient.isAvailable()).thenReturn(true);
    when(llmClient.chatWithImage(anyList(), any(byte[].class), any(ChatOptions.class)))
        .thenReturn(new ChatResult(AI_JSON, "gpt-4o-mini", 150, 30));
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    other = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
  }

  @AfterEach
  void cleanUp() {
    for (UserAccount account : new UserAccount[] {photographer, other}) {
      jdbcTemplate
          .queryForList(
              "SELECT unnest(ARRAY[neutral_blob_key, suggested_blob_key, saved_blob_key])"
                  + " FROM negative_conversions WHERE account_id = ?",
              String.class,
              account.getId())
          .stream()
          .filter(key -> key != null)
          .forEach(storageClient::delete);
      jdbcTemplate.update("DELETE FROM negative_conversions WHERE account_id = ?", account.getId());
    }
    fixture.cleanUp();
  }

  @Test
  @DisplayName(
      "TC-F27-01 chuyển âm bản C-41, chấp nhận gợi ý, lưu: có watermark, EXIF/XMP, SHA-256")
  void tcF2701_convertAcceptSave() throws Exception {
    long start = System.nanoTime();
    String created =
        create(photographer, negC41Jpeg, "neg.jpg", "C41")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.filmType").value("C41"))
            .andExpect(jsonPath("$.frameDetected").value(true))
            .andExpect(jsonPath("$.balanceSource").value("AI"))
            .andExpect(jsonPath("$.messageCode").doesNotExist())
            .andExpect(jsonPath("$.suggestedBalance.temperature").value(12))
            .andExpect(jsonPath("$.suggestedBalance.tint").value(-4))
            .andExpect(jsonPath("$.suggestedBalance.explanation").value("Giảm ám xanh lá, ấm nhẹ cho da."))
            .andExpect(jsonPath("$.savedAt").doesNotExist())
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(Duration.ofNanos(System.nanoTime() - start).toMillis()).isLessThan(10_000);
    long id = id(created);
    assertThat(Instant.parse(JsonPath.read(created, "$.expiresAt")))
        .isEqualTo(now.plus(Duration.ofHours(24)));
    assertThat((String) JsonPath.read(created, "$.neutralUrl")).contains("signature=");
    assertThat((String) JsonPath.read(created, "$.suggestedUrl")).contains("signature=");
    assertThat(ImageCodec.sha256Hex(Files.readAllBytes(file(id, "neutral_blob_key"))))
        .isEqualTo(JsonPath.read(created, "$.invertedSha256"));

    // Chỉ gửi ảnh 512 px + câu lệnh cố định cho LLM, không gửi thông tin tài khoản.
    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<ChatMessage>> messages = ArgumentCaptor.forClass(List.class);
    ArgumentCaptor<byte[]> image = ArgumentCaptor.forClass(byte[].class);
    verify(llmClient).chatWithImage(messages.capture(), image.capture(), any(ChatOptions.class));
    BufferedImage sent = ImageCodec.decode(image.getValue());
    assertThat(Math.max(sent.getWidth(), sent.getHeight())).isEqualTo(512);
    for (ChatMessage message : messages.getValue()) {
      assertThat(message.content())
          .doesNotContain(photographer.getEmail())
          .doesNotContain(photographer.getFullName())
          .doesNotContain("account");
    }

    String saved =
        mockMvc
            .perform(
                post(PATH + "/" + id + "/save")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"temperature\":12,\"tint\":-4}")
                    .header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.savedBalance.temperature").value(12))
            .andExpect(jsonPath("$.savedBalance.tint").value(-4))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(Instant.parse(JsonPath.read(saved, "$.savedAt"))).isEqualTo(now);
    assertThat((String) JsonPath.read(saved, "$.savedUrl")).contains("signature=");
    byte[] savedBytes = Files.readAllBytes(file(id, "saved_blob_key"));
    assertThat(ImageCodec.sha256Hex(savedBytes)).isEqualTo(JsonPath.read(saved, "$.savedSha256"));

    // BR-69: EXIF Artist / Copyright, XMP dc:creator / dc:rights.
    JpegImageMetadata metadata = (JpegImageMetadata) Imaging.getMetadata(savedBytes);
    String holder = photographer.getFullName();
    assertThat(
            metadata.findExifValueWithExactMatch(TiffTagConstants.TIFF_TAG_ARTIST).getStringValue())
        .isEqualTo(holder);
    assertThat(
            metadata
                .findExifValueWithExactMatch(TiffTagConstants.TIFF_TAG_COPYRIGHT)
                .getStringValue())
        .isEqualTo("© " + Year.now(ZoneId.of("Asia/Ho_Chi_Minh")) + " " + holder);
    assertThat(Imaging.getXmpXml(savedBytes)).contains("<dc:creator>").contains(holder);

    // Watermark góc dưới phải: khác hẳn ảnh gợi ý cùng cân bằng; góc trên trái gần như giống.
    BufferedImage stamped = ImageCodec.decode(savedBytes);
    BufferedImage suggested = ImageCodec.decode(Files.readAllBytes(file(id, "suggested_blob_key")));
    int width = stamped.getWidth();
    int height = stamped.getHeight();
    assertThat(SimulationTestImages.meanAbsDiff(stamped, suggested, width - 260, height - 50, width - 10, height - 10))
        .isGreaterThan(8.0);
    assertThat(SimulationTestImages.meanAbsDiff(stamped, suggested, 0, 0, 300, 200)).isLessThan(3.0);

    // Danh sách bản đã lưu.
    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.content[0].id").value(id))
        .andExpect(jsonPath("$.content[0].savedSha256").value((String) JsonPath.read(saved, "$.savedSha256")));
  }

  @Test
  @DisplayName("TC-F27-01 thời gian xử lý ≤ 10 giây (LLM stub, ảnh 2048 px)")
  void tcF2701_withinTenSeconds() throws Exception {
    byte[] large =
        NegativeTestImages.jpeg(NegativeTestImages.negC41(NegativeTestImages.positive(2048, 1365)));
    long start = System.nanoTime();
    String body =
        create(photographer, large, "large.jpg", "C41")
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    long elapsed = Duration.ofNanos(System.nanoTime() - start).toMillis();

    assertThat(elapsed).isLessThan(10_000);
    assertThat(Math.max((int) JsonPath.read(body, "$.width"), (int) JsonPath.read(body, "$.height")))
        .isLessThanOrEqualTo(2048);
  }

  @Test
  @DisplayName("TC-F27-02 chuyển cùng âm bản hai lần: inverted_sha256 giống nhau")
  void tcF2702_sameNegativeSameInvertedSha() throws Exception {
    when(llmClient.chatWithImage(anyList(), any(byte[].class), any(ChatOptions.class)))
        .thenReturn(new ChatResult(AI_JSON, "gpt-4o-mini", 1, 1))
        .thenReturn(
            new ChatResult(
                "{\"temperature\":-30,\"tint\":20,\"explanation\":\"Lạnh hơn.\"}", "m", 1, 1));
    String first =
        create(photographer, negC41Jpeg, "a.jpg", "C41")
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String second =
        create(photographer, negC41Jpeg, "b.jpg", "C41")
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString();

    assertThat(id(second)).isNotEqualTo(id(first));
    String sha = JsonPath.read(first, "$.invertedSha256");
    assertThat((String) JsonPath.read(second, "$.invertedSha256")).isEqualTo(sha);
    byte[] firstNeutral = Files.readAllBytes(file(id(first), "neutral_blob_key"));
    byte[] secondNeutral = Files.readAllBytes(file(id(second), "neutral_blob_key"));
    assertThat(secondNeutral).isEqualTo(firstNeutral);
    assertThat(ImageCodec.sha256Hex(firstNeutral)).isEqualTo(sha);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT inverted_sha256 FROM negative_conversions WHERE id = ?",
                String.class,
                id(second)))
        .isEqualTo(sha);
    // Gợi ý khác nhau (bước sau đảo màu), ảnh đảo trung tính vẫn giống hệt.
    assertThat((int) JsonPath.read(second, "$.suggestedBalance.temperature")).isEqualTo(-30);
  }

  @Test
  @DisplayName("TC-F27-03 ảnh dương bản → 422 MSG43, không upload")
  void tcF2703_positiveRejected() throws Exception {
    long filesBefore = countFiles();
    long rowsBefore = countRows();

    create(photographer, positiveJpeg, "photo.jpg", "C41")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("AI_NOT_A_NEGATIVE"))
        .andExpect(jsonPath("$.messageCode").value("MSG43"));
    create(photographer, positiveJpeg, "photo.jpg", "BW")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.messageCode").value("MSG43"));

    assertThat(countFiles()).isEqualTo(filesBefore);
    assertThat(countRows()).isEqualTo(rowsBefore);
    verify(llmClient, never()).chatWithImage(anyList(), any(byte[].class), any(ChatOptions.class));
  }

  @Test
  @DisplayName("TC-F27-03 slide E-6 → 422 MSG43")
  void tcF2703_slideRejected() throws Exception {
    long filesBefore = countFiles();

    create(photographer, slideJpeg, "slide.jpg", "C41")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("AI_NOT_A_NEGATIVE"))
        .andExpect(jsonPath("$.messageCode").value("MSG43"));

    assertThat(countFiles()).isEqualTo(filesBefore);
  }

  @Test
  @DisplayName("TC-F27-03 TIFF 25 MB → 400 MSG08")
  void tcF2703_tooLargeTiffRejected() throws Exception {
    long filesBefore = countFiles();
    byte[] tooLarge = new byte[25 * 1024 * 1024];
    tooLarge[0] = 0x49;
    tooLarge[1] = 0x49;
    tooLarge[2] = 0x2A;

    create(photographer, tooLarge, "big.tif", "C41")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
        .andExpect(jsonPath("$.messageCode").value("MSG08"))
        .andExpect(jsonPath("$.field").value("file"));
    create(photographer, "plain text".getBytes(StandardCharsets.UTF_8), "a.txt", "C41")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.messageCode").value("MSG08"));
    create(photographer, negC41Jpeg, "neg.jpg", "E6")
        .andExpect(status().isBadRequest());

    assertThat(countFiles()).isEqualTo(filesBefore);
  }

  @Test
  @DisplayName("B1-10 LLM lỗi / timeout → AUTO_WHITE_BALANCE + MSG29, vẫn thành công (201)")
  void llmFailureFallsBackToGreyWorld() throws Exception {
    when(llmClient.chatWithImage(anyList(), any(byte[].class), any(ChatOptions.class)))
        .thenThrow(new LlmClientException("LLM call /chat/completions timed out"));

    create(photographer, negC41Jpeg, "neg.jpg", "C41")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.balanceSource").value("AUTO_WHITE_BALANCE"))
        .andExpect(jsonPath("$.messageCode").value("MSG29"))
        .andExpect(jsonPath("$.suggestedBalance.temperature").isNumber())
        .andExpect(jsonPath("$.neutralUrl").isString());

    when(llmClient.chatWithImage(anyList(), any(byte[].class), any(ChatOptions.class)))
        .thenReturn(new ChatResult("không phải JSON", "m", 1, 1));
    create(photographer, negC41Jpeg, "neg.jpg", "C41")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.balanceSource").value("AUTO_WHITE_BALANCE"))
        .andExpect(jsonPath("$.messageCode").value("MSG29"));

    when(llmClient.isAvailable()).thenReturn(false);
    create(photographer, negC41Jpeg, "neg.jpg", "C41")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.balanceSource").value("AUTO_WHITE_BALANCE"))
        .andExpect(jsonPath("$.messageCode").value("MSG29"));
  }

  @Test
  @DisplayName("B1-10 âm bản B&W → NOT_APPLICABLE, không gọi LLM")
  void blackAndWhiteDoesNotCallLlm() throws Exception {
    String body =
        create(photographer, negBwJpeg, "bw.jpg", "BW")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.filmType").value("BW"))
            .andExpect(jsonPath("$.balanceSource").value("NOT_APPLICABLE"))
            .andExpect(jsonPath("$.messageCode").doesNotExist())
            .andExpect(jsonPath("$.suggestedBalance.temperature").value(0))
            .andExpect(jsonPath("$.suggestedBalance.tint").value(0))
            .andReturn()
            .getResponse()
            .getContentAsString();

    verify(llmClient, never()).chatWithImage(anyList(), any(byte[].class), any(ChatOptions.class));
    BufferedImage neutral = ImageCodec.decode(Files.readAllBytes(file(id(body), "neutral_blob_key")));
    int p = neutral.getRGB(neutral.getWidth() / 2, neutral.getHeight() / 3);
    assertThat(Math.abs((p >> 16 & 0xFF) - (p & 0xFF))).isLessThanOrEqualTo(3);
  }

  @Test
  @DisplayName("B1-10 nhận TIFF hợp lệ")
  void acceptsValidTiff() throws Exception {
    byte[] tiff =
        NegativeTestImages.tiff(NegativeTestImages.negC41(NegativeTestImages.positive(900, 600)));

    create(photographer, tiff, "neg.tif", "C41")
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.balanceSource").value("AI"))
        .andExpect(jsonPath("$.frameDetected").value(true));
  }

  @Test
  @DisplayName("B1-10 xem / lưu bản của người khác → 404; quá hạn chưa lưu → 410")
  void ownershipAndExpiry() throws Exception {
    long id = id(createdBody(photographer));

    mockMvc
        .perform(get(PATH + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(id));
    mockMvc
        .perform(get(PATH + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(other)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("AI_NEGATIVE_CONVERSION_NOT_FOUND"));
    save(other, id, 0, 0)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("AI_NEGATIVE_CONVERSION_NOT_FOUND"));
    mockMvc
        .perform(get(PATH + "/999999999").header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isNotFound());
    mockMvc.perform(get(PATH + "/" + id)).andExpect(status().isUnauthorized());

    setNow(now.plus(Duration.ofHours(24)).plusSeconds(1));
    mockMvc
        .perform(get(PATH + "/" + id).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isGone())
        .andExpect(jsonPath("$.errorCode").value("AI_NEGATIVE_CONVERSION_EXPIRED"));
    save(photographer, id, 0, 0)
        .andExpect(status().isGone())
        .andExpect(jsonPath("$.errorCode").value("AI_NEGATIVE_CONVERSION_EXPIRED"));
  }

  @Test
  @DisplayName("B1-10 lưu lần hai ghi đè bản trước (xoá file cũ), giá trị ngoài khoảng được kẹp")
  void saveTwiceOverwrites() throws Exception {
    long id = id(createdBody(photographer));
    save(photographer, id, 12, -4).andExpect(status().isOk());
    Path firstSaved = file(id, "saved_blob_key");

    save(photographer, id, 250, -300)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.savedBalance.temperature").value(100))
        .andExpect(jsonPath("$.savedBalance.tint").value(-100));

    Path secondSaved = file(id, "saved_blob_key");
    assertThat(secondSaved).isNotEqualTo(firstSaved).exists();
    assertThat(firstSaved).doesNotExist();
    assertThat(ColorBalance.clamp(250, -300)).isEqualTo(new ColorBalance.Values(100, -100));
  }

  @Test
  @DisplayName("B1-10 job dọn: chưa lưu bị xoá, đã lưu chỉ mất file tạm")
  void cleanupJobDeletesUnsavedAndTrimsSaved() throws Exception {
    long unsavedId = id(createdBody(photographer));
    long savedId = id(createdBody(photographer));
    save(photographer, savedId, 5, 5).andExpect(status().isOk());
    Path unsavedNeutral = file(unsavedId, "neutral_blob_key");
    Path unsavedSuggested = file(unsavedId, "suggested_blob_key");
    Path savedNeutral = file(savedId, "neutral_blob_key");
    Path savedSuggested = file(savedId, "suggested_blob_key");
    Path savedFile = file(savedId, "saved_blob_key");
    setNow(now.plus(Duration.ofHours(2)));
    long freshId = id(createdBody(photographer));
    Path freshNeutral = file(freshId, "neutral_blob_key");

    setNow(now.plus(Duration.ofHours(23)));
    cleanupJob.run();
    cleanupJob.run();

    assertThat(countRows("WHERE id = " + unsavedId)).isZero();
    assertThat(unsavedNeutral).doesNotExist();
    assertThat(unsavedSuggested).doesNotExist();
    assertThat(countRows("WHERE id = " + savedId + " AND neutral_blob_key IS NULL"
        + " AND suggested_blob_key IS NULL AND saved_blob_key IS NOT NULL")).isOne();
    assertThat(savedNeutral).doesNotExist();
    assertThat(savedSuggested).doesNotExist();
    assertThat(savedFile).exists();
    assertThat(freshNeutral).exists();

    mockMvc
        .perform(get(PATH + "/" + savedId).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.neutralUrl").doesNotExist())
        .andExpect(jsonPath("$.suggestedUrl").doesNotExist())
        .andExpect(jsonPath("$.savedUrl").isString());
  }

  private void setNow(Instant instant) {
    now = instant;
  }

  private String createdBody(UserAccount account) throws Exception {
    return create(account, negC41Jpeg, "neg.jpg", "C41")
        .andExpect(status().isCreated())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  private ResultActions create(UserAccount account, byte[] content, String name, String filmType)
      throws Exception {
    return mockMvc.perform(
        multipart(PATH)
            .file(new MockMultipartFile("file", name, "application/octet-stream", content))
            .param("filmType", filmType)
            .header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  private ResultActions save(UserAccount account, long id, int temperature, int tint)
      throws Exception {
    return mockMvc.perform(
        post(PATH + "/" + id + "/save")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"temperature\":" + temperature + ",\"tint\":" + tint + "}")
            .header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  private static long id(String body) {
    return ((Number) JsonPath.read(body, "$.id")).longValue();
  }

  private Path storageRoot() {
    return Path.of(storageProperties.local().rootDir()).toAbsolutePath().normalize();
  }

  private Path file(long id, String column) {
    String blobKey =
        jdbcTemplate.queryForObject(
            "SELECT " + column + " FROM negative_conversions WHERE id = ?", String.class, id);
    return storageRoot().resolve(blobKey);
  }

  private long countFiles() throws IOException {
    Path dir = storageRoot().resolve(DIR);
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
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM negative_conversions " + where, Long.class);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
