package io.github.kaisheng.flashsale.common.idempotency;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 冪等鍵的設定，對應 application.properties 裡 {@code flash-sale.idempotency.*} 這一組。
 *
 * <p>對應 .NET 的 Options 類別加 {@code services.Configure<T>(config.GetSection(...))}；注入時直接拿這個
 * record，不用包一層 {@code IOptions<T>}。
 *
 * @param processingTtl 處理中的鍵保留多久。處理到一半當機時，鍵在這段時間後自動釋放，用戶端才能重試
 * @param completedTtl 成功結果保留多久。這段時間內用同一個鍵重送，會拿到第一次的回應
 */
@ConfigurationProperties("flash-sale.idempotency")
public record IdempotencyProperties(Duration processingTtl, Duration completedTtl) {

  /** 綁定時就檢查，設定有錯應用程式直接啟動失敗。 */
  public IdempotencyProperties {
    requirePositive("processing-ttl", processingTtl);
    requirePositive("completed-ttl", completedTtl);
  }

  /** 必填，而且要大於 0。 */
  private static void requirePositive(String name, Duration value) {
    if (value == null || value.isNegative() || value.isZero()) {
      throw new IllegalArgumentException(
          "flash-sale.idempotency." + name + " must be set to a positive duration");
    }
  }
}
