package io.github.kaisheng.flashsale.common.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.json.JsonMapper;

/**
 * 用測試容器裡真的 Redis 測試冪等鍵的存放。
 *
 * <p>不啟動 Spring，自己連到容器，只測這一個類別。容器由 {@code @Testcontainers} 在這個類別開始前啟動、結束後關閉。每個測試用隨機鍵，結束後刪除，不留資料。
 */
@Testcontainers
class RedisIdempotencyStoreTest {

  private static final int REDIS_PORT = 6379;

  @Container
  private static final GenericContainer<?> REDIS =
      new GenericContainer<>(DockerImageName.parse("redis:7.4-alpine"))
          .withExposedPorts(REDIS_PORT);

  private static final Duration PROCESSING_TTL = Duration.ofSeconds(60);
  private static final Duration COMPLETED_TTL = Duration.ofHours(24);

  private static LettuceConnectionFactory connectionFactory;
  private static StringRedisTemplate redis;

  private final List<String> usedKeys = new ArrayList<>();
  private RedisIdempotencyStore store;

  /** 連到容器裡的 Redis，所有測試共用一條連線。 */
  @BeforeAll
  static void connect() {
    var config = new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(REDIS_PORT));
    connectionFactory = new LettuceConnectionFactory(config);
    connectionFactory.afterPropertiesSet();
    redis = new StringRedisTemplate(connectionFactory);
  }

  /** 關閉連線。 */
  @AfterAll
  static void disconnect() {
    connectionFactory.destroy();
  }

  /** 刪掉這個測試用過的鍵。 */
  @AfterEach
  void cleanUp() {
    redis.delete(usedKeys);
  }

  /** 第一次搶占：搶到了（回傳空），Redis 裡是「處理中」，保存期限是處理中的期限。 */
  @Test
  void firstReserveSucceedsAndStoresProcessingWithShortTtl() {
    var key = newKey();

    var existing = store().reserve(key, "hash-1", PROCESSING_TTL);

    assertThat(existing).isEmpty();
    assertThat(redis.getExpire(key)).isBetween(1L, PROCESSING_TTL.toSeconds());
  }

  /** 第二次搶占同一個鍵：搶不到，拿回第一次寫入的「處理中」紀錄與 body 雜湊。 */
  @Test
  void secondReserveReturnsExistingProcessingRecord() {
    var key = newKey();
    store().reserve(key, "hash-1", PROCESSING_TTL);

    var existing = store().reserve(key, "hash-2", PROCESSING_TTL);

    assertThat(existing)
        .hasValueSatisfying(record -> {
          assertThat(record.state()).isEqualTo(IdempotencyRecord.State.PROCESSING);
          assertThat(record.requestHash()).isEqualTo("hash-1");
        });
  }

  /** 完成後：整筆回應（狀態碼、標頭、中文 body）存起來，保存期限改成 24 小時，之後搶占拿到的是完成紀錄。 */
  @Test
  void completeStoresResponseAndExtendsTtl() {
    var key = newKey();
    store().reserve(key, "hash-1", PROCESSING_TTL);
    var completed =
        IdempotencyRecord.completed(
            "hash-1",
            201,
            Map.of("Location", "http://localhost/api/activities/1", "ETag", "\"0\""),
            "{\"name\":\"聖誕節限量搶購\"}");

    store().complete(key, completed, COMPLETED_TTL);
    var existing = store().reserve(key, "hash-1", PROCESSING_TTL);

    assertThat(existing).contains(completed);
    assertThat(redis.getExpire(key)).isGreaterThan(PROCESSING_TTL.toSeconds());
  }

  /** 存活時間小於 1 秒：照樣搶占成功，Redis 上的存活時間以毫秒計、不超過指定值。換成秒會變成 0，Redis 會拒絕。 */
  @Test
  void reserveSupportsSubSecondTtl() {
    var key = newKey();

    var existing = store().reserve(key, "hash-1", Duration.ofMillis(500));

    assertThat(existing).isEmpty();
    assertThat(redis.getExpire(key, TimeUnit.MILLISECONDS)).isBetween(1L, 500L);
  }

  /** 釋放後：鍵被刪除，同一個鍵可以重新搶占。 */
  @Test
  void releaseAllowsReservingAgain() {
    var key = newKey();
    store().reserve(key, "hash-1", PROCESSING_TTL);

    store().release(key);

    assertThat(store().reserve(key, "hash-1", PROCESSING_TTL)).isEmpty();
  }

  /** 產生一個這次測試專用的隨機鍵，並記下來，測試結束後刪除。 */
  private String newKey() {
    var key = "idem:test:" + UUID.randomUUID();
    usedKeys.add(key);
    return key;
  }

  /** 建立受測的存放物件，整個測試共用同一個。 */
  private RedisIdempotencyStore store() {
    if (store == null) {
      store = new RedisIdempotencyStore(redis, JsonMapper.builder().build());
    }
    return store;
  }
}
