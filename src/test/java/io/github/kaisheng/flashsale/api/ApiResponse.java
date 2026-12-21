package io.github.kaisheng.flashsale.api;

import java.net.http.HttpHeaders;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/**
 * 一個 HTTP 回應：狀態碼、標頭與 body 原文。
 *
 * @param status HTTP 狀態碼
 * @param headers 回應標頭
 * @param body body 原文，沒有 body 時是空字串
 */
record ApiResponse(int status, HttpHeaders headers, String body) {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** 錯誤代碼，取自 {@code X-Error-Code} 標頭；成功的回應為 null。 */
  String errorCode() {
    return header("X-Error-Code");
  }

  /** 第一個同名標頭的值，沒有時為 null。 */
  String header(String name) {
    return headers.firstValue(name).orElse(null);
  }

  /** body 轉成 Map，方便取欄位。 */
  @SuppressWarnings("unchecked")
  Map<String, Object> json() {
    return JSON.readValue(body, Map.class);
  }

  /** body 裡的 {@code id} 欄位（對外的 UUID）。 */
  UUID id() {
    return UUID.fromString((String) json().get("id"));
  }

  /** 是否為冪等重送時回放的回應。 */
  boolean replayed() {
    return "true".equals(header("Idempotent-Replayed"));
  }
}
