package io.github.kaisheng.flashsale.common.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * IdempotencyConfig 的測試：只啟動一個裝了這個設定類別的小容器，不連資料庫、不連 Redis。
 *
 * <p>重點是證明：設定值從 properties 讀進來；沒設定或設定不合理時，應用程式啟動就失敗，而不是跑到一半才出錯。
 */
class IdempotencyConfigTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(IdempotencyConfig.class);

  /** properties 裡的值會綁定到 IdempotencyProperties，"30s"、"2h" 這種寫法會轉成 Duration。 */
  @Test
  void bindsTtlsFromProperties() {
    runner
        .withPropertyValues(
            "flash-sale.idempotency.processing-ttl=30s", "flash-sale.idempotency.completed-ttl=2h")
        .run(context -> {
          var properties = context.getBean(IdempotencyProperties.class);
          assertThat(properties.processingTtl()).isEqualTo(Duration.ofSeconds(30));
          assertThat(properties.completedTtl()).isEqualTo(Duration.ofHours(2));
        });
  }

  /** 漏設定：啟動失敗。不給預設值，避免正式環境以為有設定、其實用的是程式裡的值。 */
  @Test
  void failsToStartWhenTtlIsMissing() {
    runner
        .withPropertyValues("flash-sale.idempotency.processing-ttl=30s")
        .run(context -> assertThat(context).hasFailed());
  }

  /** 設成 0 或負數：啟動失敗。0 秒過期等於冪等完全沒作用。 */
  @Test
  void failsToStartWhenTtlIsNotPositive() {
    runner
        .withPropertyValues(
            "flash-sale.idempotency.processing-ttl=0s", "flash-sale.idempotency.completed-ttl=2h")
        .run(context -> assertThat(context).hasFailed());
  }
}
