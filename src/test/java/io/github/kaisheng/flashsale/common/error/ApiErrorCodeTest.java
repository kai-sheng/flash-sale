package io.github.kaisheng.flashsale.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class ApiErrorCodeTest {

  @Test
  void codesAreUnique() {
    var codes = Arrays.stream(ApiErrorCode.values()).map(ApiErrorCode::code).toList();

    assertThat(codes).doesNotHaveDuplicates();
  }

  @ParameterizedTest
  @EnumSource(ApiErrorCode.class)
  void codeIsLowerSnakeCase(ApiErrorCode errorCode) {
    assertThat(errorCode.code()).matches("[a-z]+(_[a-z]+)*");
  }

  @ParameterizedTest
  @EnumSource(ApiErrorCode.class)
  void httpStatusIsClientOrServerError(ApiErrorCode errorCode) {
    assertThat(errorCode.httpStatus()).isBetween(400, 599);
  }

  @ParameterizedTest
  @EnumSource(ApiErrorCode.class)
  void defaultMessageIsNotBlank(ApiErrorCode errorCode) {
    assertThat(errorCode.defaultMessage()).isNotBlank();
  }

  @Test
  void fromCodeFindsMatchingErrorCode() {
    assertThat(ApiErrorCode.fromCode("sold_out")).contains(ApiErrorCode.SOLD_OUT);
  }

  @Test
  void fromCodeReturnsEmptyWhenCodeIsUnknown() {
    assertThat(ApiErrorCode.fromCode("no_such_code")).isEmpty();
  }

  @Test
  void fromCodeReturnsEmptyWhenCodeIsNull() {
    assertThat(ApiErrorCode.fromCode(null)).isEmpty();
  }
}
