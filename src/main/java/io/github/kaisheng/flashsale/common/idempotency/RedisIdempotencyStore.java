package io.github.kaisheng.flashsale.common.idempotency;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 用 Redis 存放冪等鍵，紀錄以 JSON 字串保存。
 *
 * <p>對應 .NET 在 Middleware 裡用 StackExchange.Redis 的 {@code StringSetAsync(..., When.NotExists)}。
 */
@Component
@RequiredArgsConstructor
public class RedisIdempotencyStore implements IdempotencyStore {

  /**
   * 「鍵不存在就寫入，否則回傳現有值」要在 Redis 裡一次完成。
   *
   * <p>如果拆成 SET NX 失敗後再 GET 兩個指令，中間鍵可能剛好被釋放，GET 會拿到空值。Lua 腳本在 Redis 裡是原子執行的，中間不會插入其他指令。
   *
   * <p>存活時間用 PX（毫秒）。用 EX（秒）的話，小於 1 秒的值會變成 0，Redis 會拒絕這個指令。
   */
  private static final RedisScript<String> RESERVE_SCRIPT =
      RedisScript.of(
          """
          if redis.call('SET', KEYS[1], ARGV[1], 'NX', 'PX', ARGV[2]) then
            return nil
          end
          return redis.call('GET', KEYS[1])
          """,
          String.class);

  private final StringRedisTemplate redis;
  private final JsonMapper jsonMapper;

  /** {@inheritDoc} */
  @Override
  public Optional<IdempotencyRecord> reserve(String key, String requestHash, Duration ttl) {
    var existing =
        redis.execute(
            RESERVE_SCRIPT,
            List.of(key),
            toJson(IdempotencyRecord.processing(requestHash)),
            Long.toString(ttl.toMillis()));
    return Optional.ofNullable(existing)
        .map(json -> jsonMapper.readValue(json, IdempotencyRecord.class));
  }

  /** {@inheritDoc} */
  @Override
  public void complete(String key, IdempotencyRecord record, Duration ttl) {
    redis.opsForValue().set(key, toJson(record), ttl);
  }

  /** {@inheritDoc} */
  @Override
  public void release(String key) {
    redis.delete(key);
  }

  /** 紀錄轉成 JSON 字串。Jackson 3 的例外是 unchecked，不用另外包裝。 */
  private String toJson(IdempotencyRecord record) {
    return jsonMapper.writeValueAsString(record);
  }
}
