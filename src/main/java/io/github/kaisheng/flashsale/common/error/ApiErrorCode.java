package io.github.kaisheng.flashsale.common.error;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.toUnmodifiableMap;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;

/**
 * 對外回應用的錯誤碼。
 *
 * <p>{@code code} 是給用戶端判斷的穩定字串，屬於 API 契約，不隨 Java 常數改名而變。{@code httpStatus} 用 {@link HttpStatus}
 * 型別，寫不出不存在的狀態碼，之後也能直接交給錯誤回應使用。
 */
public enum ApiErrorCode {
  INTERNAL_ERROR("internal_error", HttpStatus.INTERNAL_SERVER_ERROR, "內部伺服器錯誤"),
  VALIDATION_FAILED("validation_failed", HttpStatus.BAD_REQUEST, "驗證失敗"),
  NOT_FOUND("not_found", HttpStatus.NOT_FOUND, "找不到指定的路徑"),
  METHOD_NOT_ALLOWED("method_not_allowed", HttpStatus.METHOD_NOT_ALLOWED, "不支援此 HTTP 方法"),
  NOT_ACCEPTABLE("not_acceptable", HttpStatus.NOT_ACCEPTABLE, "無法產生要求的回應格式"),
  UNSUPPORTED_MEDIA_TYPE(
      "unsupported_media_type", HttpStatus.UNSUPPORTED_MEDIA_TYPE, "不支援此 Content-Type"),
  IDEMPOTENCY_REQUEST_IN_PROGRESS(
      "idempotency_request_in_progress", HttpStatus.CONFLICT, "相同冪等鍵的請求仍在處理中，請稍後再試"),
  IDEMPOTENCY_KEY_REUSED(
      "idempotency_key_reused", HttpStatus.UNPROCESSABLE_CONTENT, "冪等鍵已用於內容不同的請求"),
  PRECONDITION_FAILED("precondition_failed", HttpStatus.PRECONDITION_FAILED, "資料已被其他人修改，請重新取得最新資料"),
  ACTIVITY_NOT_FOUND("activity_not_found", HttpStatus.NOT_FOUND, "活動不存在"),
  ACTIVITY_CODE_DUPLICATED("activity_code_duplicated", HttpStatus.CONFLICT, "活動代碼已存在"),
  ACTIVITY_HAS_ORDERS("activity_has_orders", HttpStatus.CONFLICT, "活動已經有訂單，不能刪除"),
  ACTIVITY_NOT_OPEN("activity_not_open", HttpStatus.CONFLICT, "活動尚未開始或已結束"),
  SOLD_OUT("sold_out", HttpStatus.CONFLICT, "名額已滿"),
  TOTAL_QUOTA_BELOW_SOLD("total_quota_below_sold", HttpStatus.CONFLICT, "總名額不可少於已售出的數量"),
  ORDER_NOT_FOUND("order_not_found", HttpStatus.NOT_FOUND, "訂單不存在"),
  ORDER_ALREADY_EXISTS("order_already_exists", HttpStatus.CONFLICT, "已經在這個活動下過單"),
  ORDER_STATE_INVALID("order_state_invalid", HttpStatus.CONFLICT, "訂單狀態不允許此操作");

  // 代碼重複時 toUnmodifiableMap 會在類別載入時就丟例外，不會等到查找時才出錯
  private static final Map<String, ApiErrorCode> BY_CODE =
      Arrays.stream(values()).collect(toUnmodifiableMap(ApiErrorCode::code, identity()));

  private final String code;
  private final HttpStatus httpStatus;
  private final String defaultMessage;

  ApiErrorCode(String code, HttpStatus httpStatus, String defaultMessage) {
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

  public HttpStatus httpStatus() {
    return httpStatus;
  }

  public String defaultMessage() {
    return defaultMessage;
  }
}
