package com.fa26se088.filmlink.controller.lab;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import java.util.Map;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * B1-20 (UC13, UC05, BR-63): bảng giá in của lab ({@code /api/v1/film-labs/me/print-prices}) và
 * giá in trên trang lab công khai, trên DB thật (schema test). Khổ in lấy từ seed {@code
 * print_sizes} (3R…A4).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PrintPriceControllerIntegrationTest {

  private static final String PATH = "/api/v1/film-labs/me/print-prices";
  private static final String PUBLIC_PATH = "/api/v1/public/film-labs";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  private FilmLabFixture fixture;
  private UserAccount owner;
  private long labId;
  private long size4rId;
  private long size5rId;
  private long size6rId;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    owner = fixture.createAccount(UserAccountRole.FILM_LAB_OWNER);
    labId = fixture.createLab(owner, "Lab Giá In");
    size4rId = fixture.catalogId("print_sizes", "4R");
    size5rId = fixture.catalogId("print_sizes", "5R");
    size6rId = fixture.catalogId("print_sizes", "6R");
  }

  @AfterEach
  void cleanUp() {
    jdbcTemplate.update("DELETE FROM print_price_tiers WHERE film_lab_id = ?", labId);
    fixture.cleanUp();
  }

  /**
   * UC13, BR-63: lab lưu bảng giá in (6R trước 4R trong request) rồi đọc lại theo khổ nhỏ trước,
   * bậc tăng dần; audit {@code LAB_PRINT_PRICES_UPDATED}. Khổ thiếu bậc 1 tấm → 422, bảng giá cũ
   * giữ nguyên. {@code sizes} rỗng → xoá hết.
   */
  @Test
  @DisplayName("B1-20 lab lưu và đọc bảng giá in, thiếu bậc 1 tấm bị từ chối")
  void b120_saveAndReadPrintPrices_missingBaseTierRejected() throws Exception {
    savePrices(owner, standardPrices())
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sizes", hasSize(2)))
        .andExpect(jsonPath("$.sizes[0].code").value("4R"))
        .andExpect(jsonPath("$.sizes[0].tiers", hasSize(2)))
        .andExpect(jsonPath("$.sizes[0].tiers[0].minQuantity").value(1))
        .andExpect(jsonPath("$.sizes[0].tiers[0].unitPriceVnd").value(5_000))
        .andExpect(jsonPath("$.sizes[0].tiers[1].minQuantity").value(20))
        .andExpect(jsonPath("$.sizes[0].tiers[1].unitPriceVnd").value(4_000))
        .andExpect(jsonPath("$.sizes[1].code").value("6R"))
        .andExpect(jsonPath("$.sizes[1].tiers[0].unitPriceVnd").value(12_000));

    mockMvc
        .perform(get(PATH).header(HttpHeaders.AUTHORIZATION, bearer(owner)))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sizes", hasSize(2)))
        .andExpect(jsonPath("$.sizes[0].printSizeId").value(size4rId))
        .andExpect(jsonPath("$.sizes[1].printSizeId").value(size6rId));

    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT after_data ->> 'sizeCount' AS sizes, after_data ->> 'tierCount' AS tiers"
                + " FROM audit_logs WHERE action = 'LAB_PRINT_PRICES_UPDATED'"
                + " AND target_type = 'FILM_LAB' AND target_id = ? AND actor_account_id = ?",
            labId,
            owner.getId());
    assertThat(audit.get("sizes")).isEqualTo("2");
    assertThat(audit.get("tiers")).isEqualTo("3");

    String missingBaseTier =
        """
        {"sizes":[{"printSizeId":%d,"tiers":[{"minQuantity":1,"unitPriceVnd":5000}]},
                  {"printSizeId":%d,"tiers":[{"minQuantity":10,"unitPriceVnd":9000}]}]}
        """
            .formatted(size4rId, size5rId);
    savePrices(owner, missingBaseTier)
        .andExpect(status().isUnprocessableContent())
        .andExpect(jsonPath("$.errorCode").value("LAB_PRINT_PRICE_BASE_TIER_MISSING"))
        .andExpect(jsonPath("$.errors[0].field").value("sizes[1].tiers"))
        .andExpect(
            jsonPath("$.errors[0].message").value("Mỗi khổ in phải có giá cho số lượng từ 1 tấm."));
    assertThat(tierCount()).isEqualTo(3);

    String duplicateTier =
        """
        {"sizes":[{"printSizeId":%d,"tiers":[{"minQuantity":1,"unitPriceVnd":5000},
                                              {"minQuantity":1,"unitPriceVnd":4000}]}]}
        """
            .formatted(size4rId);
    savePrices(owner, duplicateTier)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errors[0].field").value("sizes[0].tiers[1].minQuantity"));

    savePrices(owner, "{\"sizes\":[]}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.sizes", hasSize(0)));
    assertThat(tierCount()).isZero();
  }

  /** UC05, BR-63: trang lab công khai có {@code printPrices} theo khổ, bậc tăng dần. */
  @Test
  @DisplayName("B1-20 public lab trả printPrices")
  void b120_publicLabReturnsPrintPrices() throws Exception {
    fixture.insertReadyMachines(labId);
    fixture.insertPackage(labId, "C-41 35mm", "DEVELOPING", "C41", "135", 60_000, "ON_SALE");
    fixture.setAcceptingOrders(labId, true);
    savePrices(owner, standardPrices()).andExpect(status().isOk());

    mockMvc
        .perform(get(PUBLIC_PATH + "/" + labId))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.packages", hasSize(1)))
        .andExpect(jsonPath("$.printPrices", hasSize(2)))
        .andExpect(jsonPath("$.printPrices[0].code").value("4R"))
        .andExpect(jsonPath("$.printPrices[0].displayName").value("4R (10x15 cm)"))
        .andExpect(jsonPath("$.printPrices[0].tiers[1].minQuantity").value(20))
        .andExpect(jsonPath("$.printPrices[0].tiers[1].unitPriceVnd").value(4_000))
        .andExpect(jsonPath("$.printPrices[1].code").value("6R"));
  }

  @Test
  void photographerGets403() throws Exception {
    UserAccount photographer = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    savePrices(photographer, standardPrices()).andExpect(status().isForbidden());
  }

  /** 4R: bậc 1 → 5.000, bậc 20 → 4.000; 6R: bậc 1 → 12.000 (6R gửi trước). */
  private String standardPrices() {
    return """
        {"sizes":[{"printSizeId":%d,"tiers":[{"minQuantity":1,"unitPriceVnd":12000}]},
                  {"printSizeId":%d,"tiers":[{"minQuantity":20,"unitPriceVnd":4000},
                                             {"minQuantity":1,"unitPriceVnd":5000}]}]}
        """
        .formatted(size6rId, size4rId);
  }

  private ResultActions savePrices(UserAccount account, String body) throws Exception {
    return mockMvc.perform(
        put(PATH)
            .header(HttpHeaders.AUTHORIZATION, bearer(account))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private Integer tierCount() {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM print_price_tiers WHERE film_lab_id = ?", Integer.class, labId);
  }

  private String bearer(UserAccount account) {
    return "Bearer "
        + jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
  }
}
