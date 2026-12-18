package io.github.kaisheng.flashsale.common.error;

import java.util.Objects;

/**
 * 業務上預期的失敗，例如名額已滿、訂單不存在。
 *
 * <p>繼承 {@link RuntimeException}：Spring 的 {@code @Transactional} 預設只在 unchecked 例外時回滾。
 *
 * <p>關閉堆疊追蹤與 suppression。原因：搶購時「名額已滿」會被大量丟出，每次建立例外都要走訪整個呼叫堆疊來填堆疊追蹤，成本很高；
 * 業務例外靠錯誤碼就能判斷原因，不需要堆疊。代價：這個例外本身的 log 沒有堆疊，看不出是哪一行丟的；所以程式錯誤（bug）不可以用它包裝。 若有底層原因，用 {@code cause}
 * 傳入，原因例外自己的堆疊仍會保留。
 */
public class BusinessException extends RuntimeException {

  private final ApiErrorCode errorCode;

  // 出錯的對象，例如欄位或資源名稱；對應失敗回應的 error.target
  private final String target;

  public BusinessException(ApiErrorCode errorCode) {
    this(errorCode, null, null, null);
  }

  public BusinessException(ApiErrorCode errorCode, String message) {
    this(errorCode, message, null, null);
  }

  public BusinessException(ApiErrorCode errorCode, String message, String target) {
    this(errorCode, message, target, null);
  }

  /**
   * @param errorCode 錯誤碼，不可為 null
   * @param message 訊息；為 null 或空白時使用錯誤碼的預設訊息
   * @param target 出錯的對象，可為 null
   * @param cause 底層原因，可為 null
   */
  public BusinessException(ApiErrorCode errorCode, String message, String target, Throwable cause) {
    super(resolveMessage(errorCode, message), cause, false, false);
    this.errorCode = errorCode;
    this.target = target;
  }

  private static String resolveMessage(ApiErrorCode errorCode, String message) {
    Objects.requireNonNull(errorCode, "errorCode");
    return message == null || message.isBlank() ? errorCode.defaultMessage() : message;
  }

  public ApiErrorCode errorCode() {
    return errorCode;
  }

  public String target() {
    return target;
  }
}
