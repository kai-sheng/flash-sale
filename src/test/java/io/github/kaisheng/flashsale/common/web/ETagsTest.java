package io.github.kaisheng.flashsale.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.kaisheng.flashsale.common.error.ApiErrorCode;
import io.github.kaisheng.flashsale.common.error.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** ETags 解析 If-Match 標頭的測試。 */
class ETagsTest {

  /** 標準格式：雙引號包住的數字，解析出版本號。 */
  @Test
  void parsesQuotedVersion() {
    assertThat(ETags.parseIfMatch("\"3\"")).isEqualTo(3L);
  }

  /** 不是本服務發出的 ETag 格式時，條件不可能成立，一律回 precondition_failed。 */
  @ParameterizedTest
  @ValueSource(strings = {"3", "W/\"3\"", "*", "\"abc\"", "\"\"", "\"1\", \"2\"", "\"-1\""})
  void rejectsUnrecognizedFormat(String ifMatch) {
    assertThatThrownBy(() -> ETags.parseIfMatch(ifMatch))
        .isInstanceOfSatisfying(
            BusinessException.class,
            ex -> assertThat(ex.errorCode()).isEqualTo(ApiErrorCode.PRECONDITION_FAILED));
  }
}
