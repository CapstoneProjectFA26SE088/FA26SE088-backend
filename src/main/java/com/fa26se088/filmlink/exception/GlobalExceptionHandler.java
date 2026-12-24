package com.fa26se088.filmlink.exception;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.core.exc.InputCoercionException;
import tools.jackson.databind.DatabindException;
import tools.jackson.databind.exc.MismatchedInputException;

/**
 * Chuyển mọi lỗi thành {@code ProblemDetail} có hai property {@code errorCode} và {@code
 * messageCode}. Không trả stack trace, tên bảng hay thông điệp kỹ thuật (CR-06).
 *
 * <p>Lỗi 401/403 phát sinh trong filter của Spring Security cũng được đưa về đây (xem {@code
 * security.ProblemDetailAuthenticationEntryPoint}), nên toàn hệ thống chỉ có một định dạng lỗi.
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  private static final String ERROR_CODE = "errorCode";
  private static final String MESSAGE_CODE = "messageCode";
  private static final String ERRORS = "errors";
  private static final String FIELD = "field";
  private static final String INVALID_DATA = "Dữ liệu gửi lên không hợp lệ.";

  @ExceptionHandler(BusinessException.class)
  public ResponseEntity<ProblemDetail> handleBusinessException(BusinessException ex) {
    ProblemDetail problem = toProblem(ex.getErrorCode(), ex.getMessage());
    ex.getProperties().forEach(problem::setProperty);
    // Service chỉ gửi property "field": bổ sung errors[] để FE đọc mọi lỗi validation một kiểu.
    if (ex.getErrorCode() == ErrorCode.VALIDATION_ERROR
        && !ex.getProperties().containsKey(ERRORS)
        && ex.getProperties().get(FIELD) instanceof String field) {
      problem.setProperty(ERRORS, List.of(new FieldViolation(field, ex.getMessage())));
    }
    ResponseEntity.BodyBuilder responseBuilder = ResponseEntity.status(problem.getStatus());
    Object retryAfter = ex.getProperties().get("retryAfterSeconds");
    if (retryAfter instanceof Number seconds && seconds.longValue() > 0) {
      responseBuilder.header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds.longValue()));
    }
    return responseBuilder.body(problem);
  }

  /** Chưa đăng nhập hoặc access token không hợp lệ. */
  @ExceptionHandler(AuthenticationException.class)
  public ProblemDetail handleAuthenticationException(AuthenticationException ex) {
    return toProblem(ErrorCode.AUTHENTICATION_REQUIRED, "Cần đăng nhập để truy cập tài nguyên này.");
  }

  /** Đã đăng nhập nhưng không đủ quyền, gồm cả lỗi từ {@code @PreAuthorize}. */
  @ExceptionHandler(AccessDeniedException.class)
  public ProblemDetail handleAccessDeniedException(AccessDeniedException ex) {
    return toProblem(ErrorCode.ACCESS_DENIED, "Bạn không có quyền thực hiện thao tác này.");
  }

  /**
   * Xung đột ghi đè đồng thời (Optimistic Locking) mà service không tự bắt. Service cần mã riêng
   * của domain thì bắt {@code OptimisticLockingFailureException} và ném {@link BusinessException}.
   */
  @ExceptionHandler(org.springframework.dao.OptimisticLockingFailureException.class)
  public ProblemDetail handleOptimisticLockingFailureException(
      org.springframework.dao.OptimisticLockingFailureException ex) {
    return toProblem(
        ErrorCode.CONCURRENT_UPDATE_CONFLICT,
        "Dữ liệu đã bị thay đổi bởi người dùng khác. Vui lòng tải lại trang và thử lại.");
  }

  /**
   * Request không phải multipart (hoặc multipart hỏng) gửi vào endpoint nhận file. Vượt dung lượng
   * ({@link MaxUploadSizeExceededException}) có handler riêng, trả 413.
   */
  @ExceptionHandler(MultipartException.class)
  public ProblemDetail handleMultipartException(MultipartException ex) {
    return toProblem(
        ErrorCode.VALIDATION_ERROR, "Request phải gửi dạng multipart/form-data hợp lệ.");
  }

  @ExceptionHandler(Exception.class)
  public ProblemDetail handleUnexpectedException(Exception ex) {
    log.error("Unhandled exception", ex);
    return toProblem(ErrorCode.INTERNAL_ERROR, "Internal server error");
  }

  /** Lỗi Bean Validation của request body ({@code @Valid}): trả danh sách {field, message}. */
  @Override
  protected ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    return invalid(
        headers,
        INVALID_DATA,
        ex.getBindingResult().getFieldErrors().stream()
            .map(GlobalExceptionHandler::toViolation)
            .toList());
  }

  /**
   * Constraint đặt thẳng trên tham số controller (ví dụ {@code @Max} của {@code limit}); gồm cả lỗi
   * {@code @Valid} của body khi method có constraint như vậy.
   */
  @Override
  protected ResponseEntity<Object> handleHandlerMethodValidationException(
      HandlerMethodValidationException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    List<FieldViolation> errors = new ArrayList<>();
    for (ParameterValidationResult result : ex.getParameterValidationResults()) {
      if (result instanceof ParameterErrors body) {
        body.getFieldErrors().forEach(error -> errors.add(toViolation(error)));
      } else {
        String name = result.getMethodParameter().getParameterName();
        result
            .getResolvableErrors()
            .forEach(error -> errors.add(new FieldViolation(name, error.getDefaultMessage())));
      }
    }
    return invalid(headers, INVALID_DATA, errors);
  }

  /**
   * Body thiếu, sai cú pháp JSON, hoặc một trường sai kiểu / enum lạ / số vượt khoảng của kiểu.
   * Biết trường nào sai thì nêu trong {@code errors[]}.
   */
  @Override
  protected ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    Throwable cause = ex.getCause();
    if (cause == null) {
      return invalid(headers, "Thiếu nội dung request (body JSON).", List.of());
    }
    // Số vượt khoảng của kiểu là lỗi đọc (InputCoercionException), không phải JSON sai cú pháp.
    if (cause instanceof JacksonException json
        && (json instanceof DatabindException || json instanceof InputCoercionException)
        && !json.getPath().isEmpty()) {
      Class<?> targetType =
          json instanceof MismatchedInputException mismatch ? mismatch.getTargetType() : null;
      return invalid(
          headers,
          INVALID_DATA,
          List.of(new FieldViolation(fieldPath(json.getPath()), wrongTypeMessage(targetType))));
    }
    return invalid(headers, "Nội dung JSON không đúng định dạng.", List.of());
  }

  /** Query param hoặc path variable sai kiểu / enum lạ. */
  @Override
  protected ResponseEntity<Object> handleTypeMismatch(
      TypeMismatchException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    String name =
        ex instanceof MethodArgumentTypeMismatchException argument
            ? argument.getName()
            : ex.getPropertyName();
    return invalid(
        headers,
        INVALID_DATA,
        name == null
            ? List.of()
            : List.of(new FieldViolation(name, wrongTypeMessage(ex.getRequiredType()))));
  }

  @Override
  protected ResponseEntity<Object> handleMissingServletRequestParameter(
      MissingServletRequestParameterException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    String message = "Thiếu tham số " + ex.getParameterName() + ".";
    return invalid(headers, message, List.of(new FieldViolation(ex.getParameterName(), message)));
  }

  @Override
  protected ResponseEntity<Object> handleMissingServletRequestPart(
      MissingServletRequestPartException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    String message = "Thiếu phần " + ex.getRequestPartName() + " trong multipart/form-data.";
    return invalid(headers, message, List.of(new FieldViolation(ex.getRequestPartName(), message)));
  }

  /** Multipart vượt {@code spring.servlet.multipart.max-file-size} / {@code max-request-size}. */
  @Override
  protected ResponseEntity<Object> handleMaxUploadSizeExceededException(
      MaxUploadSizeExceededException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ProblemDetail problem =
        toProblem(ErrorCode.STORAGE_FILE_TOO_LARGE, "File vượt quá dung lượng cho phép.");
    return ResponseEntity.status(problem.getStatus()).headers(headers).body(problem);
  }

  /**
   * Các lỗi Spring MVC còn lại (JSON sai cú pháp, sai method, sai content type…) do lớp cha tạo
   * {@code ProblemDetail}; ở đây chỉ bổ sung {@code errorCode} để định dạng lỗi luôn đồng nhất.
   */
  @Override
  protected ResponseEntity<Object> handleExceptionInternal(
      Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    ResponseEntity<Object> response =
        super.handleExceptionInternal(ex, body, headers, status, request);
    if (response != null
        && response.getBody() instanceof ProblemDetail problem
        && (problem.getProperties() == null || !problem.getProperties().containsKey(ERROR_CODE))) {
      ErrorCode errorCode = fallbackErrorCode(status);
      problem.setProperty(ERROR_CODE, errorCode.name());
      problem.setProperty(MESSAGE_CODE, errorCode.getMessageCode());
    }
    return response;
  }

  private static ResponseEntity<Object> invalid(
      HttpHeaders headers, String detail, List<FieldViolation> errors) {
    ProblemDetail problem = toProblem(ErrorCode.VALIDATION_ERROR, detail);
    if (!errors.isEmpty()) {
      problem.setProperty(ERRORS, errors);
    }
    return ResponseEntity.badRequest().headers(headers).body(problem);
  }

  /** Lỗi ép kiểu (query param sai kiểu) không dùng câu mặc định của Spring vì lộ tên class. */
  private static FieldViolation toViolation(FieldError error) {
    String message =
        error.isBindingFailure()
            ? wrongTypeMessage(
                error.contains(TypeMismatchException.class)
                    ? error.unwrap(TypeMismatchException.class).getRequiredType()
                    : null)
            : error.getDefaultMessage();
    // Phần tử của Set không có chỉ số nên Spring đặt tên "filmFormatIds[]".
    return new FieldViolation(error.getField().replace("[]", ""), message);
  }

  private static String wrongTypeMessage(Class<?> targetType) {
    if (targetType != null && targetType.isEnum()) {
      return "Giá trị không hợp lệ. Chấp nhận: "
          + Arrays.stream(targetType.getEnumConstants())
              .map(constant -> ((Enum<?>) constant).name())
              .collect(Collectors.joining(", "))
          + ".";
    }
    return "Giá trị không đúng kiểu dữ liệu.";
  }

  /** Đường dẫn field dạng {@code rolls[2].exposureCount}, giống tên field của Bean Validation. */
  private static String fieldPath(List<JacksonException.Reference> path) {
    StringBuilder field = new StringBuilder();
    for (JacksonException.Reference reference : path) {
      if (reference.getPropertyName() == null) {
        field.append('[').append(reference.getIndex()).append(']');
      } else {
        field.append(field.isEmpty() ? "" : ".").append(reference.getPropertyName());
      }
    }
    return field.toString();
  }

  private static ErrorCode fallbackErrorCode(HttpStatusCode status) {
    if (status.value() == HttpStatus.BAD_REQUEST.value()) {
      return ErrorCode.VALIDATION_ERROR;
    }
    if (status.value() == HttpStatus.NOT_FOUND.value()) {
      return ErrorCode.RESOURCE_NOT_FOUND;
    }
    return status.is5xxServerError() ? ErrorCode.INTERNAL_ERROR : ErrorCode.REQUEST_NOT_SUPPORTED;
  }

  private static ProblemDetail toProblem(ErrorCode errorCode, String detail) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(errorCode.getHttpStatus(), detail);
    problem.setProperty(ERROR_CODE, errorCode.name());
    problem.setProperty(MESSAGE_CODE, errorCode.getMessageCode());
    return problem;
  }

  /** Một lỗi validation của một field trong request body. */
  public record FieldViolation(String field, String message) {}
}
