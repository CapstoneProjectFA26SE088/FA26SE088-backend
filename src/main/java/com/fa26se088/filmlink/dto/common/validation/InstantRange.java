package com.fa26se088.filmlink.dto.common.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * HD-02: thời điểm client gửi phải nằm trong khoảng hợp lý: từ 01/01/2020 (UTC) tới {@link
 * #maxFutureDays()} ngày sau hiện tại. {@code null} được coi là hợp lệ (dùng kèm {@code @NotNull}).
 *
 * <p>Jackson đọc được cả năm ±999999999 nhưng cột {@code timestamptz} của PostgreSQL thì không, nên
 * thiếu giới hạn này request sẽ lỗi 500 lúc ghi DB.
 */
@Documented
@Constraint(validatedBy = InstantRangeValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface InstantRange {

  String message() default
      "Thời điểm phải từ 01/01/2020 và không quá {maxFutureDays} ngày kể từ bây giờ.";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};

  /** Số ngày tối đa trong tương lai. */
  int maxFutureDays() default 365;
}
