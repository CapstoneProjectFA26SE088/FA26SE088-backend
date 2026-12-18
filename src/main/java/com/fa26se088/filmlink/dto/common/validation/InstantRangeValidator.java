package com.fa26se088.filmlink.dto.common.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.time.Duration;
import java.time.Instant;

/** Kiểm {@link InstantRange}. */
public class InstantRangeValidator implements ConstraintValidator<InstantRange, Instant> {

  private static final Instant EARLIEST = Instant.parse("2020-01-01T00:00:00Z");

  private Duration maxFuture;

  @Override
  public void initialize(InstantRange constraint) {
    maxFuture = Duration.ofDays(constraint.maxFutureDays());
  }

  @Override
  public boolean isValid(Instant value, ConstraintValidatorContext context) {
    if (value == null) {
      return true;
    }
    Instant latest = context.getClockProvider().getClock().instant().plus(maxFuture);
    return !value.isBefore(EARLIEST) && !value.isAfter(latest);
  }
}
