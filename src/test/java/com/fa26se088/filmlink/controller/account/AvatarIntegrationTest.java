package com.fa26se088.filmlink.controller.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
import java.net.URI;
import java.nio.charset.StandardCharsets;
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

/** ACC-09: ảnh đại diện trên DB thật (schema test), storage test ghi vào thư mục tạm. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AvatarIntegrationTest {

  private static final String ME = "/api/v1/accounts/me";
  private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};

  @Autowired private MockMvc mockMvc;
  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  private FilmLabFixture fixture;
  private String bearer;

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    UserAccount account = fixture.createAccount(UserAccountRole.PHOTOGRAPHER);
    bearer =
        "Bearer "
            + jwtTokenProvider.generateAccessToken(
                account.getId(), account.getEmail(), account.getRole());
  }

  @AfterEach
  void cleanUp() {
    fixture.cleanUp();
  }

  @Test
  @DisplayName("ACC-09 tải lên, thay, xem và gỡ ảnh đại diện")
  void avatarLifecycle() throws Exception {
    mockMvc
        .perform(get(ME).header(HttpHeaders.AUTHORIZATION, bearer))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.avatarUrl").isEmpty());

    String firstKey = JsonPath.read(upload(), "$.avatarBlobKey");
    String second = upload();
    String secondKey = JsonPath.read(second, "$.avatarBlobKey");
    assertThat(secondKey).startsWith("avatar/").isNotEqualTo(firstKey);
    assertMissing(firstKey);

    URI url = URI.create(JsonPath.read(second, "$.avatarUrl"));
    mockMvc
        .perform(get(URI.create(url.getRawPath() + "?" + url.getRawQuery())))
        .andExpect(status().isOk())
        .andExpect(content().bytes(PNG));

    mockMvc
        .perform(delete(ME + "/avatar").header(HttpHeaders.AUTHORIZATION, bearer))
        .andExpect(status().isNoContent());
    assertMissing(secondKey);
    mockMvc
        .perform(get(ME).header(HttpHeaders.AUTHORIZATION, bearer))
        .andExpect(jsonPath("$.avatarBlobKey").isEmpty())
        .andExpect(jsonPath("$.avatarUrl").isEmpty());
  }

  @Test
  @DisplayName("SCR-05 file không phải ảnh trả 400")
  void notAnImage_returns400() throws Exception {
    MockMultipartFile text =
        new MockMultipartFile(
            "file", "a.png", "image/png", "not an image".getBytes(StandardCharsets.UTF_8));
    mockMvc
        .perform(
            multipart(HttpMethod.PUT, ME + "/avatar")
                .file(text)
                .header(HttpHeaders.AUTHORIZATION, bearer))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.errorCode").value("STORAGE_FILE_TYPE_NOT_ALLOWED"));
  }

  @Test
  @DisplayName("ACC-09 chưa đăng nhập không tải ảnh được")
  void anonymous_returns401() throws Exception {
    mockMvc
        .perform(
            multipart(HttpMethod.PUT, ME + "/avatar")
                .file(new MockMultipartFile("file", "a.png", "image/png", PNG)))
        .andExpect(status().isUnauthorized());
  }

  private String upload() throws Exception {
    return mockMvc
        .perform(
            multipart(HttpMethod.PUT, ME + "/avatar")
                .file(new MockMultipartFile("file", "a.png", "image/png", PNG))
                .header(HttpHeaders.AUTHORIZATION, bearer))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString(StandardCharsets.UTF_8);
  }

  private void assertMissing(String blobKey) {
    assertThatThrownBy(() -> storageClient.download(blobKey))
        .isInstanceOf(BusinessException.class);
  }
}
