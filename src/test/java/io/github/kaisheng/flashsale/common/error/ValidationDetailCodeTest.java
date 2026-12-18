package io.github.kaisheng.flashsale.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;

class ValidationDetailCodeTest {

  @ParameterizedTest
  @CsvSource({
    "NotNull, REQUIRED",
    "NotBlank, REQUIRED",
    "NotEmpty, REQUIRED",
    "Min, OUT_OF_RANGE",
    "Max, OUT_OF_RANGE",
    "DecimalMin, OUT_OF_RANGE",
    "DecimalMax, OUT_OF_RANGE",
    "Size, OUT_OF_RANGE",
    "Positive, OUT_OF_RANGE",
    "PositiveOrZero, OUT_OF_RANGE",
    "Negative, OUT_OF_RANGE",
    "NegativeOrZero, OUT_OF_RANGE",
    "Pattern, INVALID_FORMAT",
    "Email, INVALID_FORMAT",
    "Past, INVALID_VALUE",
    "AssertTrue, INVALID_VALUE",
    "SomeCustomConstraint, INVALID_VALUE"
  })
  void mapsConstraintNameToDetailCode(String constraintName, ValidationDetailCode expected) {
    assertThat(ValidationDetailCode.fromConstraint(constraintName)).isEqualTo(expected);
  }

  @ParameterizedTest
  @NullAndEmptySource
  void unknownConstraintNameFallsBackToInvalidValue(String constraintName) {
    assertThat(ValidationDetailCode.fromConstraint(constraintName))
        .isEqualTo(ValidationDetailCode.INVALID_VALUE);
  }

  @ParameterizedTest
  @EnumSource(ValidationDetailCode.class)
  void codeIsLowerSnakeCase(ValidationDetailCode detailCode) {
    assertThat(detailCode.code()).matches("[a-z]+(_[a-z]+)*");
  }
}
