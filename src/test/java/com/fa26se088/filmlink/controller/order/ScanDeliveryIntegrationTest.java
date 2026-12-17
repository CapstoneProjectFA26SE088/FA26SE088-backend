package com.fa26se088.filmlink.controller.order;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier;
import com.fa26se088.filmlink.client.storage.FullResolutionLinkVerifier.LinkVerification;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.notification.enums.NotificationType;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.machine.CapacitySchedulingService;
import com.fa26se088.filmlink.service.machine.ScheduleChangeService;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.jayway.jsonpath.JsonPath;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.apache.commons.imaging.Imaging;
import org.apache.commons.imaging.formats.jpeg.JpegImageMetadata;
import org.apache.commons.imaging.formats.tiff.constants.TiffTagConstants;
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
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * SPEC-01 T-10 (UC26, UC28, BR-08, F-15) trên DB thật (schema test): lab upload ảnh xem trước, gửi
 * link file gốc, giao scan; Photographer xem Digital Film Archive.
 *
 * <p>Đơn được dựng qua API như {@code OrderProcessingStageIntegrationTest} rồi ghi đủ công đoạn tới
 * QC. {@link FullResolutionLinkVerifier} được mock (không gọi Internet); storage là bản local trong
 * thư mục tạm.
 *
 * <p>Dọn dữ liệu: file trong storage và {@code scan_files}, {@code archive_rolls} trước {@code
 * film_rolls}; các bảng append-only tạm tắt trigger trong cùng transaction với câu DELETE.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ScanDeliveryIntegrationTest {

  private static final String ORDERS_PATH = "/api/v1/orders";
  private static final String LAB_ORDERS_PATH = "/api/v1/lab/orders";
  private static final String ARCHIVE_PATH = "/api/v1/me/archive";
  private static final List<String> NEXT_STAGES =
      List.of("DEVELOPING", "WASHING", "DRYING", "SCANNING", "QC");

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private NotificationService notificationService;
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
    labId = createReadyLab(owner, "Lab Scan");
    package135Id = readyPackage(labId);
    when(fullResolutionLinkVerifier.verify(anyString())).thenReturn(LinkVerification.ok());
  }

  @AfterEach
  void cleanUp() {
    for (Long id : labIds) {
      String orderIds = "SELECT id FROM service_orders WHERE film_lab_id = " + id;
      String rollIds = "SELECT id FROM film_rolls WHERE service_order_id IN (" + orderIds + ")";
      jdbcTemplate
          .queryForList(
              "SELECT blob_key FROM scan_files WHERE film_roll_id IN (" + rollIds + ")",
              String.class)
          .forEach(storageClient::delete);
      jdbcTemplate.update("DELETE FROM scan_files WHERE film_roll_id IN (" + rollIds + ")");
      jdbcTemplate.update("DELETE FROM archive_rolls WHERE film_roll_id IN (" + rollIds + ")");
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
      jdbcTemplate.update("DELETE FROM film_rolls WHERE service_order_id IN (" + orderIds + ")");
      jdbcTemplate.update("DELETE FROM service_orders WHERE film_lab_id = ?", id);
    }
    labIds.clear();
    fixture.cleanUp();
  }

  // --- Must ---

  /**
   * TC-F15-01 (UC26, UC28, BR-08): đơn ở QC, 2 cuộn; upload 72 ảnh (36/cuộn, mỗi cuộn 2 request
   * 20 + 16 file) và 2 link hợp lệ; giao scan. Kỳ vọng: {@code READY_FOR_HANDOVER}; archive của
   * Photographer có 2 cuộn; ảnh xem trước tải được qua link ký, đúng checksum.
   */
  @Test
  @DisplayName("TC-F15-01 UC26 upload 72 previews + 2 links, deliver -> READY_FOR_HANDOVER, archive has 2 rolls")
  void tcF1501_uploadPreviewsAndDeliver() throws Exception {
    long orderId = createOrderAtQc(photographer, 2);
    List<Long> rolls = rollIds(orderId);
    byte[] firstPreview = jpeg(320, 213, 1);

    for (Long rollId : rolls) {
      List<byte[]> batch1 = new ArrayList<>();
      batch1.add(firstPreview);
      for (int i = 1; i < 20; i++) {
        batch1.add(jpeg(32, 24, i));
      }
      uploadScans(owner, orderId, rollId, batch1)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$", hasSize(20)));
      List<byte[]> batch2 = new ArrayList<>();
      for (int i = 0; i < 16; i++) {
        batch2.add(jpeg(24, 32, 100 + i));
      }
      uploadScans(owner, orderId, rollId, batch2)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$", hasSize(36)))
          .andExpect(jsonPath("$[35].frameNumber").value(36))
          .andExpect(jsonPath("$[0].url", notNullValue()));
      setLink(owner, orderId, rollId, "https://drive.example.com/roll-" + rollId)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.id").value(rollId))
          .andExpect(jsonPath("$.previewScanCount").value(36))
          .andExpect(jsonPath("$.fullResolutionLink").value("https://drive.example.com/roll-" + rollId));
    }
    assertThat(scanCount(orderId)).isEqualTo(72);

    deliver(owner, orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("READY_FOR_HANDOVER"))
        .andExpect(jsonPath("$.rolls[0].previewScanCount").value(36))
        .andExpect(jsonPath("$.rolls[1].fullResolutionLink", notNullValue()));
    assertThat(statusOf(orderId)).isEqualTo("READY_FOR_HANDOVER");

    String list =
        mockMvc
            .perform(get(ARCHIVE_PATH).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2))
            .andExpect(jsonPath("$.size").value(20))
            .andExpect(jsonPath("$.content[0].orderCode").value(orderCode(orderId)))
            .andExpect(jsonPath("$.content[0].labName").value("Lab Scan"))
            .andExpect(jsonPath("$.content[0].filmStockName").value("Kodak Gold 200"))
            .andExpect(jsonPath("$.content[0].filmFormatName").value("35mm"))
            .andExpect(jsonPath("$.content[0].previewCount").value(36))
            .andExpect(jsonPath("$.content[0].deliveredAt", notNullValue()))
            .andExpect(jsonPath("$.content[1].previewCount").value(36))
            .andExpect(jsonPath("$.content[1].coverPreviewUrl", notNullValue()))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);

    // Ảnh bìa = khung 1 của cuộn, tải được qua link ký. BR-69: file đã đóng dấu nên khác byte
    // gốc; checksum lưu là hash của file tải về.
    String coverUrl = JsonPath.read(list, "$.content[0].coverPreviewUrl");
    byte[] downloaded = download(coverUrl);
    assertThat(downloaded).isNotEqualTo(firstPreview);

    long archiveRollId = ((Number) JsonPath.read(list, "$.content[0].archiveRollId")).longValue();
    String detail =
        getArchiveRoll(photographer, archiveRollId)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.previews", hasSize(36)))
            .andExpect(jsonPath("$.previews[0].frameNumber").value(1))
            .andExpect(jsonPath("$.previews[0].widthPx").value(320))
            .andExpect(jsonPath("$.previews[0].heightPx").value(213))
            .andExpect(jsonPath("$.previews[0].checksumSha256").value(sha256(downloaded)))
            .andExpect(jsonPath("$.fullResolutionLink", containsString("https://drive.example.com/roll-")))
            .andExpect(jsonPath("$.linkVerifiedAt", notNullValue()))
            .andExpect(jsonPath("$.orderCode").value(orderCode(orderId)))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    String lastUrl = JsonPath.read(detail, "$.previews[35].url");
    assertThat(download(lastUrl)).isNotEmpty();
  }

  /**
   * TC-F15-04 (BR-69, F-15): đơn IN_PROCESSING của Photographer "Nguyễn An"; lab upload một JPG xem
   * trước; Photographer tải ảnh từ archive. Kỳ vọng: có watermark nhìn thấy (góc dưới phải đổi),
   * EXIF Artist/Copyright và XMP dc:creator/dc:rights mang tên Nguyễn An, SHA-256 đã lưu bằng hash
   * của file tải về, có thời điểm upload.
   */
  @Test
  @DisplayName(
      "TC-F15-04 ảnh tải từ archive có watermark, metadata Nguyễn An, SHA-256 khớp, có thời điểm"
          + " upload")
  void tcF1504_previewCarriesCopyrightEvidence() throws Exception {
    photographer.setFullName("Nguyễn An");
    userAccountRepository.save(photographer);
    long orderId = createOrderAtQc(photographer, 1);
    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
    long rollId = rollIds(orderId).get(0);
    byte[] original = grayJpeg(800, 600);

    uploadScans(owner, orderId, rollId, List.of(original))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].createdAt", notNullValue()));
    setLink(owner, orderId, rollId, "https://drive.example.com/an").andExpect(status().isOk());
    deliver(owner, orderId).andExpect(status().isOk());

    long archiveRollId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM archive_rolls WHERE film_roll_id = ?", Long.class, rollId);
    String detail =
        getArchiveRoll(photographer, archiveRollId)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.previews", hasSize(1)))
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    String url = JsonPath.read(detail, "$.previews[0].url");
    String checksum = JsonPath.read(detail, "$.previews[0].checksumSha256");
    Object createdAt = JsonPath.read(detail, "$.previews[0].createdAt");
    byte[] downloaded = download(url);

    // SHA-256 đã lưu = hash của đúng file tải về; có thời điểm upload.
    assertThat(checksum).isEqualTo(sha256(downloaded));
    assertThat(createdAt).isNotNull();
    assertThat(((Number) JsonPath.read(detail, "$.previews[0].sizeBytes")).intValue())
        .isEqualTo(downloaded.length);

    // Watermark nhìn thấy: góc dưới phải đổi rõ, kích thước giữ nguyên.
    BufferedImage before = ImageIO.read(new ByteArrayInputStream(original));
    BufferedImage after = ImageIO.read(new ByteArrayInputStream(downloaded));
    assertThat(after.getWidth()).isEqualTo(800);
    assertThat(after.getHeight()).isEqualTo(600);
    assertThat(changedPixels(before, after, 400, 510, 800, 600)).isGreaterThan(500);

    // EXIF + XMP tác giả, chuỗi có dấu.
    String year = String.valueOf(java.time.Year.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")));
    JpegImageMetadata metadata = (JpegImageMetadata) Imaging.getMetadata(downloaded);
    assertThat(
            metadata.findExifValueWithExactMatch(TiffTagConstants.TIFF_TAG_ARTIST).getStringValue())
        .isEqualTo("Nguyễn An");
    assertThat(
            metadata
                .findExifValueWithExactMatch(TiffTagConstants.TIFF_TAG_COPYRIGHT)
                .getStringValue())
        .isEqualTo("© " + year + " Nguyễn An");
    String xmp = Imaging.getXmpXml(downloaded);
    assertThat(xmp)
        .contains("<dc:creator><rdf:Seq><rdf:li>Nguyễn An</rdf:li></rdf:Seq></dc:creator>")
        .contains("<rdf:li xml:lang=\"x-default\">© " + year + " Nguyễn An</rdf:li>");
  }

  /**
   * TC-SM05-12 (UC26): đơn {@code IN_PROCESSING} ở QC, ảnh xem trước + link đã gửi, không còn nợ →
   * {@code READY_FOR_HANDOVER}; ghi {@code delivered_at}, audit, báo Photographer.
   */
  @Test
  @DisplayName("TC-SM05-12 UC26 scans delivered, nothing owed -> READY_FOR_HANDOVER")
  void tcSm0512_deliverScans() throws Exception {
    long orderId = createOrderAtQc(photographer, 1);
    long rollId = rollIds(orderId).get(0);
    uploadScans(owner, orderId, rollId, List.of(jpeg(16, 16, 1), jpeg(16, 16, 2)))
        .andExpect(status().isOk());
    setLink(owner, orderId, rollId, "https://drive.example.com/a").andExpect(status().isOk());
    Timestamp linkTime =
        jdbcTemplate.queryForObject(
            "SELECT link_verified_at FROM archive_rolls WHERE film_roll_id = ?",
            Timestamp.class,
            rollId);
    clearInvocations(notificationService);

    deliver(owner, orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("READY_FOR_HANDOVER"));

    assertThat(statusOf(orderId)).isEqualTo("READY_FOR_HANDOVER");
    Timestamp deliveredAt =
        jdbcTemplate.queryForObject(
            "SELECT delivered_at FROM archive_rolls WHERE film_roll_id = ?", Timestamp.class, rollId);
    assertThat(deliveredAt).isAfterOrEqualTo(linkTime);
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT before_data ->> 'status' AS before_status, after_data ->> 'status' AS after_status,"
                + " after_data ->> 'previewScanCount' AS previews"
                + " FROM audit_logs WHERE action = 'ORDER_SCANS_DELIVERED' AND target_id = ?"
                + " AND actor_account_id = ?",
            orderId,
            owner.getId());
    assertThat(audit.get("before_status")).isEqualTo("IN_PROCESSING");
    assertThat(audit.get("after_status")).isEqualTo("READY_FOR_HANDOVER");
    assertThat(audit.get("previews")).isEqualTo("2");
    verify(notificationService)
        .notify(
            eq(photographer.getId()),
            eq(NotificationType.ORDER_STATUS),
            eq("Đơn " + orderCode(orderId) + " đã có ảnh scan"),
            any(),
            any());

    // Giao lần hai → 409.
    deliver(owner, orderId)
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ORDER_STATUS_CONFLICT"));
  }

  // --- Giao scan: lỗi ---

  @Test
  void deliver_beforeQc_returns422() throws Exception {
    long orderId = createOrderInProcessing(photographer, 1);
    long rollId = rollIds(orderId).get(0);
    uploadScans(owner, orderId, rollId, List.of(jpeg(16, 16, 1))).andExpect(status().isOk());
    setLink(owner, orderId, rollId, "https://drive.example.com/a").andExpect(status().isOk());

    deliver(owner, orderId)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ORDER_STAGE_OUT_OF_ORDER"))
        .andExpect(jsonPath("$.currentStage").value("RECEIVED"))
        .andExpect(jsonPath("$.detail", containsString("QC")));

    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
  }

  /** Cuộn 1 thiếu link, cuộn 2 thiếu ảnh → 422 liệt kê cả hai. */
  @Test
  void deliver_missingPreviewOrLink_returns422ListingRolls() throws Exception {
    long orderId = createOrderAtQc(photographer, 2);
    List<Long> rolls = rollIds(orderId);
    uploadScans(owner, orderId, rolls.get(0), List.of(jpeg(16, 16, 1))).andExpect(status().isOk());
    setLink(owner, orderId, rolls.get(1), "https://drive.example.com/b").andExpect(status().isOk());

    deliver(owner, orderId)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ARCHIVE_DELIVERY_INCOMPLETE"))
        .andExpect(jsonPath("$.incompleteRolls", hasSize(2)))
        .andExpect(jsonPath("$.incompleteRolls[0].filmRollId").value(rolls.get(0)))
        .andExpect(jsonPath("$.incompleteRolls[0].missingPreviewScan").value(false))
        .andExpect(jsonPath("$.incompleteRolls[0].missingFullResolutionLink").value(true))
        .andExpect(jsonPath("$.incompleteRolls[1].filmRollId").value(rolls.get(1)))
        .andExpect(jsonPath("$.incompleteRolls[1].missingPreviewScan").value(true))
        .andExpect(jsonPath("$.incompleteRolls[1].missingFullResolutionLink").value(false))
        .andExpect(jsonPath("$.detail", containsString("cuộn #1 thiếu link file gốc")))
        .andExpect(jsonPath("$.detail", containsString("cuộn #2 thiếu ảnh xem trước")));

    assertThat(statusOf(orderId)).isEqualTo("IN_PROCESSING");
  }

  // --- Upload ảnh xem trước: lỗi ---

  /** PNG / JPEG > 2048 px / file không phải ảnh → lỗi, không file nào được lưu (DB lẫn storage). */
  @Test
  void upload_invalidFiles_rejectedAndNothingStored() throws Exception {
    long orderId = createOrderInProcessing(photographer, 1);
    long rollId = rollIds(orderId).get(0);
    byte[] png = image(16, 16, "png", 1);
    byte[] tooWide = jpeg(2049, 8, 1);
    byte[] text = "hello".getBytes(StandardCharsets.UTF_8);
    long blobsBefore = previewBlobCount();

    uploadScans(owner, orderId, rollId, List.of(jpeg(16, 16, 1), png))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("STORAGE_FILE_TYPE_NOT_ALLOWED"))
        .andExpect(jsonPath("$.position").value(2));
    uploadScans(owner, orderId, rollId, List.of(jpeg(16, 16, 1), tooWide))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ARCHIVE_PREVIEW_INVALID"))
        .andExpect(jsonPath("$.detail", containsString("2049")));
    uploadScans(owner, orderId, rollId, List.of(text))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("STORAGE_FILE_TYPE_NOT_ALLOWED"));

    assertThat(scanCount(orderId)).isZero();
    assertThat(previewBlobCount()).isEqualTo(blobsBefore);
  }

  /**
   * TC-F15-02 (UC26, BR-08): bước upload của lab — ảnh xem trước JPG 6 MB (giới hạn 5 MB), JPG
   * cạnh 3000 px (giới hạn 2048 px, code từ chối chứ không tự thu nhỏ), link file gốc trả HTTP 404
   * → cả ba bị từ chối kèm thông báo; không lưu file / link nào.
   */
  @Test
  @DisplayName("TC-F15-02 preview 6 MB, preview 3000 px, link gốc 404 đều bị từ chối kèm thông báo")
  void tcF1502_oversizedPreviewWidePreviewAndDeadLink_rejected() throws Exception {
    long orderId = createOrderInProcessing(photographer, 1);
    long rollId = rollIds(orderId).get(0);
    long blobsBefore = previewBlobCount();
    // JPEG hợp lệ, đệm thêm byte 0 sau EOI cho đủ 6 MB.
    byte[] sixMb = Arrays.copyOf(jpeg(16, 16, 1), 6 * 1024 * 1024);
    byte[] threeThousandPx = jpeg(3000, 2000, 2);

    uploadScans(owner, orderId, rollId, List.of(sixMb))
        .andExpect(status().is4xxClientError())
        .andExpect(jsonPath("$.errorCode").value("STORAGE_FILE_TOO_LARGE"))
        .andExpect(jsonPath("$.detail", containsString("5 MB")));
    uploadScans(owner, orderId, rollId, List.of(threeThousandPx))
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ARCHIVE_PREVIEW_INVALID"))
        .andExpect(jsonPath("$.detail", containsString("3000")))
        .andExpect(jsonPath("$.detail", containsString("2048")));
    when(fullResolutionLinkVerifier.verify("https://drive.example.com/khong-ton-tai"))
        .thenReturn(LinkVerification.failed("Link trả mã HTTP 404, không truy cập được."));
    setLink(owner, orderId, rollId, "https://drive.example.com/khong-ton-tai")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ARCHIVE_LINK_UNREACHABLE"))
        .andExpect(jsonPath("$.detail", containsString("404")));

    assertThat(scanCount(orderId)).isZero();
    assertThat(previewBlobCount()).isEqualTo(blobsBefore);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM archive_rolls WHERE film_roll_id = ?", Integer.class, rollId))
        .isZero();
  }

  @Test
  void upload_noFiles_returns400() throws Exception {
    long orderId = createOrderInProcessing(photographer, 1);
    long rollId = rollIds(orderId).get(0);

    uploadScans(owner, orderId, rollId, List.of())
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
  }

  /** Số khung tăng liên tục qua hai lần upload. */
  @Test
  void upload_twice_frameNumbersContinue() throws Exception {
    long orderId = createOrderInProcessing(photographer, 1);
    long rollId = rollIds(orderId).get(0);

    uploadScans(owner, orderId, rollId, List.of(jpeg(8, 8, 1), jpeg(8, 8, 2)))
        .andExpect(status().isOk());
    uploadScans(owner, orderId, rollId, List.of(jpeg(8, 8, 3), jpeg(8, 8, 4), jpeg(8, 8, 5)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(5)));

    assertThat(
            jdbcTemplate.queryForList(
                "SELECT frame_number FROM scan_files WHERE film_roll_id = ? ORDER BY id",
                Integer.class,
                rollId))
        .containsExactly(1, 2, 3, 4, 5);
    // Chi tiết đơn của lab: số ảnh của cuộn.
    mockMvc
        .perform(
            get(LAB_ORDERS_PATH + "/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rolls[0].previewScanCount").value(5))
        .andExpect(jsonPath("$.rolls[0].fullResolutionLink").value(nullValue()));
  }

  // --- Link file gốc ---

  @Test
  void setLink_unreachable_returns422AndNothingSaved() throws Exception {
    long orderId = createOrderInProcessing(photographer, 1);
    long rollId = rollIds(orderId).get(0);
    when(fullResolutionLinkVerifier.verify("https://drive.example.com/missing"))
        .thenReturn(LinkVerification.failed("Link trả mã HTTP 404, không truy cập được."));

    setLink(owner, orderId, rollId, "https://drive.example.com/missing")
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("ARCHIVE_LINK_UNREACHABLE"))
        .andExpect(jsonPath("$.detail", containsString("404")));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM archive_rolls WHERE film_roll_id = ?", Integer.class, rollId))
        .isZero();
  }

  @Test
  void setLink_notHttp_returns400WithoutCallingVerifier() throws Exception {
    long orderId = createOrderInProcessing(photographer, 1);
    long rollId = rollIds(orderId).get(0);

    setLink(owner, orderId, rollId, "ftp://files.example.com/a.zip")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    verify(fullResolutionLinkVerifier, never()).verify(anyString());
  }

  // --- Quyền và trạng thái ---

  @Test
  void upload_orderOfOtherLab_returns404() throws Exception {
    long orderId = createOrderInProcessing(photographer, 1);
    long rollId = rollIds(orderId).get(0);
    UserAccount otherOwner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    createReadyLab(otherOwner, "Lab Khác");

    uploadScans(otherOwner, orderId, rollId, List.of(jpeg(8, 8, 1)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
    deliver(otherOwner, orderId)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_NOT_FOUND"));
    assertThat(scanCount(orderId)).isZero();
  }

  @Test
  void upload_orderNotInProcessing_returns409() throws Exception {
    long orderId = createOrderAwaitingMachine(photographer, 1);
    long rollId = rollIds(orderId).get(0);

    uploadScans(owner, orderId, rollId, List.of(jpeg(8, 8, 1)))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.errorCode").value("ORDER_STATUS_CONFLICT"));
    setLink(owner, orderId, rollId, "https://drive.example.com/a")
        .andExpect(status().isConflict());
    assertThat(scanCount(orderId)).isZero();
  }

  @Test
  void upload_rollOfAnotherOrder_returns404() throws Exception {
    long orderId = createOrderInProcessing(photographer, 1);
    long otherOrderId = createOrderInProcessing(photographer, 1);
    long otherRollId = rollIds(otherOrderId).get(0);

    uploadScans(owner, orderId, otherRollId, List.of(jpeg(8, 8, 1)))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_ROLL_NOT_FOUND"));
    setLink(owner, orderId, otherRollId, "https://drive.example.com/a")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ORDER_ROLL_NOT_FOUND"));
  }

  @Test
  void photographerCallsLabEndpoints_returns403() throws Exception {
    long orderId = createOrderInProcessing(photographer, 1);
    long rollId = rollIds(orderId).get(0);

    uploadScans(photographer, orderId, rollId, List.of(jpeg(8, 8, 1)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
    setLink(photographer, orderId, rollId, "https://drive.example.com/a")
        .andExpect(status().isForbidden());
    deliver(photographer, orderId).andExpect(status().isForbidden());
  }

  @Test
  void labOwnerCallsMyArchive_returns403() throws Exception {
    mockMvc
        .perform(get(ARCHIVE_PATH).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
    getArchiveRoll(owner, 1L).andExpect(status().isForbidden());
  }

  /**
   * TC-F15-03 (BR-44): đơn DELIVERED; chủ lab gọi archive của đơn đó (chi tiết cuộn và danh sách)
   * → 403 ACCESS_DENIED, mỗi lần bị từ chối có một dòng audit {@code ARCHIVE_ACCESS_DENIED}
   * (FAILURE, actor là chủ lab). Photographer chủ đơn vẫn xem được và không sinh audit từ chối.
   */
  @Test
  @DisplayName("TC-F15-03 chủ lab gọi archive của đơn DELIVERED -> 403, lần bị từ chối được ghi audit")
  void tcF1503_labOwnerCallsArchiveOfDeliveredOrder_returns403AndAudited() throws Exception {
    long orderId = createOrderAtQc(photographer, 1);
    long rollId = rollIds(orderId).get(0);
    uploadScans(owner, orderId, rollId, List.of(jpeg(8, 8, 1))).andExpect(status().isOk());
    setLink(owner, orderId, rollId, "https://drive.example.com/a").andExpect(status().isOk());
    deliver(owner, orderId).andExpect(status().isOk());
    jdbcTemplate.update(
        "UPDATE service_orders SET status = 'DELIVERED', delivered_at = now() WHERE id = ?",
        orderId);
    long archiveRollId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM archive_rolls WHERE film_roll_id = ?", Long.class, rollId);
    int deniedBefore = deniedArchiveAuditCount(owner);

    getArchiveRoll(owner, archiveRollId)
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));
    mockMvc
        .perform(get(ARCHIVE_PATH).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.errorCode").value("ACCESS_DENIED"));

    assertThat(deniedArchiveAuditCount(owner)).isEqualTo(deniedBefore + 2);
    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT outcome, actor_role, target_type, target_id,"
                + " after_data ->> 'method' AS method, after_data ->> 'path' AS path"
                + " FROM audit_logs WHERE action = 'ARCHIVE_ACCESS_DENIED'"
                + " AND actor_account_id = ? ORDER BY id LIMIT 1",
            owner.getId());
    assertThat(audit.get("outcome")).isEqualTo("FAILURE");
    assertThat(audit.get("actor_role")).isEqualTo("FILM_LAB_OWNER");
    assertThat(audit.get("target_type")).isEqualTo("USER_ACCOUNT");
    assertThat(((Number) audit.get("target_id")).longValue()).isEqualTo(owner.getId());
    assertThat(audit.get("method")).isEqualTo("GET");
    assertThat(audit.get("path")).isEqualTo(ARCHIVE_PATH + "/rolls/" + archiveRollId);

    // Chủ đơn xem được, không sinh audit từ chối.
    getArchiveRoll(photographer, archiveRollId).andExpect(status().isOk());
    assertThat(deniedArchiveAuditCount(photographer)).isZero();
  }

  private int deniedArchiveAuditCount(UserAccount account) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM audit_logs WHERE action = 'ARCHIVE_ACCESS_DENIED'"
            + " AND actor_account_id = ?",
        Integer.class,
        account.getId());
  }

  /**
   * Trước khi giao scan: dòng archive đã tạo (lab gửi link) nhưng Photographer không thấy trong
   * danh sách, chi tiết 404, chi tiết đơn không có archiveRollId. Sau khi giao: Photographer khác
   * vẫn 404.
   */
  @Test
  void archive_hiddenBeforeDelivery_andFromOtherPhotographers() throws Exception {
    long orderId = createOrderAtQc(photographer, 1);
    long rollId = rollIds(orderId).get(0);
    uploadScans(owner, orderId, rollId, List.of(jpeg(8, 8, 1))).andExpect(status().isOk());
    setLink(owner, orderId, rollId, "https://drive.example.com/a").andExpect(status().isOk());
    long archiveRollId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM archive_rolls WHERE film_roll_id = ?", Long.class, rollId);

    mockMvc
        .perform(get(ARCHIVE_PATH).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));
    getArchiveRoll(photographer, archiveRollId)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ARCHIVE_ROLL_NOT_FOUND"));
    getOrder(photographer, orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rolls[0].archiveRollId").value(nullValue()))
        .andExpect(jsonPath("$.rolls[0].fullResolutionLink").value(nullValue()));

    deliver(owner, orderId).andExpect(status().isOk());

    getOrder(photographer, orderId)
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.rolls[0].archiveRollId").value(archiveRollId));
    getArchiveRoll(photographer, archiveRollId).andExpect(status().isOk());
    UserAccount stranger = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    getArchiveRoll(stranger, archiveRollId)
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.errorCode").value("ARCHIVE_ROLL_NOT_FOUND"));
    mockMvc
        .perform(get(ARCHIVE_PATH).header(HttpHeaders.AUTHORIZATION, bearer(stranger)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(0));
    getArchiveRoll(photographer, archiveRollId + 1_000_000)
        .andExpect(status().isNotFound());
  }

  @Test
  @DisplayName("UC28 N-05 dòng phim, khổ đã DISCONTINUED vẫn có tên trong archive (danh sách và chi tiết)")
  void archive_discontinuedCatalogStillNamed() throws Exception {
    long orderId = createOrderAtQc(photographer, 2);
    for (Long rollId : rollIds(orderId)) {
      uploadScans(owner, orderId, rollId, List.of(jpeg(8, 8, 1))).andExpect(status().isOk());
      setLink(owner, orderId, rollId, "https://drive.example.com/" + rollId)
          .andExpect(status().isOk());
    }
    deliver(owner, orderId).andExpect(status().isOk());
    long archiveRollId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM archive_rolls WHERE film_roll_id = ?",
            Long.class,
            rollIds(orderId).get(0));
    try {
      setGold135Status("DISCONTINUED");

      mockMvc
          .perform(get(ARCHIVE_PATH).header(HttpHeaders.AUTHORIZATION, bearer(photographer)))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.content", hasSize(2)))
          .andExpect(jsonPath("$.content[0].filmStockName").value("Kodak Gold 200"))
          .andExpect(jsonPath("$.content[0].filmFormatName").value("35mm"))
          .andExpect(jsonPath("$.content[1].filmStockName").value("Kodak Gold 200"))
          .andExpect(jsonPath("$.content[1].filmFormatName").value("35mm"));
      getArchiveRoll(photographer, archiveRollId)
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.filmStockName").value("Kodak Gold 200"))
          .andExpect(jsonPath("$.filmFormatName").value("35mm"));
    } finally {
      setGold135Status("ACTIVE");
    }
  }

  private void setGold135Status(String status) {
    jdbcTemplate.update(
        "UPDATE film_stocks SET status = ? WHERE manufacturer = 'Kodak' AND stock_name = 'Gold 200'",
        status);
    jdbcTemplate.update("UPDATE film_formats SET status = ? WHERE code = '135'", status);
  }

  // --- helpers: dựng đơn ---

  /** Đơn {@code rollCount} cuộn đã ghi đủ công đoạn tới QC. */
  private long createOrderAtQc(UserAccount account, int rollCount) throws Exception {
    long orderId = createOrderInProcessing(account, rollCount);
    for (String stage : NEXT_STAGES) {
      mockMvc
          .perform(
              post(LAB_ORDERS_PATH + "/" + orderId + "/stages")
                  .header(HttpHeaders.AUTHORIZATION, bearer(owner))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"stage\":\"" + stage + "\"}"))
          .andExpect(status().isOk());
    }
    return orderId;
  }

  private long createOrderInProcessing(UserAccount account, int rollCount) throws Exception {
    long orderId = createOrderAwaitingMachine(account, rollCount);
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/schedule-confirmation")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    return orderId;
  }

  private long createOrderAwaitingMachine(UserAccount account, int rollCount) throws Exception {
    long orderId = createOrder(account, rollCount);
    mockMvc
        .perform(
            post(LAB_ORDERS_PATH + "/" + orderId + "/accept")
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
    receiveAll(orderId);
    return orderId;
  }

  private long createReadyLab(UserAccount labOwner, String name) {
    long id = fixture.createLab(labOwner, name);
    labIds.add(id);
    fixture.insertReadyMachines(id);
    return id;
  }

  private long readyPackage(long filmLabId) {
    long id =
        fixture.insertPackage(
            filmLabId, "C-41 35mm", "DEVELOPING", "C41", "135", 80_000, "ON_SALE");
    fixture.insertScanOption(id, "M", 30_000);
    fixture.setAcceptingOrders(filmLabId, true);
    return id;
  }

  /** Dòng phim chọn từ danh mục (Kodak Gold 200) để kiểm tên dòng phim trong archive. */
  private long createOrder(UserAccount account, int rollCount) throws Exception {
    long scanOptionId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM service_package_scan_options WHERE service_package_id = ?",
            Long.class,
            package135Id);
    long goldId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM film_stocks WHERE manufacturer = 'Kodak' AND stock_name = 'Gold 200'",
            Long.class);
    List<String> rolls = new ArrayList<>();
    for (int i = 0; i < rollCount; i++) {
      rolls.add(
          """
          {"filmStockId":%d,"filmFormatId":%d,"exposureCount":36,
           "servicePackageId":%d,"servicePackageScanOptionId":%d,"pushPullStops":0}
          """
              .formatted(goldId, format135Id, package135Id, scanOptionId));
    }
    String body =
        """
        {"idempotencyKey":"%s","filmLabId":%d,"serviceTier":"STANDARD",
         "filmHandoverMethod":"SELF_DROP_OFF","paymentMethod":"PAY_AT_LAB","rolls":[%s]}
        """
            .formatted(UUID.randomUUID(), labId, String.join(",", rolls));
    String response =
        mockMvc
            .perform(
                post(ORDERS_PATH)
                    .header(HttpHeaders.AUTHORIZATION, bearer(account))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
            .andExpect(status().isCreated())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    return ((Number) JsonPath.read(response, "$.id")).longValue();
  }

  private void receiveAll(long orderId) throws Exception {
    String items =
        String.join(
            ",",
            rollIds(orderId).stream()
                .map(id -> "{\"filmRollId\":" + id + ",\"received\":true}")
                .toList());
    mockMvc
        .perform(
            multipart(LAB_ORDERS_PATH + "/" + orderId + "/receipt")
                .file(
                    new MockMultipartFile(
                        "data",
                        "",
                        MediaType.APPLICATION_JSON_VALUE,
                        ("{\"rolls\":[" + items + "]}").getBytes(StandardCharsets.UTF_8)))
                .file(new MockMultipartFile("photos", "a.jpg", "image/jpeg", jpeg(8, 8, 0)))
                .header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk());
  }

  // --- helpers: API của task ---

  private ResultActions uploadScans(
      UserAccount account, long orderId, long rollId, List<byte[]> files) throws Exception {
    MockMultipartHttpServletRequestBuilder request =
        multipart(LAB_ORDERS_PATH + "/" + orderId + "/rolls/" + rollId + "/scans");
    for (int i = 0; i < files.size(); i++) {
      request.file(new MockMultipartFile("files", "frame-" + i + ".jpg", "image/jpeg", files.get(i)));
    }
    return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  private ResultActions setLink(UserAccount account, long orderId, long rollId, String url)
      throws Exception {
    return mockMvc.perform(
        put(LAB_ORDERS_PATH + "/" + orderId + "/rolls/" + rollId + "/full-resolution-link")
            .header(HttpHeaders.AUTHORIZATION, bearer(account))
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"url\":\"" + url + "\"}"));
  }

  private ResultActions deliver(UserAccount account, long orderId) throws Exception {
    return mockMvc.perform(
        post(LAB_ORDERS_PATH + "/" + orderId + "/scan-delivery")
            .header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  private ResultActions getArchiveRoll(UserAccount account, long archiveRollId) throws Exception {
    return mockMvc.perform(
        get(ARCHIVE_PATH + "/rolls/" + archiveRollId)
            .header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  private ResultActions getOrder(UserAccount account, long orderId) throws Exception {
    return mockMvc.perform(
        get(ORDERS_PATH + "/" + orderId).header(HttpHeaders.AUTHORIZATION, bearer(account)));
  }

  /** Tải file qua link ký (không gửi token: link ký tự đủ quyền). */
  private byte[] download(String signedUrl) throws Exception {
    return mockMvc
        .perform(get(URI.create(signedUrl)))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsByteArray();
  }

  // --- helpers: dữ liệu ---

  private List<Long> rollIds(long orderId) {
    return jdbcTemplate.queryForList(
        "SELECT id FROM film_rolls WHERE service_order_id = ? ORDER BY roll_sequence",
        Long.class,
        orderId);
  }

  private int scanCount(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM scan_files WHERE film_roll_id IN"
            + " (SELECT id FROM film_rolls WHERE service_order_id = ?)",
        Integer.class,
        orderId);
  }

  /** Số file preview-scan trong storage local (thư mục tạm của profile test). */
  private long previewBlobCount() throws IOException {
    Path root =
        Path.of(System.getProperty("java.io.tmpdir"), "filmlink-test-storage", "preview-scan");
    if (!Files.exists(root)) {
      return 0;
    }
    try (Stream<Path> files = Files.walk(root)) {
      return files.filter(Files::isRegularFile).count();
    }
  }

  private String statusOf(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT status FROM service_orders WHERE id = ?", String.class, orderId);
  }

  private String orderCode(long orderId) {
    return jdbcTemplate.queryForObject(
        "SELECT order_code FROM service_orders WHERE id = ?", String.class, orderId);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }

  /** JPEG nhỏ sinh bằng {@link BufferedImage}; {@code seed} đổi màu để mỗi ảnh khác nhau. */
  private static byte[] jpeg(int width, int height, int seed) throws IOException {
    return image(width, height, "jpg", seed);
  }

  private static byte[] image(int width, int height, String format, int seed) throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    int color = (int) ((seed * 2_654_435_761L) & 0xFFFFFF) | 0x010101;
    for (int x = 0; x < Math.min(width, 8); x++) {
      image.setRGB(x, 0, color);
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, format, out);
    return out.toByteArray();
  }

  /** JPEG một màu xám, để watermark hiện rõ khi so điểm ảnh. */
  private static byte[] grayJpeg(int width, int height) throws IOException {
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        image.setRGB(x, y, 0x808080);
      }
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, "jpg", out);
    return out.toByteArray();
  }

  /** Số điểm ảnh lệch > 40 (tổng 3 kênh) trong vùng [x0, x1) × [y0, y1). */
  private static int changedPixels(
      BufferedImage before, BufferedImage after, int x0, int y0, int x1, int y1) {
    int changed = 0;
    for (int y = y0; y < y1; y++) {
      for (int x = x0; x < x1; x++) {
        int a = before.getRGB(x, y);
        int b = after.getRGB(x, y);
        int diff =
            Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF))
                + Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF))
                + Math.abs((a & 0xFF) - (b & 0xFF));
        if (diff > 40) {
          changed++;
        }
      }
    }
    return changed;
  }

  private static String sha256(byte[] content) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
  }
}
