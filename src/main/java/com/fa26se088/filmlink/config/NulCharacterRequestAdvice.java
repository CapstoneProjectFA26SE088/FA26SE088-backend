package com.fa26se088.filmlink.config;

import com.fa26se088.filmlink.exception.BusinessException;
import com.fa26se088.filmlink.exception.ErrorCode;
import com.fa26se088.filmlink.exception.GlobalExceptionHandler.FieldViolation;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdviceAdapter;

/**
 * HD-02: từ chối body JSON có ký tự NUL ({@code \\u0000}) trong bất kỳ chuỗi nào, trả 400 kèm đúng
 * đường dẫn field. JSON và Bean Validation đều cho phép ký tự này nhưng PostgreSQL không lưu được
 * nên request sẽ lỗi 500.
 *
 * <p>Chỉ áp dụng cho controller của các domain liệt kê ở {@code basePackages}, cho cả {@code
 * @RequestBody} lẫn part JSON của multipart. Chạy trước {@code @Valid}.
 */
@RestControllerAdvice(
    basePackages = {
      "com.fa26se088.filmlink.controller.lab",
      "com.fa26se088.filmlink.controller.machine",
      "com.fa26se088.filmlink.controller.order",
      "com.fa26se088.filmlink.controller.archive",
      "com.fa26se088.filmlink.controller.ai",
      "com.fa26se088.filmlink.controller.community",
      "com.fa26se088.filmlink.controller.moderation"
    })
public class NulCharacterRequestAdvice extends RequestBodyAdviceAdapter {

  private static final String MESSAGE = "Nội dung có ký tự không hợp lệ.";

  @Override
  public boolean supports(
      MethodParameter methodParameter,
      Type targetType,
      Class<? extends HttpMessageConverter<?>> converterType) {
    return true;
  }

  @Override
  public Object afterBodyRead(
      Object body,
      HttpInputMessage inputMessage,
      MethodParameter parameter,
      Type targetType,
      Class<? extends HttpMessageConverter<?>> converterType) {
    List<FieldViolation> violations = new ArrayList<>();
    collect(body, "", violations);
    if (!violations.isEmpty()) {
      throw new BusinessException(
          ErrorCode.VALIDATION_ERROR, MESSAGE, Map.of("errors", violations));
    }
    return body;
  }

  /** Request DTO là record lồng nhau, có thể chứa danh sách; kiểu khác không chứa chuỗi. */
  private static void collect(Object value, String path, List<FieldViolation> violations) {
    if (value instanceof String text) {
      if (text.indexOf('\0') >= 0) {
        violations.add(new FieldViolation(path, MESSAGE));
      }
    } else if (value instanceof Collection<?> items) {
      int index = 0;
      for (Object item : items) {
        collect(item, path + "[" + index++ + "]", violations);
      }
    } else if (value instanceof Record) {
      for (RecordComponent component : value.getClass().getRecordComponents()) {
        String name = component.getName();
        collect(read(component, value), path.isEmpty() ? name : path + "." + name, violations);
      }
    }
  }

  private static Object read(RecordComponent component, Object target) {
    try {
      return component.getAccessor().invoke(target);
    } catch (ReflectiveOperationException ex) {
      throw new IllegalStateException("Cannot read record component " + component, ex);
    }
  }
}
