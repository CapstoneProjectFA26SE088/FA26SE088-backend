package com.fa26se088.filmlink.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

class GlobalExceptionHandlerTest {

  private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

  /** Lỗi 403 từ {@code @PreAuthorize} trả 403, không còn bị biến thành 500. */
  @Test
  void accessDeniedBecomes403() {
    ProblemDetail problem = handler.handleAccessDeniedException(new AccessDeniedException("x"));

    assertThat(problem.getStatus()).isEqualTo(403);
    assertThat(problem.getProperties()).containsEntry("errorCode", "ACCESS_DENIED");
  }

  @Test
  void businessExceptionCarriesErrorCodeMessageCodeAndProperties() {
    ResponseEntity<ProblemDetail> response =
        handler.handleBusinessException(
            new BusinessException(
                ErrorCode.ACCOUNT_INVALID_CREDENTIALS, "x", Map.of("extra", "value")));
    ProblemDetail problem = response.getBody();

    assertThat(problem).isNotNull();
    assertThat(problem.getStatus()).isEqualTo(401);
    assertThat(problem.getProperties())
        .containsEntry("errorCode", "ACCOUNT_INVALID_CREDENTIALS")
        .containsEntry("messageCode", "MSG09")
        .containsEntry("extra", "value");
  }

  @Test
  void businessExceptionWithRetryAfterSetsHttpHeader() {
    ResponseEntity<ProblemDetail> response =
        handler.handleBusinessException(
            new BusinessException(
                ErrorCode.ACCOUNT_OTP_RESEND_TOO_FAST,
                "Đợi 45 giây.",
                Map.of("retryAfterSeconds", 45L)));

    assertThat(response.getStatusCode().value()).isEqualTo(429);
    assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("45");
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().getProperties()).containsEntry("retryAfterSeconds", 45L);
  }

  /** Multipart vượt {@code spring.servlet.multipart.*}: 413 với mã của storage. */
  @Test
  void maxUploadSizeExceededBecomesStorageFileTooLarge() throws Exception {
    ResponseEntity<Object> response =
        handler.handleException(
            new MaxUploadSizeExceededException(10L * 1024 * 1024),
            new ServletWebRequest(new MockHttpServletRequest()));

    assertThat(response).isNotNull();
    assertThat(response.getStatusCode().value()).isEqualTo(413);
    assertThat(((ProblemDetail) response.getBody()).getProperties())
        .containsEntry("errorCode", "STORAGE_FILE_TOO_LARGE");
  }

  /** HD-02: service chỉ gửi property {@code field} thì handler bổ sung {@code errors[]}. */
  @Test
  @DisplayName("HD-02 VALIDATION_ERROR chỉ có property field -> vẫn có errors[].field")
  void validationErrorWithFieldPropertyGetsErrors() {
    ProblemDetail problem =
        handler
            .handleBusinessException(
                new BusinessException(
                    ErrorCode.VALIDATION_ERROR,
                    "Cần 1–10 ảnh.",
                    Map.of("field", "photos", "max", 10)))
            .getBody();

    assertThat(problem).isNotNull();
    assertThat(problem.getProperties())
        .containsEntry("field", "photos")
        .containsEntry("max", 10)
        .containsEntry(
            "errors",
            List.of(new GlobalExceptionHandler.FieldViolation("photos", "Cần 1–10 ảnh.")));
  }

  /** HD-02: request không phải multipart gửi vào endpoint nhận file là lỗi của client. */
  @Test
  @DisplayName("HD-02 request multipart hỏng -> 400 VALIDATION_ERROR, không phải 500")
  void multipartExceptionBecomes400() {
    ProblemDetail problem =
        handler.handleMultipartException(new MultipartException("no boundary"));

    assertThat(problem.getStatus()).isEqualTo(400);
    assertThat(problem.getProperties()).containsEntry("errorCode", "VALIDATION_ERROR");
    assertThat(problem.getDetail()).doesNotContain("boundary");
  }

  /** Optimistic lock không được service tự bắt: 409 mã chung, không gắn với domain masterdata. */
  @Test
  void optimisticLockingFailureBecomesConcurrentUpdateConflict() {
    ProblemDetail problem =
        handler.handleOptimisticLockingFailureException(
            new OptimisticLockingFailureException("row was updated"));

    assertThat(problem.getStatus()).isEqualTo(409);
    assertThat(problem.getProperties()).containsEntry("errorCode", "CONCURRENT_UPDATE_CONFLICT");
    assertThat(problem.getDetail()).doesNotContain("row was updated");
  }

  /** CR-06: lỗi không lường trước không lộ thông điệp kỹ thuật. */
  @Test
  void unexpectedExceptionHidesDetails() {
    ProblemDetail problem =
        handler.handleUnexpectedException(new IllegalStateException("relation user_accounts"));

    assertThat(problem.getStatus()).isEqualTo(500);
    assertThat(problem.getDetail()).doesNotContain("user_accounts");
  }
}
