package io.github.kaisheng.flashsale.common.error;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.toUnmodifiableMap;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;

/**
 * 對外回應用的錯誤碼。
 *
 * <p>{@code code} 是給用戶端判斷的穩定字串，屬於 API 契約，不隨 Java 常數改名而變。{@code httpStatus} 暫時用 int，因為目前沒有 web 相依；學到
 * Spring MVC 後再決定怎麼轉成 HTTP 回應。
 */
public enum ApiErrorCode {
  INTERNAL_ERROR("internal_error", 500, "內部伺服器錯誤"),
  VALIDATION_FAILED("validation_failed", 400, "驗證失敗"),
  ACTIVITY_NOT_FOUND("activity_not_found", 404, "活動不存在"),
  ACTIVITY_NOT_OPEN("activity_not_open", 409, "活動尚未開始或已結束"),
  SOLD_OUT("sold_out", 409, "名額已滿"),
  ORDER_NOT_FOUND("order_not_found", 404, "訂單不存在"),
  ORDER_STATE_INVALID("order_state_invalid", 409, "訂單狀態不允許此操作");

  // 代碼重複時 toUnmodifiableMap 會在類別載入時就丟例外，不會等到查找時才出錯
  private static final Map<String, ApiErrorCode> BY_CODE =
      Arrays.stream(values()).collect(toUnmodifiableMap(ApiErrorCode::code, identity()));

  private final String code;
  private final int httpStatus;
  private final String defaultMessage;

  ApiErrorCode(String code, int httpStatus, String defaultMessage) {
    this.code = code;
    this.httpStatus = httpStatus;
    this.defaultMessage = defaultMessage;
  }

  /** 用代碼字串查找錯誤碼；代碼為 null 或不存在時回傳 {@link Optional#empty()}。 */
  public static Optional<ApiErrorCode> fromCode(String code) {
    // 不可變 Map 的 get(null) 會丟 NullPointerException，所以先擋掉 null
    return code == null ? Optional.empty() : Optional.ofNullable(BY_CODE.get(code));
  }

  public String code() {
    return code;
  }

  public int httpStatus() {
    return httpStatus;
  }

  public String defaultMessage() {
    return defaultMessage;
  }
}
