package com.fa26se088.filmlink.controller.marketplace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.service.notification.NotificationService;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Kiểm thử tích hợp toàn vòng đời Waves 1–4 của FilmLink Reference Price Engine (V4.0) trên
 * PostgreSQL 18 thật (Flyway + Hibernate ddl-auto: validate + SQL triggers/constraints + MockMvc +
 * AFTER_COMMIT / REQUIRES_NEW Flywheel &amp; 7-Day Return Invalidation).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReferencePriceEngineFullLifecycleIntegrationTest {

  private static final byte[] JPEG_BYTES =
      new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0x00, 0x10, 0x4A, 0x46};

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private NotificationService notificationService;

  private FilmLabFixture fixture;
  private final List<Long> labIds = new ArrayList<>();
  private final List<String> externalRefPrefixes = new ArrayList<>();
  private UserAccount admin;
  private UserAccount owner;
  private UserAccount otherOwner;
  private UserAccount seller;
  private UserAccount buyer;
  private long labId;
  private long otherLabId;
  private String adminToken;
  private String ownerToken;
  private String otherOwnerToken;
  private String sellerToken;
  private String buyerToken;
  private String runTag;

  @BeforeEach
  void setUp() {
    runTag = "QA" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
    externalRefPrefixes.add(runTag + "-");

    fixture =
        new FilmLabFixture(
            jdbcTemplate,
            userAccountRepository,
            eventPublisher,
            transactionTemplate,
            storageClient);
    admin = fixture.createAccount(UserAccountRole.ADMIN);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    otherOwner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    seller = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    buyer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);

    labId = fixture.createLab(owner, "RPE QA Lab " + runTag);
    otherLabId = fixture.createLab(otherOwner, "RPE Other Lab " + runTag);
    labIds.add(labId);
    labIds.add(otherLabId);

    adminToken =
        jwtTokenProvider.generateAccessToken(admin.getId(), admin.getEmail(), UserAccountRole.ADMIN);
    ownerToken =
        jwtTokenProvider.generateAccessToken(
            owner.getId(), owner.getEmail(), UserAccountRole.FILM_LAB_OWNER);
    otherOwnerToken =
        jwtTokenProvider.generateAccessToken(
            otherOwner.getId(), otherOwner.getEmail(), UserAccountRole.FILM_LAB_OWNER);
    sellerToken =
        jwtTokenProvider.generateAccessToken(
            seller.getId(), seller.getEmail(), UserAccountRole.PHOTOGRAPHER);
    buyerToken =
        jwtTokenProvider.generateAccessToken(
            buyer.getId(), buyer.getEmail(), UserAccountRole.PHOTOGRAPHER);
  }

  @AfterEach
  void cleanUp() {
    transactionTemplate.executeWithoutResult(
        tx -> {
          jdbcTemplate.execute(
              "ALTER TABLE payment_gateway_events DISABLE TRIGGER payment_gateway_events_append_only");
          jdbcTemplate.execute(
              "ALTER TABLE consignment_handover_photos DISABLE TRIGGER consignment_handover_photos_append_only");
          jdbcTemplate.execute(
              "ALTER TABLE consignment_handovers DISABLE TRIGGER consignment_handovers_append_only");
          jdbcTemplate.execute(
              "ALTER TABLE price_offers DISABLE TRIGGER price_offers_immutable");
          jdbcTemplate.execute(
              "ALTER TABLE consignment_price_agreements"
                  + " DISABLE TRIGGER consignment_price_agreements_append_only");
          jdbcTemplate.execute(
              "ALTER TABLE reference_price_snapshots"
                  + " DISABLE TRIGGER reference_price_snapshots_append_only");
          jdbcTemplate.execute(
              "ALTER TABLE condition_reports"
                  + " DISABLE TRIGGER condition_reports_lock_after_publish");
          jdbcTemplate.execute(
              "ALTER TABLE condition_report_checks"
                  + " DISABLE TRIGGER condition_report_checks_lock_after_publish");

          for (Long id : labIds) {
            String bookingIds = "SELECT id FROM consignment_bookings WHERE film_lab_id = " + id;
            String itemIds =
                "SELECT id FROM consignment_items WHERE consignment_booking_id IN ("
                    + bookingIds
                    + ")";
            String saleIds = "SELECT id FROM consignment_sales WHERE film_lab_id = " + id;
            String returnIds =
                "SELECT id FROM consignment_return_requests WHERE consignment_sale_id IN ("
                    + saleIds
                    + ")";
            String handoverIds =
                "SELECT id FROM consignment_handovers WHERE consignment_sale_id IN ("
                    + saleIds
                    + ")";

            jdbcTemplate.update(
                "DELETE FROM commissions WHERE consignment_sale_id IN (" + saleIds + ")");
            jdbcTemplate.update(
                "DELETE FROM payment_gateway_events WHERE payment_id IN"
                    + " (SELECT id FROM payments WHERE consignment_sale_id IN ("
                    + saleIds
                    + "))");
            jdbcTemplate.update(
                "DELETE FROM payments WHERE consignment_sale_id IN (" + saleIds + ")");
            jdbcTemplate.update(
                "DELETE FROM consignment_return_request_photos"
                    + " WHERE consignment_return_request_id IN ("
                    + returnIds
                    + ")");
            jdbcTemplate.update(
                "DELETE FROM consignment_return_requests WHERE consignment_sale_id IN ("
                    + saleIds
                    + ")");
            jdbcTemplate.update(
                "DELETE FROM consignment_handover_photos WHERE consignment_handover_id IN ("
                    + handoverIds
                    + ")");
            jdbcTemplate.update(
                "DELETE FROM consignment_handovers WHERE consignment_sale_id IN (" + saleIds + ")");
            jdbcTemplate.update(
                "DELETE FROM market_price_observations WHERE consignment_sale_id IN ("
                    + saleIds
                    + ")");
            jdbcTemplate.update("DELETE FROM consignment_sales WHERE film_lab_id = ?", id);
            jdbcTemplate.update("DELETE FROM consignment_listings WHERE film_lab_id = ?", id);
            jdbcTemplate.update(
                "DELETE FROM price_exception_reviews WHERE reference_snapshot_id IN"
                    + " (SELECT id FROM reference_price_snapshots WHERE consignment_item_id IN ("
                    + itemIds
                    + "))");
            jdbcTemplate.update(
                "DELETE FROM consignment_price_agreements WHERE consignment_item_id IN ("
                    + itemIds
                    + ")");
            jdbcTemplate.update(
                "DELETE FROM price_offers WHERE consignment_item_id IN (" + itemIds + ")");
            jdbcTemplate.update(
                "DELETE FROM reference_price_snapshots WHERE consignment_item_id IN ("
                    + itemIds
                    + ")");
            jdbcTemplate.update(
                "DELETE FROM condition_report_checks WHERE condition_report_id IN"
                    + " (SELECT id FROM condition_reports WHERE consignment_item_id IN ("
                    + itemIds
                    + "))");
            jdbcTemplate.update(
                "DELETE FROM condition_reports WHERE consignment_item_id IN (" + itemIds + ")");
            jdbcTemplate.update(
                "DELETE FROM consignment_item_photos WHERE consignment_item_id IN ("
                    + itemIds
                    + ")");
            jdbcTemplate.update(
                "DELETE FROM consignment_items WHERE consignment_booking_id IN (" + bookingIds + ")");
            jdbcTemplate.update("DELETE FROM consignment_bookings WHERE film_lab_id = ?", id);
            jdbcTemplate.update("DELETE FROM consignment_lab_settings WHERE film_lab_id = ?", id);
          }

          for (String prefix : externalRefPrefixes) {
            jdbcTemplate.update(
                "DELETE FROM market_price_observations WHERE external_ref LIKE ?", prefix + "%");
          }
          jdbcTemplate.update(
              "DELETE FROM market_price_observations WHERE normalized_model = ?",
              "RPEQACAM" + runTag);

          jdbcTemplate.execute(
              "ALTER TABLE condition_report_checks"
                  + " ENABLE TRIGGER condition_report_checks_lock_after_publish");
          jdbcTemplate.execute(
              "ALTER TABLE condition_reports"
                  + " ENABLE TRIGGER condition_reports_lock_after_publish");
          jdbcTemplate.execute(
              "ALTER TABLE reference_price_snapshots"
                  + " ENABLE TRIGGER reference_price_snapshots_append_only");
          jdbcTemplate.execute(
              "ALTER TABLE consignment_price_agreements"
                  + " ENABLE TRIGGER consignment_price_agreements_append_only");
          jdbcTemplate.execute(
              "ALTER TABLE price_offers ENABLE TRIGGER price_offers_immutable");
          jdbcTemplate.execute(
              "ALTER TABLE consignment_handovers ENABLE TRIGGER consignment_handovers_append_only");
          jdbcTemplate.execute(
              "ALTER TABLE consignment_handover_photos"
                  + " ENABLE TRIGGER consignment_handover_photos_append_only");
          jdbcTemplate.execute(
              "ALTER TABLE payment_gateway_events ENABLE TRIGGER payment_gateway_events_append_only");
        });
    fixture.cleanUp();
  }

  @Test
  @DisplayName(
      "TC-IT-W1-01 Direct PostgreSQL SQL assertions verify Wave 2 triggers, partial unique indexes, CHECK constraints & 21 RPE_* seeds")
  void tcItW101_postgresTriggersConstraintsIndexesAndSeeds() {
    // 1. All 21 RPE_* parameters are seeded in system_parameters
    Integer seededRpeCount =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM system_parameters WHERE param_key LIKE 'RPE_%'", Integer.class);
    assertThat(seededRpeCount).isEqualTo(21);

    // 2. Partial unique index uq_mpo_source_external_ref blocks duplicates, allows multiple NULLs
    String uniqueRef = runTag + "-EXT-DUP";
    jdbcTemplate.update(
        """
        INSERT INTO market_price_observations
          (price_space, source_type, external_ref, asset_type, brand, raw_model, normalized_model,
           eligibility, observed_price_vnd, observed_at)
        VALUES ('ASKING_LISTING', 'CHOTOT', ?, 'CAMERA_BODY', 'CANON', 'Canon AE-1', ?, 'ELIGIBLE', 3500000, now())
        """,
        uniqueRef,
        "RPEQACAM" + runTag);

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO market_price_observations
                      (price_space, source_type, external_ref, asset_type, brand, raw_model, normalized_model,
                       eligibility, observed_price_vnd, observed_at)
                    VALUES ('ASKING_LISTING', 'CHOTOT', ?, 'CAMERA_BODY', 'CANON', 'Canon AE-1', ?, 'ELIGIBLE', 3600000, now())
                    """,
                    uniqueRef,
                    "RPEQACAM" + runTag))
        .isInstanceOf(DataAccessException.class);

    // Multiple NULL external_refs succeed
    for (int i = 0; i < 2; i++) {
      jdbcTemplate.update(
          """
          INSERT INTO market_price_observations
            (price_space, source_type, external_ref, asset_type, brand, raw_model, normalized_model,
             eligibility, observed_price_vnd, observed_at)
          VALUES ('ASKING_LISTING', 'LAB_MANUAL', NULL, 'CAMERA_BODY', 'CANON', 'Canon AE-1', ?, 'ELIGIBLE', 3500000, now())
          """,
          "RPEQACAM" + runTag);
    }

    // 3. CHECK constraints on market_price_observations reject observed_price_vnd <= 0
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO market_price_observations
                      (price_space, source_type, external_ref, asset_type, brand, raw_model, normalized_model,
                       eligibility, observed_price_vnd, observed_at)
                    VALUES ('ASKING_LISTING', 'CHOTOT', ?, 'CAMERA_BODY', 'CANON', 'Canon AE-1', ?, 'ELIGIBLE', 0, now())
                    """,
                    runTag + "-ZERO",
                    "RPEQACAM" + runTag))
        .isInstanceOf(DataAccessException.class);

    // 4. reference_price_snapshots_append_only trigger blocks UPDATE & DELETE; CHECK blocks confidence_score > 1
    long itemId = insertAcceptedCameraItem(labId, "CANON", "RPEQACAM" + runTag, "FD", "B");
    Long reportId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM condition_reports WHERE consignment_item_id = ?", Long.class, itemId);

    Long snapshotId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO reference_price_snapshots
              (consignment_item_id, condition_report_id, price_space_used, match_level,
               raw_sample_count, unique_sample_count, duplicate_ratio,
               q1_vnd, q2_median_vnd, q3_vnd, iqr_vnd,
               lower_soft_fence_vnd, upper_soft_fence_vnd, lower_extreme_fence_vnd, upper_extreme_fence_vnd,
               dispersion_ratio, suggested_price_vnd, confidence_score, confidence_tier,
               rule_tags, engine_version, config_snapshot)
            VALUES (?, ?, 'ASKING_LISTING', 'EXACT_MODEL', 3, 3, 0.0000,
                    3000000, 3500000, 4000000, 1000000,
                    1500000, 5500000, 0, 7000000,
                    0.2857, 3500000, 0.6500, 'MEDIUM',
                    '["PR-07"]'::jsonb, 'V4.0', '{"engineVersion":"V4.0"}'::jsonb)
            RETURNING id
            """,
            Long.class,
            itemId,
            reportId);

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE reference_price_snapshots SET suggested_price_vnd = 9999999 WHERE id = ?",
                    snapshotId))
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "DELETE FROM reference_price_snapshots WHERE id = ?", snapshotId))
        .isInstanceOf(DataAccessException.class);

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO reference_price_snapshots
                      (consignment_item_id, condition_report_id, price_space_used, match_level,
                       raw_sample_count, unique_sample_count, duplicate_ratio,
                       confidence_score, confidence_tier, rule_tags, engine_version, config_snapshot)
                    VALUES (?, ?, 'ASKING_LISTING', 'EXACT_MODEL', 2, 3, 0.0000,
                            0.5000, 'LOW', '[]'::jsonb, 'V4.0', '{}'::jsonb)
                    """,
                    itemId,
                    reportId))
        .isInstanceOf(DataAccessException.class);

    // 5. trg_price_offers_immutable blocks tampering with reference_snapshot_id/exception_reason/evaluated_rule_tags,
    //    while allowing status update PENDING -> ACCEPTED
    Long offerId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO price_offers
              (consignment_item_id, purpose, round_number, offered_by_party, offered_by_account_id,
               price_vnd, justification, status, response_due_at,
               reference_snapshot_id, exception_reason, evaluated_rule_tags)
            VALUES (?, 'INITIAL', 1, 'LAB', ?, 8500000, 'May suu tam hiem co day du phu kien zin.',
                    'PENDING', now() + interval '3 days', ?, 'Ban suu tam gioi han', '["PR-01","PR-02","PR-07"]'::jsonb)
            RETURNING id
            """,
            Long.class,
            itemId,
            owner.getId(),
            snapshotId);

    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE price_offers SET exception_reason = 'Tampered' WHERE id = ?", offerId))
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE price_offers SET reference_snapshot_id = NULL WHERE id = ?", offerId))
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    "UPDATE price_offers SET evaluated_rule_tags = '[]'::jsonb WHERE id = ?",
                    offerId))
        .isInstanceOf(DataAccessException.class);

    int allowedStatusUpdate =
        jdbcTemplate.update(
            "UPDATE price_offers SET status = 'ACCEPTED', responded_at = now() WHERE id = ?",
            offerId);
    assertThat(allowedStatusUpdate).isEqualTo(1);

    // 6. ck_per_trigger_rule_code rejects rules other than PR-02 / PR-08
    assertThatThrownBy(
            () ->
                jdbcTemplate.update(
                    """
                    INSERT INTO price_exception_reviews
                      (reference_snapshot_id, trigger_rule_code, status)
                    VALUES (?, 'PR-01', 'PENDING')
                    """,
                    snapshotId))
        .isInstanceOf(DataAccessException.class);
  }

  @Test
  @DisplayName(
      "TC-IT-W3-01 & TC-IT-W3-02 Chợ Tốt bulk import -> Lab UC46/UC47 reference price (PR-07/PR-08) -> PR-02 offer -> versioned agreements")
  void tcItW301_and_W302_choTotImportToEvaluationOfferAndAgreements() throws Exception {
    String uniqueModel = "CANON" + runTag;
    Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);

    // 1. Admin bulk imports real Chợ Tốt cohort: 4 spam duplicates + 2 distinct + 1 noise + 1 combo + 1 duplicate externalRef
    String importBody =
        """
        {
          "observations": [
            {
              "sourceType": "CHOTOT", "priceSpace": "ASKING_LISTING", "externalRef": "%1$s-1",
              "assetType": "CAMERA_BODY", "brand": "Canon", "rawModel": "Máy ảnh film Canon %2$s body đẹp",
              "lensMount": "FD", "conditionGrade": "B", "functionalStatus": "WORKING", "hasOpticalDefect": false,
              "eligibility": "ELIGIBLE", "observedPriceVnd": 3500000, "district": "Quận 1", "sellerHash": "spam-q1",
              "observedAt": "%3$s"
            },
            {
              "sourceType": "CHOTOT", "priceSpace": "ASKING_LISTING", "externalRef": "%1$s-2",
              "assetType": "CAMERA_BODY", "brand": "Canon", "rawModel": "Canon %2$s likenew",
              "lensMount": "FD", "conditionGrade": "B", "functionalStatus": "WORKING", "hasOpticalDefect": false,
              "eligibility": "ELIGIBLE", "observedPriceVnd": 3500000, "district": "Quận 1", "sellerHash": "spam-q1",
              "observedAt": "%4$s"
            },
            {
              "sourceType": "CHOTOT", "priceSpace": "ASKING_LISTING", "externalRef": "%1$s-3",
              "assetType": "CAMERA_BODY", "brand": "Canon", "rawModel": "Canon %2$s",
              "lensMount": "FD", "conditionGrade": "B", "functionalStatus": "WORKING", "hasOpticalDefect": false,
              "eligibility": "ELIGIBLE", "observedPriceVnd": 3500000, "district": "Quận 1", "sellerHash": "spam-q1",
              "observedAt": "%5$s"
            },
            {
              "sourceType": "CHOTOT", "priceSpace": "ASKING_LISTING", "externalRef": "%1$s-4",
              "assetType": "CAMERA_BODY", "brand": "Canon", "rawModel": "Canon %2$s",
              "lensMount": "FD", "conditionGrade": "B", "functionalStatus": "WORKING", "hasOpticalDefect": false,
              "eligibility": "ELIGIBLE", "observedPriceVnd": 3500000, "district": "Quận 1", "sellerHash": "spam-q1",
              "observedAt": "%6$s"
            },
            {
              "sourceType": "CHOTOT", "priceSpace": "ASKING_LISTING", "externalRef": "%1$s-5",
              "assetType": "CAMERA_BODY", "brand": "Canon", "rawModel": "Canon %2$s",
              "lensMount": "FD", "conditionGrade": "B", "functionalStatus": "WORKING", "hasOpticalDefect": false,
              "eligibility": "ELIGIBLE", "observedPriceVnd": 3800000, "district": "Quận 3", "sellerHash": "user-q3",
              "observedAt": "%3$s"
            },
            {
              "sourceType": "CHOTOT", "priceSpace": "ASKING_LISTING", "externalRef": "%1$s-6",
              "assetType": "CAMERA_BODY", "brand": "Canon", "rawModel": "Canon %2$s",
              "lensMount": "FD", "conditionGrade": "B", "functionalStatus": "WORKING", "hasOpticalDefect": false,
              "eligibility": "ELIGIBLE", "observedPriceVnd": 4100000, "district": "Bình Thạnh", "sellerHash": "user-bt",
              "observedAt": "%3$s"
            },
            {
              "sourceType": "CHOTOT", "priceSpace": "ASKING_LISTING", "externalRef": "%1$s-6",
              "assetType": "CAMERA_BODY", "brand": "Canon", "rawModel": "Canon %2$s duplicate ref",
              "lensMount": "FD", "eligibility": "ELIGIBLE", "observedPriceVnd": 4100000, "district": "Bình Thạnh",
              "observedAt": "%3$s"
            },
            {
              "sourceType": "CHOTOT", "priceSpace": "ASKING_LISTING", "externalRef": "%1$s-NOISE",
              "assetType": "CAMERA_BODY", "brand": "Sony", "rawModel": "Máy quay Sony Handycam MiniDV %2$s",
              "eligibility": "ELIGIBLE", "observedPriceVnd": 1100000, "district": "Quận 10",
              "observedAt": "%3$s"
            },
            {
              "sourceType": "CHOTOT", "priceSpace": "ASKING_LISTING", "externalRef": "%1$s-COMBO",
              "assetType": "CAMERA_BODY", "brand": "Canon", "rawModel": "Canon %2$s + lens 50mm f1.8",
              "lensMount": "FD", "eligibility": "ELIGIBLE", "observedPriceVnd": 5200000, "district": "Quận 1",
              "observedAt": "%3$s"
            }
          ]
        }
        """
            .formatted(
                runTag,
                uniqueModel,
                now.minus(1, ChronoUnit.DAYS),
                now.minus(3, ChronoUnit.DAYS),
                now.minus(5, ChronoUnit.DAYS),
                now.minus(7, ChronoUnit.DAYS));

    mockMvc
        .perform(
            post("/api/v1/admin/reference-prices/observations/import")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(importBody))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.totalReceived").value(9))
        .andExpect(jsonPath("$.importedCount").value(8))
        .andExpect(jsonPath("$.skippedDuplicateCount").value(1))
        .andExpect(jsonPath("$.noiseExcludedCount").value(1))
        .andExpect(jsonPath("$.comboFlaggedCount").value(1));

    // Verify Admin search filters
    mockMvc
        .perform(
            get("/api/v1/admin/reference-prices/observations")
                .param("normalizedModel", uniqueModel)
                .param("isNoise", "false")
                .param("isComboBundle", "false")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content", hasSize(6)));

    // 2. Lab evaluates reference price for an ACCEPTED Grade B Canon item (exact model match)
    long itemId = insertAcceptedCameraItem(labId, "Canon", uniqueModel, "FD", "B");

    MvcResult evalRes =
        mockMvc
            .perform(
                get("/api/v1/lab/consignments/items/{id}/reference-price", itemId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.priceSpaceUsed").value("ASKING_LISTING"))
            .andExpect(jsonPath("$.matchLevel").value("EXACT_MODEL"))
            .andExpect(jsonPath("$.rawSampleCount").value(6))
            .andExpect(jsonPath("$.uniqueSampleCount").value(3))
            .andExpect(jsonPath("$.q1Vnd").value(3_650_000))
            .andExpect(jsonPath("$.q2MedianVnd").value(3_800_000))
            .andExpect(jsonPath("$.q3Vnd").value(3_950_000))
            .andExpect(jsonPath("$.iqrVnd").value(300_000))
            .andExpect(jsonPath("$.upperExtremeFenceVnd").value(4_850_000))
            .andExpect(jsonPath("$.suggestedPriceVnd").value(3_800_000))
            .andExpect(jsonPath("$.block").value(false))
            .andExpect(jsonPath("$.ruleTags", containsInAnyOrder("PR-07", "PR-08")))
            .andReturn();

    Number snapIdNum = JsonPath.read(evalRes.getResponse().getContentAsString(), "$.id");
    long snapshotId = snapIdNum.longValue();

    // Cross-lab ownership check: otherOwner gets 404
    mockMvc
        .perform(
            get("/api/v1/lab/consignments/reference-price-snapshots/{id}", snapshotId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherOwnerToken))
        .andExpect(status().isNotFound());

    // Owner retrieves frozen snapshot cleanly
    mockMvc
        .perform(
            get("/api/v1/lab/consignments/reference-price-snapshots/{id}", snapshotId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value(snapshotId));

    // Verify PR-08 PriceExceptionReview auto-queued in DB
    Integer pr08Count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM price_exception_reviews"
                + " WHERE reference_snapshot_id = ? AND trigger_rule_code = 'PR-08' AND status = 'PENDING'",
            Integer.class,
            snapshotId);
    assertThat(pr08Count).isEqualTo(1);

    // 3. Lab submits extreme outlier initial offer (9,500,000 > U_extreme 4,850,000) bound to snapshot -> PR-02 queued, NOT blocked!
    String offerBody =
        """
        {
          "priceVnd": 9500000,
          "justification": "Phiên bản sưu tầm kèm hộp zin và giấy tờ mua gốc tại Nhật Bản.",
          "referenceSnapshotId": %d,
          "exceptionReason": "Bản sưu tầm cực hiếm fullbox gốc từ nhà sưu tập"
        }
        """
            .formatted(snapshotId);

    MvcResult offerRes =
        mockMvc
            .perform(
                post("/api/v1/lab/consignments/items/{id}/offers", itemId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(offerBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.referenceSnapshotId").value(snapshotId))
            .andExpect(jsonPath("$.evaluatedRuleTags", hasItem("PR-02")))
            .andExpect(jsonPath("$.evaluatedRuleTags", hasItem("PR-01")))
            .andExpect(jsonPath("$.evaluatedRuleTags", hasItem("PR-07")))
            .andReturn();

    Number offerIdNum = JsonPath.read(offerRes.getResponse().getContentAsString(), "$.id");
    long offerId = offerIdNum.longValue();

    // Verify PR-02 PriceExceptionReview auto-queued with labJustification
    Integer pr02Count =
        jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM price_exception_reviews"
                + " WHERE reference_snapshot_id = ? AND price_offer_id = ? AND trigger_rule_code = 'PR-02'",
            Integer.class,
            snapshotId,
            offerId);
    assertThat(pr02Count).isEqualTo(1);

    // 4. Seller accepts offer -> ConsignmentPriceAgreement v1 appended with referenceSnapshotId
    mockMvc
        .perform(
            post("/api/v1/consignments/offers/{id}/accept", offerId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + sellerToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.itemStatus").value("READY_TO_LIST"));

    mockMvc
        .perform(
            get("/api/v1/lab/consignments/items/{id}/price-agreements", itemId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(1)))
        .andExpect(jsonPath("$[0].versionNumber").value(1))
        .andExpect(jsonPath("$[0].agreedPriceVnd").value(9_500_000))
        .andExpect(jsonPath("$[0].referenceSnapshotId").value(snapshotId));
  }

  @Test
  @DisplayName(
      "TC-IT-W4-01 Full Wave 4 E2E: Handover AFTER_COMMIT Flywheel -> SOLD_TRANSACTION dominance -> 7-Day Return Invalidation + BR-56 -> Admin Governance")
  void tcItW401_flywheelReturnInvalidationAndAdminGovernance() throws Exception {
    String model = "FM2N" + runTag;

    // 1. Create & complete 3 real consignment sales through HTTP handover to prove AFTER_COMMIT + REQUIRES_NEW flywheel
    long[] soldPrices = {6_200_000L, 6_500_000L, 6_800_000L};
    Long thirdSaleId = null;

    for (long price : soldPrices) {
      long itemId = insertAcceptedCameraItem(labId, "Nikon", model, "F", "A");
      jdbcTemplate.update(
          "UPDATE consignment_items SET status = 'READY_TO_LIST', agreed_price_vnd = ?, price_agreed_at = now() WHERE id = ?",
          price,
          itemId);

      // Publish listing via HTTP
      String publishBody =
          """
          {
            "title": "Nikon %s Body Hang A Chinh Hang Tai Lab",
            "description": "Than may co Nikon kiem dinh hang A day du toc man trap do sang va dem sang tai Film Lab.",
            "isPickupAtLab": true,
            "isDeliveryAvailable": false
          }
          """
              .formatted(model);
      MvcResult pubRes =
          mockMvc
              .perform(
                  post("/api/v1/lab/consignments/items/{id}/listing", itemId)
                      .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(publishBody))
              .andExpect(status().isCreated())
              .andReturn();
      long listingId =
          ((Number) JsonPath.read(pubRes.getResponse().getContentAsString(), "$.id")).longValue();

      // Buyer purchases PAY_AT_LAB via HTTP
      String purchaseBody =
          """
          {
            "idempotencyKey": "%s",
            "paymentMethod": "PAY_AT_LAB",
            "handoverMethod": "PICKUP_AT_LAB"
          }
          """
              .formatted(UUID.randomUUID());
      MvcResult buyRes =
          mockMvc
              .perform(
                  post("/api/v1/consignment-listings/{id}/purchases", listingId)
                      .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken)
                      .contentType(MediaType.APPLICATION_JSON)
                      .content(purchaseBody))
              .andExpect(status().isCreated())
              .andReturn();
      long saleId =
          ((Number) JsonPath.read(buyRes.getResponse().getContentAsString(), "$.id")).longValue();
      String saleCode = JsonPath.read(buyRes.getResponse().getContentAsString(), "$.saleCode");
      thirdSaleId = saleId;

      // Lab records handover via HTTP -> commits transaction -> triggers AFTER_COMMIT Flywheel!
      MockMultipartFile dataPart =
          new MockMultipartFile(
              "data",
              "",
              MediaType.APPLICATION_JSON_VALUE,
              ("{\"saleCode\":\"" + saleCode + "\",\"note\":\"Ban giao thanh cong\"}")
                  .getBytes(StandardCharsets.UTF_8));
      MockMultipartFile photoPart =
          new MockMultipartFile("photos", "handover.jpg", MediaType.IMAGE_JPEG_VALUE, JPEG_BYTES);

      mockMvc
          .perform(
              multipart("/api/v1/lab/consignments/sales/{id}/handover", saleId)
                  .file(dataPart)
                  .file(photoPart)
                  .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.status").value("COMPLETED"));

      // Assert Flywheel inserted SOLD_TRANSACTION / INTERNAL_SALE / ELIGIBLE row!
      Integer obsCount =
          jdbcTemplate.queryForObject(
              "SELECT COUNT(*) FROM market_price_observations"
                  + " WHERE consignment_sale_id = ? AND price_space = 'SOLD_TRANSACTION'"
                  + " AND source_type = 'INTERNAL_SALE' AND eligibility = 'ELIGIBLE'"
                  + " AND observed_price_vnd = ? AND condition_grade = 'A'",
              Integer.class,
              saleId,
              price);
      assertThat(obsCount).isEqualTo(1);
    }

    // 2. Evaluate a 4th Nikon item -> must use SOLD_TRANSACTION (NOT ASKING_LISTING), NO PR-07 tag!
    long fourthItemId = insertAcceptedCameraItem(labId, "Nikon", model, "F", "A");
    MvcResult soldEvalRes =
        mockMvc
            .perform(
                get("/api/v1/lab/consignments/items/{id}/reference-price", fourthItemId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.priceSpaceUsed").value("SOLD_TRANSACTION"))
            .andExpect(jsonPath("$.matchLevel").value("EXACT_MODEL"))
            .andExpect(jsonPath("$.uniqueSampleCount").value(3))
            .andExpect(jsonPath("$.q2MedianVnd").value(6_500_000))
            .andExpect(jsonPath("$.suggestedPriceVnd").value(6_500_000))
            .andExpect(jsonPath("$.ruleTags", not(hasItem("PR-07"))))
            .andReturn();
    long soldSnapshotId =
        ((Number) JsonPath.read(soldEvalRes.getResponse().getContentAsString(), "$.id"))
            .longValue();

    // 3. Buyer submits 7-day return request on the 3rd sale -> Lab accepts -> verifies BR-56 + Flywheel EXCLUDED!
    MockMultipartFile returnData =
        new MockMultipartFile(
            "data",
            "",
            MediaType.APPLICATION_JSON_VALUE,
            "{\"reason\":\"Màn trập bị kẹt tốc độ 1/1000s ngay sau khi nhận thiết bị tại quầy Lab.\"}"
                .getBytes(StandardCharsets.UTF_8));
    MockMultipartFile retPhoto1 =
        new MockMultipartFile("photos", "ret1.jpg", MediaType.IMAGE_JPEG_VALUE, JPEG_BYTES);
    MockMultipartFile retPhoto2 =
        new MockMultipartFile("photos", "ret2.jpg", MediaType.IMAGE_JPEG_VALUE, JPEG_BYTES);

    MvcResult retRes =
        mockMvc
            .perform(
                multipart("/api/v1/consignment-sales/{id}/return-requests", thirdSaleId)
                    .file(returnData)
                    .file(retPhoto1)
                    .file(retPhoto2)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + buyerToken))
            .andExpect(status().isCreated())
            .andReturn();
    long returnRequestId =
        ((Number) JsonPath.read(retRes.getResponse().getContentAsString(), "$.id")).longValue();

    mockMvc
        .perform(
            post("/api/v1/lab/consignments/return-requests/{id}/accept", returnRequestId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("ACCEPTED"));

    // Assert 7-Day Return Invalidation downgraded the INTERNAL_SALE observation to EXCLUDED!
    String eligibilityAfterReturn =
        jdbcTemplate.queryForObject(
            "SELECT eligibility FROM market_price_observations WHERE consignment_sale_id = ?",
            String.class,
            thirdSaleId);
    assertThat(eligibilityAfterReturn).isEqualTo("EXCLUDED");

    // Assert BR-56 waived the PAY_AT_LAB commission to 0
    Long commissionAfterReturn =
        jdbcTemplate.queryForObject(
            "SELECT amount_vnd FROM commissions WHERE consignment_sale_id = ? AND kind = 'SALE'",
            Long.class,
            thirdSaleId);
    assertThat(commissionAfterReturn).isZero();

    // 4. Admin Exception Review Governance API (create PR-02 via extreme offer on 4th item -> list -> get -> patch FLAGGED -> reject PENDING)
    String extremeOfferBody =
        """
        {
          "priceVnd": 20000000,
          "justification": "Giá chào vượt ngưỡng cực đoan để kiểm thử quy trình quản trị Admin PR-02.",
          "referenceSnapshotId": %d,
          "exceptionReason": "Thử nghiệm hàng đợi ngoại lệ PR-02"
        }
        """
            .formatted(soldSnapshotId);

    mockMvc
        .perform(
            post("/api/v1/lab/consignments/items/{id}/offers", fourthItemId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(extremeOfferBody))
        .andExpect(status().isCreated())
        .andExpect(jsonPath("$.evaluatedRuleTags", hasItem("PR-02")));

    MvcResult listReviewsRes =
        mockMvc
            .perform(
                get("/api/v1/admin/reference-prices/exception-reviews")
                    .param("status", "PENDING")
                    .param("triggerRuleCode", "PR-02")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()", greaterThanOrEqualTo(1)))
            .andReturn();

    List<Number> reviewIds =
        JsonPath.read(
            listReviewsRes.getResponse().getContentAsString(),
            "$.content[?(@.referenceSnapshotId == " + soldSnapshotId + ")].id");
    assertThat(reviewIds).isNotEmpty();
    long reviewId = reviewIds.getFirst().longValue();

    // GET detail
    mockMvc
        .perform(
            get("/api/v1/admin/reference-prices/exception-reviews/{id}", reviewId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.triggerRuleCode").value("PR-02"))
        .andExpect(jsonPath("$.suggestedPriceVnd").value(6_500_000));

    // PATCH PENDING rejected with 400
    mockMvc
        .perform(
            patch("/api/v1/admin/reference-prices/exception-reviews/{id}", reviewId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"PENDING\",\"adminNotes\":\"invalid reset\"}"))
        .andExpect(status().isBadRequest());

    // PATCH FLAGGED succeeds with reviewedByAccountId & reviewedAt
    mockMvc
        .perform(
            patch("/api/v1/admin/reference-prices/exception-reviews/{id}", reviewId)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"FLAGGED\",\"adminNotes\":\"Giá cao bất thường so với giao dịch thực.\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("FLAGGED"))
        .andExpect(jsonPath("$.reviewedByAccountId").value(admin.getId()))
        .andExpect(jsonPath("$.reviewedAt").isNotEmpty());
  }

  private long insertAcceptedCameraItem(
      long targetLabId, String brand, String model, String mount, String grade) {
    Long bookingId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_bookings
              (booking_code, seller_account_id, film_lab_id, slot_start_at, slot_end_at,
               status, checked_in_at)
            VALUES (?, ?, ?, now() - interval '2 days', now() - interval '2 days' + interval '30 minutes',
                    'CHECKED_IN', now() - interval '2 days')
            RETURNING id
            """,
            Long.class,
            "CBK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
            seller.getId(),
            targetLabId);

    Long itemId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO consignment_items
              (consignment_booking_id, item_type, item_name, seller_description,
               brand, model_name, normalized_model, lens_mount, is_combo_bundle, status)
            VALUES (?, 'CAMERA_BODY', ?, 'Mo ta tinh trang may anh phim day du tren 20 ky tu.',
                    ?, ?, ?, ?, false, 'AWAITING_INSPECTION')
            RETURNING id
            """,
            Long.class,
            bookingId,
            brand + " " + model,
            brand,
            model,
            model.toUpperCase(),
            mount);

    Long reportId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO condition_reports
              (consignment_item_id, overall_grade, conclusion, inspector_account_id, inspected_at)
            VALUES (?, ?, 'ACCEPTED', ?, now() - interval '1 day')
            RETURNING id
            """,
            Long.class,
            itemId,
            grade,
            owner.getId());

    jdbcTemplate.update(
        """
        INSERT INTO condition_report_checks (condition_report_id, check_code, result, note)
        VALUES (?, 'SHUTTER', 'PASS', 'Hoat dong chinh xac')
        """,
        reportId);

    return itemId;
  }
}
