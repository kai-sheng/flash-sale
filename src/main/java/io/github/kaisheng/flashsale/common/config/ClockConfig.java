package io.github.kaisheng.flashsale.common.config;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 提供「現在時間」的來源。
 *
 * <p>程式要取現在時間時一律注入 {@link Clock}，不直接呼叫 {@code Instant.now()}：單元測試可以傳入固定時間的 Clock，驗證活動開始、結束的邊界。
 *
 * <p>{@link Clock} 是 JDK 的類別，不能在它身上加 {@code @Component}，所以用 {@code @Bean} 方法建立後交給容器。對應 .NET 的
 * {@code services.AddSingleton(TimeProvider.System)}。
 */
@Configuration(proxyBeanMethods = false)
public class ClockConfig {

  /** 系統時鐘，時區固定 UTC。 */
  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }
}
