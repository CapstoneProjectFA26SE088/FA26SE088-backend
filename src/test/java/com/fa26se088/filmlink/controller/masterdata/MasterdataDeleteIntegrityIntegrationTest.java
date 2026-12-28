package com.fa26se088.filmlink.controller.masterdata;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.entity.account.enums.UserAccountStatus;
import com.fa26se088.filmlink.entity.masterdata.FilmFormat;
import com.fa26se088.filmlink.entity.masterdata.FilmProcess;
import com.fa26se088.filmlink.entity.masterdata.FilmStock;
import com.fa26se088.filmlink.entity.masterdata.ServiceType;
import com.fa26se088.filmlink.entity.masterdata.enums.CatalogStatus;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.repository.masterdata.FilmFormatRepository;
import com.fa26se088.filmlink.repository.masterdata.FilmProcessRepository;
import com.fa26se088.filmlink.repository.masterdata.FilmStockRepository;
import com.fa26se088.filmlink.repository.masterdata.ServiceTypeRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MasterdataDeleteIntegrityIntegrationTest {

  @Autowired private MockMvc mockMvc;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private FilmProcessRepository filmProcessRepository;
  @Autowired private FilmFormatRepository filmFormatRepository;
  @Autowired private ServiceTypeRepository serviceTypeRepository;
  @Autowired private FilmStockRepository filmStockRepository;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private PasswordEncoder passwordEncoder;
  @Autowired private JdbcTemplate jdbcTemplate;

  private UserAccount admin;
  private String adminBearer;
  private String suffix;

  @BeforeEach
  void setUp() {
    suffix = UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    admin = new UserAccount();
    admin.setEmail("admin.p14." + suffix.toLowerCase() + "@filmlink.test");
    admin.setPasswordHash(passwordEncoder.encode("Admin@123456"));
    admin.setFullName("Admin P14");
    admin.setRole(UserAccountRole.ADMIN);
    admin.setStatus(UserAccountStatus.ACTIVE);
    admin = userAccountRepository.save(admin);
    adminBearer =
        "Bearer "
            + jwtTokenProvider.generateAccessToken(
                admin.getId(), admin.getEmail(), admin.getRole());
  }

  @AfterEach
  void tearDown() {
    // audit_logs is append-only (BR-32), so unique per-test admin accounts are left intact.
  }

  @Test
  @DisplayName("P14-IT-01 DELETE in-use film process returns 422 MASTERDATA_IN_USE with usages")
  void deleteFilmProcess_inUse_returns422WithUsages() throws Exception {
    FilmProcess process = new FilmProcess();
    process.setCode("P14P_" + suffix);
    process.setDisplayName("Process " + suffix);
    process.setStatus(CatalogStatus.ACTIVE);
    process = filmProcessRepository.save(process);

    FilmStock stock = new FilmStock();
    stock.setStockName("Stock " + suffix);
    stock.setManufacturer("Brand");
    stock.setIso((short) 400);
    stock.setDefaultFilmProcess(process);
    stock.setStatus(CatalogStatus.ACTIVE);
    stock = filmStockRepository.save(stock);

    try {
      mockMvc
          .perform(
              delete("/api/v1/film-processes/" + process.getId())
                  .header(HttpHeaders.AUTHORIZATION, adminBearer))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.errorCode").value("MASTERDATA_IN_USE"))
          .andExpect(jsonPath("$.usages[0].table").value("film_stocks"))
          .andExpect(jsonPath("$.usages[0].count").value(1));
    } finally {
      filmStockRepository.deleteById(stock.getId());
      filmProcessRepository.deleteById(process.getId());
    }
  }

  @Test
  @DisplayName(
      "P14-IT-02 DELETE in-use film format, service type and film stock return 422 MASTERDATA_IN_USE")
  void deleteFormatServiceTypeAndStock_inUse_returns422WithUsages() throws Exception {
    FilmProcess process = new FilmProcess();
    process.setCode("P14R_" + suffix);
    process.setDisplayName("Process Ref " + suffix);
    process.setStatus(CatalogStatus.ACTIVE);
    process = filmProcessRepository.save(process);

    FilmFormat format = new FilmFormat();
    format.setCode("P14F_" + suffix);
    format.setDisplayName("Format " + suffix);
    format.setStatus(CatalogStatus.ACTIVE);
    format = filmFormatRepository.save(format);

    ServiceType serviceType = new ServiceType();
    serviceType.setCode("P14S_" + suffix);
    serviceType.setDisplayName("Service " + suffix);
    serviceType.setStatus(CatalogStatus.ACTIVE);
    serviceType = serviceTypeRepository.save(serviceType);

    FilmStock stock = new FilmStock();
    stock.setStockName("Stock Ref " + suffix);
    stock.setManufacturer("Kodak");
    stock.setIso((short) 200);
    stock.setDefaultFilmProcess(process);
    stock.setStatus(CatalogStatus.ACTIVE);
    stock = filmStockRepository.save(stock);

    Long labAppId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO lab_registration_applications
              (application_code, lab_name, tax_code, address_line, district, province,
               contact_email, contact_phone, status)
            VALUES (?, 'Lab P14', '0101234567', '123 Le Loi', 'Quan 1', 'TP HCM',
                    'labp14@test.vn', '0901234567', 'PENDING_REVIEW')
            RETURNING id
            """,
            Long.class,
            "APP-" + suffix);

    jdbcTemplate.update(
        "INSERT INTO lab_registration_application_film_formats (lab_registration_application_id, film_format_id) VALUES (?, ?)",
        labAppId,
        format.getId());
    jdbcTemplate.update(
        "INSERT INTO lab_registration_application_service_types (lab_registration_application_id, service_type_id) VALUES (?, ?)",
        labAppId,
        serviceType.getId());

    Long postId =
        jdbcTemplate.queryForObject(
            """
            INSERT INTO photo_feed_posts (author_account_id, caption, film_stock_id, status)
            VALUES (?, 'Test caption for P14 stock usage', ?, 'VISIBLE')
            RETURNING id
            """,
            Long.class,
            admin.getId(),
            stock.getId());

    try {
      mockMvc
          .perform(
              delete("/api/v1/film-formats/" + format.getId())
                  .header(HttpHeaders.AUTHORIZATION, adminBearer))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.errorCode").value("MASTERDATA_IN_USE"))
          .andExpect(
              jsonPath("$.usages[0].table").value("lab_registration_application_film_formats"))
          .andExpect(jsonPath("$.usages[0].count").value(1));

      mockMvc
          .perform(
              delete("/api/v1/service-types/" + serviceType.getId())
                  .header(HttpHeaders.AUTHORIZATION, adminBearer))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.errorCode").value("MASTERDATA_IN_USE"))
          .andExpect(
              jsonPath("$.usages[0].table").value("lab_registration_application_service_types"))
          .andExpect(jsonPath("$.usages[0].count").value(1));

      mockMvc
          .perform(
              delete("/api/v1/film-stocks/" + stock.getId())
                  .header(HttpHeaders.AUTHORIZATION, adminBearer))
          .andExpect(status().isUnprocessableContent())
          .andExpect(jsonPath("$.errorCode").value("MASTERDATA_IN_USE"))
          .andExpect(jsonPath("$.usages[0].table").value("photo_feed_posts"))
          .andExpect(jsonPath("$.usages[0].count").value(1));
    } finally {
      jdbcTemplate.update("DELETE FROM photo_feed_posts WHERE id = ?", postId);
      jdbcTemplate.update("DELETE FROM lab_registration_applications WHERE id = ?", labAppId);
      filmStockRepository.deleteById(stock.getId());
      serviceTypeRepository.deleteById(serviceType.getId());
      filmFormatRepository.deleteById(format.getId());
      filmProcessRepository.deleteById(process.getId());
    }
  }

  @Test
  @DisplayName("P14-IT-03 DELETE unreferenced masterdata items succeeds with 204")
  void deleteUnreferencedItems_succeedsWith204() throws Exception {
    FilmProcess process = new FilmProcess();
    process.setCode("P14U_" + suffix);
    process.setDisplayName("Unused Process " + suffix);
    process.setStatus(CatalogStatus.ACTIVE);
    process = filmProcessRepository.save(process);

    FilmFormat format = new FilmFormat();
    format.setCode("P14UF_" + suffix);
    format.setDisplayName("Unused Format " + suffix);
    format.setStatus(CatalogStatus.ACTIVE);
    format = filmFormatRepository.save(format);

    ServiceType serviceType = new ServiceType();
    serviceType.setCode("P14US_" + suffix);
    serviceType.setDisplayName("Unused Service " + suffix);
    serviceType.setStatus(CatalogStatus.ACTIVE);
    serviceType = serviceTypeRepository.save(serviceType);

    FilmStock stock = new FilmStock();
    stock.setStockName("Unused Stock " + suffix);
    stock.setManufacturer("Ilford");
    stock.setIso((short) 100);
    stock.setDefaultFilmProcess(process);
    stock.setStatus(CatalogStatus.ACTIVE);
    stock = filmStockRepository.save(stock);

    mockMvc
        .perform(
            delete("/api/v1/film-stocks/" + stock.getId())
                .header(HttpHeaders.AUTHORIZATION, adminBearer))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(
            delete("/api/v1/film-processes/" + process.getId())
                .header(HttpHeaders.AUTHORIZATION, adminBearer))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(
            delete("/api/v1/film-formats/" + format.getId())
                .header(HttpHeaders.AUTHORIZATION, adminBearer))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(
            delete("/api/v1/service-types/" + serviceType.getId())
                .header(HttpHeaders.AUTHORIZATION, adminBearer))
        .andExpect(status().isNoContent());
  }
}
