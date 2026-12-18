package io.github.kaisheng.flashsale.common.idempotency;

import java.util.Map;
import java.util.Objects;

/**
 * 一個冪等鍵在 Redis 裡存的內容。
 *
 * <p>處理中時只有 body 雜湊；完成後再加上當時的回應（狀態碼、標頭、body），重送時原樣回放。
 *
 * @param state 處理中或已完成
 * @param requestHash 第一次請求 body 的 SHA-256，用來判斷同一個鍵是否被拿去送不同內容
 * @param status 回應狀態碼；處理中為 0
 * @param headers 要回放的回應標頭，例如 {@code Location}、{@code ETag}；處理中為空
 * @param body 回應 body；處理中為空字串
 */
public record IdempotencyRecord(
    State state, String requestHash, int status, Map<String, String> headers, String body) {

  /** 冪等鍵的狀態。 */
  public enum State {
    /** 第一個請求還在處理，尚未有回應。 */
    PROCESSING,
    /** 第一個請求已經成功完成，回應已保存。 */
    COMPLETED
  }

  /** 建立時檢查必要欄位，並把標頭複製成不可變的 Map。 */
  public IdempotencyRecord {
    Objects.requireNonNull(state, "state");
    Objects.requireNonNull(requestHash, "requestHash");
    headers = Map.copyOf(headers);
    Objects.requireNonNull(body, "body");
  }

  /** 建立「處理中」紀錄。 */
  public static IdempotencyRecord processing(String requestHash) {
    return new IdempotencyRecord(State.PROCESSING, requestHash, 0, Map.of(), "");
  }

  /** 建立「已完成」紀錄，保存當時的回應。 */
  public static IdempotencyRecord completed(
      String requestHash, int status, Map<String, String> headers, String body) {
    return new IdempotencyRecord(State.COMPLETED, requestHash, status, headers, body);
  }
}
