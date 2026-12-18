package io.github.kaisheng.flashsale.common.idempotency;

import java.time.Duration;
import java.util.Optional;

/** 冪等鍵的存放。Filter 只依賴這個介面，測試時可以換成不連 Redis 的假實作。 */
public interface IdempotencyStore {

  /**
   * 搶占一個鍵：鍵不存在時寫入「處理中」紀錄。檢查與寫入是同一個原子操作，同時到的請求只有一個能搶到。
   *
   * @param key 完整的鍵名
   * @param requestHash 這次請求 body 的雜湊
   * @param ttl 「處理中」的保存期限；處理到一半當機時，過期後鍵自動釋放
   * @return 搶到時為空；鍵已存在時為現有的紀錄
   */
  Optional<IdempotencyRecord> reserve(String key, String requestHash, Duration ttl);

  /**
   * 第一個請求成功後，用「已完成」紀錄覆蓋，並重設保存期限。
   *
   * @param key 完整的鍵名
   * @param record 已完成的紀錄，含回應內容
   * @param ttl 回應的保存期限
   */
  void complete(String key, IdempotencyRecord record, Duration ttl);

  /**
   * 刪除鍵。第一個請求失敗時呼叫，讓用戶端可以用同一個鍵重試。
   *
   * @param key 完整的鍵名
   */
  void release(String key);
}
