package com.fa26se088.filmlink.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.fa26se088.filmlink.client.llm.LlmClient;
import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.security.JwtTokenProvider;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.fa26se088.filmlink.utils.TestImages;
import java.lang.reflect.Parameter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockPart;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * HD-02 (CR-06): quét mọi endpoint của bảy domain {@link #DOMAINS} với dữ liệu hỏng; không endpoint
 * nào được trả 500.
 *
 * <p>Không gọi LLM: {@link LlmClient} là mock ({@code isAvailable = false}).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RequestValidationScanIntegrationTest {

  private static final Set<String> DOMAINS =
      Set.of("lab", "machine", "order", "archive", "ai", "community", "moderation");
  private static final Set<HttpMethod> WRITE_METHODS =
      Set.of(HttpMethod.POST, HttpMethod.PUT, HttpMethod.PATCH);
  private static final String CONTROLLER_PACKAGE = "com.fa26se088.filmlink.controller.";
  private static final String BROKEN_JSON = "{\"a\": ";

  @Autowired private MockMvc mockMvc;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping handlerMapping;

  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  @MockitoBean private LlmClient llmClient;

  private FilmLabFixture fixture;
  private final List<UserAccount> accounts = new ArrayList<>();

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    for (UserAccountRole role : UserAccountRole.values()) {
      UserAccount account = fixture.createAccount(role);
      accounts.add(account);
      if (role == UserAccountRole.FILM_LAB_OWNER) {
        fixture.createLab(account, "Lab Quét Validation");
      }
    }
  }

  @AfterEach
  void cleanUp() {
    // "{}" là body hợp lệ của bài feed (mô tả không bắt buộc) nên bộ quét tạo được bài.
    for (UserAccount account : accounts) {
      jdbcTemplate
          .queryForList(
              "SELECT i.blob_key FROM photo_feed_post_images i JOIN photo_feed_posts p"
                  + " ON p.id = i.photo_feed_post_id WHERE p.author_account_id = ?",
              String.class,
              account.getId())
          .forEach(storageClient::delete);
      jdbcTemplate.update(
          "DELETE FROM photo_feed_posts WHERE author_account_id = ?", account.getId());
      jdbcTemplate.update("DELETE FROM ai_interactions WHERE user_account_id = ?", account.getId());
    }
    accounts.clear();
    fixture.cleanUp();
  }

  @Test
  @DisplayName("HD-02 body {}, null, [], rỗng: không endpoint ghi nào của 7 domain trả 500")
  void emptyBodies_neverReturn500() throws Exception {
    List<Endpoint> endpoints = endpoints(WRITE_METHODS);
    assertThat(endpoints).hasSizeGreaterThan(40);
    List<String> failures = new ArrayList<>();
    for (Endpoint endpoint : endpoints) {
      for (UserAccount account : accounts) {
        for (String body : Arrays.asList("{}", "null", "[]", "", null)) {
          MockHttpServletResponse response = send(endpoint, "999999999", account, body);
          if (response.getStatus() == 500) {
            failures.add(endpoint.label() + " [" + account.getRole() + "] body=" + body);
          }
        }
      }
    }
    assertThat(failures).isEmpty();
  }

  @Test
  @DisplayName("HD-02 JSON hỏng: mọi endpoint ghi có body của 7 domain trả 400 VALIDATION_ERROR")
  void brokenJson_returns400ProblemDetail() throws Exception {
    List<String> failures = new ArrayList<>();
    for (Endpoint endpoint : endpoints(WRITE_METHODS)) {
      for (UserAccount account : accounts) {
        MockHttpServletResponse response = send(endpoint, "999999999", account, BROKEN_JSON);
        String content = response.getContentAsString(StandardCharsets.UTF_8);
        boolean ok =
            endpoint.readsJson()
                ? response.getStatus() == 400
                    && String.valueOf(response.getContentType())
                        .startsWith("application/problem+json")
                    && content.contains("VALIDATION_ERROR")
                : response.getStatus() != 500;
        if (!ok) {
          failures.add(
              endpoint.label() + " [" + account.getRole() + "] " + response.getStatus() + content);
        }
      }
    }
    assertThat(failures).isEmpty();
  }

  @Test
  @DisplayName("HD-02 gửi JSON vào endpoint multipart, hoặc multipart thiếu part: không trả 500")
  void wrongContentType_neverReturns500() throws Exception {
    List<String> failures = new ArrayList<>();
    for (Endpoint endpoint : endpoints(WRITE_METHODS)) {
      if (!endpoint.multipart()) {
        continue;
      }
      String path = endpoint.path("999999999");
      for (UserAccount account : accounts) {
        for (AbstractMockHttpServletRequestBuilder<?> builder :
            List.<AbstractMockHttpServletRequestBuilder<?>>of(
                request(endpoint.method(), path)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{}"),
                multipart(endpoint.method(), path),
                request(endpoint.method(), path))) {
          if (perform(builder, account).getStatus() == 500) {
            failures.add(endpoint.label() + " [" + account.getRole() + "]");
          }
        }
      }
    }
    assertThat(failures).isEmpty();
  }

  @Test
  @DisplayName("HD-02 path variable 0, âm, sai kiểu và page cực lớn: không endpoint nào trả 500")
  void badPathAndPage_neverReturn500() throws Exception {
    List<String> failures = new ArrayList<>();
    for (Endpoint endpoint :
        endpoints(
            Set.of(
                HttpMethod.GET,
                HttpMethod.POST,
                HttpMethod.PUT,
                HttpMethod.PATCH,
                HttpMethod.DELETE))) {
      for (UserAccount account : accounts) {
        for (String id : List.of("0", "-1", "abc", "99999999999999999999")) {
          if (send(endpoint, id, account, "{}").getStatus() == 500) {
            failures.add(endpoint.label() + " [" + account.getRole() + "] id=" + id);
          }
        }
        if (endpoint.method() == HttpMethod.GET) {
          MockHttpServletRequestBuilder builder =
              request(HttpMethod.GET, endpoint.path("1"))
                  .param("page", "2147483647")
                  .param("size", "100");
          if (perform(builder, account).getStatus() == 500) {
            failures.add(endpoint.label() + " [" + account.getRole() + "] page=2147483647");
          }
        }
      }
    }
    assertThat(failures).isEmpty();
  }

  // ---------------------------------------------------------------- gửi request

  private MockHttpServletResponse send(
      Endpoint endpoint, String id, UserAccount account, String body) throws Exception {
    String path = endpoint.path(id);
    if (!endpoint.multipart()) {
      MockHttpServletRequestBuilder builder = request(endpoint.method(), path);
      if (body != null) {
        builder.contentType(MediaType.APPLICATION_JSON).content(body);
      }
      return perform(builder, account);
    }
    MockMultipartHttpServletRequestBuilder builder = multipart(endpoint.method(), path);
    byte[] png = TestImages.encode(TestImages.corners(), "png");
    for (Parameter parameter : endpoint.handler().getMethod().getParameters()) {
      String name = partName(parameter);
      if (name == null) {
        continue;
      }
      if (isFile(parameter)) {
        builder.file(new MockMultipartFile(name, "anh.png", "image/png", png));
      } else if (body != null) {
        MockPart part = new MockPart(name, body.getBytes(StandardCharsets.UTF_8));
        part.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        builder.part(part);
      }
    }
    return perform(builder, account);
  }

  private MockHttpServletResponse perform(
      AbstractMockHttpServletRequestBuilder<?> builder, UserAccount account) throws Exception {
    String token =
        jwtTokenProvider.generateAccessToken(
            account.getId(), account.getEmail(), account.getRole());
    return mockMvc
        .perform(builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
        .andReturn()
        .getResponse();
  }

  // ---------------------------------------------------------------- quét endpoint

  private List<Endpoint> endpoints(Set<HttpMethod> methods) {
    List<Endpoint> result = new ArrayList<>();
    for (Map.Entry<RequestMappingInfo, HandlerMethod> entry :
        handlerMapping.getHandlerMethods().entrySet()) {
      String packageName = entry.getValue().getBeanType().getPackageName();
      if (!packageName.startsWith(CONTROLLER_PACKAGE)
          || !DOMAINS.contains(packageName.substring(CONTROLLER_PACKAGE.length()))) {
        continue;
      }
      for (String pattern : entry.getKey().getPatternValues()) {
        for (RequestMethod method : entry.getKey().getMethodsCondition().getMethods()) {
          HttpMethod httpMethod = method.asHttpMethod();
          if (methods.contains(httpMethod)) {
            result.add(new Endpoint(httpMethod, pattern, entry.getValue()));
          }
        }
      }
    }
    return result;
  }

  private static String partName(Parameter parameter) {
    RequestPart part = parameter.getAnnotation(RequestPart.class);
    if (part != null) {
      return part.name().isEmpty() && part.value().isEmpty()
          ? parameter.getName()
          : part.name().isEmpty() ? part.value() : part.name();
    }
    if (isFile(parameter)) {
      RequestParam param = parameter.getAnnotation(RequestParam.class);
      return param == null || (param.name().isEmpty() && param.value().isEmpty())
          ? parameter.getName()
          : param.name().isEmpty() ? param.value() : param.name();
    }
    return null;
  }

  private static boolean isFile(Parameter parameter) {
    return parameter.getParameterizedType().getTypeName().contains(MultipartFile.class.getName());
  }

  private record Endpoint(HttpMethod method, String pattern, HandlerMethod handler) {

    String label() {
      return method + " " + pattern;
    }

    boolean multipart() {
      return Arrays.stream(handler.getMethod().getParameters()).anyMatch(p -> partName(p) != null);
    }

    boolean readsJson() {
      return Arrays.stream(handler.getMethod().getParameters())
          .anyMatch(
              p ->
                  p.isAnnotationPresent(RequestBody.class)
                      || (p.isAnnotationPresent(RequestPart.class) && !isFile(p)));
    }

    /** Thay path variable kiểu enum bằng hằng số đầu tiên, còn lại bằng {@code id}. */
    String path(String id) {
      String path = pattern;
      for (Parameter parameter : handler.getMethod().getParameters()) {
        if (parameter.isAnnotationPresent(PathVariable.class) && parameter.getType().isEnum()) {
          path =
              path.replace(
                  "{" + parameter.getName() + "}",
                  parameter.getType().getEnumConstants()[0].toString());
        }
      }
      return path.replaceAll("\\{[^}]+}", id);
    }
  }
}
