package com.fa26se088.filmlink.security;

import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.security.JwtTokenProvider.AccessTokenClaims;
import com.fa26se088.filmlink.service.account.AuthenticationService;
import com.fa26se088.filmlink.service.account.AuthenticationService.ActiveAccountSession;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Đọc access token từ header {@code Authorization: Bearer <token>} và đặt {@link
 * AuthenticatedAccount} vào {@code SecurityContext}.
 *
 * <p>Tài khoản được nạp lại từ DB ở mỗi request, chỉ chấp nhận trạng thái ACTIVE, khớp {@code
 * token_version} (AUD-01) và chặn gọi API nghiệp vụ khi {@code must_change_password = true}
 * (AUD-03).
 */
@Slf4j
public class JwtAuthenticationFilter extends OncePerRequestFilter {

  private static final String BEARER_PREFIX = "Bearer ";

  private final JwtTokenProvider jwtTokenProvider;
  private final AuthenticationService authenticationService;
  private final HandlerExceptionResolver exceptionResolver;

  public JwtAuthenticationFilter(
      JwtTokenProvider jwtTokenProvider, AuthenticationService authenticationService) {
    this(jwtTokenProvider, authenticationService, null);
  }

  public JwtAuthenticationFilter(
      JwtTokenProvider jwtTokenProvider,
      AuthenticationService authenticationService,
      HandlerExceptionResolver exceptionResolver) {
    this.jwtTokenProvider = jwtTokenProvider;
    this.authenticationService = authenticationService;
    this.exceptionResolver = exceptionResolver;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String header = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (header != null
        && header.startsWith(BEARER_PREFIX)
        && SecurityContextHolder.getContext().getAuthentication() == null) {
      if (!authenticate(header.substring(BEARER_PREFIX.length()).trim(), request, response)) {
        return;
      }
    }
    filterChain.doFilter(request, response);
  }

  /** Trả {@code false} khi response đã được ghi (ví dụ 403 ACCOUNT_MUST_CHANGE_PASSWORD). */
  private boolean authenticate(
      String token, HttpServletRequest request, HttpServletResponse response) {
    AccessTokenClaims claims;
    try {
      claims = jwtTokenProvider.parseAccessToken(token);
    } catch (JwtException | IllegalArgumentException ex) {
      log.debug("Access token bị từ chối ({}): {}", request.getRequestURI(), ex.getMessage());
      return true;
    }

    Optional<ActiveAccountSession> sessionOpt =
        authenticationService.loadActiveAccountSession(claims.accountId());
    if (sessionOpt.isEmpty()) {
      log.debug("Tài khoản {} không tồn tại hoặc không ACTIVE", claims.accountId());
      return true;
    }

    ActiveAccountSession session = sessionOpt.get();
    if (claims.tokenVersion() != null && claims.tokenVersion() != session.tokenVersion()) {
      log.debug(
          "Access token của tài khoản {} đã bị thu hồi do đổi token_version (token={}, db={})",
          claims.accountId(),
          claims.tokenVersion(),
          session.tokenVersion());
      return true;
    }

    if (session.mustChangePassword() && !isAllowedWhenMustChangePassword(request)) {
      BusinessException blocked =
          new BusinessException(
              ErrorCode.ACCOUNT_MUST_CHANGE_PASSWORD,
              "Bạn cần đổi mật khẩu tạm thời trước khi tiếp tục sử dụng hệ thống.");
      if (exceptionResolver != null) {
        exceptionResolver.resolveException(request, response, null, blocked);
      } else {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
      }
      return false;
    }

    setAuthentication(session.principal(), request);
    return true;
  }

  private static boolean isAllowedWhenMustChangePassword(HttpServletRequest request) {
    String method = request.getMethod();
    String uri = request.getRequestURI();
    return (HttpMethod.GET.matches(method) && "/api/v1/accounts/me".equals(uri))
        || (HttpMethod.PUT.matches(method) && "/api/v1/accounts/me/password".equals(uri))
        || (HttpMethod.POST.matches(method) && "/api/v1/auth/logout".equals(uri));
  }

  private static void setAuthentication(
      AuthenticatedAccount principal, HttpServletRequest request) {
    UsernamePasswordAuthenticationToken authentication =
        UsernamePasswordAuthenticationToken.authenticated(
            principal, null, principal.authorities());
    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
    SecurityContext context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(authentication);
    SecurityContextHolder.setContext(context);
  }
}
