package io.github.kaisheng.flashsale.common.idempotency;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 冪等功能的設定類別：讓 Spring 把 {@code flash-sale.idempotency.*} 綁定成 {@link IdempotencyProperties} 放進容器。
 *
 * <p>對應 .NET {@code Program.cs} 裡的 {@code builder.Services.Configure<IdempotencyOptions>(...)}。
 *
 * <p>{@code proxyBeanMethods = false}：這裡沒有 {@code @Bean} 方法互相呼叫，不需要 Spring 產生代理類別，啟動比較快。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(IdempotencyProperties.class)
public class IdempotencyConfig {}
