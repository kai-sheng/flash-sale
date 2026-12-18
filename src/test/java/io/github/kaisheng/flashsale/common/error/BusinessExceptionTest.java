package io.github.kaisheng.flashsale.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class BusinessExceptionTest {

  @Test
  void createsWithErrorCodeOnly() {
    var exception = new BusinessException(ApiErrorCode.SOLD_OUT);

    assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.SOLD_OUT);
    assertThat(exception.getMessage()).isEqualTo("名額已滿");
    assertThat(exception.details()).isNull();
    assertThat(exception.getCause()).isNull();
  }

  @Test
  void createsWithMessage() {
    var exception = new BusinessException(ApiErrorCode.ACTIVITY_NOT_FOUND, "活動 42 不存在");

    assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.ACTIVITY_NOT_FOUND);
    assertThat(exception.getMessage()).isEqualTo("活動 42 不存在");
    assertThat(exception.details()).isNull();
    assertThat(exception.getCause()).isNull();
  }

  @Test
  void createsWithMessageAndDetails() {
    var details = Map.of("activityId", 42);

    var exception = new BusinessException(ApiErrorCode.ACTIVITY_NOT_FOUND, "活動 42 不存在", details);

    assertThat(exception.getMessage()).isEqualTo("活動 42 不存在");
    assertThat(exception.details()).isEqualTo(details);
    assertThat(exception.getCause()).isNull();
  }

  @Test
  void createsWithMessageDetailsAndCause() {
    var details = Map.of("orderId", 7);
    var cause = new IllegalStateException("原始錯誤");

    var exception =
        new BusinessException(ApiErrorCode.ORDER_STATE_INVALID, "訂單已取消", details, cause);

    assertThat(exception.getMessage()).isEqualTo("訂單已取消");
    assertThat(exception.details()).isEqualTo(details);
    assertThat(exception.getCause()).isSameAs(cause);
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"   ", "\t\n"})
  void usesDefaultMessageWhenMessageIsNullOrBlank(String message) {
    var exception = new BusinessException(ApiErrorCode.SOLD_OUT, message);

    assertThat(exception.getMessage()).isEqualTo(ApiErrorCode.SOLD_OUT.defaultMessage());
  }

  @Test
  void isRuntimeException() {
    assertThat(new BusinessException(ApiErrorCode.SOLD_OUT)).isInstanceOf(RuntimeException.class);
  }

  @Test
  void doesNotCaptureStackTrace() {
    assertThat(new BusinessException(ApiErrorCode.SOLD_OUT).getStackTrace()).isEmpty();
  }

  @Test
  void ignoresSuppressedExceptions() {
    var exception = new BusinessException(ApiErrorCode.SOLD_OUT);

    exception.addSuppressed(new IllegalStateException("ignored"));

    assertThat(exception.getSuppressed()).isEmpty();
  }

  @Test
  void rejectsNullErrorCode() {
    assertThatNullPointerException().isThrownBy(() -> new BusinessException(null));
  }
}
