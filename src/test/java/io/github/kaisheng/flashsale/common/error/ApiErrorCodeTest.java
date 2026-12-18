package io.github.kaisheng.flashsale.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;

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
  void httpStatusIsError(ApiErrorCode errorCode) {
    assertThat(errorCode.httpStatus().isError()).isTrue();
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
  void routingErrorsMapToMatchingHttpStatus() {
    assertThat(ApiErrorCode.fromCode("not_found"))
        .hasValueSatisfying(c -> assertThat(c.httpStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    assertThat(ApiErrorCode.fromCode("method_not_allowed"))
        .hasValueSatisfying(
            c -> assertThat(c.httpStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED));
  }

  @Test
  void mediaTypeErrorsMapToMatchingHttpStatus() {
    assertThat(ApiErrorCode.fromCode("unsupported_media_type"))
        .hasValueSatisfying(
            c -> assertThat(c.httpStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE));
    assertThat(ApiErrorCode.fromCode("not_acceptable"))
        .hasValueSatisfying(c -> assertThat(c.httpStatus()).isEqualTo(HttpStatus.NOT_ACCEPTABLE));
  }

  @Test
  void invalidRequestExists() {
    assertThat(ApiErrorCode.fromCode("invalid_request")).isPresent();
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
