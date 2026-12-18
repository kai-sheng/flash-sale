package io.github.kaisheng.flashsale.common.error;

import java.util.Objects;

/**
 * 單一參數或標頭驗證失敗，用在 Spring 參數綁定管不到的地方，例如 Filter。
 *
 * <p>由 {@code GlobalExceptionHandler} 轉成跟參數綁定失敗完全相同的格式：外層 {@code validation_failed}，{@code details}
 * 一筆，帶明細代碼與 target。跟 {@link BusinessException} 一樣關閉堆疊追蹤，理由相同：這是預期中的用戶端錯誤，不是 bug。
 */
public class InvalidParameterException extends RuntimeException {

  private final ValidationDetailCode detailCode;
  private final String target;

  /**
   * @param detailCode 明細代碼，例如 {@code required}、{@code invalid_format}
   * @param target 出錯的參數或標頭名稱
   * @param message 給人看的說明
   */
  public InvalidParameterException(ValidationDetailCode detailCode, String target, String message) {
    super(message, null, false, false);
    this.detailCode = Objects.requireNonNull(detailCode, "detailCode");
    this.target = Objects.requireNonNull(target, "target");
  }

  /** 明細代碼。 */
  public ValidationDetailCode detailCode() {
    return detailCode;
  }

  /** 出錯的參數或標頭名稱。 */
  public String target() {
    return target;
  }
}
