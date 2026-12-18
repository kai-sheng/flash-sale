package io.github.kaisheng.flashsale.common.web;

import java.util.Objects;

/**
 * 資料加上它的版本號，從 Service 交給 Controller。
 *
 * <p>版本號不放進回應 body，而是由 Controller 放進 {@code ETag} 標頭；用戶端修改或刪除時，再用 {@code If-Match} 標頭送回來比對。
 *
 * @param body 要放進回應 body 的資料
 * @param version 這筆資料目前的版本號
 * @param <T> 資料的型別
 */
public record Versioned<T>(T body, long version) {

  /** 建立時檢查 body 不可為 null。 */
  public Versioned {
    Objects.requireNonNull(body, "body");
  }
}
