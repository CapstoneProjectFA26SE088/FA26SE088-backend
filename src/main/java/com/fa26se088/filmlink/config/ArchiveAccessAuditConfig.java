package com.fa26se088.filmlink.config;

import com.fa26se088.filmlink.dto.audit.request.AuditEntry;
import com.fa26se088.filmlink.entity.audit.enums.AuditAction;
import com.fa26se088.filmlink.entity.audit.enums.AuditTargetType;
import com.fa26se088.filmlink.security.AuthenticatedAccount;
import com.fa26se088.filmlink.security.CurrentAccount;
import com.fa26se088.filmlink.service.audit.AuditLogService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * BR-44 (TC-F15-03): mọi lần truy cập Digital Film Archive của Photographer ({@code
 * /api/v1/me/archive/**}) bị từ chối 403 được ghi audit {@code ARCHIVE_ACCESS_DENIED} (outcome
 * FAILURE), ví dụ Film Lab Owner gọi archive của đơn đã giao.
 *
 * <p>403 ở đây đến từ {@code @PreAuthorize("hasRole('PHOTOGRAPHER')")} của controller, được {@code
 * GlobalExceptionHandler} đổi thành ProblemDetail bên trong DispatcherServlet, nên interceptor thấy
 * status 403 ở {@code afterCompletion}. Không đổi rule phân quyền, không đổi body ProblemDetail;
 * chỉ ghi thêm audit sau khi response đã được xử lý.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class ArchiveAccessAuditConfig implements WebMvcConfigurer {

  static final String ARCHIVE_PATH = "/api/v1/me/archive";

  private final AuditLogService auditLogService;

  @Override
  public void addInterceptors(InterceptorRegistry registry) {
    registry
        .addInterceptor(new DeniedArchiveAccessInterceptor(auditLogService))
        .addPathPatterns(ARCHIVE_PATH, ARCHIVE_PATH + "/**");
  }

  /** Ghi audit khi request vào archive kết thúc với 403. */
  @RequiredArgsConstructor
  static class DeniedArchiveAccessInterceptor implements HandlerInterceptor {

    private final AuditLogService auditLogService;

    @Override
    public void afterCompletion(
        HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
      if (response.getStatus() != HttpStatus.FORBIDDEN.value()) {
        return;
      }
      Long accountId = CurrentAccount.find().map(AuthenticatedAccount::id).orElse(null);
      Map<String, Object> after = new LinkedHashMap<>();
      after.put("method", request.getMethod());
      after.put("path", request.getRequestURI());
      // recordFailure chạy transaction riêng; lỗi ghi audit không được làm hỏng response 403.
      try {
        auditLogService.recordFailure(
            new AuditEntry(
                AuditAction.ARCHIVE_ACCESS_DENIED,
                AuditTargetType.USER_ACCOUNT,
                accountId,
                "BR-44: truy cập Digital Film Archive bị từ chối",
                null,
                after));
      } catch (RuntimeException auditError) {
        log.warn("Could not record ARCHIVE_ACCESS_DENIED audit: {}", auditError.getMessage());
      }
    }
  }
}
