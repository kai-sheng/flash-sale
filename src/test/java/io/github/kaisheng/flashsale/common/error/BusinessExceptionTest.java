package io.github.kaisheng.flashsale.common.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import org.junit.jupiter.api.Test;

class BusinessExceptionTest {

  @Test
  void usesDefaultMessageWhenOnlyErrorCodeIsGiven() {
    var exception = new BusinessException(ApiErrorCode.SOLD_OUT);

    assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.SOLD_OUT);
    assertThat(exception.getMessage()).isEqualTo(ApiErrorCode.SOLD_OUT.defaultMessage());
  }

  @Test
  void usesGivenMessageWhenMessageIsSpecified() {
    var exception = new BusinessException(ApiErrorCode.ACTIVITY_NOT_FOUND, "活動 42 不存在");

    assertThat(exception.errorCode()).isEqualTo(ApiErrorCode.ACTIVITY_NOT_FOUND);
    assertThat(exception.getMessage()).isEqualTo("活動 42 不存在");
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

  @Test
  void rejectsNullMessage() {
    assertThatNullPointerException()
        .isThrownBy(() -> new BusinessException(ApiErrorCode.SOLD_OUT, null));
  }
}
