package io.github.kaisheng.flashsale.common.error;

import java.io.Serial;
import java.util.Objects;

/**
 * 業務上預期的失敗，例如名額已滿、訂單不存在。
 *
 * <p>繼承 {@link RuntimeException}：Spring 的 {@code @Transactional} 預設只在 unchecked
 * 例外時回滾，這樣丟出業務例外時交易會自動回滾。
 *
 * <p>關閉堆疊追蹤與 suppression：搶購時「名額已滿」會被大量丟出，每次建立例外都要走訪整個呼叫堆疊來填堆疊追蹤，成本很高；
 * 而業務例外靠錯誤碼就能定位原因，不需要堆疊。代價是這個例外的 log 不會有堆疊，所以程式錯誤（bug）不可以用它包裝，要讓原本的例外往外拋。
 */
public class BusinessException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  private final ApiErrorCode errorCode;

  /** 用錯誤碼的預設訊息建立例外。 */
  public BusinessException(ApiErrorCode errorCode) {
    this(errorCode, Objects.requireNonNull(errorCode, "errorCode").defaultMessage());
  }

  /** 用指定訊息建立例外，訊息應補充預設訊息沒有的情境，例如哪一個活動。 */
  public BusinessException(ApiErrorCode errorCode, String message) {
    super(Objects.requireNonNull(message, "message"), null, false, false);
    this.errorCode = Objects.requireNonNull(errorCode, "errorCode");
  }

  public ApiErrorCode errorCode() {
    return errorCode;
  }
}
