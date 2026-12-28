package com.fa26se088.filmlink.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.fa26se088.filmlink.client.storage.StorageClient;
import com.fa26se088.filmlink.entity.account.UserAccount;
import com.fa26se088.filmlink.entity.account.enums.UserAccountRole;
import com.fa26se088.filmlink.repository.account.UserAccountRepository;
import com.fa26se088.filmlink.service.lab.impl.FilmLabFixture;
import com.jayway.jsonpath.JsonPath;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ValueConstants;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * TC-NFR-02 (NFR-SEC, CR-06, CR-14): quét mọi endpoint {@code /api/**} đăng ký trong {@link
 * RequestMappingHandlerMapping}, bỏ các đường dẫn công khai khai báo trong {@link SecurityConfig}.
 *
 * <ul>
 *   <li>Không token → 401 dạng {@code ProblemDetail} (100% endpoint được bảo vệ).
 *   <li>Token hết hạn → 401 dạng {@code ProblemDetail} (100% endpoint được bảo vệ).
 *   <li>Sai role → 403 dạng {@code ProblemDetail}: kiểm mọi endpoint có {@code @PreAuthorize}
 *       {@code hasRole / hasAnyRole} gọi được không cần body hay tham số bắt buộc (body / tham số
 *       thiếu bị Spring MVC trả 400 trước khi tới method security). Endpoint phân quyền ở tầng
 *       service (CR-14) không suy ra được "role sai" một cách tổng quát nên chỉ được đếm và in ra.
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EndpointSecurityScanIntegrationTest {

  private static final AntPathMatcher MATCHER = new AntPathMatcher();
  private static final Pattern PATH_VARIABLE = Pattern.compile("\\{[^}]+}");
  private static final Pattern ROLE_EXPRESSION =
      Pattern.compile("^\\s*(hasRole|hasAnyRole)\\(([^()]*)\\)\\s*$");
  private static final Pattern QUOTED_ROLE = Pattern.compile("'([A-Z_]+)'");
  private static final Set<Class<?>> SIMPLE_PATH_TYPES =
      Set.of(Long.class, long.class, Integer.class, int.class, String.class);

  @Autowired private MockMvc mockMvc;

  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  private RequestMappingHandlerMapping handlerMapping;

  @Autowired private JwtTokenProvider jwtTokenProvider;
  @Autowired private JwtProperties jwtProperties;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private UserAccountRepository userAccountRepository;
  @Autowired private ApplicationEventPublisher eventPublisher;
  @Autowired private TransactionTemplate transactionTemplate;
  @Autowired private StorageClient storageClient;

  private FilmLabFixture fixture;
  private final Map<UserAccountRole, UserAccount> accounts = new EnumMap<>(UserAccountRole.class);

  @BeforeEach
  void setUp() {
    fixture =
        new FilmLabFixture(
            jdbcTemplate, userAccountRepository, eventPublisher, transactionTemplate, storageClient);
    for (UserAccountRole role : UserAccountRole.values()) {
      accounts.put(role, fixture.createAccount(role));
    }
  }

  @AfterEach
  void cleanUp() {
    fixture.cleanUp();
  }

  @Test
  @DisplayName("TC-NFR-02 mọi endpoint được bảo vệ: không token -> 401, token hết hạn -> 401,"
      + " sai role -> 403, đều là ProblemDetail")
  void tcNfr02_everyProtectedEndpointAnswers401And403AsProblemDetail() throws Exception {
    List<Endpoint> endpoints = protectedEndpoints();
    assertThat(endpoints).hasSizeGreaterThan(50);

    String expiredToken = expiredTokenFor(accounts.get(UserAccountRole.ADMIN));
    List<String> failures = new ArrayList<>();
    for (Endpoint endpoint : endpoints) {
      expectProblem(endpoint, null, 401, "không token", failures);
      expectProblem(endpoint, expiredToken, 401, "token hết hạn", failures);
    }

    int roleChecked = 0;
    List<String> serviceLevel = new ArrayList<>();
    List<String> roleSkipped = new ArrayList<>();
    for (Endpoint endpoint : endpoints) {
      PreAuthorize preAuthorize = preAuthorizeOf(endpoint.handler());
      if (preAuthorize == null) {
        serviceLevel.add(endpoint.label());
        continue;
      }
      UserAccountRole wrongRole = wrongRoleFor(preAuthorize.value());
      if (wrongRole == null || !callableWithoutInput(endpoint.handler())) {
        roleSkipped.add(endpoint.label() + " [" + preAuthorize.value() + "]");
        continue;
      }
      String token = tokenFor(accounts.get(wrongRole));
      expectProblem(endpoint, token, 403, "role " + wrongRole, failures);
      roleChecked++;
    }

    System.out.printf(
        "[TC-NFR-02] protected=%d, 401 checks=%d, 403 checked=%d, 403 skipped (cần body/tham số)"
            + "=%d, phân quyền tầng service=%d%n",
        endpoints.size(), endpoints.size() * 2, roleChecked, roleSkipped.size(), serviceLevel.size());
    roleSkipped.forEach(e -> System.out.println("[TC-NFR-02] 403-skipped " + e));
    serviceLevel.forEach(e -> System.out.println("[TC-NFR-02] service-level " + e));
    assertThat(roleChecked).isPositive();
    assertThat(failures).isEmpty();
  }

  // ---------------------------------------------------------------- quét endpoint

  private List<Endpoint> protectedEndpoints() {
    String[] publicPost =
        (String[]) ReflectionTestUtils.getField(SecurityConfig.class, "PUBLIC_POST_PATHS");
    String[] publicPut =
        (String[]) ReflectionTestUtils.getField(SecurityConfig.class, "PUBLIC_PUT_PATHS");
    String[] publicGet =
        (String[]) ReflectionTestUtils.getField(SecurityConfig.class, "PUBLIC_GET_PATHS");
    List<Endpoint> result = new ArrayList<>();
    for (Map.Entry<RequestMappingInfo, HandlerMethod> entry :
        handlerMapping.getHandlerMethods().entrySet()) {
      Set<RequestMethod> methods = entry.getKey().getMethodsCondition().getMethods();
      Set<RequestMethod> effective = methods.isEmpty() ? EnumSet.of(RequestMethod.GET) : methods;
      for (String pattern : entry.getKey().getPatternValues()) {
        if (!pattern.startsWith("/api/")) {
          continue;
        }
        String path = PATH_VARIABLE.matcher(pattern).replaceAll("1");
        for (RequestMethod method : effective) {
          if (method == RequestMethod.OPTIONS || method == RequestMethod.HEAD) {
            continue;
          }
          String[] publicPaths =
              method == RequestMethod.POST
                  ? publicPost
                  : method == RequestMethod.PUT
                      ? publicPut
                      : method == RequestMethod.GET ? publicGet : null;
          if (publicPaths != null
              && Arrays.stream(publicPaths).anyMatch(p -> MATCHER.match(p, path))) {
            continue;
          }
          result.add(
              new Endpoint(HttpMethod.valueOf(method.name()), pattern, path, entry.getValue()));
        }
      }
    }
    return result;
  }

  private void expectProblem(
      Endpoint endpoint, String token, int expectedStatus, String scenario, List<String> failures)
      throws Exception {
    MockHttpServletRequestBuilder builder = request(endpoint.method(), endpoint.path());
    if (token != null) {
      builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
    }
    MvcResult result = mockMvc.perform(builder).andReturn();
    int status = result.getResponse().getStatus();
    String contentType = result.getResponse().getContentType();
    String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    boolean problemDetail =
        contentType != null
            && contentType.startsWith("application/problem+json")
            && body.contains("\"status\"")
            && ((Number) JsonPath.read(body, "$.status")).intValue() == expectedStatus;
    if (status != expectedStatus || !problemDetail) {
      failures.add(
          endpoint.label()
              + " ("
              + scenario
              + "): status="
              + status
              + ", contentType="
              + contentType);
    }
  }

  // ---------------------------------------------------------------- phân quyền theo role

  private static PreAuthorize preAuthorizeOf(HandlerMethod handler) {
    PreAuthorize onMethod =
        AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(), PreAuthorize.class);
    return onMethod != null
        ? onMethod
        : AnnotatedElementUtils.findMergedAnnotation(handler.getBeanType(), PreAuthorize.class);
  }

  /**
   * Role đầu tiên không được phép theo biểu thức {@code hasRole / hasAnyRole} (tính cả BR-05: ADMIN
   * ⊃ MODERATOR, PHOTOGRAPHY_EXPERT ⊃ PHOTOGRAPHER). Biểu thức khác → {@code null} (bỏ qua).
   */
  private static UserAccountRole wrongRoleFor(String expression) {
    Matcher matcher = ROLE_EXPRESSION.matcher(expression);
    if (!matcher.matches()) {
      return null;
    }
    Set<UserAccountRole> allowed = EnumSet.noneOf(UserAccountRole.class);
    Matcher role = QUOTED_ROLE.matcher(matcher.group(2));
    while (role.find()) {
      allowed.add(UserAccountRole.valueOf(role.group(1)));
    }
    if (allowed.contains(UserAccountRole.MODERATOR)) {
      allowed.add(UserAccountRole.ADMIN);
    }
    if (allowed.contains(UserAccountRole.PHOTOGRAPHER)) {
      allowed.add(UserAccountRole.PHOTOGRAPHY_EXPERT);
    }
    for (UserAccountRole candidate :
        List.of(
            UserAccountRole.PHOTOGRAPHER,
            UserAccountRole.FILM_LAB_OWNER,
            UserAccountRole.MODERATOR,
            UserAccountRole.ADMIN,
            UserAccountRole.PHOTOGRAPHY_EXPERT)) {
      if (!allowed.contains(candidate)) {
        return candidate;
      }
    }
    return null;
  }

  /** Gọi được mà không cần body, part, header hay query param bắt buộc; path variable kiểu số / chuỗi. */
  private static boolean callableWithoutInput(HandlerMethod handler) {
    Method method = handler.getMethod();
    for (Parameter parameter : method.getParameters()) {
      if (parameter.isAnnotationPresent(RequestBody.class)
          || parameter.isAnnotationPresent(RequestPart.class)) {
        return false;
      }
      RequestParam param = parameter.getAnnotation(RequestParam.class);
      if (param != null
          && param.required()
          && ValueConstants.DEFAULT_NONE.equals(param.defaultValue())
          && !Map.class.isAssignableFrom(parameter.getType())
          && !Optional.class.equals(parameter.getType())) {
        return false;
      }
      RequestHeader header = parameter.getAnnotation(RequestHeader.class);
      if (header != null && header.required()) {
        return false;
      }
      if (parameter.isAnnotationPresent(PathVariable.class)
          && !SIMPLE_PATH_TYPES.contains(parameter.getType())) {
        return false;
      }
    }
    return true;
  }

  // ---------------------------------------------------------------- token

  private String tokenFor(UserAccount account) {
    return jwtTokenProvider.generateAccessToken(
        account.getId(), account.getEmail(), account.getRole());
  }

  /** Token ký đúng khoá của app nhưng đã hết hạn 1 phút. */
  private String expiredTokenFor(UserAccount account) {
    JwtTokenProvider expiredProvider =
        new JwtTokenProvider(
            new JwtProperties(
                jwtProperties.secret(), Duration.ofMinutes(-1), jwtProperties.refreshTokenTtl()));
    return expiredProvider.generateAccessToken(
        account.getId(), account.getEmail(), account.getRole());
  }

  private record Endpoint(HttpMethod method, String pattern, String path, HandlerMethod handler) {
    String label() {
      return method + " " + pattern;
    }
  }
}
