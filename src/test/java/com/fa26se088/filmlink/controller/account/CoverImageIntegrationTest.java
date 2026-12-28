package com.fa26se088.filmlink.controller.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.jayway.jsonpath.JsonPath;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import javax.imageio.ImageIO;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

/** Integration tests cho P15 · N-08, BE2-09 Ảnh bìa trang cá nhân người dùng (cover image). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CoverImageIntegrationTest {

  private static final String ME = "/api/v1/accounts/me";

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  private FilmLabFixture fixture;
  private UserAccount account;
  private String bearer;
  private byte[] validPng;
  private byte[] validJpeg;

  @BeforeEach
  void setUp() throws IOException {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    account = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    bearer =
        "Bearer "
            + jwtTokenProvider.generateAccessToken(
                account.getId(), account.getEmail(), account.getRole());
    validPng = createImageBytes("png");
    validJpeg = createImageBytes("jpeg");
  }

  @AfterEach
  void cleanUp() {
    fixture.cleanUp();
  }

  @Test
  @DisplayName("P15-01 Upload, replace (deletes old blob), public profile includes coverUrl, delete 204 & idempotent")
  void coverLifecycleAndPublicProfile() throws Exception {
    mockMvc
        .perform(get(ME).header(HttpHeaders.AUTHORIZATION, bearer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.coverUrl").isEmpty());

    // Upload first cover (JPEG)
    String firstBody =
        mockMvc
            .perform(
                multipart(HttpMethod.PUT, ME + "/cover")
                    .file(new MockMultipartFile("file", "cover1.jpg", "image/jpeg", validJpeg))
                    .header(HttpHeaders.AUTHORIZATION, bearer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.coverUrl").isNotEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String firstBlobKey =
        jdbcTemplate.queryForObject(
            "SELECT cover_blob_key FROM user_accounts WHERE id = ?", String.class, account.getId());
    assertThat(firstBlobKey).startsWith("cover-image/");
    assertThat((String) JsonPath.read(firstBody, "$.coverUrl")).isNotBlank();

    // Public profile includes coverUrl
    mockMvc
        .perform(get("/api/v1/public/users/{accountId}", account.getId()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.coverUrl").isNotEmpty());

    // Replace with PNG -> old blob deleted after commit
    String secondBody =
        mockMvc
            .perform(
                multipart(HttpMethod.PUT, ME + "/cover")
                    .file(new MockMultipartFile("file", "cover2.png", "image/png", validPng))
                    .header(HttpHeaders.AUTHORIZATION, bearer))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.coverUrl").isNotEmpty())
            .andReturn()
            .getResponse()
            .getContentAsString();
    String secondBlobKey =
        jdbcTemplate.queryForObject(
            "SELECT cover_blob_key FROM user_accounts WHERE id = ?", String.class, account.getId());
    assertThat(secondBlobKey).startsWith("cover-image/").isNotEqualTo(firstBlobKey);
    assertThatThrownBy(() -> storageClient.download(firstBlobKey))
        .isInstanceOf(BusinessException.class);

    // Signed URL is downloadable
    URI signedUri = URI.create(JsonPath.read(secondBody, "$.coverUrl"));
    mockMvc
        .perform(get(URI.create(signedUri.getRawPath() + "?" + signedUri.getRawQuery())))
        .andExpect(status().isOk());

    // Delete -> 204 & blob deleted
    mockMvc
        .perform(delete(ME + "/cover").header(HttpHeaders.AUTHORIZATION, bearer))
        .andExpect(status().isNoContent());
    assertThatThrownBy(() -> storageClient.download(secondBlobKey))
        .isInstanceOf(BusinessException.class);

    // Second delete is idempotent 204
    mockMvc
        .perform(delete(ME + "/cover").header(HttpHeaders.AUTHORIZATION, bearer))
        .andExpect(status().isNoContent());

    mockMvc
        .perform(get(ME).header(HttpHeaders.AUTHORIZATION, bearer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.coverUrl").isEmpty());
  }

  @Test
  @DisplayName("P15-02 Non-image / corrupt file returns 400 STORAGE_FILE_TYPE_NOT_ALLOWED")
  void invalidFileReturns400() throws Exception {
    MockMultipartFile corrupt =
        new MockMultipartFile(
            "file", "bad.jpg", "image/jpeg", "not a valid image".getBytes(StandardCharsets.UTF_8));
    mockMvc
        .perform(
            multipart(HttpMethod.PUT, ME + "/cover")
                .file(corrupt)
                .header(HttpHeaders.AUTHORIZATION, bearer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("STORAGE_FILE_TYPE_NOT_ALLOWED"));
  }

  @Test
  @DisplayName("P15-03 Oversized file > 10MB returns 413 STORAGE_FILE_TOO_LARGE")
  void oversizedFileReturns413() throws Exception {
    byte[] oversized = new byte[10 * 1024 * 1024 + 1024];
    oversized[0] = (byte) 0xFF;
    oversized[1] = (byte) 0xD8;
    oversized[2] = (byte) 0xFF;
    MockMultipartFile huge =
        new MockMultipartFile("file", "huge.jpg", "image/jpeg", oversized);
    mockMvc
        .perform(
            multipart(HttpMethod.PUT, ME + "/cover")
                .file(huge)
                .header(HttpHeaders.AUTHORIZATION, bearer))
        .andExpect(status().isContentTooLarge())
        .andExpect(jsonPath("$.errorCode").value("STORAGE_FILE_TOO_LARGE"));
  }

  private static byte[] createImageBytes(String format) throws IOException {
    BufferedImage image = new BufferedImage(32, 16, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    try {
      g.setColor(Color.DARK_GRAY);
      g.fillRect(0, 0, 32, 16);
    } finally {
      g.dispose();
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(image, format, out);
    return out.toByteArray();
  }
}
